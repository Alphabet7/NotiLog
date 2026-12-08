package com.prabhjot.notilog.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Turns AICore's error into what to actually do about it (codes from Google's setup-issues list). */
fun aiFixFor(reason: String?): String {
    val r = reason.orEmpty()
    return when {
        "601" in r || "BINDING" in r.uppercase() ->
            "AICore couldn't connect to this app. Update AICore in the Play Store, then reinstall NotiLog."
        "606" in r || "FEATURE_NOT_FOUND" in r.uppercase() ->
            "AICore hasn't downloaded its setup for this feature yet. Keep the phone online for a while " +
                "(it can take a few hours); restarting the phone speeds it up. Then tap Check again."
        "DOWNLOAD_ERROR" in r.uppercase() || "resolve host" in r ->
            "AICore couldn't reach Google to download. Check your connection and try again in a few minutes."
        "status" in r ->
            "Usually means AICore is out of date or hasn't fetched its setup yet. AICore updates through the " +
                "Play Store, not system updates: tap Update AICore, then restart the phone and tap Check again. " +
                "(Phones with an unlocked bootloader can't use Gemini Nano at all.)"
        else -> "Tap Update AICore, restart the phone, then tap Check again."
    }
}

sealed interface AiStatus {
    data object Checking : AiStatus
    data object Ready : AiStatus
    data object Downloadable : AiStatus
    data class Downloading(val bytes: Long) : AiStatus
    data class Unavailable(val reason: String?) : AiStatus
}

/**
 * Gemini Nano running on the phone through Android AICore. Notifications never leave the device.
 * Nano's context window is ~4k tokens, so the app searches locally first and only hands
 * the model the relevant notifications.
 */
class NotificationAi {
    private val model: GenerativeModel by lazy { Generation.getClient() }

    /** Never hides the cause: the exact status / AICore error ends up in the UI with a matching fix. */
    suspend fun status(): AiStatus = try {
        when (val s = model.checkStatus().also { android.util.Log.i("NotiLogAI", "checkStatus=$it") }) {
            FeatureStatus.AVAILABLE -> AiStatus.Ready
            FeatureStatus.DOWNLOADABLE -> AiStatus.Downloadable
            FeatureStatus.DOWNLOADING -> AiStatus.Downloading(0)
            else -> AiStatus.Unavailable("AICore reports Gemini Nano as unavailable (status $s)")
        }
    } catch (e: Exception) {
        android.util.Log.e("NotiLogAI", "checkStatus failed", e)
        val where = e.stackTrace.firstOrNull()?.let { " at ${it.className}.${it.methodName}" }.orEmpty()
        AiStatus.Unavailable("${e.javaClass.simpleName}: ${e.message ?: "no message"}$where")
    }

    fun download(): Flow<AiStatus> = model.download().map { s ->
        when (s) {
            is DownloadStatus.DownloadProgress -> AiStatus.Downloading(s.totalBytesDownloaded)
            is DownloadStatus.DownloadCompleted -> AiStatus.Ready
            is DownloadStatus.DownloadFailed -> AiStatus.Unavailable(s.e.message)
            else -> AiStatus.Downloading(0)
        }
    }

    /** Step 1: turn a natural question into search terms (people, apps, topics, synonyms). */
    suspend fun extractKeywords(question: String): List<String> {
        val prompt = """
            Extract search keywords from a question about phone notifications.
            Include app names, people's names, topic words and close synonyms
            (for example: package -> delivery, shipped, order).
            Reply with only a comma-separated list of at most 8 lowercase keywords.
            Question: $question
            Keywords:
        """.trimIndent()
        val response = model.generateContent(
            generateContentRequest(TextPart(prompt)) {
                temperature = 0.0f
                topK = 1
            }
        )
        val raw = response.candidates.firstOrNull()?.text.orEmpty()
        return raw.split(',', '\n', ';')
            .map { it.trim().trim('"', '\'', '.', '*', '-', ' ').lowercase() }
            .filter { it.length >= 2 && it.length <= 40 }
            .distinct()
            .take(10)
    }

    /** Step 2: answer from the notifications we picked, streamed token by token. */
    fun answerStream(prompt: String): Flow<String> =
        model.generateContentStream(prompt).map { chunk -> chunk.candidates.firstOrNull()?.text.orEmpty() }
}
