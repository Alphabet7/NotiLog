package com.veschud.studio.ui.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure velocity-to-blur mapping for directional vertical scroll motion blur.
 */
object ScrollMotionBlurMath {
    const val DEADZONE_DP_PER_SEC = 420f
    const val MAX_SPEED_DP_PER_SEC = 3600f
    const val DEFAULT_MAX_BLUR_DP = 6.5f

    /**
     * Maps scroll velocity (dp/sec) to a tasteful vertical Gaussian blur radius (dp).
     * - Below [DEADZONE_DP_PER_SEC]: returns 0f so normal reading & gentle scrolling stays 100% razor sharp.
     * - Above [DEADZONE_DP_PER_SEC]: eases smoothly up to [maxBlurDp] for cinematic fast-fling motion blur.
     */
    fun computeBlurDp(
        speedDpPerSec: Float,
        maxBlurDp: Float = DEFAULT_MAX_BLUR_DP
    ): Float {
        val absSpeed = abs(speedDpPerSec)
        if (absSpeed <= DEADZONE_DP_PER_SEC || maxBlurDp <= 0f) return 0f
        val norm = ((absSpeed - DEADZONE_DP_PER_SEC) / (MAX_SPEED_DP_PER_SEC - DEADZONE_DP_PER_SEC))
            .coerceIn(0f, 1f)
        // Smooth ease-out curve: subtle kiss of blur on moderate flicks, silky peak on fast flings
        val eased = 1f - (1f - norm) * (1f - norm)
        return (eased * maxBlurDp).coerceIn(0f, maxBlurDp)
    }
}

/**
 * Snappier fling behavior when fast-scroll motion blur is enabled so flings feel effortless.
 */
@Composable
fun rememberFastScrollFlingBehavior(
    enabled: Boolean,
    velocityMultiplier: Float = 1.35f
): FlingBehavior {
    val base = ScrollableDefaults.flingBehavior()
    return remember(base, enabled, velocityMultiplier) {
        if (!enabled) {
            base
        } else {
            object : FlingBehavior {
                override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                    return with(base) {
                        performFling(initialVelocity * velocityMultiplier)
                    }
                }
            }
        }
    }
}

/**
 * Applies zero-recomposition GPU directional vertical Gaussian motion blur (Android 12+ / API 31+)
 * that scales smoothly with fast scroll velocity and sleeps at 0% CPU when idle.
 */
@Composable
fun Modifier.scrollVelocityMotionBlur(
    scrollState: ScrollState,
    enabled: Boolean,
    intensityPct: Int = 100,
    maxBlurDp: Float = ScrollMotionBlurMath.DEFAULT_MAX_BLUR_DP
): Modifier {
    val effectiveMaxBlurDp = maxBlurDp * (intensityPct.coerceIn(0, 200) / 100f)
    if (!enabled || effectiveMaxBlurDp <= 0f || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this
    }

    val density = LocalDensity.current.density.coerceAtLeast(1f)
    val blurRadiusPxState = remember(scrollState) { mutableFloatStateOf(0f) }

    LaunchedEffect(scrollState, enabled, density, effectiveMaxBlurDp) {
        if (!enabled) {
            blurRadiusPxState.floatValue = 0f
            return@LaunchedEffect
        }
        snapshotFlow { scrollState.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) {
                var prevPos = scrollState.value
                var prevNs = 0L
                var smoothedPx = blurRadiusPxState.floatValue
                while (scrollState.isScrollInProgress) {
                    withFrameNanos { frameNs ->
                        val curPos = scrollState.value
                        if (prevNs != 0L) {
                            val dtSec = ((frameNs - prevNs).coerceIn(1_000_000L, 100_000_000L)) / 1_000_000_000f
                            val speedDpPerSec = (abs(curPos - prevPos) / density) / dtSec
                            val targetPx = ScrollMotionBlurMath.computeBlurDp(speedDpPerSec, effectiveMaxBlurDp) * density
                            // Fast attack when accelerating, silky decay when decelerating
                            val alpha = if (targetPx > smoothedPx) 0.42f else 0.24f
                            smoothedPx += (targetPx - smoothedPx) * alpha
                            if (smoothedPx < 0.25f) smoothedPx = 0f
                            blurRadiusPxState.floatValue = smoothedPx
                        }
                        prevPos = curPos
                        prevNs = frameNs
                    }
                }
            }
            // Smoothly decay any residual blur back to 0 once scroll settles
            var remaining = blurRadiusPxState.floatValue
            while (remaining >= 0.35f) {
                withFrameNanos {
                    remaining *= 0.62f
                    if (remaining < 0.35f) remaining = 0f
                    blurRadiusPxState.floatValue = remaining
                }
            }
            blurRadiusPxState.floatValue = 0f
        }
    }

    val effectCache = remember {
        object {
            var lastQuantizedPx: Float = 0f
            var cachedEffect: RenderEffect? = null
        }
    }

    return this.graphicsLayer {
        val rawPx = blurRadiusPxState.floatValue
        val quantizedPx = if (rawPx < 0.5f) 0f else (rawPx * 2f).roundToInt() * 0.5f
        if (quantizedPx != effectCache.lastQuantizedPx) {
            effectCache.lastQuantizedPx = quantizedPx
            effectCache.cachedEffect = if (quantizedPx >= 0.5f) {
                runCatching {
                    // radiusX = 0f, radiusY = quantizedPx -> pure vertical photographic motion blur!
                    AndroidRenderEffect.createBlurEffect(
                        0f,
                        quantizedPx,
                        Shader.TileMode.CLAMP
                    ).asComposeRenderEffect()
                }.getOrNull()
            } else {
                null
            }
        }
        renderEffect = effectCache.cachedEffect
    }
}
