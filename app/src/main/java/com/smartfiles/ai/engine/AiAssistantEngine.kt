package com.smartfiles.ai.engine

import android.os.Environment
import com.smartfiles.ai.data.SmartFilesDao
import java.io.File

data class AiChatMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String,
    val matchedFiles: List<File> = emptyList(),
    val pendingAction: PendingAiAction? = null
)

enum class PendingAiAction {
    RUN_SMART_SORT,
    RESTORE_LAST_TRASH
}

class AiAssistantEngine(
    private val dao: SmartFilesDao,
    private val fileEngine: FileEngine,
    private val faceAiEngine: FaceAiEngine
) {
    /**
     * Parses natural language voice or text queries and executes safe local searches
     * across file names, OCR-extracted text, categories, sizes, and Face AI person links.
     * Strictly excludes Hidden folders, Private Vault, and Password-Protected folders.
     */
    suspend fun processPrompt(prompt: String): AiChatMessage {
        val q = prompt.trim().lowercase()
        val lockedPaths = dao.getLockedFolders().map { it.folderPath }.toSet()

        // 1. Action: One-Click Smart Sort
        if (q.contains("smart sort") || q.contains("organize") || q.contains("arrange")) {
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val preview = fileEngine.previewSmartSort(downloads)
            val total = preview.values.sum()
            return if (total > 0) {
                val summary = preview.entries.joinToString(", ") { "${it.value} ${it.key.folderName}" }
                AiChatMessage(
                    isUser = false,
                    text = "I found $total unsorted files in Downloads ($summary). Tap Confirm below to organize them into dedicated folders.",
                    pendingAction = PendingAiAction.RUN_SMART_SORT
                )
            } else {
                AiChatMessage(
                    isUser = false,
                    text = "Your Downloads folder is already clean! No loose files need sorting."
                )
            }
        }

        // 2. Action: Restore from Recycle Bin
        if (q.contains("restore") || q.contains("recycle bin") || q.contains("deleted")) {
            val trash = dao.getTrashItems()
            return if (trash.isNotEmpty()) {
                AiChatMessage(
                    isUser = false,
                    text = "You have ${trash.size} item(s) in the Recycle Bin. Most recent: '${trash.first().fileName}'. Tap Confirm to restore it.",
                    pendingAction = PendingAiAction.RESTORE_LAST_TRASH
                )
            } else {
                AiChatMessage(isUser = false, text = "Your Recycle Bin is currently empty.")
            }
        }

        // 3. Privacy guardrail notice
        if (q.contains("vault") || q.contains("hidden") || q.contains("private") || q.contains("locked")) {
            return AiChatMessage(
                isUser = false,
                text = "For your privacy, AI Search never indexes or reveals files inside Password-Protected Folders, Hidden Folders, or the AES-256 Private Vault. Please unlock them from the Security tab."
            )
        }

        // 4. Face AI Person Search (supports multiple people for group photos)
        val people = dao.getAllPersons()
        val matchedPeople = people.filter { q.contains(it.displayName.lowercase()) }
        if (matchedPeople.isNotEmpty()) {
            val paths = faceAiEngine.searchPhotosByPeople(matchedPeople.map { it.personId }.toSet())
            val files = paths.map { File(it) }.filter { it.exists() && !isProtected(it, lockedPaths) }
            val names = matchedPeople.joinToString(" & ") { it.displayName }
            return if (files.isNotEmpty()) {
                AiChatMessage(
                    isUser = false,
                    text = "Found ${files.size} photo(s) featuring $names (including linked group photos):",
                    matchedFiles = files.take(15)
                )
            } else {
                AiChatMessage(
                    isUser = false,
                    text = "No shared photos found for $names yet. Try running Face Scan in the People tab."
                )
            }
        }

        // 5. Category & Keyword + OCR Search across Internal Storage
        val categoryFilter: FileCategory? = when {
            q.contains("pdf") || q.contains("doc") || q.contains("bill") || q.contains("resume") -> FileCategory.DOCUMENTS
            q.contains("photo") || q.contains("pic") || q.contains("image") -> FileCategory.PHOTOS
            q.contains("music") || q.contains("song") || q.contains("audio") || q.contains("mp3") -> FileCategory.MUSIC
            q.contains("video") || q.contains("movie") || q.contains("mp4") -> FileCategory.VIDEOS
            q.contains("zip") || q.contains("rar") || q.contains("compressed") -> FileCategory.COMPRESSED
            else -> null
        }

        val stopWords = setOf(
            "find", "show", "me", "my", "all", "the", "files", "file", "search", "for",
            "in", "on", "of", "from", "photos", "photo", "videos", "video", "music",
            "documents", "document", "please", "open", "get"
        )
        val keywords = q.split(Regex("\\s+")).filter { it.length >= 2 && it !in stopWords }

        // Check OCR index first
        val indexedMatches = dao.getAllIndexedFiles().filter { entry ->
            val hay = "${entry.fileName} ${entry.extractedText}".lowercase()
            keywords.isNotEmpty() && keywords.any { hay.contains(it) }
        }.map { File(it.filePath) }.filter { it.exists() && !isProtected(it, lockedPaths) }

        // Scan safe public directories
        val root = Environment.getExternalStorageDirectory()
        val fsMatches = mutableListOf<File>()
        root.walkTopDown()
            .maxDepth(4)
            .onEnter { dir ->
                !dir.name.startsWith(".") &&
                    dir.name != "Android" &&
                    dir.absolutePath !in lockedPaths
            }
            .filter { it.isFile && !it.name.startsWith(".") }
            .forEach { file ->
                if (fsMatches.size >= 25) return@forEach
                val catOk = categoryFilter == null || fileEngine.classifyFile(file) == categoryFilter
                val kwOk = keywords.isEmpty() || keywords.any { file.name.lowercase().contains(it) }
                if (catOk && kwOk) {
                    fsMatches.add(file)
                }
            }

        val combined = (indexedMatches + fsMatches).distinctBy { it.absolutePath }.take(15)
        return if (combined.isNotEmpty()) {
            AiChatMessage(
                isUser = false,
                text = "Found ${combined.size} matching file(s) across your accessible storage:",
                matchedFiles = combined
            )
        } else {
            AiChatMessage(
                isUser = false,
                text = "I couldn't find matching files for '$prompt'. Try saying 'Find my PDF documents', 'Run Smart Sort', or a person's name from the People AI tab."
            )
        }
    }

    private fun isProtected(file: File, lockedPaths: Set<String>): Boolean {
        val path = file.absolutePath
        if (file.name.startsWith(".") || path.contains("/.vault") || path.contains("/.recycle_bin")) return true
        return lockedPaths.any { path.startsWith(it) }
    }
}
