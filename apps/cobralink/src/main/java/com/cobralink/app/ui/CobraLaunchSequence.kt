package com.cobralink.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Non-intrusive transient cobra hiss audio player.
 *
 * - Uses SoundPool with USAGE_ASSISTANCE_SONIFICATION (never requests exclusive audio focus,
 *   so background music / Spotify / YouTube continues uninterrupted).
 * - Respects system silent / vibrate ringer modes.
 * - Loads asynchronously from `assets/intro/cobra_hiss.ogg` or `cobra_hiss.wav`.
 * - Fails silently (zero crashes) if custom audio asset is absent.
 */
private class CobraHissAudio(private val context: Context) {
    private var soundPool: SoundPool? = null
    private var soundId: Int = 0
    private var streamId: Int = 0
    @Volatile
    private var loaded: Boolean = false
    @Volatile
    private var released: Boolean = false

    private fun isDeviceAudible(): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            am.ringerMode == AudioManager.RINGER_MODE_NORMAL
        }.getOrDefault(false)
    }

    suspend fun preload() = withContext(Dispatchers.IO) {
        if (released || !isDeviceAudible()) return@withContext
        val candidatePaths = listOf("intro/cobra_hiss.ogg", "intro/cobra_hiss.wav")
        val assetFd = candidatePaths.firstNotNullOfOrNull { p ->
            runCatching { context.assets.openFd(p) }.getOrNull()
        } ?: return@withContext

        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { _, id, status ->
                if (status == 0 && id == soundId) {
                    loaded = true
                }
            }
            soundId = pool.load(assetFd, 1)
            soundPool = pool
        } catch (_: Exception) {
            // Silent fallback if audio asset cannot be decoded
        } finally {
            runCatching { assetFd.close() }
        }
    }

    suspend fun playAndFadeOut() {
        if (released || !isDeviceAudible()) return
        val pool = soundPool ?: return
        if (soundId == 0) return
        // Wait briefly if still finishing async decode
        var waited = 0
        while (!loaded && waited < 120 && !released) {
            delay(15)
            waited += 15
        }
        if (!loaded || released) return
        streamId = pool.play(soundId, 0.55f, 0.55f, 1, 0, 1.0f)
        if (streamId == 0) return
        // Hold through dive peak then fade cleanly out by ~850ms
        delay(420)
        val steps = 12
        for (i in 1..steps) {
            if (released) break
            val vol = 0.55f * (1f - i / steps.toFloat())
            runCatching { pool.setVolume(streamId, vol, vol) }
            delay(25)
        }
    }

    fun release() {
        released = true
        runCatching {
            if (streamId != 0) soundPool?.stop(streamId)
            soundPool?.release()
        }
        soundPool = null
    }
}

private fun isReduceMotionEnabled(context: Context): Boolean {
    return runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)
}

/**
 * Editorial Cobra Launch Sequence (~860ms total, 60-120fps GPU-only graphicsLayer transforms).
 *
 * Choreography:
 * 1. 0-150ms: Immediate presence on #000000 canvas (no slow fade-in).
 * 2. 150-700ms: Exponential ease-in-out dolly zoom (1.0x -> 6.2x) into the dark open mouth.
 * 3. 650-860ms: Cross-dissolve into active Black or Day workspace.
 * - Tapping anywhere skips immediately.
 * - OS Reduce Motion performs a crisp 150ms fade.
 */
@Composable
fun CobraLaunchOverlay(
    onAppSettleProgress: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val reduceMotion = remember { isReduceMotionEnabled(context) }
    val scaleAnim = remember { Animatable(1f) }
    val overlayAlpha = remember { Animatable(1f) }
    val captionAlpha = remember { Animatable(1f) }
    var customPlate by remember { mutableStateOf<ImageBitmap?>(null) }
    val hissAudio = remember { CobraHissAudio(context.applicationContext) }

    DisposableEffect(Unit) {
        onDispose { hissAudio.release() }
    }

    // Load optional drop-in artwork (`assets/intro/cobra_plate.png`) off the UI thread
    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            val bmp = runCatching {
                context.assets.open("intro/cobra_plate.png").use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
            if (bmp != null) {
                customPlate = bmp
            }
        }
        launch {
            hissAudio.preload()
        }
    }

    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            onAppSettleProgress(1f)
            overlayAlpha.animateTo(0f, animationSpec = tween(durationMillis = 150))
            onFinished()
            return@LaunchedEffect
        }

        // Trigger synchronized hiss at ~100ms
        val audioJob = launch {
            delay(100)
            hissAudio.playAndFadeOut()
        }

        // Phase 1: 0-150ms immediate presence
        delay(150)

        // Phase 2: 150-700ms exponential ease-in-out dolly zoom into the dark open mouth
        val expEase = CubicBezierEasing(0.76f, 0.0f, 0.24f, 1.0f)
        launch {
            captionAlpha.animateTo(0f, animationSpec = tween(durationMillis = 120))
        }
        launch {
            // 650-860ms cross-dissolve into workspace while parent settles 1.02x -> 1.0x
            delay(500)
            onAppSettleProgress(1f)
            overlayAlpha.animateTo(0f, animationSpec = tween(durationMillis = 210))
        }

        scaleAnim.animateTo(
            targetValue = 6.2f,
            animationSpec = tween(durationMillis = 550, easing = expEase)
        )

        // Ensure dissolve completes
        delay(180)
        audioJob.cancel()
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                hissAudio.release()
                onAppSettleProgress(1f)
                onFinished()
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(300.dp)
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                },
            contentAlignment = Alignment.Center
        ) {
            val plate = customPlate
            if (plate != null) {
                Image(
                    bitmap = plate,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                ChiaroscuroCobraEngraving(modifier = Modifier.fillMaxSize())
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 52.dp)
                .graphicsLayer { alpha = captionAlpha.value },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "FIG. 00  ·  COBRALINK",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 2.4.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF8F8D99)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "TAP TO SKIP",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 1.6.sp,
                color = Color(0xFF5E5C68)
            )
        }
    }
}

/**
 * Stark, symmetrical fine-art chiaroscuro engraving cobra placeholder.
 * Dark central open mouth acts as the camera dive target.
 * Restrained muted slate-violet (#A18CE0) and drafting ochre (#E0BC5A) hairline rim accents.
 */
@Composable
fun ChiaroscuroCobraEngraving(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f

        val inkLight = Color(0xFFF2EFE9)
        val inkMid = Color(0xFF8F8D99)
        val inkDim = Color(0xFF252530)
        val mutedPurple = Color(0xFFA18CE0)
        val mutedOchre = Color(0xFFE0BC5A)

        // Subtle gallery plate registration hairlines
        val ruleStroke = Stroke(width = 1.dp.toPx())
        drawLine(inkDim, Offset(w * 0.12f, h * 0.12f), Offset(w * 0.18f, h * 0.12f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.12f, h * 0.12f), Offset(w * 0.12f, h * 0.18f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.88f, h * 0.12f), Offset(w * 0.82f, h * 0.12f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.88f, h * 0.12f), Offset(w * 0.88f, h * 0.18f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.12f, h * 0.88f), Offset(w * 0.18f, h * 0.88f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.12f, h * 0.88f), Offset(w * 0.12f, h * 0.82f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.88f, h * 0.88f), Offset(w * 0.82f, h * 0.88f), strokeWidth = 1f)
        drawLine(inkDim, Offset(w * 0.88f, h * 0.88f), Offset(w * 0.88f, h * 0.82f), strokeWidth = 1f)

        // Outer flared hood silhouette (symmetrical fine-art linework)
        val hood = Path().apply {
            moveTo(cx, h * 0.15f)
            cubicTo(w * 0.72f, h * 0.15f, w * 0.87f, h * 0.30f, w * 0.85f, h * 0.50f)
            cubicTo(w * 0.83f, h * 0.67f, w * 0.70f, h * 0.79f, w * 0.59f, h * 0.85f)
            lineTo(w * 0.41f, h * 0.85f)
            cubicTo(w * 0.30f, h * 0.79f, w * 0.17f, h * 0.67f, w * 0.15f, h * 0.50f)
            cubicTo(w * 0.13f, h * 0.30f, w * 0.28f, h * 0.15f, cx, h * 0.15f)
            close()
        }
        drawPath(hood, color = Color(0xFF0B0B0F))
        drawPath(
            hood,
            brush = Brush.verticalGradient(
                listOf(mutedPurple.copy(alpha = 0.75f), inkMid.copy(alpha = 0.55f), inkDim)
            ),
            style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Miter)
        )

        // Engraved concentric hood ribs (left & right)
        for (i in 1..4) {
            val t = i * 0.045f
            val ribL = Path().apply {
                moveTo(cx - w * (0.14f + t), h * (0.24f + t * 0.7f))
                quadraticTo(w * (0.18f + t), h * 0.48f, cx - w * (0.11f + t * 0.4f), h * (0.76f - t * 0.4f))
            }
            val ribR = Path().apply {
                moveTo(cx + w * (0.14f + t), h * (0.24f + t * 0.7f))
                quadraticTo(w * (0.82f - t), h * 0.48f, cx + w * (0.11f + t * 0.4f), h * (0.76f - t * 0.4f))
            }
            val ribColor = inkMid.copy(alpha = 0.42f - i * 0.07f)
            drawPath(ribL, color = ribColor, style = ruleStroke)
            drawPath(ribR, color = ribColor, style = ruleStroke)
        }

        // Upper brow / crown plate
        val crown = Path().apply {
            moveTo(cx, h * 0.19f)
            lineTo(w * 0.66f, h * 0.27f)
            lineTo(w * 0.61f, h * 0.38f)
            lineTo(cx, h * 0.35f)
            lineTo(w * 0.39f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.27f)
            close()
        }
        drawPath(crown, color = Color(0xFF14141B))
        drawPath(crown, color = inkLight.copy(alpha = 0.72f), style = Stroke(width = 1.2.dp.toPx()))

        // Slanted eyes with subtle muted purple iris + drafting ochre slit pupil
        val leftEye = Path().apply {
            moveTo(w * 0.36f, h * 0.29f)
            lineTo(w * 0.46f, h * 0.325f)
            lineTo(w * 0.40f, h * 0.345f)
            close()
        }
        val rightEye = Path().apply {
            moveTo(w * 0.64f, h * 0.29f)
            lineTo(w * 0.54f, h * 0.325f)
            lineTo(w * 0.60f, h * 0.345f)
            close()
        }
        drawPath(leftEye, color = mutedPurple.copy(alpha = 0.85f))
        drawPath(rightEye, color = mutedPurple.copy(alpha = 0.85f))
        drawLine(mutedOchre, Offset(w * 0.415f, h * 0.305f), Offset(w * 0.415f, h * 0.338f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Butt)
        drawLine(mutedOchre, Offset(w * 0.585f, h * 0.305f), Offset(w * 0.585f, h * 0.338f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Butt)

        // Central dark open mouth cavity (camera dolly target at exact center)
        val mouth = Path().apply {
            moveTo(w * 0.37f, h * 0.40f)
            quadraticTo(cx, h * 0.36f, w * 0.63f, h * 0.40f)
            cubicTo(w * 0.64f, h * 0.56f, w * 0.58f, h * 0.72f, cx, h * 0.76f)
            cubicTo(w * 0.42f, h * 0.72f, w * 0.36f, h * 0.56f, w * 0.37f, h * 0.40f)
            close()
        }
        drawPath(mouth, color = Color.Black)
        drawPath(
            mouth,
            color = inkLight.copy(alpha = 0.55f),
            style = Stroke(width = 1.3.dp.toPx())
        )

        // Twin razor fangs framing the dark cavity
        val fangL = Path().apply {
            moveTo(w * 0.415f, h * 0.405f)
            lineTo(w * 0.448f, h * 0.405f)
            lineTo(w * 0.432f, h * 0.535f)
            close()
        }
        val fangR = Path().apply {
            moveTo(w * 0.585f, h * 0.405f)
            lineTo(w * 0.552f, h * 0.405f)
            lineTo(w * 0.568f, h * 0.535f)
            close()
        }
        drawPath(fangL, color = inkLight.copy(alpha = 0.92f))
        drawPath(fangR, color = inkLight.copy(alpha = 0.92f))

        // Subtle muted ochre forked tongue hairline emerging from lower jaw
        val tongue = Path().apply {
            moveTo(cx, h * 0.67f)
            lineTo(cx, h * 0.79f)
            moveTo(cx, h * 0.79f)
            lineTo(cx - w * 0.03f, h * 0.84f)
            moveTo(cx, h * 0.79f)
            lineTo(cx + w * 0.03f, h * 0.84f)
        }
        drawPath(tongue, color = mutedOchre.copy(alpha = 0.80f), style = Stroke(width = 1.4.dp.toPx()))
    }
}
