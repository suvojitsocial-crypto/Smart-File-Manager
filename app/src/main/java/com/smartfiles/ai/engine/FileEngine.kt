package com.smartfiles.ai.engine

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.smartfiles.ai.data.RecycleBinEntity
import com.smartfiles.ai.data.SmartFilesDao
import com.smartfiles.ai.data.SortHistoryEntity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class FileCategory(val folderName: String, val extensions: Set<String>) {
    DOCUMENTS("Documents", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf", "odt", "md")),
    PHOTOS("Photos", setOf("jpg", "jpeg", "png", "webp", "heic", "bmp", "gif", "raw", "svg")),
    MUSIC("Music", setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "amr")),
    VIDEOS("Videos", setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "m4v")),
    COMPRESSED("Compressed", setOf("zip", "rar", "7z", "tar", "gz", "bz2", "iso")),
    APK("InstallFiles", setOf("apk", "apks", "xapk")),
    OTHERS("Others", emptySet())
}

enum class SortOption { NAME, DATE, TYPE, SIZE }
enum class GroupOption { NONE, DATE, TYPE }

data class StorageVolumeInfo(
    val label: String,
    val rootPath: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val isExternal: Boolean,
    val isUsb: Boolean = false
)

data class SmartSortReport(
    val totalMoved: Int,
    val breakdown: Map<FileCategory, Int>,
    val batchId: Long
)

data class FilePropertiesInfo(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val itemCount: Int,
    val lastModified: Long,
    val mimeType: String,
    val canRead: Boolean,
    val canWrite: Boolean,
    val isHidden: Boolean,
    val imageDimensions: String? = null,
    val sha256Short: String? = null
)

data class CloudProviderInfo(
    val name: String,
    val packageName: String,
    val webUrl: String,
    val isInstalled: Boolean,
    val subtitle: String
)

data class ClipboardState(
    val files: List<File> = emptyList(),
    val isMove: Boolean = false
) {
    val isEmpty: Boolean get() = files.isEmpty()
}

class FileEngine(
    private val context: Context,
    private val dao: SmartFilesDao
) {
    private val protectedFolderNames = setOf("Android", ".recycle_bin", ".vault")

    fun classifyFile(file: File): FileCategory {
        val ext = file.extension.lowercase()
        return FileCategory.entries.firstOrNull { ext in it.extensions } ?: FileCategory.OTHERS
    }

    /**
     * Multi-layer Storage Volume Detection (Fixes USB OTG & SD Card detection on Android 10–15):
     * 1. Queries Android StorageManager.storageVolumes (detects USB OTG pendrives + SD cards).
     * 2. Scans /storage/ for mounted non-emulated volumes.
     * 3. Checks getExternalFilesDirs() fallback.
     */
    fun getAvailableStorages(): List<StorageVolumeInfo> {
        val volumes = mutableListOf<StorageVolumeInfo>()
        val seenPaths = mutableSetOf<String>()

        val internalRoot = Environment.getExternalStorageDirectory()
        seenPaths.add(internalRoot.absolutePath)
        volumes.add(buildVolumeInfo("Internal storage", internalRoot, isExternal = false, isUsb = false))

        // Layer 1: StorageManager API (Best for USB OTG + MicroSD)
        runCatching {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            for (sv in sm.storageVolumes) {
                if (sv.isPrimary) continue
                val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    sv.directory
                } else {
                    runCatching {
                        val method = sv.javaClass.getMethod("getPathFile")
                        method.invoke(sv) as? File
                    }.getOrNull()
                }
                if (dir != null && dir.exists() && seenPaths.add(dir.absolutePath)) {
                    val desc = sv.getDescription(context) ?: "External Storage"
                    val isUsb = desc.contains("usb", ignoreCase = true) ||
                        desc.contains("otg", ignoreCase = true) ||
                        dir.name.contains("usb", ignoreCase = true) ||
                        sv.isRemovable
                    val label = if (isUsb && !desc.contains("SD", ignoreCase = true)) {
                        "External USB Storage ($desc)"
                    } else {
                        desc
                    }
                    volumes.add(buildVolumeInfo(label, dir, isExternal = true, isUsb = isUsb))
                }
            }
        }

        // Layer 2: Direct /storage mount scan (catches OTG drives mounted at /storage/XXXX-XXXX)
        runCatching {
            val storageDir = File("/storage")
            storageDir.listFiles()?.forEach { candidate ->
                val name = candidate.name
                if (name == "emulated" || name == "self" || name == "knox-emulated") return@forEach
                if (candidate.isDirectory && candidate.canRead() && seenPaths.add(candidate.absolutePath)) {
                    val isUsb = name.contains("usb", ignoreCase = true) || name.length >= 8
                    volumes.add(
                        buildVolumeInfo(
                            label = if (isUsb) "External USB / OTG ($name)" else "SD Card ($name)",
                            root = candidate,
                            isExternal = true,
                            isUsb = isUsb
                        )
                    )
                }
            }
        }

        // Layer 3: getExternalFilesDirs fallback
        runCatching {
            context.getExternalFilesDirs(null).drop(1).forEachIndexed { idx, dir ->
                if (dir != null) {
                    val rootPath = dir.absolutePath.substringBefore("/Android/data")
                    val rootFile = File(rootPath)
                    if (rootFile.exists() && rootFile.canRead() && seenPaths.add(rootFile.absolutePath)) {
                        volumes.add(buildVolumeInfo("External Storage ${idx + 1}", rootFile, isExternal = true, isUsb = true))
                    }
                }
            }
        }

        return volumes
    }

    private fun buildVolumeInfo(label: String, root: File, isExternal: Boolean, isUsb: Boolean): StorageVolumeInfo {
        return try {
            val stat = StatFs(root.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            StorageVolumeInfo(label, root.absolutePath, total, (total - free).coerceAtLeast(0L), isExternal, isUsb)
        } catch (_: Exception) {
            StorageVolumeInfo(label, root.absolutePath, 0L, 0L, isExternal, isUsb)
        }
    }

    fun getAvailableCloudProviders(): List<CloudProviderInfo> {
        val pm = context.packageManager
        fun isInstalled(pkg: String): Boolean = runCatching {
            pm.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)

        val candidates = listOf(
            Triple("Google Drive", "com.google.android.apps.docs", "https://drive.google.com"),
            Triple("OneDrive", "com.microsoft.skydrive", "https://onedrive.live.com"),
            Triple("Dropbox", "com.dropbox.android", "https://www.dropbox.com"),
            Triple("TeraBox", "com.dubox.drive", "https://www.terabox.com"),
            Triple("MEGA Cloud", "mega.privacy.android.app", "https://mega.nz"),
            Triple("Box Cloud", "com.box.android", "https://app.box.com"),
            Triple("Nextcloud", "com.nextcloud.client", "https://nextcloud.com")
        )
        return candidates.map { (name, pkg, url) ->
            val installed = isInstalled(pkg)
            CloudProviderInfo(
                name = name,
                packageName = pkg,
                webUrl = url,
                isInstalled = installed,
                subtitle = if (installed) "Installed • Tap to open or browse" else "Tap to connect via browser / install"
            )
        }
    }

    fun openCloudProvider(provider: CloudProviderInfo) {
        val launch = context.packageManager.getLaunchIntentForPackage(provider.packageName)
        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(provider.webUrl))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun getRecentFiles(limit: Int = 18): List<File> {
        val roots = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        ).filter { it.exists() }

        val found = mutableListOf<File>()
        for (root in roots) {
            root.walkTopDown()
                .maxDepth(3)
                .onEnter { !it.name.startsWith(".") && it.name != "Android" }
                .filter { it.isFile && !it.name.startsWith(".") }
                .take(80)
                .forEach { found.add(it) }
        }
        return found.sortedByDescending { it.lastModified() }.distinctBy { it.absolutePath }.take(limit)
    }

    fun getFilesByCategory(category: FileCategory, limit: Int = 250): List<File> {
        val root = Environment.getExternalStorageDirectory()
        val result = mutableListOf<File>()
        root.walkTopDown()
            .maxDepth(5)
            .onEnter { !it.name.startsWith(".") && it.name != "Android" }
            .filter { it.isFile && !it.name.startsWith(".") && classifyFile(it) == category }
            .take(limit)
            .forEach { result.add(it) }
        return result.sortedByDescending { it.lastModified() }
    }

    fun analyzeStorageByCategory(): Map<FileCategory, Pair<Int, Long>> {
        val root = Environment.getExternalStorageDirectory()
        val counts = mutableMapOf<FileCategory, Int>()
        val sizes = mutableMapOf<FileCategory, Long>()
        root.walkTopDown()
            .maxDepth(5)
            .onEnter { !it.name.startsWith(".") && it.name != "Android" }
            .filter { it.isFile && !it.name.startsWith(".") }
            .take(1500)
            .forEach { f ->
                val cat = classifyFile(f)
                counts[cat] = (counts[cat] ?: 0) + 1
                sizes[cat] = (sizes[cat] ?: 0L) + f.length()
            }
        return FileCategory.entries.associateWith { cat -> (counts[cat] ?: 0) to (sizes[cat] ?: 0L) }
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

    // Share Single or Multiple Files
    fun shareFiles(files: List<File>): Boolean {
        val valid = files.filter { it.exists() && it.isFile }
        if (valid.isEmpty()) return false
        return runCatching {
            val uris = ArrayList<Uri>(valid.map {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", it)
            })
            val intent = if (uris.size == 1) {
                val mime = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(valid.first().extension.lowercase()) ?: "*/*"
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(intent, "Share ${valid.size} file(s)")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    // Copy / Move / Paste (Supports Files & Folders)
    fun pasteFiles(clipboard: ClipboardState, destinationDir: File): Int {
        if (clipboard.isEmpty || !destinationDir.exists() || !destinationDir.isDirectory) return 0
        var count = 0
        for (src in clipboard.files) {
            if (!src.exists()) continue
            if (src.isDirectory && destinationDir.absolutePath.startsWith(src.absolutePath)) continue
            val target = resolveUniqueFile(destinationDir, src.name)
            val ok = if (clipboard.isMove) {
                if (src.isDirectory) {
                    src.copyRecursively(target, overwrite = true) && src.deleteRecursively()
                } else {
                    moveFileSafely(src, target)
                }
            } else {
                if (src.isDirectory) {
                    src.copyRecursively(target, overwrite = true)
                } else {
                    runCatching { src.copyTo(target, overwrite = true); true }.getOrDefault(false)
                }
            }
            if (ok) count++
        }
        return count
    }

    // Rename File or Folder
    fun renameFile(file: File, newName: String): File? {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.contains("/") || file.parentFile == null) return null
        val target = File(file.parentFile!!, clean)
        if (target.exists()) return null
        return if (file.renameTo(target)) target else null
    }

    // Extract ZIP Archive (with Zip-Slip Security Check)
    fun extractZipFile(zipFile: File, targetDir: File? = null): Pair<Boolean, String> {
        if (!zipFile.exists() || !zipFile.name.lowercase().endsWith(".zip")) {
            return false to "Selected file is not a valid .zip archive."
        }
        val outDir = targetDir ?: resolveUniqueFile(zipFile.parentFile ?: Environment.getExternalStorageDirectory(), zipFile.nameWithoutExtension)
        outDir.mkdirs()
        val canonicalDest = outDir.canonicalPath
        var extractedCount = 0

        return try {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                val buffer = ByteArray(8192)
                while (entry != null) {
                    val outFile = File(outDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                        throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                            var len: Int
                            while (zis.read(buffer).also { len = it } > 0) {
                                bos.write(buffer, 0, len)
                            }
                        }
                        extractedCount++
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            true to "Extracted $extractedCount file(s) to ${outDir.name}"
        } catch (e: Exception) {
            false to "Extract failed: ${e.message}"
        }
    }

    // Compress Files / Folder into ZIP
    fun compressToZip(sources: List<File>, outputZip: File): Boolean {
        return runCatching {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
                fun addRecursive(file: File, baseName: String) {
                    if (file.isDirectory) {
                        file.listFiles()?.forEach { child ->
                            addRecursive(child, "$baseName/${child.name}")
                        }
                    } else {
                        FileInputStream(file).use { fis ->
                            zos.putNextEntry(ZipEntry(baseName))
                            fis.copyTo(zos)
                            zos.closeEntry()
                        }
                    }
                }
                sources.forEach { src -> addRecursive(src, src.name) }
            }
            true
        }.getOrDefault(false)
    }

    // File Properties & Details
    fun getFileProperties(file: File): FilePropertiesInfo {
        val isDir = file.isDirectory
        val size = if (isDir) folderSize(file) else file.length()
        val items = if (isDir) (file.listFiles()?.size ?: 0) else 1
        val mime = if (isDir) "Folder / Directory"
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"

        var dimensions: String? = null
        if (!isDir && classifyFile(file) == FileCategory.PHOTOS) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    dimensions = "${opts.outWidth} × ${opts.outHeight} px"
                }
            }
        }

        val hash = if (!isDir && file.length() <= 25 * 1024 * 1024L) {
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                FileInputStream(file).use { fis ->
                    val buf = ByteArray(8192)
                    var r: Int
                    while (fis.read(buf).also { r = it } != -1) digest.update(buf, 0, r)
                }
                digest.digest().joinToString("") { "%02x".format(it) }.take(16) + "..."
            }.getOrNull()
        } else null

        return FilePropertiesInfo(
            name = file.name,
            fullPath = file.absolutePath,
            isDirectory = isDir,
            sizeBytes = size,
            itemCount = items,
            lastModified = file.lastModified(),
            mimeType = mime,
            canRead = file.canRead(),
            canWrite = file.canWrite(),
            isHidden = file.name.startsWith("."),
            imageDimensions = dimensions,
            sha256Short = hash
        )
    }

    // One-Click Smart Sort with Custom Source & Destination Folder Path!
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
            if (moveFileSafely(file, targetFile)) {
                history.add(SortHistoryEntity(batchId = batchId, originalPath = file.absolutePath, newPath = targetFile.absolutePath))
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
        if (restored) dao.deleteTrashItem(item)
        return restored
    }

    suspend fun emptyRecycleBin() {
        dao.getTrashItems().forEach { File(it.trashPath).deleteRecursively() }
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
        return dir.walkTopDown().maxDepth(4).filter { it.isFile }.sumOf { it.length() }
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
