package com.smartfiles.ai.engine

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.smartfiles.ai.data.SmartFilesDao
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AiChatMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String,
    val matchedFiles: List<File> = emptyList(),
    val pendingAction: PendingAiAction? = null,
    val suggestions: List<String> = emptyList()
)

enum class PendingAiAction {
    RUN_SMART_SORT,
    RESTORE_LAST_TRASH
}

class AiAssistantEngine(
    private val context: Context,
    private val dao: SmartFilesDao,
    private val fileEngine: FileEngine,
    private val faceAiEngine: FaceAiEngine
) {
    private val prefs = context.getSharedPreferences("smartfiles_ai_prefs", Context.MODE_PRIVATE)

    fun getGeminiApiKey(): String = prefs.getString("gemini_api_key", "") ?: ""
    fun setGeminiApiKey(key: String) {
        prefs.edit().putString("gemini_api_key", key.trim()).apply()
    }

    /**
     * Upload a Photo or Any File to search for Similar Files across the phone!
     */
    suspend fun searchSimilarByUploadedUri(uri: Uri): AiChatMessage {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: ""
        var displayName = "uploaded_file"
        resolver.query(uri, null, null, null, null)?.use { c ->
            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && c.moveToFirst()) {
                displayName = c.getString(nameIdx) ?: displayName
            }
        }

        val isImage = mime.startsWith("image/") ||
            displayName.lowercase().substringAfterLast('.', "") in setOf("jpg", "jpeg", "png", "webp", "heic")

        if (isImage) {
            val matches = faceAiEngine.findSimilarPhotosFromUri(uri, maxResults = 15)
            return if (matches.isNotEmpty()) {
                AiChatMessage(
                    isUser = false,
                    text = "I analyzed '$displayName' (Face AI + Visual Similarity) and found ${matches.size} similar photo(s):",
                    matchedFiles = matches,
                    suggestions = listOf("Run Smart Sort", "Find large videos")
                )
            } else {
                AiChatMessage(
                    isUser = false,
                    text = "No closely matching photos were found for '$displayName'. Try scanning your gallery in the People tab first for stronger Face AI matching.",
                    suggestions = listOf("Show recent photos", "Storage cleanup suggestions")
                )
            }
        }

        // Non-image file: match by same extension, category, and filename tokens
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val tokens = displayName.substringBeforeLast('.')
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }

        val lockedPaths = dao.getLockedFolders().map { it.folderPath }.toSet()
        val root = Environment.getExternalStorageDirectory()
        val matches = mutableListOf<File>()

        root.walkTopDown()
            .maxDepth(4)
            .onEnter { !it.name.startsWith(".") && it.name != "Android" && it.absolutePath !in lockedPaths }
            .filter { it.isFile && !it.name.startsWith(".") }
            .forEach { f ->
                if (matches.size >= 20) return@forEach
                val sameExt = ext.isNotEmpty() && f.extension.lowercase() == ext
                val tokenHit = tokens.any { f.name.lowercase().contains(it) }
                if (sameExt || tokenHit) matches.add(f)
            }

        return if (matches.isNotEmpty()) {
            AiChatMessage(
                isUser = false,
                text = "Found ${matches.size} similar file(s) matching '$displayName' (.${ext.ifEmpty { "file" }}):",
                matchedFiles = matches.sortedByDescending { it.lastModified() }.take(15)
            )
        } else {
            AiChatMessage(
                isUser = false,
                text = "No similar files found for '$displayName' on local storage."
            )
        }
    }

    suspend fun processPrompt(prompt: String, smartSortSource: File): AiChatMessage {
        val q = prompt.trim().lowercase()
        val lockedPaths = dao.getLockedFolders().map { it.folderPath }.toSet()

        // 1. Privacy Guardrail
        if (q.contains("vault") || q.contains("hidden") || q.contains("private") || q.contains("locked")) {
            return AiChatMessage(
                isUser = false,
                text = "For your privacy, AI Assistant never accesses Password-Protected Folders, Hidden Folders, or the AES-256 Private Vault. Unlock them directly in the Vault tab."
            )
        }

        // 2. Action: One-Click Smart Sort
        if (q.contains("smart sort") || q.contains("organize") || q.contains("arrange")) {
            val preview = fileEngine.previewSmartSort(smartSortSource)
            val total = preview.values.sum()
            return if (total > 0) {
                val summary = preview.entries.joinToString(", ") { "${it.value} ${it.key.folderName}" }
                AiChatMessage(
                    isUser = false,
                    text = "I found $total unsorted file(s) in '${smartSortSource.name}' ($summary). Tap Confirm below to arrange them into dedicated folders.",
                    pendingAction = PendingAiAction.RUN_SMART_SORT
                )
            } else {
                AiChatMessage(
                    isUser = false,
                    text = "'${smartSortSource.name}' is already neat! You can choose another folder from the Home Smart Sort card."
                )
            }
        }

        // 3. Action: Restore Recycle Bin
        if (q.contains("restore") || q.contains("recycle bin") || q.contains("deleted")) {
            val trash = dao.getTrashItems()
            return if (trash.isNotEmpty()) {
                AiChatMessage(
                    isUser = false,
                    text = "You have ${trash.size} item(s) in Recycle Bin. Most recent: '${trash.first().fileName}'. Tap Confirm to restore it.",
                    pendingAction = PendingAiAction.RESTORE_LAST_TRASH
                )
            } else {
                AiChatMessage(isUser = false, text = "Your Recycle Bin is empty right now.")
            }
        }

        // 4. Smart Storage Suggestions / Cleanup Advice
        if (q.contains("suggest") || q.contains("cleanup") || q.contains("clean") || q.contains("free space") || q.contains("large")) {
            val root = Environment.getExternalStorageDirectory()
            val largeFiles = root.walkTopDown()
                .maxDepth(4)
                .onEnter { !it.name.startsWith(".") && it.name != "Android" && it.absolutePath !in lockedPaths }
                .filter { it.isFile && it.length() >= 20L * 1024L * 1024L }
                .sortedByDescending { it.length() }
                .take(10)
                .toList()
            val totalLarge = largeFiles.sumOf { it.length() }
            return AiChatMessage(
                isUser = false,
                text = if (largeFiles.isNotEmpty()) {
                    "Smart Storage Suggestion: I found ${largeFiles.size} large file(s) (>20 MB) using ${formatFileSize(totalLarge)}. You can review, share, zip, or move unused ones to Recycle Bin:"
                } else {
                    "Your storage looks tidy! Tip: Use One-Click Smart Sort on your Downloads folder and check Recycle Bin to reclaim space."
                },
                matchedFiles = largeFiles,
                suggestions = listOf("Run Smart Sort", "Check Recycle Bin", "Find ZIP files")
            )
        }

        // 5. Face AI Person Search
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
                AiChatMessage(isUser = false, text = "No photos linked to $names yet. Run Face Scan in the People tab.")
            }
        }

        // 6. Local File Search (Keywords + Category + OCR)
        val localMatches = searchLocalFiles(q, lockedPaths)
        if (localMatches.isNotEmpty() && isFileSearchIntent(q)) {
            return AiChatMessage(
                isUser = false,
                text = "Found ${localMatches.size} matching file(s) on your device:",
                matchedFiles = localMatches,
                suggestions = listOf("Storage cleanup suggestions", "Run Smart Sort")
            )
        }

        // 7. Conversational AI Chat (Gemini API if key configured, else helpful Offline Assistant)
        val apiKey = getGeminiApiKey()
        if (apiKey.isNotBlank()) {
            val geminiReply = callGeminiApi(apiKey, prompt)
            if (geminiReply != null) {
                return AiChatMessage(
                    isUser = false,
                    text = geminiReply,
                    matchedFiles = localMatches.take(5)
                )
            }
        }

        // Helpful Offline Conversational Fallback
        val fallbackText = when {
            q.contains("hello") || q.contains("hi") || q.contains("hey") || q.contains("নমস্কার") || q.contains("হ্যালো") ->
                "Hello! I'm your SmartFiles AI Assistant. I can search files by voice or text, find similar photos if you upload one, suggest storage cleanups, or organize folders. What would you like to do?"
            q.contains("how") || q.contains("help") || q.contains("tip") || q.contains("কীভাবে") ->
                "Here's what I can help with:\n• Tap the Upload icon to find visually similar photos or files\n• Say 'Find large files' for storage cleanup advice\n• Say 'Run Smart Sort' to organize your selected folder\n• Add a free Gemini API key in AI Settings for full live chat answers!"
            localMatches.isNotEmpty() ->
                "I found ${localMatches.size} file(s) related to your message:"
            else ->
                "I didn't find local files matching \"$prompt\". Tip: Tap the Settings icon above to add a Gemini API key for open-ended AI chat & suggestions, or try uploading a photo to find similar files!"
        }

        return AiChatMessage(
            isUser = false,
            text = fallbackText,
            matchedFiles = localMatches.take(10),
            suggestions = listOf("Storage cleanup suggestions", "Find my PDF files", "Run Smart Sort")
        )
    }

    private fun isFileSearchIntent(q: String): Boolean {
        val triggers = listOf("find", "show", "search", "open", "pdf", "photo", "video", "music", "apk", "zip", "file", "doc", "bill", "খোঁজ", "দেখাও")
        return triggers.any { q.contains(it) }
    }

    private suspend fun searchLocalFiles(q: String, lockedPaths: Set<String>): List<File> {
        val categoryFilter: FileCategory? = when {
            q.contains("pdf") || q.contains("doc") || q.contains("bill") -> FileCategory.DOCUMENTS
            q.contains("photo") || q.contains("pic") || q.contains("image") -> FileCategory.PHOTOS
            q.contains("music") || q.contains("song") || q.contains("audio") || q.contains("mp3") -> FileCategory.MUSIC
            q.contains("video") || q.contains("movie") || q.contains("mp4") -> FileCategory.VIDEOS
            q.contains("zip") || q.contains("rar") || q.contains("compressed") -> FileCategory.COMPRESSED
            q.contains("apk") || q.contains("install") -> FileCategory.APK
            else -> null
        }

        val stopWords = setOf(
            "find", "show", "me", "my", "all", "the", "files", "file", "search", "for",
            "in", "on", "of", "from", "photos", "photo", "videos", "video", "music",
            "documents", "document", "please", "open", "get", "zip", "apk", "recent"
        )
        val keywords = q.split(Regex("\\s+")).filter { it.length >= 2 && it !in stopWords }

        val indexedMatches = dao.getAllIndexedFiles().filter { entry ->
            val hay = "${entry.fileName} ${entry.extractedText}".lowercase()
            keywords.isNotEmpty() && keywords.any { hay.contains(it) }
        }.map { File(it.filePath) }.filter { it.exists() && !isProtected(it, lockedPaths) }

        val root = Environment.getExternalStorageDirectory()
        val fsMatches = mutableListOf<File>()
        if (categoryFilter != null || keywords.isNotEmpty()) {
            root.walkTopDown()
                .maxDepth(4)
                .onEnter { dir -> !dir.name.startsWith(".") && dir.name != "Android" && dir.absolutePath !in lockedPaths }
                .filter { it.isFile && !it.name.startsWith(".") }
                .forEach { file ->
                    if (fsMatches.size >= 25) return@forEach
                    val catOk = categoryFilter == null || fileEngine.classifyFile(file) == categoryFilter
                    val kwOk = keywords.isEmpty() || keywords.any { file.name.lowercase().contains(it) }
                    if (catOk && kwOk) fsMatches.add(file)
                }
        }
        return (indexedMatches + fsMatches).distinctBy { it.absolutePath }.take(15)
    }

    private fun callGeminiApi(apiKey: String, userPrompt: String): String? {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 10000
                readTimeout = 15000
                doOutput = true
            }
            val body = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are SmartFiles AI, a concise, helpful mobile file manager assistant. Reply clearly in the user's language (English or Bangla).\nUser: $userPrompt"
                        )
                    ))
                ))
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode in 200..299) {
                val responseStr = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(responseStr)
                json.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun isProtected(file: File, lockedPaths: Set<String>): Boolean {
        val path = file.absolutePath
        if (file.name.startsWith(".") || path.contains("/.vault") || path.contains("/.recycle_bin")) return true
        return lockedPaths.any { path.startsWith(it) }
    }
}
