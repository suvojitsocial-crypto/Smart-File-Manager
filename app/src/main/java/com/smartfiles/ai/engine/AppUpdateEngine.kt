package com.smartfiles.ai.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import com.smartfiles.ai.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class UpdateCheckResult(
    val updateAvailable: Boolean,
    val latestVersion: String,
    val releaseNotes: String,
    val downloadUrl: String?,
    val errorMessage: String? = null
)

class AppUpdateEngine(private val context: Context) {
    private val prefs = context.getSharedPreferences("smartfiles_update_prefs", Context.MODE_PRIVATE)

    fun getCurrentVersionName(): String = BuildConfig.VERSION_NAME
    fun getCurrentVersionCode(): Int = BuildConfig.VERSION_CODE

    fun getUpdateRepo(): String = prefs.getString("github_repo", "") ?: ""
    fun setUpdateRepo(repo: String) {
        prefs.edit().putString("github_repo", repo.trim()).apply()
    }

    /**
     * Checks GitHub Releases API (e.g., username/SmartFilesAI) for a newer APK release.
     */
    fun checkForUpdate(): UpdateCheckResult {
        val repo = getUpdateRepo()
        if (repo.isBlank() || !repo.contains("/")) {
            return UpdateCheckResult(
                updateAvailable = false,
                latestVersion = getCurrentVersionName(),
                releaseNotes = "Set your GitHub repository (e.g. username/SmartFilesAI) below to enable 1-tap online APK updates, or tap 'Install Local APK' to update from Downloads.",
                downloadUrl = null
            )
        }
        return try {
            val apiUrl = URL("https://api.github.com/repos/$repo/releases/latest")
            val conn = (apiUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                connectTimeout = 8000
                readTimeout = 10000
            }
            if (conn.responseCode !in 200..299) {
                return UpdateCheckResult(
                    updateAvailable = false,
                    latestVersion = getCurrentVersionName(),
                    releaseNotes = "No published GitHub release found yet for '$repo' (HTTP ${conn.responseCode}).",
                    downloadUrl = null
                )
            }
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name", getCurrentVersionName()).removePrefix("v")
            val notes = json.optString("body", "New improvements and bug fixes.")
            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
            }
            val isNewer = tag != getCurrentVersionName()
            UpdateCheckResult(
                updateAvailable = isNewer && apkUrl != null,
                latestVersion = tag,
                releaseNotes = notes,
                downloadUrl = apkUrl
            )
        } catch (e: Exception) {
            UpdateCheckResult(
                updateAvailable = false,
                latestVersion = getCurrentVersionName(),
                releaseNotes = "",
                downloadUrl = null,
                errorMessage = "Update check failed: ${e.message}"
            )
        }
    }

    fun downloadAndInstallApk(apkUrl: String): Pair<Boolean, String> {
        return try {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "updates").apply { mkdirs() }
            val outFile = File(dir, "SmartFilesAI_update.apk")
            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15000
                readTimeout = 30000
            }
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
            launchApkInstaller(outFile)
            true to "Downloaded update! Follow the Android prompt to install."
        } catch (e: Exception) {
            false to "Download failed: ${e.message}"
        }
    }

    fun launchApkInstaller(apkFile: File) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
