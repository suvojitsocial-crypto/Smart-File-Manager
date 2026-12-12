package com.smartfiles.ai.engine

import android.content.Context
import android.os.Environment
import android.os.StatFs
import com.smartfiles.ai.data.RecycleBinEntity
import com.smartfiles.ai.data.SmartFilesDao
import com.smartfiles.ai.data.SortHistoryEntity
import java.io.File

enum class FileCategory(val folderName: String, val extensions: Set<String>) {
    DOCUMENTS("Documents", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf", "odt")),
    PHOTOS("Photos", setOf("jpg", "jpeg", "png", "webp", "heic", "bmp", "gif", "raw", "svg")),
    MUSIC("Music", setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus")),
    VIDEOS("Videos", setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp")),
    COMPRESSED("Compressed", setOf("zip", "rar", "7z", "tar", "gz", "bz2", "iso")),
    OTHERS("Others", emptySet())
}

enum class SortOption { NAME, DATE, TYPE, SIZE }
enum class GroupOption { NONE, DATE, TYPE }

data class StorageVolumeInfo(
    val label: String,
    val rootPath: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val isExternal: Boolean
)

data class SmartSortReport(
    val totalMoved: Int,
    val breakdown: Map<FileCategory, Int>,
    val batchId: Long
)

class FileEngine(
    private val context: Context,
    private val dao: SmartFilesDao
) {
    private val protectedFolderNames = setOf("Android", "DCIM", ".recycle_bin", ".vault")

    fun classifyFile(file: File): FileCategory {
        val ext = file.extension.lowercase()
        return FileCategory.entries.firstOrNull { ext in it.extensions } ?: FileCategory.OTHERS
    }

    fun getAvailableStorages(): List<StorageVolumeInfo> {
        val volumes = mutableListOf<StorageVolumeInfo>()
        val internalRoot = Environment.getExternalStorageDirectory()
        volumes.add(buildVolumeInfo("Internal Storage", internalRoot, false))

        // Detect external SD Cards / USB OTG volumes exposed to the app
        val externalDirs = context.getExternalFilesDirs(null)
        externalDirs.drop(1).forEachIndexed { idx, dir ->
            if (dir != null) {
                val rootPath = dir.absolutePath.substringBefore("/Android/data")
                val rootFile = File(rootPath)
                if (rootFile.exists() && rootFile.canRead()) {
                    volumes.add(buildVolumeInfo("External Storage ${idx + 1}", rootFile, true))
                }
            }
        }
        return volumes
    }

    private fun buildVolumeInfo(label: String, root: File, isExternal: Boolean): StorageVolumeInfo {
        return try {
            val stat = StatFs(root.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            StorageVolumeInfo(label, root.absolutePath, total, total - free, isExternal)
        } catch (_: Exception) {
            StorageVolumeInfo(label, root.absolutePath, 0L, 0L, isExternal)
        }
    }

    fun listDirectory(
        directory: File,
        showHidden: Boolean,
        sortOption: SortOption,
        ascending: Boolean
    ): List<File> {
        val raw = directory.listFiles()?.toList() ?: emptyList()
        val filtered = raw.filter { file ->
            if (file.name == ".recycle_bin" || file.name == ".vault") return@filter false
            if (!showHidden && file.name.startsWith(".")) return@filter false
            true
        }

        val comparator = when (sortOption) {
            SortOption.NAME -> compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
            SortOption.DATE -> compareBy<File> { !it.isDirectory }.thenBy { it.lastModified() }
            SortOption.TYPE -> compareBy<File> { !it.isDirectory }.thenBy { it.extension.lowercase() }.thenBy { it.name.lowercase() }
            SortOption.SIZE -> compareBy<File> { !it.isDirectory }.thenBy { it.length() }
        }

        return if (ascending) filtered.sortedWith(comparator) else filtered.sortedWith(comparator).reversed()
    }

    /**
     * One-Click Smart Sort:
     * Organizes loose files inside a target folder (e.g., Download or Internal root)
     * into dedicated Documents, Photos, Music, Videos, Compressed, and Others folders.
     */
    suspend fun runOneClickSmartSort(sourceDir: File, baseDestinationDir: File): SmartSortReport {
        val batchId = System.currentTimeMillis()
        val history = mutableListOf<SortHistoryEntity>()
        val breakdown = mutableMapOf<FileCategory, Int>()

        val filesToSort = sourceDir.listFiles()?.filter { file ->
            file.isFile && !file.name.startsWith(".") && file.name != ".nomedia"
        } ?: emptyList()

        for (file in filesToSort) {
            val category = classifyFile(file)
            val targetFolder = File(baseDestinationDir, "SmartFiles_${category.folderName}")
            if (!targetFolder.exists()) targetFolder.mkdirs()

            val targetFile = resolveUniqueFile(targetFolder, file.name)
            val moved = moveFileSafely(file, targetFile)
            if (moved) {
                history.add(
                    SortHistoryEntity(
                        batchId = batchId,
                        originalPath = file.absolutePath,
                        newPath = targetFile.absolutePath
                    )
                )
                breakdown[category] = (breakdown[category] ?: 0) + 1
            }
        }

        if (history.isNotEmpty()) {
            dao.insertSortHistory(history)
        }

        return SmartSortReport(history.size, breakdown, batchId)
    }

    suspend fun undoLastSmartSort(): Int {
        val lastBatchId = dao.getLastSortBatchId() ?: return 0
        val items = dao.getSortBatch(lastBatchId)
        var restored = 0
        for (item in items) {
            val current = File(item.newPath)
            val original = File(item.originalPath)
            original.parentFile?.mkdirs()
            if (current.exists() && moveFileSafely(current, original)) {
                restored++
            }
        }
        dao.deleteSortBatch(lastBatchId)
        return restored
    }

    fun previewSmartSort(sourceDir: File): Map<FileCategory, Int> {
        val counts = mutableMapOf<FileCategory, Int>()
        sourceDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.forEach { file ->
            val cat = classifyFile(file)
            counts[cat] = (counts[cat] ?: 0) + 1
        }
        return counts
    }

    // Hide / Unhide folder using dot-prefix + .nomedia
    fun toggleHideFolder(folder: File): File? {
        if (!folder.isDirectory || folder.name in protectedFolderNames) return null
        val parent = folder.parentFile ?: return null
        return if (folder.name.startsWith(".")) {
            val target = File(parent, folder.name.removePrefix("."))
            if (folder.renameTo(target)) {
                File(target, ".nomedia").delete()
                target
            } else null
        } else {
            val target = File(parent, ".${folder.name}")
            if (folder.renameTo(target)) {
                runCatching { File(target, ".nomedia").createNewFile() }
                target
            } else null
        }
    }

    // Recycle Bin: move to app-managed trash directory instead of permanent delete
    suspend fun moveToRecycleBin(file: File): Boolean {
        if (!file.exists() || file.name in protectedFolderNames) return false
        val binDir = File(context.filesDir, ".recycle_bin").apply { mkdirs() }
        val trashFile = resolveUniqueFile(binDir, "${System.currentTimeMillis()}_${file.name}")
        val size = if (file.isFile) file.length() else folderSize(file)

        val moved = if (file.isDirectory) {
            file.copyRecursively(trashFile, overwrite = true) && file.deleteRecursively()
        } else {
            moveFileSafely(file, trashFile)
        }

        if (moved) {
            dao.insertTrashItem(
                RecycleBinEntity(
                    fileName = file.name,
                    originalPath = file.absolutePath,
                    trashPath = trashFile.absolutePath,
                    deletedAt = System.currentTimeMillis(),
                    fileSize = size
                )
            )
        }
        return moved
    }

    suspend fun restoreFromRecycleBin(item: RecycleBinEntity): Boolean {
        val trashFile = File(item.trashPath)
        if (!trashFile.exists()) {
            dao.deleteTrashItem(item)
            return false
        }
        val original = File(item.originalPath)
        original.parentFile?.mkdirs()
        val dest = if (original.exists()) resolveUniqueFile(original.parentFile!!, original.name) else original

        val restored = if (trashFile.isDirectory) {
            trashFile.copyRecursively(dest, overwrite = true) && trashFile.deleteRecursively()
        } else {
            moveFileSafely(trashFile, dest)
        }
        if (restored) {
            dao.deleteTrashItem(item)
        }
        return restored
    }

    suspend fun emptyRecycleBin() {
        val items = dao.getTrashItems()
        items.forEach { File(it.trashPath).deleteRecursively() }
        dao.clearTrash()
    }

    fun createNewFolder(parent: File, name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        return File(parent, clean).mkdirs()
    }

    fun moveFileSafely(src: File, dst: File): Boolean {
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = true)
            src.delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveUniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$counter$ext")
            counter++
        }
        return candidate
    }

    private fun folderSize(dir: File): Long {
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024 && idx < units.lastIndex) {
        value /= 1024
        idx++
    }
    return String.format("%.1f %s", value, units[idx])
}
