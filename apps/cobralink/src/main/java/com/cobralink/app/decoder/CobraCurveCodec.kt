package com.cobralink.app.decoder

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Exact Cobra 5HV (MA=2, T=535 dynamicCurve16b, throttleMemSize=1536B) curve specification
 * verified directly against Castle Link 2 Blutter ARM64 (`dynamicCurve.dart:4907-6015` & `SetV2Data.json` G5645):
 * - Total curve memory: 1536 bytes = 3 curves × 512 bytes
 * - Forward Throttle Curve: byte offset    0..511  (256 × uint16 LITTLE-ENDIAN, 0..65535)
 * - Brake Curve:            byte offset  512..1023 (256 × uint16 LITTLE-ENDIAN, 0..65535)
 * - Reverse Curve:          byte offset 1024..1535 (256 × uint16 LITTLE-ENDIAN, 0..65535)
 */
enum class CobraCurveKind(
    val label: String,
    val shortLabel: String,
    val byteOffset: Int
) {
    FORWARD("Forward Throttle", "Forward", 0),
    BRAKE("Brake Curve", "Brake", 512),
    REVERSE("Reverse Curve", "Reverse", 1024)
}

enum class CurveInterpolation(val label: String) {
    SMOOTH_SPLINE("Smooth"),
    LINEAR("Linear")
}

data class CurveControlPoint(
    val x: Float, // 0f..1f (input trigger %)
    val y: Float  // 0f..1f (output power %)
)

data class CurveDiffSummary(
    val kind: CobraCurveKind,
    val changedSamples: Int,
    val maxDeltaPct: Float
)

enum class CurvePreset(val label: String, val description: String) {
    LINEAR("Linear", "1:1 direct response"),
    SOFT_LAUNCH("Soft Launch", "-30% expo for smooth traction"),
    CRAWLER("Precision", "-50% expo for ultra-fine low end"),
    AGGRESSIVE("Punchy", "+25% expo for instant mid-range"),
    PROGRESSIVE_BRAKE("Prog. Brake", "Gentle initial bite, strong full brake")
}

object CobraCurveCodec {
    const val TOTAL_CURVE_BYTES = 1536
    const val CURVE_BYTES_EACH = 512
    const val SAMPLES_PER_CURVE = 256
    const val MAX_UINT16 = 65535

    fun buildDefaultLinearBytes(): ByteArray {
        val linear = IntArray(SAMPLES_PER_CURVE) { i ->
            ((i.toDouble() / (SAMPLES_PER_CURVE - 1).toDouble()) * MAX_UINT16).roundToInt().coerceIn(0, MAX_UINT16)
        }
        return encodeAllCurves(
            mapOf(
                CobraCurveKind.FORWARD to linear,
                CobraCurveKind.BRAKE to linear.copyOf(),
                CobraCurveKind.REVERSE to linear.copyOf()
            )
        )
    }

    /** Decodes 1536B curve memory into 3 × 256-sample uint16 arrays (little-endian). */
    fun decodeAllCurves(raw1536: ByteArray): Map<CobraCurveKind, IntArray> {
        require(raw1536.size >= TOTAL_CURVE_BYTES) {
            "Curve buffer must be at least $TOTAL_CURVE_BYTES bytes (got ${raw1536.size})"
        }
        return CobraCurveKind.entries.associateWith { kind ->
            val arr = IntArray(SAMPLES_PER_CURVE)
            val base = kind.byteOffset
            for (i in 0 until SAMPLES_PER_CURVE) {
                val lo = raw1536[base + i * 2].toInt() and 0xFF
                val hi = raw1536[base + i * 2 + 1].toInt() and 0xFF
                arr[i] = (hi shl 8) or lo
            }
            arr
        }
    }

    /** Non-throwing variant of [decodeAllCurves] for defensive UI/state reads. */
    fun decodeAllCurvesOrNull(raw: ByteArray?): Map<CobraCurveKind, IntArray>? {
        if (raw == null || raw.size < TOTAL_CURVE_BYTES) return null
        return runCatching { decodeAllCurves(raw) }.getOrNull()
    }

    /** Encodes 3 × 256-sample uint16 arrays into exact 1536B Cobra 5HV little-endian memory. */
    fun encodeAllCurves(curves: Map<CobraCurveKind, IntArray>): ByteArray {
        val out = ByteArray(TOTAL_CURVE_BYTES)
        for (kind in CobraCurveKind.entries) {
            val samples = curves[kind]
                ?: IntArray(SAMPLES_PER_CURVE) { i -> ((i.toDouble() / 255.0) * MAX_UINT16).roundToInt() }
            require(samples.size == SAMPLES_PER_CURVE) {
                "${kind.label} must have $SAMPLES_PER_CURVE samples (got ${samples.size})"
            }
            val base = kind.byteOffset
            for (i in 0 until SAMPLES_PER_CURVE) {
                val v = samples[i].coerceIn(0, MAX_UINT16)
                out[base + i * 2] = (v and 0xFF).toByte()
                out[base + i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
            }
        }
        return out
    }

    /** Patches a single curve (512B) inside an existing 1536B buffer, leaving the other 2 curves untouched. */
    fun patchSingleCurve(raw1536: ByteArray, kind: CobraCurveKind, samples256: IntArray): ByteArray {
        require(raw1536.size >= TOTAL_CURVE_BYTES) { "Expected $TOTAL_CURVE_BYTES bytes" }
        require(samples256.size == SAMPLES_PER_CURVE) { "Expected $SAMPLES_PER_CURVE samples" }
        val out = raw1536.copyOf()
        val base = kind.byteOffset
        for (i in 0 until SAMPLES_PER_CURVE) {
            val v = samples256[i].coerceIn(0, MAX_UINT16)
            out[base + i * 2] = (v and 0xFF).toByte()
            out[base + i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Evaluates control points into a full 256-point uint16 curve (0..65535). */
    fun evaluateControlPoints(
        controlPoints: List<CurveControlPoint>,
        interpolation: CurveInterpolation
    ): IntArray {
        val sorted = normalizeControlPoints(controlPoints)
        val out = IntArray(SAMPLES_PER_CURVE)
        if (sorted.size < 2) {
            for (i in 0 until SAMPLES_PER_CURVE) {
                out[i] = ((i / 255.0) * MAX_UINT16).roundToInt()
            }
            return out
        }

        if (interpolation == CurveInterpolation.LINEAR || sorted.size == 2) {
            for (i in 0 until SAMPLES_PER_CURVE) {
                val x = i / (SAMPLES_PER_CURVE - 1).toDouble()
                val y = evalPiecewiseLinear(sorted, x).coerceIn(0.0, 1.0)
                out[i] = (y * MAX_UINT16).roundToInt().coerceIn(0, MAX_UINT16)
            }
            return out
        }

        // Fritsch–Carlson monotone-friendly Hermite / Natural Cubic Spline (prevents wild ringing/overshoot!)
        val n = sorted.size
        val xs = DoubleArray(n) { sorted[it].x.toDouble() }
        val ys = DoubleArray(n) { sorted[it].y.toDouble() }
        val h = DoubleArray(n - 1) { max(1e-5, xs[it + 1] - xs[it]) }
        val delta = DoubleArray(n - 1) { (ys[it + 1] - ys[it]) / h[it] }
        val m = DoubleArray(n)
        m[0] = delta[0]
        m[n - 1] = delta[n - 2]
        for (k in 1 until n - 1) {
            m[k] = if (delta[k - 1] * delta[k] <= 0.0) {
                0.0
            } else {
                val w1 = 2.0 * h[k] + h[k - 1]
                val w2 = h[k] + 2.0 * h[k - 1]
                (w1 + w2) / (w1 / delta[k - 1] + w2 / delta[k])
            }
        }
        // Clamp tangents to preserve monotonicity & eliminate overshoot
        for (k in 0 until n - 1) {
            if (abs(delta[k]) < 1e-9) {
                m[k] = 0.0
                m[k + 1] = 0.0
            } else {
                val alpha = m[k] / delta[k]
                val beta = m[k + 1] / delta[k]
                val mag = alpha * alpha + beta * beta
                if (mag > 9.0) {
                    val tau = 3.0 / kotlin.math.sqrt(mag)
                    m[k] = tau * alpha * delta[k]
                    m[k + 1] = tau * beta * delta[k]
                }
            }
        }

        for (i in 0 until SAMPLES_PER_CURVE) {
            val x = i / (SAMPLES_PER_CURVE - 1).toDouble()
            var seg = n - 2
            for (k in 0 until n - 1) {
                if (x <= xs[k + 1]) {
                    seg = k
                    break
                }
            }
            val t = ((x - xs[seg]) / h[seg]).coerceIn(0.0, 1.0)
            val t2 = t * t
            val t3 = t2 * t
            val h00 = 2.0 * t3 - 3.0 * t2 + 1.0
            val h10 = t3 - 2.0 * t2 + t
            val h01 = -2.0 * t3 + 3.0 * t2
            val h11 = t3 - t2
            val y = (h00 * ys[seg] + h10 * h[seg] * m[seg] + h01 * ys[seg + 1] + h11 * h[seg] * m[seg + 1])
                .coerceIn(0.0, 1.0)
            out[i] = (y * MAX_UINT16).roundToInt().coerceIn(0, MAX_UINT16)
        }
        return out
    }

    /**
     * Simplifies a 256-sample hardware curve into 2..8 clean editable control points via
     * Ramer–Douglas–Peucker so curves read directly from Cobra 5HV are immediately editable.
     */
    fun extractControlPoints(samples256: IntArray, maxPoints: Int = 7): List<CurveControlPoint> {
        if (samples256.size != SAMPLES_PER_CURVE) {
            return listOf(CurveControlPoint(0f, 0f), CurveControlPoint(1f, 1f))
        }
        val pts = List(SAMPLES_PER_CURVE) { i ->
            CurveControlPoint(
                x = i.toFloat() / (SAMPLES_PER_CURVE - 1).toFloat(),
                y = (samples256[i].coerceIn(0, MAX_UINT16).toFloat() / MAX_UINT16.toFloat())
            )
        }
        var epsilon = 0.015f
        var simplified = rdp(pts, epsilon)
        while (simplified.size > maxPoints && epsilon < 0.25f) {
            epsilon *= 1.35f
            simplified = rdp(pts, epsilon)
        }
        return normalizeControlPoints(simplified)
    }

    /**
     * Generates a clean 5-point exponential curve for the 1-finger Expo slider:
     * expo in -0.80f..+0.80f (negative = softer low-end traction, 0 = linear, positive = punchier).
     */
    fun expoControlPoints(expo: Float): List<CurveControlPoint> {
        val e = expo.coerceIn(-0.85f, 0.85f)
        if (abs(e) < 0.02f) {
            return listOf(CurveControlPoint(0f, 0f), CurveControlPoint(1f, 1f))
        }
        val xs = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f)
        // Standard RC transmitter cubic expo blend: y = (1 - |e|)*x + |e|*x^3 for soft, inverted for punchy
        return xs.map { x ->
            val y = if (e < 0f) {
                val k = -e
                (1f - k) * x + k * (x * x * x)
            } else {
                val k = e
                val inv = 1f - x
                1f - ((1f - k) * inv + k * (inv * inv * inv))
            }
            CurveControlPoint(x, y.coerceIn(0f, 1f))
        }
    }

    fun presetControlPoints(preset: CurvePreset): List<CurveControlPoint> = when (preset) {
        CurvePreset.LINEAR -> listOf(
            CurveControlPoint(0f, 0f),
            CurveControlPoint(1f, 1f)
        )
        CurvePreset.SOFT_LAUNCH -> listOf(
            CurveControlPoint(0f, 0f),
            CurveControlPoint(0.25f, 0.14f),
            CurveControlPoint(0.50f, 0.35f),
            CurveControlPoint(0.75f, 0.65f),
            CurveControlPoint(1f, 1f)
        )
        CurvePreset.CRAWLER -> listOf(
            CurveControlPoint(0f, 0f),
            CurveControlPoint(0.25f, 0.08f),
            CurveControlPoint(0.50f, 0.24f),
            CurveControlPoint(0.75f, 0.54f),
            CurveControlPoint(1f, 1f)
        )
        CurvePreset.AGGRESSIVE -> listOf(
            CurveControlPoint(0f, 0f),
            CurveControlPoint(0.25f, 0.36f),
            CurveControlPoint(0.50f, 0.64f),
            CurveControlPoint(0.75f, 0.85f),
            CurveControlPoint(1f, 1f)
        )
        CurvePreset.PROGRESSIVE_BRAKE -> listOf(
            CurveControlPoint(0f, 0f),
            CurveControlPoint(0.25f, 0.12f),
            CurveControlPoint(0.55f, 0.36f),
            CurveControlPoint(0.82f, 0.72f),
            CurveControlPoint(1f, 1f)
        )
    }

    fun computeCurveDiffs(baseline1536: ByteArray, draft1536: ByteArray): List<CurveDiffSummary> {
        if (baseline1536.size < TOTAL_CURVE_BYTES || draft1536.size < TOTAL_CURVE_BYTES) return emptyList()
        if (baseline1536.contentEquals(draft1536)) return emptyList()
        val base = decodeAllCurves(baseline1536)
        val draft = decodeAllCurves(draft1536)
        val diffs = mutableListOf<CurveDiffSummary>()
        for (kind in CobraCurveKind.entries) {
            val b = base[kind] ?: continue
            val d = draft[kind] ?: continue
            var changed = 0
            var maxDiff = 0
            for (i in 0 until SAMPLES_PER_CURVE) {
                val delta = abs(d[i] - b[i])
                if (delta > 0) {
                    changed++
                    if (delta > maxDiff) maxDiff = delta
                }
            }
            if (changed > 0) {
                diffs.add(
                    CurveDiffSummary(
                        kind = kind,
                        changedSamples = changed,
                        maxDeltaPct = (maxDiff.toFloat() / MAX_UINT16.toFloat()) * 100f
                    )
                )
            }
        }
        return diffs
    }

    fun normalizeControlPoints(points: List<CurveControlPoint>): List<CurveControlPoint> {
        val finite = points.filter { it.x.isFinite() && it.y.isFinite() }
        if (finite.isEmpty()) return listOf(CurveControlPoint(0f, 0f), CurveControlPoint(1f, 1f))
        val clamped = finite
            .map { CurveControlPoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }
            .toMutableList()

        // Ensure endpoints exist at x=0 and x=1
        if (clamped.first().x > 0.001f) {
            clamped.add(0, CurveControlPoint(0f, 0f))
        } else {
            clamped[0] = clamped[0].copy(x = 0f)
        }
        if (clamped.last().x < 0.999f) {
            clamped.add(CurveControlPoint(1f, 1f))
        } else {
            clamped[clamped.lastIndex] = clamped.last().copy(x = 1f)
        }

        // Deduplicate points closer than 0.02 in X
        val dedup = mutableListOf<CurveControlPoint>()
        for (p in clamped) {
            if (dedup.isEmpty()) {
                dedup.add(p)
            } else if (p.x >= 0.999f) {
                if (dedup.last().x >= 0.98f && dedup.size > 1) {
                    dedup[dedup.lastIndex] = p
                } else {
                    dedup.add(p)
                }
            } else if (p.x - dedup.last().x >= 0.02f) {
                dedup.add(p)
            }
        }
        return dedup
    }

    private fun evalPiecewiseLinear(pts: List<CurveControlPoint>, x: Double): Double {
        if (x <= pts.first().x) return pts.first().y.toDouble()
        if (x >= pts.last().x) return pts.last().y.toDouble()
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            if (x <= b.x) {
                val span = max(1e-6, (b.x - a.x).toDouble())
                val t = (x - a.x) / span
                return a.y + t * (b.y - a.y)
            }
        }
        return pts.last().y.toDouble()
    }

    private fun rdp(pts: List<CurveControlPoint>, eps: Float, depth: Int = 0): List<CurveControlPoint> {
        if (pts.size <= 2 || depth > 32) return listOf(pts.first(), pts.last())
        val a = pts.first()
        val b = pts.last()
        var maxDist = -1f
        var maxIdx = -1
        for (i in 1 until pts.size - 1) {
            val d = perpendicularDistance(pts[i], a, b)
            if (d.isFinite() && d > maxDist) {
                maxDist = d
                maxIdx = i
            }
        }
        return if (maxDist > eps && maxIdx in 1 until pts.lastIndex) {
            val left = rdp(pts.subList(0, maxIdx + 1), eps, depth + 1)
            val right = rdp(pts.subList(maxIdx, pts.size), eps, depth + 1)
            left.dropLast(1) + right
        } else {
            listOf(a, b)
        }
    }

    private fun perpendicularDistance(p: CurveControlPoint, a: CurveControlPoint, b: CurveControlPoint): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val denom = kotlin.math.sqrt(dx * dx + dy * dy)
        if (denom < 1e-6f) return kotlin.math.sqrt((p.x - a.x).pow(2) + (p.y - a.y).pow(2))
        return abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / denom
    }
}
