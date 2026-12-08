package com.prabhjot.shots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.MediaStore
import android.util.Size
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.tasks.Task
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
}

/**
 * On-device indexing that works in the background: text in images (OCR) and what's in them
 * (ML Kit image labeling: "Dog", "Car", "Food"...). Videos get labels from their thumbnail frame.
 */
object Indexer {
    private val ocr by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val labeler by lazy {
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build())
    }

    /** Indexes up to [max] new items, newest first. Returns how many were done. */
    suspend fun catchUp(context: Context, max: Int = 1500, onProgress: (Int) -> Unit = {}): Int {
        val db = IndexDb.get(context)
        val items = MediaRepo.load(context)
        val known = db.indexedIds()
        val gone = known - items.map { it.id }.toSet()
        if (gone.isNotEmpty()) db.forget(gone)
        var done = 0
        for (item in items) {
            if (done >= max) break
            if (item.id in known) continue
            val result = try {
                analyze(context, item)
            } catch (_: Exception) {
                "" to "" // unreadable: mark done so it isn't retried forever
            }
            db.put(item.id, result.first, result.second, item.searchMeta)
            done++
            onProgress(done)
        }
        return done
    }

    private suspend fun analyze(context: Context, item: MediaItem): Pair<String, String> {
        val image = if (item.isVideo) {
            InputImage.fromBitmap(context.contentResolver.loadThumbnail(item.uri, Size(512, 512), null), 0)
        } else {
            InputImage.fromFilePath(context, item.uri)
        }
        val labels = labeler.process(image).await().sortedByDescending { it.confidence }.take(6).joinToString(",") { it.text }
        val text = if (item.isVideo) "" else ocr.process(image).await().text.take(6000)
        return text to labels
    }
}

/**
 * Background indexing. A content-URI trigger fires as soon as a new photo/video hits the gallery;
 * a daily job is the safety net. (Class name kept from the screenshot-only version so old work still resolves.)
 */
class OcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            Indexer.catchUp(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            if (tags.contains(TAG_TRIGGER)) scheduleTrigger(applicationContext)
        }
    }

    companion object {
        private const val TAG_TRIGGER = "on-new-image"

        fun schedule(context: Context) {
            scheduleTrigger(context)
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "ocr-daily",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<OcrWorker>(1, TimeUnit.DAYS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        }

        private fun scheduleTrigger(context: Context) {
            val constraints = Constraints.Builder()
                .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
                .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
                .setTriggerContentUpdateDelay(5, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "ocr-trigger",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<OcrWorker>().setConstraints(constraints).addTag(TAG_TRIGGER).build(),
            )
        }
    }
}

/**
 * Gemini Nano: describes photos for search, answers questions about one photo, and expands a search
 * into related words ("pet" -> dog, cat). Android only allows on-device AI while the app is open.
 */
class Describer {
    private val model: GenerativeModel by lazy { Generation.getClient() }

    suspend fun available(): Boolean = try {
        val s = model.checkStatus()
        android.util.Log.i("ShotsAI", "checkStatus=$s")
        s == FeatureStatus.AVAILABLE
    } catch (e: Exception) {
        android.util.Log.e("ShotsAI", "checkStatus failed", e)
        false
    }

    suspend fun describe(context: Context, item: MediaItem): String {
        val bitmap = loadScaled(context, item, 768)
        val prompt = "In 2-3 sentences, describe this photo for a search index: what it shows, any app or website, " +
            "and important names, products, numbers, places or topics. Plain text only."
        val response = model.generateContent(generateContentRequest(ImagePart(bitmap), TextPart(prompt)) { temperature = 0.2f })
        return response.candidates.firstOrNull()?.text?.trim().orEmpty()
    }

    suspend fun ask(context: Context, item: MediaItem, question: String): String {
        val bitmap = loadScaled(context, item, 1024)
        val prompt = "Look at this image and answer the question in 1-3 short sentences. " +
            "If the answer isn't visible, say so. Question: $question"
        val response = model.generateContent(generateContentRequest(ImagePart(bitmap), TextPart(prompt)) { temperature = 0.2f })
        return response.candidates.firstOrNull()?.text?.trim().orEmpty()
    }

    /** "my dog at the beach" -> dog, puppy, beach, sand, ocean ... for when a literal search finds nothing. */
    suspend fun expand(query: String): List<String> {
        val prompt = "Give up to 8 single-word search keywords (synonyms and related objects) for finding photos matching: " +
            "\"$query\". Reply with only a comma-separated lowercase list."
        val response = model.generateContent(generateContentRequest(TextPart(prompt)) { temperature = 0.0f; topK = 1 })
        return response.candidates.firstOrNull()?.text.orEmpty()
            .split(',', '\n').map { it.trim().trim('.', '"', '*', '-').lowercase() }
            .filter { it.length in 2..30 && !it.contains(' ') }.distinct().take(8)
    }

    private fun loadScaled(context: Context, item: MediaItem, maxSide: Int): Bitmap {
        if (item.isVideo) return context.contentResolver.loadThumbnail(item.uri, Size(maxSide, maxSide), null)
        val source = ImageDecoder.createSource(context.contentResolver, item.uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val scale = maxSide.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
}
