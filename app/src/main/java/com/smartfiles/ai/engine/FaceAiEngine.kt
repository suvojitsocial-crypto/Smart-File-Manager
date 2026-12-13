package com.smartfiles.ai.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartfiles.ai.data.AiFileIndexEntity
import com.smartfiles.ai.data.PersonEntity
import com.smartfiles.ai.data.PhotoPersonLinkEntity
import com.smartfiles.ai.data.SmartFilesDao
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ScanProgress(
    val scannedPhotos: Int,
    val totalFacesFound: Int,
    val peopleCount: Int
)

class FaceAiEngine(
    private val context: Context,
    private val dao: SmartFilesDao
) {
    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.12f)
            .build()
    )

    private val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val facesCacheDir: File
        get() = File(context.filesDir, "face_thumbs").apply { mkdirs() }

    suspend fun scanDevicePhotos(maxPhotos: Int = 100): ScanProgress {
        val lockedPaths = dao.getLockedFolders().map { it.folderPath }.toSet()
        val roots = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        ).filter { it.exists() }

        val photoFiles = mutableListOf<File>()
        for (root in roots) {
            root.walkTopDown()
                .onEnter { dir -> !dir.name.startsWith(".") && dir.absolutePath !in lockedPaths }
                .filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }
                .take(maxPhotos - photoFiles.size)
                .forEach { photoFiles.add(it) }
            if (photoFiles.size >= maxPhotos) break
        }

        var scanned = 0
        var facesFound = 0
        val existingPersons = dao.getAllPersons().toMutableList()

        for (photo in photoFiles) {
            if (dao.isPhotoScanned(photo.absolutePath)) continue
            val bitmap = decodeSampledBitmap(photo, 720) ?: continue
            scanned++

            try {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val detectedFaces = faceDetector.process(inputImage).await()
                val ocrText = runCatching { textRecognizer.process(inputImage).await().text }.getOrDefault("")

                dao.upsertAiIndex(
                    AiFileIndexEntity(
                        filePath = photo.absolutePath,
                        fileName = photo.name,
                        category = "Photos",
                        extractedText = ocrText.take(1000),
                        sizeBytes = photo.length(),
                        modifiedAt = photo.lastModified()
                    )
                )

                val matchedPersonIdsInThisPhoto = mutableSetOf<Long>()
                for (face in detectedFaces) {
                    val crop = cropFace(bitmap, face.boundingBox) ?: continue
                    val vector = computeSignature(crop)
                    facesFound++

                    var bestPerson: PersonEntity? = null
                    var bestScore = 0.84f

                    for (person in existingPersons) {
                        val centroid = parseVector(person.embeddingCsv)
                        val sim = cosineSimilarity(vector, centroid)
                        if (sim > bestScore) {
                            bestScore = sim
                            bestPerson = person
                        }
                    }

                    val personId = if (bestPerson != null) {
                        bestPerson.personId
                    } else {
                        val thumbFile = File(facesCacheDir, "face_${System.currentTimeMillis()}_${facesFound}.jpg")
                        FileOutputStream(thumbFile).use { out ->
                            crop.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        }
                        val nextNum = existingPersons.size + 1
                        val newPerson = PersonEntity(
                            displayName = "Person $nextNum",
                            coverFacePath = thumbFile.absolutePath,
                            embeddingCsv = vector.joinToString(",")
                        )
                        val insertedId = dao.insertPerson(newPerson)
                        existingPersons.add(newPerson.copy(personId = insertedId))
                        insertedId
                    }

                    if (matchedPersonIdsInThisPhoto.add(personId)) {
                        dao.insertPhotoLink(
                            PhotoPersonLinkEntity(
                                filePath = photo.absolutePath,
                                personId = personId,
                                faceCountInPhoto = detectedFaces.size
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            } finally {
                bitmap.recycle()
            }
        }

        return ScanProgress(scanned, facesFound, existingPersons.size)
    }

    /**
     * Find visually similar photos AND same-person photos from an uploaded image URI!
     */
    suspend fun findSimilarPhotosFromUri(uri: Uri, maxResults: Int = 15): List<File> {
        val refBitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull() ?: return emptyList()

        val lockedPaths = dao.getLockedFolders().map { it.folderPath }.toSet()
        val matchedFiles = linkedSetOf<File>()

        // 1. Face Match if faces exist in uploaded photo
        runCatching {
            val faces = faceDetector.process(InputImage.fromBitmap(refBitmap, 0)).await()
            val persons = dao.getAllPersons()
            for (face in faces) {
                val crop = cropFace(refBitmap, face.boundingBox) ?: continue
                val vec = computeSignature(crop)
                for (p in persons) {
                    if (cosineSimilarity(vec, parseVector(p.embeddingCsv)) > 0.82f) {
                        dao.getPhotoPathsForPerson(p.personId)
                            .map { File(it) }
                            .filter { it.exists() && lockedPaths.none { lp -> it.absolutePath.startsWith(lp) } }
                            .forEach { matchedFiles.add(it) }
                    }
                }
            }
        }

        // 2. Visual color + structural similarity across device photos
        val refSig = computeVisualColorSignature(refBitmap)
        refBitmap.recycle()

        val roots = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        ).filter { it.exists() }

        val scored = mutableListOf<Pair<File, Float>>()
        for (root in roots) {
            root.walkTopDown()
                .maxDepth(3)
                .onEnter { dir -> !dir.name.startsWith(".") && dir.absolutePath !in lockedPaths }
                .filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }
                .take(120)
                .forEach { candidate ->
                    val bmp = decodeSampledBitmap(candidate, 128) ?: return@forEach
                    val sim = cosineSimilarity(refSig, computeVisualColorSignature(bmp))
                    bmp.recycle()
                    if (sim > 0.80f) {
                        scored.add(candidate to sim)
                    }
                }
        }

        scored.sortedByDescending { it.second }.take(maxResults).forEach { matchedFiles.add(it.first) }
        return matchedFiles.take(maxResults)
    }

    suspend fun searchPhotosByPeople(personIds: Set<Long>): List<String> {
        if (personIds.isEmpty()) return emptyList()
        var intersection: Set<String>? = null
        for (pid in personIds) {
            val paths = dao.getPhotoPathsForPerson(pid).toSet()
            intersection = if (intersection == null) paths else intersection.intersect(paths)
        }
        return intersection?.toList() ?: emptyList()
    }

    private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun cropFace(src: Bitmap, box: Rect): Bitmap? {
        val left = max(0, box.left)
        val top = max(0, box.top)
        val right = min(src.width, box.right)
        val bottom = min(src.height, box.bottom)
        val width = right - left
        val height = bottom - top
        if (width < 24 || height < 24) return null
        return Bitmap.createBitmap(src, left, top, width, height)
    }

    private fun computeSignature(bmp: Bitmap): FloatArray {
        val scaled = Bitmap.createScaledBitmap(bmp, 8, 8, true)
        val vec = FloatArray(64)
        var norm = 0f
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val p = scaled.getPixel(x, y)
                val lum = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f
                vec[y * 8 + x] = lum
                norm += lum * lum
            }
        }
        scaled.recycle()
        val denom = max(1e-6f, sqrt(norm))
        for (i in vec.indices) vec[i] /= denom
        return vec
    }

    private fun computeVisualColorSignature(bmp: Bitmap): FloatArray {
        val scaled = Bitmap.createScaledBitmap(bmp, 16, 16, true)
        val vec = FloatArray(48) // 16-bin R + 16-bin G + 16-bin B normalized histogram
        for (y in 0 until 16) {
            for (x in 0 until 16) {
                val p = scaled.getPixel(x, y)
                vec[(Color.red(p) / 16).coerceIn(0, 15)] += 1f
                vec[16 + (Color.green(p) / 16).coerceIn(0, 15)] += 1f
                vec[32 + (Color.blue(p) / 16).coerceIn(0, 15)] += 1f
            }
        }
        scaled.recycle()
        var norm = 0f
        for (v in vec) norm += v * v
        val denom = max(1e-6f, sqrt(norm))
        for (i in vec.indices) vec[i] /= denom
        return vec
    }

    private fun parseVector(csv: String): FloatArray =
        csv.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }
}
