package com.prabhjot.infall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Glyph { SPACE, WINDOW, ROOM, FEED, FALL, TUNE, LABELS, CLOSE, HOME, EAT, HOVER, CRASH, BURN, AROUND, SINK, RISE, AGAIN, DOOR, FILM, STOP, PLAY, SHARE, DEEP }

/** The app's own small icon set, drawn as strokes so it matches the thin light of the scene. */
@Composable
fun GlyphIcon(g: Glyph, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) {
    val u = this.size.width / 24f
    val s = Stroke(1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun o(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float) = drawLine(tint, o(x0, y0), o(x1, y1), 1.9f * u, StrokeCap.Round)
    fun hole(r: Float) { drawCircle(tint, r * u, o(12f, 12f), style = s) }
    when (g) {
        Glyph.SPACE -> { hole(4.2f); rotate(-22f) { drawOval(tint, o(1.5f, 8.6f), Size(21 * u, 6.8f * u), style = s) } }
        Glyph.WINDOW -> { drawRoundRect(tint, o(5f, 2.5f), Size(14 * u, 19 * u), CornerRadius(3f * u), style = s); drawRoundRect(tint, o(8.6f, 7.4f), Size(6.8f * u, 9.2f * u), CornerRadius(1.4f * u), style = Stroke(1.4f * u)); line(5.8f, 3.4f, 8.8f, 7.6f); line(18.2f, 3.4f, 15.2f, 7.6f); line(5.8f, 20.6f, 8.8f, 16.4f); line(18.2f, 20.6f, 15.2f, 16.4f) }
        Glyph.ROOM -> { val p = Path().apply { moveTo(3 * u, 8 * u); lineTo(12 * u, 3 * u); lineTo(21 * u, 8 * u); lineTo(21 * u, 17 * u); lineTo(12 * u, 21.5f * u); lineTo(3 * u, 17 * u); close() }; drawPath(p, tint, style = s); drawCircle(tint, 2.6f * u, o(12f, 12.4f), style = s) }
        Glyph.FEED -> { drawCircle(tint, 3.4f * u, o(17f, 7f), style = s); val p = Path().apply { moveTo(13.4f * u, 8.6f * u); cubicTo(8 * u, 11 * u, 5 * u, 14 * u, 3.5f * u, 20.5f * u) }; drawPath(p, tint, style = s); val q = Path().apply { moveTo(15 * u, 10.8f * u); cubicTo(11 * u, 13 * u, 8 * u, 16 * u, 7.4f * u, 20.8f * u) }; drawPath(q, tint, style = s) }
        Glyph.FALL -> { drawOval(tint, o(2f, 14.5f), Size(20 * u, 6.5f * u), style = s); line(12f, 2.5f, 12f, 15.5f); line(12f, 16f, 8.4f, 12.4f); line(12f, 16f, 15.6f, 12.4f) }
        Glyph.TUNE -> { line(4f, 7f, 20f, 7f); line(4f, 17f, 20f, 17f); drawCircle(Color.Black, 2.9f * u, o(9f, 7f)); drawCircle(tint, 2.6f * u, o(9f, 7f), style = s); drawCircle(Color.Black, 2.9f * u, o(15f, 17f)); drawCircle(tint, 2.6f * u, o(15f, 17f), style = s) }
        Glyph.LABELS -> { hole(9f); drawCircle(tint, 1.25f * u, o(12f, 7.8f)); line(12f, 11.6f, 12f, 16.6f) }
        Glyph.CLOSE -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
        Glyph.HOME -> { hole(9f); line(8f, 12f, 16f, 12f); line(8f, 12f, 11.4f, 8.6f); line(8f, 12f, 11.4f, 15.4f) }
        Glyph.HOVER -> { drawOval(tint, o(2f, 15f), Size(20 * u, 6.2f * u), style = s); drawCircle(tint, 5.2f * u, o(12f, 7.4f), style = s); line(12f, 7.4f, 12f, 4.8f); line(12f, 7.4f, 14f, 8.6f) }
        Glyph.CRASH -> { drawCircle(tint, 3.6f * u, o(7.4f, 14.6f), style = s); drawCircle(tint, 2.6f * u, o(17.4f, 8.4f), style = s); drawArc(tint, 188f, 74f, false, o(2.4f, 2.4f), Size(19.2f * u, 19.2f * u), style = s); drawArc(tint, 8f, 74f, false, o(2.4f, 2.4f), Size(19.2f * u, 19.2f * u), style = s) }
        Glyph.BURN -> { val p = Path().apply { moveTo(12 * u, 2.6f * u); cubicTo(13 * u, 7 * u, 18.6f * u, 9.4f * u, 18.6f * u, 14.6f * u); cubicTo(18.6f * u, 18.6f * u, 15.6f * u, 21.4f * u, 12 * u, 21.4f * u); cubicTo(8.4f * u, 21.4f * u, 5.4f * u, 18.6f * u, 5.4f * u, 14.6f * u); cubicTo(5.4f * u, 12 * u, 7 * u, 10.6f * u, 8.2f * u, 8.8f * u); cubicTo(9 * u, 10.4f * u, 9.8f * u, 11 * u, 10.6f * u, 11.2f * u); cubicTo(11.8f * u, 8.4f * u, 11.8f * u, 5.6f * u, 12 * u, 2.6f * u); close() }; drawPath(p, tint, style = s) }
        Glyph.AROUND -> { drawArc(tint, -200f, 250f, false, o(3.4f, 4.4f), Size(17.2f * u, 15.2f * u), style = s); line(17.6f, 17.9f, 18.2f, 13.2f); line(17.6f, 17.9f, 13.2f, 16.6f) }
        Glyph.SINK -> { line(5f, 20.5f, 19f, 20.5f); line(12f, 3f, 12f, 15.6f); line(12f, 16f, 7f, 11f); line(12f, 16f, 17f, 11f) }
        Glyph.RISE -> { line(5f, 20.5f, 19f, 20.5f); line(12f, 3.8f, 12f, 16f); line(12f, 3.4f, 7f, 8.4f); line(12f, 3.4f, 17f, 8.4f) }
        Glyph.AGAIN -> { drawOval(tint, o(2f, 13.6f), Size(20 * u, 7.4f * u), style = s); drawOval(tint, o(7.4f, 15.6f), Size(9.2f * u, 3.4f * u), style = Stroke(1.4f * u)); line(12f, 2.4f, 12f, 10.2f); line(12f, 10.6f, 8.8f, 7.4f); line(12f, 10.6f, 15.2f, 7.4f) }
        Glyph.DOOR -> { drawCircle(tint, 8.6f * u, o(12f, 12f), style = s); drawOval(tint, o(5.6f, 10.6f), Size(12.8f * u, 2.8f * u), style = Stroke(1.4f * u)); drawCircle(tint, 1.9f * u, o(9.6f, 7.6f), style = Stroke(1.5f * u)); line(8.4f, 15.6f, 15.6f, 15.6f); line(10.4f, 18f, 13.6f, 18f) }
        Glyph.FILM -> { hole(9f); drawCircle(Color(0xFFFF5A4A), 4.6f * u, o(12f, 12f)) }
        Glyph.STOP -> { hole(9f); drawRoundRect(Color(0xFFFF5A4A), o(8.2f, 8.2f), Size(7.6f * u, 7.6f * u), CornerRadius(1.6f * u)) }
        Glyph.PLAY -> { val p = Path().apply { moveTo(7 * u, 4 * u); lineTo(19.5f * u, 12 * u); lineTo(7 * u, 20 * u); close() }; drawPath(p, tint, style = s) }
        Glyph.SHARE -> { drawCircle(tint, 2.7f * u, o(6f, 12f), style = s); drawCircle(tint, 2.7f * u, o(17.6f, 5.6f), style = s); drawCircle(tint, 2.7f * u, o(17.6f, 18.4f), style = s); line(8.5f, 10.7f, 15.2f, 6.9f); line(8.5f, 13.3f, 15.2f, 17.1f) }
        Glyph.DEEP -> { drawCircle(tint, 8.6f * u, o(12f, 12f), style = Stroke(1.1f * u)); drawCircle(Color.Black, 6.2f * u, o(12f, 12f)); drawCircle(tint, 1.1f * u, o(12f, 12f)) }
        Glyph.EAT -> { val p = Path().apply { moveTo(20.5f * u, 9 * u); cubicTo(19 * u, 4.8f * u, 15.4f * u, 2.8f * u, 12 * u, 2.8f * u); cubicTo(6.8f * u, 2.8f * u, 2.8f * u, 7 * u, 2.8f * u, 12 * u); cubicTo(2.8f * u, 17 * u, 6.8f * u, 21.2f * u, 12 * u, 21.2f * u); cubicTo(15.4f * u, 21.2f * u, 19 * u, 19.2f * u, 20.5f * u, 15 * u); lineTo(12 * u, 12 * u); close() }; drawPath(p, tint, style = s) }
    }
}
