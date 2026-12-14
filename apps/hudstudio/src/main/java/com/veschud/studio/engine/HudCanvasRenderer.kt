package com.veschud.studio.engine

/** Shown instead of a number when the log has no such channel. */
private const val NO_DATA = "—"

import com.veschud.studio.model.ChannelAvailability

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.veschud.studio.model.HudFrameData
import com.veschud.studio.model.HudStudioConfig
import com.veschud.studio.model.HudTheme
import com.veschud.studio.model.TelemetrySummaryStats
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class IntSize2D(val width: Int, val height: Int)
data class IntRect2D(val x: Int, val y: Int, val width: Int, val height: Int)

class HudCanvasRenderer(@Suppress("UNUSED_PARAMETER") context: Context? = null) {
    /** Channels the current log really contains (set per frame from stats); missing ones render as NO_DATA. */
    private var avail = ChannelAvailability(true, true, true, true, true, true, true, true, true)
    private var speedKnown = true


    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val shadowTextPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val scratchRect = RectF()
    private val clipPath = Path()

    private val tabularMetricsCache = ConcurrentHashMap<Int, FloatArray>()
    private val asciiCharTable = Array(128) { it.toChar().toString() }
    private val statusKeys = arrayOf("MOS", "MOT", "DUTY")
    private val statusVals = arrayOf("", "", "")
    private val statusWarns = BooleanArray(3)
    private var cachedCardGrad: LinearGradient? = null
    private var cachedCardGradKey: Long = Long.MIN_VALUE

    private val typefaceSansBold = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val typefaceEditorialBold = Typeface.create("sans-serif-medium", Typeface.BOLD)
    private val typefaceMonoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    // Logical GDI+ point-to-pixel scale (~1.333x for 96dpi point sizes on logical canvas)
    private val ptScale = 1.24f

    fun getDisplayTypeface(fontStyleIndex: Int): Typeface = when (fontStyleIndex) {
        1 -> typefaceEditorialBold
        2 -> typefaceMonoBold
        else -> typefaceSansBold
    }

    fun getMonoTypeface(fontStyleIndex: Int): Typeface = when (fontStyleIndex) {
        1 -> typefaceEditorialBold
        2 -> typefaceMonoBold
        else -> typefaceSansBold
    }

    companion object {
        fun getLogicalPanelSize(config: HudStudioConfig): IntSize2D {
            return when (config.currentLayout) {
                "bottom_bar" -> IntSize2D(1152, 128)
                "side_pillar" -> {
                    var h = 340
                    if (config.showVoltageSag) h += 76
                    if (config.showTempsDuty) h += 64
                    if (config.showErpm) h += 28
                    IntSize2D(320, ((h + 15) / 16) * 16)
                }
                "minimal_float" -> IntSize2D(512, if (config.showVoltageSag) 208 else 160)
                else -> {
                    var ch = 176
                    if (config.showVoltageSag) ch += 44
                    if (config.showTempsDuty) ch += 44
                    IntSize2D(544, ((ch + 15) / 16) * 16)
                }
            }
        }

        fun getPanelOnlyExportSize(logicalSize: IntSize2D, config: HudStudioConfig): IntSize2D {
            return when (config.panelResMode) {
                "native" -> logicalSize
                "2x" -> IntSize2D(logicalSize.width * 2, logicalSize.height * 2)
                "custom" -> {
                    val cw = ((config.customExportW + 8) / 16) * 16
                    val ch = ((config.customExportH + 8) / 16) * 16
                    IntSize2D(cw.coerceIn(160, 3840), ch.coerceIn(96, 2160))
                }
                else -> {
                    // Align 1080p scale so both width and height are clean multiples of 16/64 (e.g. 4.0x -> 2176x1088 for 544x272)
                    var scale = max(1080.0 / logicalSize.height, 1080.0 / logicalSize.width) * config.customScaleFactor
                    if (logicalSize.width * scale > 3840.0) {
                        scale = 3840.0 / logicalSize.width
                    }
                    val rawH = max(logicalSize.height, (logicalSize.height * scale).roundToInt())
                    val alignedH = (((rawH + 8) / 16) * 16).coerceIn(160, 2160)
                    val aspect = logicalSize.width.toDouble() / logicalSize.height.toDouble()
                    val alignedW = ((((alignedH * aspect).roundToInt() + 32) / 64) * 64).coerceIn(160, 3840)
                    IntSize2D(alignedW, alignedH)
                }
            }
        }

        fun getEffectiveExportDimensions(config: HudStudioConfig): IntSize2D {
            val logical = getLogicalPanelSize(config)
            return getPanelOnlyExportSize(logical, config)
        }

        fun computePanelPlacementOnCanvas(
            canvasW: Int,
            canvasH: Int,
            panelSize: IntSize2D,
            config: HudStudioConfig
        ): IntRect2D {
            val targetW = when (config.currentLayout) {
                "bottom_bar" -> canvasW * ((config.hudScaleOnCanvasPct * 3.4f) / 100f).coerceIn(0.45f, 0.88f)
                "side_pillar" -> canvasW * (config.hudScaleOnCanvasPct.coerceIn(10, 26) / 100f)
                else -> canvasW * (config.hudScaleOnCanvasPct / 100f)
            }

            val scale = targetW / panelSize.width.toFloat()
            val drawW = (max(16, (panelSize.width * scale).roundToInt()) / 2) * 2
            val drawH = (max(16, (panelSize.height * scale).roundToInt()) / 2) * 2

            val margin = max(20, (canvasW * 0.022f).roundToInt())
            var x = margin
            var y = canvasH - drawH - margin

            if (config.currentLayout == "bottom_bar") {
                x = (canvasW - drawW) / 2
                y = canvasH - drawH - margin
            } else {
                when (config.podAnchor) {
                    "bottom-right" -> {
                        x = canvasW - drawW - margin
                        y = canvasH - drawH - margin
                    }
                    "top-left" -> {
                        x = margin
                        y = margin
                    }
                    "top-right" -> {
                        x = canvasW - drawW - margin
                        y = margin
                    }
                    "left-pillar" -> {
                        x = margin
                        y = (canvasH - drawH) / 2
                    }
                    "right-pillar" -> {
                        x = canvasW - drawW - margin
                        y = (canvasH - drawH) / 2
                    }
                }
            }

            x = ((x / 2) * 2).coerceIn(0, max(0, canvasW - drawW))
            y = ((y / 2) * 2).coerceIn(0, max(0, canvasH - drawH))
            return IntRect2D(x, y, drawW, drawH)
        }

        fun getContrastTextOnColor(bgArgb: Int): Int {
            val r = Color.red(bgArgb)
            val g = Color.green(bgArgb)
            val b = Color.blue(bgArgb)
            val lum = 0.2126 * r + 0.7152 * g + 0.0722 * b
            return if (lum > 142.0) Color.argb(255, 14, 11, 20) else Color.WHITE
        }
    }

    fun drawPreviewBackdrop(canvas: Canvas, w: Float, h: Float, backdropId: String) {
        fillPaint.shader = null
        strokePaint.pathEffect = null

        if (backdropId == "green") {
            fillPaint.color = Color.rgb(0, 255, 0)
            canvas.drawRect(0f, 0f, w, h, fillPaint)
        }
        // When backdropId == "none" (default): intentionally draw NO background at all.
    }

    private fun applyPaintQualityFlags(config: HudStudioConfig, forceHighQuality: Boolean) {
        val aa = forceHighQuality || config.antiAliasingLevel > 0
        val subpixel = forceHighQuality || config.antiAliasingLevel >= 2
        fillPaint.isAntiAlias = aa
        fillPaint.isDither = forceHighQuality || aa
        fillPaint.isFilterBitmap = true
        strokePaint.isAntiAlias = aa
        strokePaint.isDither = forceHighQuality || aa
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.strokeCap = Paint.Cap.ROUND
        textPaint.isAntiAlias = aa
        textPaint.isSubpixelText = subpixel
        textPaint.isLinearText = true
        textPaint.hinting = Paint.HINTING_OFF
        shadowTextPaint.isAntiAlias = aa
        shadowTextPaint.isSubpixelText = subpixel
        shadowTextPaint.isLinearText = true
        shadowTextPaint.hinting = Paint.HINTING_OFF
    }

    fun renderStaticBasePlateOnly(
        canvas: Canvas,
        panelSize: IntSize2D,
        config: HudStudioConfig,
        forceHighQuality: Boolean = false
    ) {
        applyPaintQualityFlags(config, forceHighQuality)
        val th = config.activeHudTheme()
        renderHudStaticPlate(canvas, panelSize.width.toFloat(), panelSize.height.toFloat(), th, config)
    }

    fun renderHudPanelCore(
        canvas: Canvas,
        panelSize: IntSize2D,
        fd: HudFrameData,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats,
        drawStaticPlate: Boolean = true,
        forceHighQuality: Boolean = false
    ) {
        applyPaintQualityFlags(config, forceHighQuality)
        avail = stats.channelAvailability
        speedKnown = avail.hasSpeed || (config.speedOverrideEnabled && avail.hasErpm)

        val th = config.activeHudTheme()
        val pw = panelSize.width.toFloat()
        val ph = panelSize.height.toFloat()

        if (drawStaticPlate) {
            renderHudStaticPlate(canvas, pw, ph, th, config)
        }

        val isRegen = fd.currentIn < -1.0
        val speedVal = if (config.speedUnit == "mph") fd.speedKmh * 0.621371 else fd.speedKmh
        val maxSpd = if (config.manualScaleMaxSpeed > 0) {
            config.manualScaleMaxSpeed.toDouble()
        } else {
            max(40.0, (if (config.speedUnit == "mph") stats.statMaxSpeed * 0.621371 else stats.statMaxSpeed) * 1.1)
        }
        val maxW = max(2000.0, stats.statMaxWatts * 1.05)
        val maxBat = if (config.manualScaleMaxBat > 0) config.manualScaleMaxBat.toDouble() else max(30.0, stats.statMaxBatAmps * 1.05)
        val maxMot = if (config.manualScaleMaxPhase > 0) config.manualScaleMaxPhase.toDouble() else max(50.0, stats.statMaxMotAmps * 1.05)

        val shownSpeed = if (config.animateNumbers) {
            if (config.speedUnit == "mph") fd.calmSpeedMph else fd.calmSpeedKmh
        } else {
            speedVal
        }
        val shownPower = if (config.animateNumbers) {
            if (config.powerUnit == "W") fd.calmWatts else fd.calmKw
        } else {
            if (config.powerUnit == "W") fd.watts else fd.kw
        }
        val shownBatA = if (config.animateNumbers) fd.calmCurrentIn else fd.currentIn
        val shownPhaA = if (config.animateNumbers) fd.calmCurrentMotor else fd.currentMotor

        val spdText = if (speedKnown) String.format(Locale.US, "%.0f", shownSpeed) else NO_DATA
        val powText = if (!(avail.hasVoltage && avail.hasCurrentIn)) NO_DATA else if (config.powerUnit == "W") {
            String.format(Locale.US, "%.0f", shownPower)
        } else {
            String.format(Locale.US, "%.1f", shownPower)
        }
        val powSuffix = if (config.powerUnit == "W") " W" else " kW"

        val syncActive = config.showSyncBadge && abs(fd.frame - stats.syncPeakFrameIndex) <= 2

        if (syncActive) {
            val flashRad = min(config.cornerRadiusPx.toFloat(), min(pw, ph) * 0.45f)
            scratchRect.set(2f, 2f, pw - 2f, ph - 2f)
            strokePaint.color = Color.argb(245, Color.red(th.warnArgb), Color.green(th.warnArgb), Color.blue(th.warnArgb))
            strokePaint.strokeWidth = 3.0f
            canvas.drawRoundRect(scratchRect, flashRad, flashRad, strokePaint)
        }

        val heroSize = 52f * ptScale
        val bigValSize = 23.5f * ptScale
        val chanValSize = 19.5f * ptScale
        val voltSize = 18f * ptScale
        val pillValSize = 14f * ptScale
        val badgeSize = 10.8f * ptScale
        val labelSize = 10.5f * ptScale

        when (config.currentLayout) {
            "bottom_bar" -> {
                drawAppleTabularNumber(canvas, spdText, "", heroSize, false, Color.WHITE, 114f, 12f, Paint.Align.RIGHT, config)
                drawCrispHudText(canvas, config.speedUnit.uppercase(Locale.US), labelSize, false, th.primaryArgb, 120f, 38f, Paint.Align.LEFT, false, config)
                drawModernMeterBar(canvas, 22f, 94f, 166f, 13f, speedVal / maxSpd, th.primaryArgb, th.peakArgb, fd.peakSpeedSoFar / maxSpd, false, th.goodArgb, config)

                val pLabel = (if (isRegen) "REGEN" else "POWER") + (if (syncActive) " • PEAK" else "")
                drawCrispHudText(canvas, pLabel, labelSize, false, if (syncActive) th.warnArgb else Color.rgb(196, 206, 220), 220f, 16f, Paint.Align.LEFT, false, config)
                drawAppleTabularNumber(canvas, powText, powSuffix, bigValSize, false, if (isRegen) th.goodArgb else th.primaryArgb, 220f, 40f, Paint.Align.LEFT, config)
                drawModernMeterBar(canvas, 220f, 94f, 142f, 13f, abs(fd.watts) / maxW, th.primaryArgb, th.peakArgb, 0.0, isRegen, th.goodArgb, config)

                drawCurrentChannelRow(canvas, 384f, 14f, 224f, "BAT", th.primaryArgb, shownBatA, fd.currentIn, maxBat, fd.peakBatAmpsSoFar, th, badgeSize, chanValSize, config)
                drawCurrentChannelRow(canvas, 384f, 68f, 224f, "PHA", th.secondaryArgb, shownPhaA, fd.currentMotor, maxMot, fd.peakMotAmpsSoFar, th, badgeSize, chanValSize, config)

                if (config.showVoltageSag) {
                    drawCrispHudText(canvas, "PACK (${config.seriesCells}S)", labelSize, false, Color.rgb(196, 206, 220), 642f, 16f, Paint.Align.LEFT, false, config)
                    drawModernVoltageRow(canvas, 642f, 64f, 222f, fd, th, labelSize, voltSize, config)
                }

                if (config.showTempsDuty) {
                    drawModernStatusStrip(canvas, 882f, 38f, pw - 902f, 52f, fd, th, badgeSize, pillValSize, config)
                }
            }
            "side_pillar" -> {
                val pad = 22f
                val iw = pw - pad * 2f

                drawAppleTabularNumber(canvas, spdText, "", heroSize, false, Color.WHITE, pw * 0.5f, 14f, Paint.Align.CENTER, config)
                val unitLbl = if (syncActive) "${config.speedUnit.uppercase(Locale.US)} • PEAK" else config.speedUnit.uppercase(Locale.US)
                drawCrispHudText(canvas, unitLbl, labelSize, false, if (syncActive) th.warnArgb else th.primaryArgb, pw * 0.5f, 90f, Paint.Align.CENTER, false, config)
                drawModernMeterBar(canvas, pad, 114f, iw, 13f, speedVal / maxSpd, th.primaryArgb, th.peakArgb, fd.peakSpeedSoFar / maxSpd, false, th.goodArgb, config)

                var cy = 144f
                drawCrispHudText(canvas, if (isRegen) "REGEN POWER" else "POWER OUTPUT", labelSize, false, Color.rgb(190, 200, 214), pad, cy + 4f, Paint.Align.LEFT, false, config)
                drawAppleTabularNumber(canvas, powText, powSuffix, bigValSize, false, if (isRegen) th.goodArgb else th.primaryArgb, pw - pad, cy - 4f, Paint.Align.RIGHT, config)
                cy += 42f

                drawCurrentChannelRow(canvas, pad, cy, iw, "BAT", th.primaryArgb, shownBatA, fd.currentIn, maxBat, fd.peakBatAmpsSoFar, th, badgeSize, chanValSize, config)
                cy += 58f

                drawCurrentChannelRow(canvas, pad, cy, iw, "PHA", th.secondaryArgb, shownPhaA, fd.currentMotor, maxMot, fd.peakMotAmpsSoFar, th, badgeSize, chanValSize, config)
                cy += 58f

                if (config.showVoltageSag) {
                    drawCrispHudText(canvas, "BATTERY (${config.seriesCells}S)", labelSize, false, Color.rgb(190, 200, 214), pad, cy, Paint.Align.LEFT, false, config)
                    drawModernVoltageRow(canvas, pad, cy + 20f, iw, fd, th, labelSize, voltSize, config)
                    cy += 72f
                }

                if (config.showTempsDuty) {
                    drawModernStatusStrip(canvas, pad, cy + 4f, iw, 48f, fd, th, badgeSize, pillValSize, config)
                    cy += 60f
                }

                if (config.showErpm) {
                    drawCrispHudText(canvas, String.format(Locale.US, "ERPM %,d", abs(fd.erpm)), badgeSize, false, Color.rgb(190, 200, 214), pw * 0.5f, cy + 4f, Paint.Align.CENTER, false, config)
                }
            }
            "minimal_float" -> {
                val pad = 20f
                drawAppleTabularNumber(canvas, spdText, "", heroSize, false, Color.WHITE, 126f, 12f, Paint.Align.RIGHT, config)
                drawCrispHudText(canvas, config.speedUnit.uppercase(Locale.US), labelSize, false, th.primaryArgb, 132f, 38f, Paint.Align.LEFT, false, config)
                val pLabel = (if (isRegen) "REGEN" else "POWER") + (if (syncActive) " • PEAK" else "")
                drawCrispHudText(canvas, pLabel, labelSize, false, if (syncActive) th.warnArgb else Color.rgb(204, 212, 226), pad, 92f, Paint.Align.LEFT, false, config)
                drawAppleTabularNumber(canvas, powText, powSuffix, bigValSize, false, if (isRegen) th.goodArgb else th.primaryArgb, pad, 110f, Paint.Align.LEFT, config)

                val rx = 224f
                val rw = pw - rx - pad
                drawCurrentChannelRow(canvas, rx, 18f, rw, "BAT", th.primaryArgb, shownBatA, fd.currentIn, maxBat, fd.peakBatAmpsSoFar, th, badgeSize, chanValSize, config)
                drawCurrentChannelRow(canvas, rx, 78f, rw, "PHA", th.secondaryArgb, shownPhaA, fd.currentMotor, maxMot, fd.peakMotAmpsSoFar, th, badgeSize, chanValSize, config)

                if (config.showVoltageSag) {
                    drawModernVoltageRow(canvas, pad, 154f, pw - pad * 2f, fd, th, labelSize, voltSize, config)
                }
            }
            else -> {
                // Default: Corner Pod (544x272)
                val pad = 20f
                val leftW = 182f

                drawAppleTabularNumber(canvas, spdText, "", heroSize, false, Color.WHITE, 120f, 10f, Paint.Align.RIGHT, config)
                drawCrispHudText(canvas, config.speedUnit.uppercase(Locale.US), labelSize, false, th.primaryArgb, 126f, 36f, Paint.Align.LEFT, false, config)
                drawModernMeterBar(canvas, pad, 88f, leftW - pad, 12f, speedVal / maxSpd, th.primaryArgb, th.peakArgb, fd.peakSpeedSoFar / maxSpd, false, th.goodArgb, config)

                val pLabel = (if (isRegen) "REGEN" else "POWER") + (if (syncActive) " • PEAK" else "")
                drawCrispHudText(canvas, pLabel, labelSize, false, if (syncActive) th.warnArgb else Color.rgb(190, 200, 214), pad, 108f, Paint.Align.LEFT, false, config)
                drawAppleTabularNumber(canvas, powText, powSuffix, bigValSize, false, if (isRegen) th.goodArgb else th.primaryArgb, pad, 126f, Paint.Align.LEFT, config)

                if (config.showErpm) {
                    drawCrispHudText(canvas, String.format(Locale.US, "ERPM %,d", abs(fd.erpm)), badgeSize, false, Color.rgb(182, 194, 212), 218f, 144f, Paint.Align.LEFT, false, config)
                }

                val rx = 218f
                val rw = pw - rx - pad
                drawCurrentChannelRow(canvas, rx, 14f, rw, "BAT", th.primaryArgb, shownBatA, fd.currentIn, maxBat, fd.peakBatAmpsSoFar, th, badgeSize, chanValSize, config)
                drawCurrentChannelRow(canvas, rx, 74f, rw, "PHA", th.secondaryArgb, shownPhaA, fd.currentMotor, maxMot, fd.peakMotAmpsSoFar, th, badgeSize, chanValSize, config)

                var curY = 172f
                if (config.showVoltageSag) {
                    drawModernVoltageRow(canvas, pad, curY, pw - pad * 2f, fd, th, labelSize, voltSize, config)
                    curY += 40f
                }
                if (config.showTempsDuty) {
                    drawModernStatusStrip(canvas, pad, curY, pw - pad * 2f, 32f, fd, th, badgeSize, pillValSize, config)
                }
            }
        }
    }

    private fun renderHudStaticPlate(
        canvas: Canvas,
        pw: Float,
        ph: Float,
        th: HudTheme,
        config: HudStudioConfig
    ) {
        drawModernTranslucentCard(canvas, 2f, 2f, pw - 4f, ph - 4f, th, config)

        if (config.panelOpacityPct > 10) {
            strokePaint.color = Color.argb(48, 255, 255, 255)
            strokePaint.strokeWidth = 1.2f
            if (config.currentLayout == "bottom_bar") {
                canvas.drawLine(204f, 16f, 204f, ph - 16f, strokePaint)
                if (config.showVoltageSag) {
                    canvas.drawLine(624f, 16f, 624f, ph - 16f, strokePaint)
                }
            } else if (config.currentLayout != "side_pillar" && config.currentLayout != "minimal_float") {
                canvas.drawLine(200f, 16f, 200f, 158f, strokePaint)
            }
        }
    }

    private fun drawModernTranslucentCard(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        th: HudTheme,
        config: HudStudioConfig
    ) {
        if (config.panelOpacityPct <= 1) return

        val alpha = ((config.panelOpacityPct / 100.0) * 245.0).roundToInt().coerceIn(0, 255)
        val rad = min(config.cornerRadiusPx.toFloat(), min(w, h) * 0.45f)

        if (alpha > 20) {
            scratchRect.set(x + 1f, y + 4f, x + w + 1f, y + h + 4f)
            fillPaint.shader = null
            fillPaint.color = Color.argb(min(110, alpha / 2), 0, 0, 0)
            canvas.drawRoundRect(scratchRect, rad, rad, fillPaint)
        }

        val tr = Color.red(th.cardTintArgb)
        val tg = Color.green(th.cardTintArgb)
        val tb = Color.blue(th.cardTintArgb)
        val topCol = Color.argb(max(8, alpha - 14), min(255, tr + 10), min(255, tg + 12), min(255, tb + 16))
        val botCol = Color.argb(alpha, tr, tg, tb)

        scratchRect.set(x, y, x + w, y + h)
        val gradKey = (topCol.toLong() shl 32) xor (botCol.toLong() and 0xFFFFFFFFL) xor (w.toInt().toLong() shl 13) xor h.toInt().toLong()
        var grad = cachedCardGrad
        if (grad == null || cachedCardGradKey != gradKey) {
            grad = LinearGradient(x, y, x, y + h, topCol, botCol, Shader.TileMode.CLAMP)
            cachedCardGrad = grad
            cachedCardGradKey = gradKey
        }
        fillPaint.shader = grad
        canvas.drawRoundRect(scratchRect, rad, rad, fillPaint)
        fillPaint.shader = null

        val borderAlpha = min(105, 24 + alpha / 3)
        strokePaint.color = Color.argb(borderAlpha, 255, 255, 255)
        strokePaint.strokeWidth = 1.25f
        canvas.drawRoundRect(scratchRect, rad, rad, strokePaint)

        val inset = max(6f, rad * 0.8f)
        if (w > inset * 2.5f) {
            strokePaint.color = Color.argb(min(75, 20 + alpha / 4), 255, 255, 255)
            strokePaint.strokeWidth = 1f
            canvas.drawLine(x + inset, y + 1f, x + w - inset, y + 1f, strokePaint)
        }
    }

    private fun drawCrispHudText(
        canvas: Canvas,
        text: String,
        sizePx: Float,
        isMono: Boolean,
        fillArgb: Int,
        x: Float,
        y: Float,
        align: Paint.Align,
        forceFlatOnChip: Boolean,
        config: HudStudioConfig
    ) {
        if (text.isEmpty()) return
        val tf = if (isMono) getMonoTypeface(config.fontStyleIndex) else getDisplayTypeface(config.fontStyleIndex)
        textPaint.typeface = tf
        textPaint.textSize = sizePx
        textPaint.textAlign = align

        val fm = textPaint.fontMetrics
        // GDI+ DrawString(x, y) uses top-left origin; convert top y to Android baseline y
        val baselineY = y - fm.ascent * 0.88f

        if (!forceFlatOnChip && config.haloStrengthPct > 5) {
            val glassFade = if (config.panelOpacityPct >= 28) 0.42 else (1.0 - (config.panelOpacityPct / 28.0) * 0.58)
            val shadowAlpha = min(230, (config.haloStrengthPct * 2.35 * (0.45 + 0.55 * glassFade)).toInt())
            val spread = max(1.0f, config.haloStrengthPct / 70f)

            shadowTextPaint.typeface = tf
            shadowTextPaint.textSize = sizePx
            shadowTextPaint.textAlign = align
            shadowTextPaint.color = Color.argb(shadowAlpha, 0, 0, 0)
            canvas.drawText(text, x + spread * 0.9f, baselineY + spread * 1.4f, shadowTextPaint)

            if (config.panelOpacityPct < 26 && config.haloStrengthPct >= 30) {
                val transpBoost = (26f - config.panelOpacityPct) / 26f
                val haloAlpha = min(215, (config.haloStrengthPct * 1.95f * transpBoost).toInt())
                shadowTextPaint.color = Color.argb(haloAlpha, 0, 0, 0)
                val baseScale = if (sizePx >= 32f) 0.85f else 0.55f
                val hSp = max(0.6f, spread * baseScale)
                canvas.drawText(text, x - hSp, baselineY, shadowTextPaint)
                canvas.drawText(text, x + hSp, baselineY, shadowTextPaint)
                canvas.drawText(text, x, baselineY - hSp, shadowTextPaint)
                canvas.drawText(text, x, baselineY + hSp, shadowTextPaint)
            }
        }

        textPaint.color = fillArgb
        canvas.drawText(text, x, baselineY, textPaint)
    }

    // Apple Telemetry Numerals: 100% razor-sharp vector typography aligned on fixed tabular slots (monospacedDigit)
    private fun drawAppleTabularNumber(
        canvas: Canvas,
        curText: String,
        staticSuffix: String,
        sizePx: Float,
        isMono: Boolean,
        fillArgb: Int,
        x: Float,
        y: Float,
        align: Paint.Align,
        config: HudStudioConfig
    ) {
        val tf = if (isMono) getMonoTypeface(config.fontStyleIndex) else getDisplayTypeface(config.fontStyleIndex)
        textPaint.typeface = tf
        textPaint.textSize = sizePx

        val key = (config.fontStyleIndex shl 20) or ((sizePx * 10f).roundToInt() shl 1) or (if (isMono) 1 else 0)
        if (tabularMetricsCache.size > 128) tabularMetricsCache.clear()
        val metrics = tabularMetricsCache.getOrPut(key) {
            val dw = max(8f, max(textPaint.measureText("8"), textPaint.measureText("0")) * 1.06f)
            val dotW = max(dw * 0.36f, textPaint.measureText(".") * 1.32f)
            val minW = max(dw * 0.58f, textPaint.measureText("-") * 1.15f)
            floatArrayOf(dw, dotW, minW)
        }
        val digitW = metrics[0]
        val dotW = metrics[1]
        val minusW = metrics[2]

        var numW = 0f
        for (i in curText.indices) {
            val ch = curText[i]
            numW += when (ch) {
                '.' -> dotW
                '-' -> minusW
                else -> digitW
            }
        }

        val sufSpacePad = if (staticSuffix.isNotEmpty() && staticSuffix[0] == ' ') digitW * 0.30f else 0f
        val sufBody = if (staticSuffix.isNotEmpty() && staticSuffix[0] == ' ') staticSuffix.substring(1) else staticSuffix
        val sufW = if (sufBody.isEmpty()) 0f else (sufSpacePad + textPaint.measureText(sufBody))
        val totalW = numW + sufW

        val startX = when (align) {
            Paint.Align.RIGHT -> x - totalW
            Paint.Align.CENTER -> x - totalW * 0.5f
            else -> x
        }

        var cx = startX
        for (i in curText.indices) {
            val ch = curText[i]
            val colW = when (ch) {
                '.' -> dotW
                '-' -> minusW
                else -> digitW
            }
            val chStr = if (ch.code < 128) asciiCharTable[ch.code] else ch.toString()
            drawCrispHudText(canvas, chStr, sizePx, isMono, fillArgb, cx + colW * 0.5f, y, Paint.Align.CENTER, false, config)
            cx += colW
        }

        if (sufBody.isNotEmpty()) {
            drawCrispHudText(canvas, sufBody, sizePx, isMono, fillArgb, startX + numW + sufSpacePad, y, Paint.Align.LEFT, false, config)
        }
    }

    private fun drawModernMeterBar(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        ratio: Double,
        baseArgb: Int,
        peakArgb: Int,
        peakRatio: Double,
        isRegen: Boolean,
        regenArgb: Int,
        config: HudStudioConfig
    ) {
        val clamped = abs(ratio).coerceIn(0.0, 1.0)
        val fillCol = if (isRegen) regenArgb else baseArgb
        val r = min(h * 0.48f, 6f)

        scratchRect.set(x, y, x + w, y + h)
        fillPaint.shader = null
        fillPaint.color = Color.argb(128, 0, 0, 0)
        canvas.drawRoundRect(scratchRect, r, r, fillPaint)
        fillPaint.color = Color.argb(44, 255, 255, 255)
        canvas.drawRoundRect(scratchRect, r, r, fillPaint)

        if (config.haloStrengthPct > 20) {
            strokePaint.color = Color.argb(min(160, config.haloStrengthPct + 40), 0, 0, 0)
            strokePaint.strokeWidth = 1.5f
            canvas.drawRoundRect(scratchRect, r, r, strokePaint)
        }

        if (config.useSmoothBars) {
            val fillW = (w * clamped).toFloat()
            if (fillW >= 3f) {
                scratchRect.set(x, y, x + fillW, y + h)
                fillPaint.color = fillCol
                canvas.drawRoundRect(scratchRect, r, r, fillPaint)

                if (!isRegen && clamped > 0.88) {
                    val startX = x + w * 0.88f
                    canvas.save()
                    clipPath.reset()
                    clipPath.addRoundRect(scratchRect, r, r, Path.Direction.CW)
                    canvas.clipPath(clipPath)
                    fillPaint.color = peakArgb
                    canvas.drawRect(startX, y, x + fillW + 2f, y + h, fillPaint)
                    canvas.restore()
                }
            }

            strokePaint.color = Color.argb(75, 0, 0, 0)
            strokePaint.strokeWidth = 1.2f
            canvas.drawLine(x + w * 0.25f, y + 1f, x + w * 0.25f, y + h - 1f, strokePaint)
            canvas.drawLine(x + w * 0.50f, y + 1f, x + w * 0.50f, y + h - 1f, strokePaint)
            canvas.drawLine(x + w * 0.75f, y + 1f, x + w * 0.75f, y + h - 1f, strokePaint)
        } else {
            val segs = 16
            val gap = 3f
            val sw = (w - gap * (segs - 1)) / segs
            for (i in 0 until segs) {
                if (clamped < i.toDouble() / segs || clamped <= 0.005) break
                val pos = (i + 0.5) / segs
                fillPaint.color = if (isRegen) regenArgb else if (pos > 0.88) peakArgb else baseArgb
                val sx = x + i * (sw + gap)
                canvas.drawRect(sx, y + 1f, sx + max(2f, sw), y + h - 1f, fillPaint)
            }
        }

        if (config.showPeakHold && peakRatio > 0.04) {
            val px = x + (min(1.0, peakRatio) * (w - 3f)).toFloat()
            fillPaint.color = Color.WHITE
            canvas.drawRect(px, y - 1.5f, px + 2.5f, y + h + 1.5f, fillPaint)
        }
    }

    private fun drawCurrentChannelRow(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        badgeText: String,
        badgeArgb: Int,
        shownAmps: Double,
        rawAmps: Double,
        maxAmps: Double,
        peakAmps: Double,
        th: HudTheme,
        badgeSize: Float,
        valSize: Float,
        config: HudStudioConfig
    ) {
        val badgeW = 50f
        val badgeH = 22f
        val fillChip = Color.argb(236, Color.red(badgeArgb), Color.green(badgeArgb), Color.blue(badgeArgb))
        val chipText = getContrastTextOnColor(badgeArgb)

        scratchRect.set(x, y + 2f, x + badgeW, y + 2f + badgeH)
        fillPaint.shader = null
        fillPaint.color = fillChip
        canvas.drawRoundRect(scratchRect, 6f, 6f, fillPaint)

        drawCrispHudText(canvas, badgeText, badgeSize, false, chipText, x + badgeW * 0.5f, y + 4.5f, Paint.Align.CENTER, true, config)

        val channelKnown = if (badgeText == "BAT") avail.hasCurrentIn else avail.hasCurrentMotor
        val ampStr = if (channelKnown) String.format(Locale.US, "%.0f", shownAmps) else NO_DATA
        drawAppleTabularNumber(
            canvas,
            ampStr,
            " A",
            valSize,
            true,
            if (rawAmps < -1.0) th.goodArgb else Color.WHITE,
            x + w,
            y - 3f,
            Paint.Align.RIGHT,
            config
        )

        drawModernMeterBar(
            canvas,
            x,
            y + 28f,
            w,
            14f,
            abs(rawAmps) / max(30.0, maxAmps),
            badgeArgb,
            th.peakArgb,
            peakAmps / max(30.0, maxAmps),
            rawAmps < -1.0,
            th.goodArgb,
            config
        )
    }

    private fun drawModernVoltageRow(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        fd: HudFrameData,
        th: HudTheme,
        labelSize: Float,
        voltSize: Float,
        config: HudStudioConfig
    ) {
        val packCol = when {
            fd.cellVoltage < 3.35 -> th.peakArgb
            fd.cellVoltage < 3.60 -> th.warnArgb
            else -> th.goodArgb
        }
        val shownVolt = if (config.animateNumbers) fd.calmInputVoltage else fd.inputVoltage
        val shownSag = if (config.animateNumbers) fd.calmVoltageSag else fd.voltageSag
        val voltStr = if (avail.hasVoltage) String.format(Locale.US, "%.1f", shownVolt) else NO_DATA
        val sagStr = if (avail.hasVoltage) String.format(Locale.US, "-%.1fV SAG", shownSag) else ""

        val barX: Float
        val barY: Float
        val barW: Float
        val barH: Float

        if (w < 340f) {
            drawAppleTabularNumber(canvas, voltStr, "V", voltSize, true, Color.WHITE, x, y, Paint.Align.LEFT, config)
            drawCrispHudText(canvas, sagStr, labelSize, false, if (shownSag > 4.0) th.warnArgb else Color.rgb(205, 214, 226), x + w, y + 6f, Paint.Align.RIGHT, false, config)
            barX = x
            barY = y + 30f
            barW = w
            barH = 11f
        } else {
            drawAppleTabularNumber(canvas, voltStr, "V", voltSize, true, Color.WHITE, x, y, Paint.Align.LEFT, config)
            barX = x + 94f
            barW = max(80f, w - 196f)
            barY = y + 10f
            barH = 12f
            drawCrispHudText(canvas, sagStr, labelSize, false, if (shownSag > 4.0) th.warnArgb else Color.rgb(205, 214, 226), x + w, y + 6f, Paint.Align.RIGHT, false, config)
        }

        scratchRect.set(barX, barY, barX + barW, barY + barH)
        fillPaint.shader = null
        fillPaint.color = Color.argb(125, 0, 0, 0)
        canvas.drawRoundRect(scratchRect, 5f, 5f, fillPaint)
        fillPaint.color = Color.argb(40, 255, 255, 255)
        canvas.drawRoundRect(scratchRect, 5f, 5f, fillPaint)

        val liveW = ((fd.liveBatteryPct / 100.0) * barW).toFloat()
        if (liveW > 2f) {
            scratchRect.set(barX, barY, barX + liveW, barY + barH)
            fillPaint.color = packCol
            canvas.drawRoundRect(scratchRect, 5f, 5f, fillPaint)
        }

        val sagW = (max(0.0, (fd.restingBatteryPct - fd.liveBatteryPct) / 100.0) * barW).toFloat()
        if (sagW > 1.5f) {
            fillPaint.color = if (fd.voltageSag > 5.0) th.peakArgb else th.warnArgb
            canvas.drawRect(barX + liveW, barY + 1f, min(barX + barW, barX + liveW + sagW), barY + barH - 1f, fillPaint)
        }
    }

    private fun drawModernStatusStrip(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        fd: HudFrameData,
        th: HudTheme,
        labelSize: Float,
        valSize: Float,
        config: HudStudioConfig
    ) {
        val flashOn = ((fd.t * 5).toInt() % 2) == 0
        val keys = statusKeys
        val tMos = if (config.animateNumbers) fd.calmTempMosfet else fd.tempMosfet
        val tMot = if (config.animateNumbers) fd.calmTempMotor else fd.tempMotor
        val pDuty = if (config.animateNumbers) fd.calmDutyPct else fd.dutyPct
        val vals = statusVals
        vals[0] = if (avail.hasTempMosfet) String.format(Locale.US, "%.0f°", tMos) else NO_DATA
        vals[1] = if (avail.hasTempMotor) String.format(Locale.US, "%.0f°", tMot) else NO_DATA
        vals[2] = if (avail.hasDuty) String.format(Locale.US, "%.0f%%", pDuty) else NO_DATA
        val warns = statusWarns
        warns[0] = avail.hasTempMosfet && fd.tempMosfet >= config.mosTempWarn
        warns[1] = avail.hasTempMotor && fd.tempMotor >= config.motTempWarn
        warns[2] = avail.hasDuty && fd.dutyPct >= config.dutyWarn

        val gap = 8f
        val pw = (w - gap * 2f) / 3f
        val stacked = (pw < 108f || h >= 44f)
        val pillBgAlpha = if (config.panelOpacityPct < 10) 115 else 88

        for (i in 0..2) {
            val px = x + i * (pw + gap)
            scratchRect.set(px, y, px + pw, y + h)
            fillPaint.shader = null
            fillPaint.color = if (warns[i] && flashOn) {
                Color.argb(155, Color.red(th.peakArgb), Color.green(th.peakArgb), Color.blue(th.peakArgb))
            } else {
                Color.argb(pillBgAlpha, 4, 4, 8)
            }
            canvas.drawRoundRect(scratchRect, 7f, 7f, fillPaint)

            strokePaint.color = if (warns[i]) th.peakArgb else Color.argb(56, 255, 255, 255)
            strokePaint.strokeWidth = 1.1f
            canvas.drawRoundRect(scratchRect, 7f, 7f, strokePaint)

            val keyCol = if (warns[i]) Color.WHITE else Color.rgb(218, 224, 236)
            if (stacked) {
                drawCrispHudText(canvas, keys[i], labelSize, false, keyCol, px + pw * 0.5f, y + 4f, Paint.Align.CENTER, false, config)
                drawCrispHudText(canvas, vals[i], valSize, true, Color.WHITE, px + pw * 0.5f, y + 20f, Paint.Align.CENTER, false, config)
            } else {
                drawCrispHudText(canvas, keys[i], labelSize, false, keyCol, px + 11f, y + 7f, Paint.Align.LEFT, false, config)
                drawCrispHudText(canvas, vals[i], valSize, true, Color.WHITE, px + pw - 11f, y + 4f, Paint.Align.RIGHT, false, config)
            }
        }
    }

    // Generates a crisp vector SVG representation of the current HUD frame
    fun generateSvgSnapshot(
        fd: HudFrameData,
        config: HudStudioConfig,
        stats: TelemetrySummaryStats
    ): String {
        val sz = getLogicalPanelSize(config)
        val outSz = getEffectiveExportDimensions(config)
        val th = config.activeHudTheme()
        val hexPrimary = String.format("#%06X", 0xFFFFFF and th.primaryArgb)
        val hexSecondary = String.format("#%06X", 0xFFFFFF and th.secondaryArgb)
        val hexGood = String.format("#%06X", 0xFFFFFF and th.goodArgb)
        val hexCard = String.format("#%06X", 0xFFFFFF and th.cardTintArgb)
        val cardOpacity = String.format(Locale.US, "%.2f", (config.panelOpacityPct / 100.0) * 0.95)

        val shownSpeed = if (config.animateNumbers) {
            if (config.speedUnit == "mph") fd.calmSpeedMph else fd.calmSpeedKmh
        } else {
            if (config.speedUnit == "mph") fd.speedKmh * 0.621371 else fd.speedKmh
        }
        val shownPow = if (config.animateNumbers) {
            if (config.powerUnit == "W") fd.calmWatts else fd.calmKw
        } else {
            if (config.powerUnit == "W") fd.watts else fd.kw
        }
        val shownBat = if (config.animateNumbers) fd.calmCurrentIn else fd.currentIn
        val shownPha = if (config.animateNumbers) fd.calmCurrentMotor else fd.currentMotor
        val shownVolt = if (config.animateNumbers) fd.calmInputVoltage else fd.inputVoltage
        val shownSag = if (config.animateNumbers) fd.calmVoltageSag else fd.voltageSag

        val powStr = if (config.powerUnit == "W") String.format(Locale.US, "%.0f W", shownPow) else String.format(Locale.US, "%.1f kW", shownPow)
        val greenBgTag = if (config.exportBgMode == "green") {
            "<rect x=\"0\" y=\"0\" width=\"${sz.width}\" height=\"${sz.height}\" fill=\"#00FF00\"/>\n              "
        } else {
            ""
        }

        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <!-- VESC HUD Studio Vector Snapshot | Peak: ${String.format(Locale.US, "%.1f", stats.statMaxSpeed)} km/h, ${String.format(Locale.US, "%.0f", stats.statMaxBatAmps)}A Bat, ${String.format(Locale.US, "%.0f", stats.statMaxMotAmps)}A Phase -->
            <svg xmlns="http://www.w3.org/2000/svg" width="${outSz.width}" height="${outSz.height}" viewBox="0 0 ${sz.width} ${sz.height}">
              $greenBgTag<rect x="2" y="2" width="${sz.width - 4}" height="${sz.height - 4}" rx="${config.cornerRadiusPx}" fill="$hexCard" fill-opacity="$cardOpacity" stroke="#FFFFFF" stroke-opacity="0.28" stroke-width="1.25"/>
              <text x="120" y="72" fill="#FFFFFF" font-family="sans-serif" font-weight="bold" font-size="64" text-anchor="end">${String.format(Locale.US, "%.0f", shownSpeed)}</text>
              <text x="126" y="52" fill="$hexPrimary" font-family="sans-serif" font-weight="bold" font-size="14">${config.speedUnit.uppercase(Locale.US)}</text>
              <text x="20" y="122" fill="#BEC8D6" font-family="sans-serif" font-weight="bold" font-size="13">${if (fd.currentIn < -1) "REGEN" else "POWER"}</text>
              <text x="20" y="154" fill="${if (fd.currentIn < -1) hexGood else hexPrimary}" font-family="sans-serif" font-weight="bold" font-size="28">$powStr</text>
              <rect x="218" y="16" width="50" height="22" rx="6" fill="$hexPrimary"/>
              <text x="243" y="31" fill="#FFFFFF" font-family="sans-serif" font-weight="bold" font-size="13" text-anchor="middle">BAT</text>
              <text x="${sz.width - 20}" y="34" fill="#FFFFFF" font-family="monospace" font-weight="bold" font-size="24" text-anchor="end">${String.format(Locale.US, "%.0f A", shownBat)}</text>
              <rect x="218" y="76" width="50" height="22" rx="6" fill="$hexSecondary"/>
              <text x="243" y="91" fill="#0E0B14" font-family="sans-serif" font-weight="bold" font-size="13" text-anchor="middle">PHA</text>
              <text x="${sz.width - 20}" y="94" fill="#FFFFFF" font-family="monospace" font-weight="bold" font-size="24" text-anchor="end">${String.format(Locale.US, "%.0f A", shownPha)}</text>
              <text x="20" y="196" fill="#FFFFFF" font-family="monospace" font-weight="bold" font-size="22">${String.format(Locale.US, "%.1fV", shownVolt)}</text>
              <text x="${sz.width - 20}" y="194" fill="$hexSecondary" font-family="sans-serif" font-weight="bold" font-size="13" text-anchor="end">${String.format(Locale.US, "-%.1fV SAG", shownSag)}</text>
              <text x="32" y="238" fill="#FFFFFF" font-family="monospace" font-weight="bold" font-size="16">MOS ${String.format(Locale.US, "%.0f°", fd.calmTempMosfet)}   MOT ${String.format(Locale.US, "%.0f°", fd.calmTempMotor)}   DUTY ${String.format(Locale.US, "%.0f%%", fd.calmDutyPct)}</text>
            </svg>
        """.trimIndent()
    }
}
