package com.prabhjot.shots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads the text in screenshots with on-device ML Kit OCR. Works in the background. */
object Ocr {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun read(context: Context, shot: Shot): String = suspendCancellableCoroutine { cont ->
        val image = try {
            InputImage.fromFilePath(context, shot.uri)
        } catch (e: Exception) {
            cont.resumeWithException(e)
            return@suspendCancellableCoroutine
        }
        recognizer.process(image)
            .addOnSuccessListener { cont.resume(it.text.take(6000)) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** Indexes up to [max] new screenshots. Returns how many were done. */
    suspend fun catchUp(context: Context, max: Int = 400): Int {
        val store = ShotStore.get(context)
        store.syncWithGallery()
        var done = 0
        while (done < max) {
            val batch = store.needingOcr(20)
            if (batch.isEmpty()) break
            for (shot in batch) {
                val text = try {
                    read(context, shot)
                } catch (_: Exception) {
                    "" // unreadable/deleted: mark done so it isn't retried forever
                }
                store.setOcr(shot.id, text)
                done++
            }
        }
        return done
    }
}

/**
 * Background indexing. A content-URI trigger fires as soon as a new image hits the gallery,
 * so screenshots become searchable by their text within seconds; a daily job is the safety net.
 */
class OcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            Ocr.catchUp(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            if (tags.contains(TAG_TRIGGER)) scheduleTrigger(applicationContext) // trigger work is one-shot: re-arm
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
 * Gemini Nano looks at each screenshot and writes a short searchable description.
 * Android only allows on-device AI while the app is open, so this runs from the UI.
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

    suspend fun describe(context: Context, shot: Shot): String {
        val bitmap = loadScaled(context, shot, 768)
        val prompt = "This is a screenshot from a phone. In 2-3 sentences, describe it for a search index: " +
            "which app or website it is, what it shows, and any important names, products, numbers, prices, " +
            "places or topics. Plain text only."
        val response = model.generateContent(
            generateContentRequest(ImagePart(bitmap), TextPart(prompt)) {
                temperature = 0.2f
            }
        )
        return response.candidates.firstOrNull()?.text?.trim().orEmpty()
    }

    /** Ask Gemini Nano a question about one screenshot ("what's the total?", "what time is the booking?"). */
    suspend fun ask(context: Context, shot: Shot, question: String): String {
        val bitmap = loadScaled(context, shot, 1024)
        val prompt = "Look at this phone screenshot and answer the question in 1-3 short sentences. " +
            "If the answer isn't visible, say so. Question: $question"
        val response = model.generateContent(
            generateContentRequest(ImagePart(bitmap), TextPart(prompt)) { temperature = 0.2f }
        )
        return response.candidates.firstOrNull()?.text?.trim().orEmpty()
    }

    private fun loadScaled(context: Context, shot: Shot, maxSide: Int): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, shot.uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = maxSide.toFloat() / maxOf(w, h)
            if (scale < 1f) decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
}
