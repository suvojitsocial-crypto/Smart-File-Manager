package com.smartfiles.ai.engine

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ThumbnailEngine(private val context: Context) {
    private val cache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(120) {}

    fun clearCache() {
        cache.evictAll()
    }

    suspend fun getThumbnail(file: File): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) return@withContext null
        val key = "${file.absolutePath}_${file.lastModified()}"
        cache.get(key)?.let { return@withContext it }

        val ext = file.extension.lowercase()
        val bmp: Bitmap? = when (ext) {
            in setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic") -> decodeImageThumb(file)
            in setOf("mp4", "mkv", "avi", "mov", "wmv", "webm", "3gp", "m4v") -> decodeVideoThumb(file)
            "apk" -> decodeApkIcon(file)
            "pdf" -> decodePdfThumb(file)
            in setOf("mp3", "m4a", "flac", "ogg", "wav", "aac") -> decodeAudioArt(file)
            else -> null
        }

        if (bmp != null) {
            cache.put(key, bmp)
        }
        bmp
    }

    private fun decodeImageThumb(file: File): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / sample > 240 || opts.outHeight / sample > 240) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeVideoThumb(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
            frame?.let { Bitmap.createScaledBitmap(it, 200, 200, true) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun decodeApkIcon(file: File): Bitmap? {
        return try {
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_ACTIVITIES) ?: return null
            val appInfo = info.applicationInfo ?: return null
            appInfo.sourceDir = file.absolutePath
            appInfo.publicSourceDir = file.absolutePath
            val drawable = appInfo.loadIcon(pm)
            if (drawable is BitmapDrawable && drawable.bitmap != null) {
                drawable.bitmap
            } else {
                val w = drawable.intrinsicWidth.coerceAtLeast(96)
                val h = drawable.intrinsicHeight.coerceAtLeast(96)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
                bmp
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodePdfThumb(file: File): Bitmap? {
        return try {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use {
                val renderer = PdfRenderer(it)
                renderer.use { pdf ->
                    if (pdf.pageCount <= 0) return null
                    val page = pdf.openPage(0)
                    page.use { p ->
                        val bmp = Bitmap.createBitmap(180, 220, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeAudioArt(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val art = retriever.embeddedPicture ?: return null
            BitmapFactory.decodeByteArray(art, 0, art.size)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
