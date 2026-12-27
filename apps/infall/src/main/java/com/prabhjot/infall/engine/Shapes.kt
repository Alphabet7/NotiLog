package com.prabhjot.infall.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Everything you can throw in. [size] is its radius in units of the hole's mass, [tide] the distance where it starts to tear. */
enum class Morsel(val title: String, val size: Double, val tide: Double, val mass: Float, val spin: Double, val many: String) {
    STAR("Star", 2.7, 14.0, 1.0f, 0.02, "stars"),
    RINGED("Ringed giant", 2.5, 12.0, 0.7f, 0.03, "ringed giants"),
    OCEAN("Ocean world", 1.7, 10.5, 0.5f, 0.04, "ocean worlds"),
    COMET("Comet", 1.3, 13.0, 0.35f, 0.05, "comets"),
    TRUCK("RC truck", 2.0, 8.5, 0.4f, 0.09, "RC trucks"),
    EBIKE("E-bike", 2.0, 8.5, 0.4f, 0.08, "e-bikes"),
    DUCK("Rubber duck", 1.6, 9.0, 0.35f, 0.07, "rubber ducks"),
    MUG("Coffee mug", 1.5, 9.0, 0.35f, 0.08, "coffee mugs"),
}

/** A solid drawn as [COUNT] points on its surface: position + strength, colour + own light, normal + dot size. */
class Cloud(val shape: FloatArray, val skin: ByteArray, val norm: ByteArray)

object Shapes {
    const val COUNT = 256 * 64

    private class Prim(val area: Double, val dot: Double, val pick: (Random) -> Pair<V3, V3>, val paint: (V3, V3, Random) -> FloatArray)

    private fun rgb(hex: Int, glow: Float = 0f) = floatArrayOf((hex shr 16 and 255) / 255f, (hex shr 8 and 255) / 255f, (hex and 255) / 255f, glow)
    private fun mix(a: FloatArray, b: FloatArray, t: Double) = FloatArray(4) { (a[it] + (b[it] - a[it]) * t.coerceIn(0.0, 1.0)).toFloat() }
    private fun shade(a: FloatArray, k: Double) = floatArrayOf((a[0] * k).toFloat().coerceIn(0f, 1f), (a[1] * k).toFloat().coerceIn(0f, 1f), (a[2] * k).toFloat().coerceIn(0f, 1f), a[3])

    // small value noise for clouds, continents and craters
    private fun h(x: Int, y: Int, z: Int): Double { var n = x * 374761393 + y * 668265263 + z * 1103515245; n = (n xor (n ushr 13)) * 1274126177; return ((n xor (n ushr 16)) and 0xffff) / 65535.0 }
    private fun noise(p: V3): Double {
        val xi = floor(p.x).toInt(); val yi = floor(p.y).toInt(); val zi = floor(p.z).toInt()
        fun s(t: Double) = t * t * (3 - 2 * t)
        val fx = s(p.x - xi); val fy = s(p.y - yi); val fz = s(p.z - zi)
        fun e(dx: Int, dy: Int, dz: Int) = h(xi + dx, yi + dy, zi + dz)
        return lerp(lerp(lerp(e(0, 0, 0), e(1, 0, 0), fx), lerp(e(0, 1, 0), e(1, 1, 0), fx), fy), lerp(lerp(e(0, 0, 1), e(1, 0, 1), fx), lerp(e(0, 1, 1), e(1, 1, 1), fx), fy), fz)
    }
    private fun fbm(p: V3, o: Int = 5): Double { var a = 0.5; var r = 0.0; var q = p; repeat(o) { r += a * noise(q); q = q * 2.03 + V3(1.7, 9.2, 3.1); a *= 0.5 }; return r }

    private fun ball(r: Random): V3 { val z = r.nextDouble(-1.0, 1.0); val t = r.nextDouble(2 * PI); val s = sqrt(1 - z * z); return V3(s * cos(t), s * sin(t), z) }

    private fun ellipsoid(c: V3, s: V3, dot: Double = 1.0, paint: (V3, V3, Random) -> FloatArray): Prim {
        val m = (s.x * s.y + s.y * s.z + s.x * s.z) / 3
        return Prim(4 * PI * m, dot, { r -> val n = ball(r); Pair(c + V3(n.x * s.x, n.y * s.y, n.z * s.z), V3(n.x / s.x, n.y / s.y, n.z / s.z).unit()) }, paint)
    }
    private fun box(c: V3, s: V3, dot: Double = 1.0, turn: M3 = M3.I, paint: (V3, V3, Random) -> FloatArray): Prim {
        val ax = 4 * s.y * s.z; val ay = 4 * s.x * s.z; val az = 4 * s.x * s.y
        return Prim(2 * (ax + ay + az), dot, { r ->
            val k = r.nextDouble(ax + ay + az); val g = if (r.nextBoolean()) 1.0 else -1.0
            val u = r.nextDouble(-1.0, 1.0); val v = r.nextDouble(-1.0, 1.0)
            val (p, n) = when {
                k < ax -> V3(g * s.x, u * s.y, v * s.z) to V3(g, 0.0, 0.0)
                k < ax + ay -> V3(u * s.x, g * s.y, v * s.z) to V3(0.0, g, 0.0)
                else -> V3(u * s.x, v * s.y, g * s.z) to V3(0.0, 0.0, g)
            }
            Pair(c + turn * p, turn * n)
        }, paint)
    }
    /** Cone, cylinder or tapered tube from [a] to [b], with end caps. */
    private fun tube(a: V3, b: V3, ra: Double, rb: Double = ra, dot: Double = 1.0, caps: Boolean = true, paint: (V3, V3, Random) -> FloatArray): Prim {
        val ax = (b - a); val l = ax.len; val w = ax.unit(); val u = (if (abs(w.z) < 0.9) w cross V3.Z else w cross V3.X).unit(); val v = w cross u
        val side = PI * (ra + rb) * l; val capA = if (caps) PI * ra * ra else 0.0; val capB = if (caps) PI * rb * rb else 0.0
        return Prim(side + capA + capB, dot, { r ->
            val t = r.nextDouble(2 * PI); val d = u * cos(t) + v * sin(t); val k = r.nextDouble(side + capA + capB)
            when {
                k < side -> { val s = r.nextDouble(); Pair(a + ax * s + d * lerp(ra, rb, s), (d + w * ((ra - rb) / l)).unit()) }
                k < side + capA -> Pair(a + d * (ra * sqrt(r.nextDouble())), -w)
                else -> Pair(b + d * (rb * sqrt(r.nextDouble())), w)
            }
        }, paint)
    }
    private fun torus(c: V3, axis: V3, big: Double, small: Double, dot: Double = 1.0, arc: Double = 2 * PI, start: Double = 0.0, paint: (V3, V3, Random) -> FloatArray): Prim {
        val w = axis.unit(); val u = (if (abs(w.z) < 0.9) w cross V3.Z else w cross V3.X).unit(); val v = w cross u
        return Prim(2 * PI * small * big * arc, dot, { r ->
            val t = start + r.nextDouble(arc); val q = r.nextDouble(2 * PI); val d = u * cos(t) + v * sin(t); val n = d * cos(q) + w * sin(q)
            Pair(c + d * big + n * small, n)
        }, paint)
    }
    private fun ring(c: V3, axis: V3, r0: Double, r1: Double, dot: Double, paint: (V3, V3, Random) -> FloatArray): Prim {
        val w = axis.unit(); val u = (if (abs(w.z) < 0.9) w cross V3.Z else w cross V3.X).unit(); val v = w cross u
        return Prim(2 * PI * (r1 * r1 - r0 * r0), dot, { r -> val t = r.nextDouble(2 * PI); val q = sqrt(r.nextDouble(r0 * r0, r1 * r1)); Pair(c + (u * cos(t) + v * sin(t)) * q, if (r.nextBoolean()) w else -w) }, paint)
    }
    private fun flat(hex: Int, glow: Float = 0f): (V3, V3, Random) -> FloatArray { val c = rgb(hex, glow); return { _, _, r -> shade(c, 0.92 + 0.16 * r.nextDouble()) } }

    private fun wheel(c: V3, r: Double, w: Double, tyre: Int, rim: Int, lugs: Int): List<Prim> {
        val a = V3(0.0, w, 0.0)
        return listOf(
            tube(c - a, c + a, r, dot = 1.0, caps = false) { p, _, rnd -> val t = kotlin.math.atan2(p.z - c.z, p.x - c.x) * lugs / (2 * PI) + (p.y - c.y) / w * 0.35; shade(rgb(tyre), if (t - floor(t) < 0.42) 0.55 else 1.15 + 0.2 * rnd.nextDouble()) },
            ring(c + a, V3.Y, r * 0.56, r, 1.0, flat(tyre)), ring(c - a, V3.Y, r * 0.56, r, 1.0, flat(tyre)),
            ring(c + a * 0.7, V3.Y, 0.0, r * 0.56, 0.8) { p, _, _ -> val t = kotlin.math.atan2(p.z - c.z, p.x - c.x) * 6 / (2 * PI); shade(rgb(rim), if (t - floor(t) < 0.5) 1.0 else 0.35) },
            ring(c - a * 0.7, V3.Y, 0.0, r * 0.56, 0.8) { p, _, _ -> val t = kotlin.math.atan2(p.z - c.z, p.x - c.x) * 6 / (2 * PI); shade(rgb(rim), if (t - floor(t) < 0.5) 1.0 else 0.35) },
        )
    }

    private fun parts(m: Morsel): List<Prim> = when (m) {
        Morsel.STAR -> listOf(
            ellipsoid(V3.ZERO, V3(1.0, 1.0, 1.0)) { p, _, _ ->
                val g = fbm(p * 5.0 + V3(3.0, 1.0, 7.0)); val spot = smooth(0.62, 0.72, fbm(p * 2.2 + V3(9.0, 4.0, 1.0)))
                shade(mix(mix(rgb(0xFF9A2E, 1f), rgb(0xFFF0B8, 1f), (g - 0.3) * 2.6), rgb(0xB0400A, 1f), spot * 0.8), 0.9)
            },
        )
        Morsel.RINGED -> {
            val axis = V3(0.25, 0.1, 1.0).unit()
            listOf(
                ellipsoid(V3.ZERO, V3(0.52, 0.52, 0.48)) { p, _, r ->
                    val l = (p dot axis) / 0.5; val w = fbm(p * 5.0) - 0.45
                    val b = 0.5 + 0.5 * sin(l * 17 + w * 2.5) * 0.7 + 0.3 * sin(l * 41 + w * 4)
                    shade(mix(rgb(0xB98A5A), rgb(0xF3DFB6), b), 0.95 + 0.1 * r.nextDouble())
                },
                ring(V3.ZERO, axis, 0.64, 1.0, 0.62) { p, _, r ->
                    val q = p.len; val b = noise(V3(q * 60, 1.0, 2.0)) * 0.6 + noise(V3(q * 21, 5.0, 2.0)) * 0.6
                    shade(mix(rgb(0x6E5E4C), rgb(0xF0E2C8), b), if (q in 0.845..0.87) 0.12 else 0.9 + 0.2 * r.nextDouble())
                },
            )
        }
        Morsel.OCEAN -> listOf(
            ellipsoid(V3.ZERO, V3(1.0, 1.0, 1.0)) { p, _, _ ->
                val land = fbm(p * 2.1 + V3(4.2, 7.7, 1.3), 6); val cloud = fbm(p * 3.4 + V3(11.0, 2.0, 5.0), 6); val lat = abs(p.z)
                var c = if (land > 0.5) mix(rgb(0x3F7A3A), rgb(0xB59A62), (land - 0.5) * 8 + 0.35 * (1 - lat)) else mix(rgb(0x0B2E6B), rgb(0x1E7FB8), (land - 0.3) * 5)
                if (lat > 0.86 + 0.1 * (cloud - 0.5)) c = rgb(0xF4FAFF)
                mix(c, rgb(0xFFFFFF), smooth(0.50, 0.64, cloud) * 0.92)
            },
        )
        Morsel.COMET -> listOf(
            ellipsoid(V3.ZERO, V3(0.62, 0.42, 0.40)) { p, _, _ -> val n = fbm(p * 7.0); shade(mix(rgb(0x4A5560), rgb(0xDDF2FF), smooth(0.45, 0.62, n)), 0.7 + 0.5 * n) },
            ellipsoid(V3(0.42, 0.1, 0.06), V3(0.34, 0.30, 0.30)) { p, _, _ -> val n = fbm(p * 8.0 + V3(3.0, 3.0, 3.0)); shade(mix(rgb(0x55606A), rgb(0xE6F7FF), smooth(0.45, 0.6, n)), 0.7 + 0.5 * n) },
            Prim(2.2, 0.4, { r -> val d = ball(r); Pair(d * (0.45 + 0.55 * r.nextDouble().pow(1.6)), d) }) { _, _, _ -> rgb(0x8FD8FF, 0.16f) },
        )
        Morsel.TRUCK -> {
            val body = 0xD8262B; val dark = 0x17191D; val glass = 0x0F2A3C
            fun paint(p: V3, n: V3, r: Random): FloatArray {
                val stripe = abs(p.y) < 0.07 || (abs(n.y) > 0.7 && p.z in 0.13..0.19)
                return shade(if (stripe) rgb(0xF6F2E8) else rgb(body), 0.92 + 0.16 * r.nextDouble())
            }
            listOf(
                box(V3(0.05, 0.0, -0.02), V3(0.62, 0.17, 0.045), 0.9, paint = flat(dark)),
                box(V3(0.50, 0.0, 0.14), V3(0.24, 0.23, 0.085), 1.0, M3.rot(V3.Y, 0.10), ::paint),
                box(V3(0.12, 0.0, 0.25), V3(0.20, 0.21, 0.15), 1.0) { p, n, r -> if (p.z > 0.19 && p.z < 0.36 && (abs(n.x) > 0.5 || abs(n.y) > 0.5)) rgb(glass) else paint(p, n, r) },
                box(V3(-0.38, 0.0, 0.14), V3(0.32, 0.23, 0.085), 1.0, paint = ::paint),
                box(V3(-0.70, 0.0, 0.44), V3(0.10, 0.27, 0.012), 0.8, M3.rot(V3.Y, -0.25), flat(0x222428)),
                tube(V3(-0.62, 0.15, 0.2), V3(-0.70, 0.15, 0.44), 0.014, paint = flat(dark)), tube(V3(-0.62, -0.15, 0.2), V3(-0.70, -0.15, 0.44), 0.014, paint = flat(dark)),
                box(V3(0.80, 0.0, -0.03), V3(0.03, 0.24, 0.05), 0.8, paint = flat(dark)),
                tube(V3(0.735, 0.13, 0.15), V3(0.752, 0.13, 0.15), 0.035, paint = flat(0xFFF6D8, 0.8f)), tube(V3(0.735, -0.13, 0.15), V3(0.752, -0.13, 0.15), 0.035, paint = flat(0xFFF6D8, 0.8f)),
                tube(V3(-0.2, 0.05, 0.2), V3(-0.25, 0.05, 0.62), 0.007, paint = flat(0x9AA0A6)),
            ) + listOf(1.0, -1.0).flatMap { s ->
                listOf(0.50, -0.46).flatMap { x ->
                    wheel(V3(x, 0.40 * s, -0.12), 0.27, 0.11, 0x25272B, 0xC9D2DA, 18) +
                        tube(V3(x, 0.14 * s, 0.0), V3(x, 0.34 * s, -0.11), 0.022, paint = flat(0x8D949B)) + tube(V3(x - 0.06, 0.12 * s, 0.14), V3(x - 0.02, 0.27 * s, -0.08), 0.028, paint = flat(0xE8B21E))
                }
            }
        }
        Morsel.EBIKE -> {
            val fr = 0x24282E; val acc = 0xFF6A1A
            val bb = V3(-0.05, 0.0, -0.16); val seat = V3(-0.26, 0.0, 0.34); val head = V3(0.44, 0.0, 0.30); val rear = V3(-0.58, 0.0, -0.14); val front = V3(0.68, 0.0, -0.14)
            listOf(
                torus(rear, V3.Y, 0.33, 0.036, 1.0, paint = flat(0x1B1C1F)), torus(front, V3.Y, 0.33, 0.036, 1.0, paint = flat(0x1B1C1F)),
                torus(rear, V3.Y, 0.29, 0.010, 0.6, paint = flat(0xB8C0C8)), torus(front, V3.Y, 0.29, 0.010, 0.6, paint = flat(0xB8C0C8)),
                tube(bb, head - V3(0.0, 0.0, 0.05), 0.052, 0.044, paint = flat(fr)), tube(bb, seat, 0.032, paint = flat(fr)), tube(seat - V3(0.0, 0.0, 0.10), head, 0.034, paint = flat(acc)),
                box(V3(0.16, 0.0, 0.03), V3(0.19, 0.05, 0.055), 1.0, M3.rot(V3.Y, -0.74), flat(0x0E1013)),
                tube(bb - V3(0.0, 0.075, 0.0), bb + V3(0.0, 0.075, 0.0), 0.10, paint = flat(0x3A3F46)), torus(bb + V3(0.0, 0.085, 0.0), V3.Y, 0.095, 0.010, 0.7, paint = flat(acc)),
                tube(head + V3(-0.03, 0.0, 0.10), front, 0.022, paint = flat(0x8E969E)), tube(front + V3(0.0, 0.055, 0.0), head + V3(0.02, 0.055, -0.02), 0.022, paint = flat(0x33373D)), tube(front - V3(0.0, 0.055, 0.0), head + V3(0.02, -0.055, -0.02), 0.022, paint = flat(0x33373D)),
                tube(head + V3(-0.05, -0.27, 0.16), head + V3(-0.05, 0.27, 0.16), 0.015, paint = flat(0x15171A)), tube(head + V3(-0.03, 0.0, 0.05), head + V3(-0.05, 0.0, 0.16), 0.022, paint = flat(0x15171A)),
                ellipsoid(V3(-0.29, 0.0, 0.43), V3(0.13, 0.055, 0.028), paint = flat(0x111214)), tube(seat, V3(-0.29, 0.0, 0.42), 0.017, paint = flat(0xA9B0B7)),
                box(head + V3(0.045, 0.0, 0.09), V3(0.02, 0.04, 0.03), 0.8, paint = flat(0xF4FAFF, 0.9f)),
                tube(bb + V3(0.0, 0.10, 0.0), bb + V3(0.12, 0.11, -0.10), 0.012, paint = flat(0xB8C0C8)), tube(bb - V3(0.0, 0.10, 0.0), bb + V3(-0.12, -0.11, 0.10), 0.012, paint = flat(0xB8C0C8)),
            ) + listOf(1.0, -1.0).flatMap { s -> listOf(tube(rear + V3(0.0, 0.05 * s, 0.0), bb + V3(0.0, 0.04 * s, 0.0), 0.019, paint = flat(fr)), tube(rear + V3(0.0, 0.05 * s, 0.0), seat + V3(0.02, 0.03 * s, -0.06), 0.015, paint = flat(fr))) } +
                (0 until 14).flatMap { k -> val t = k * PI / 7; val d = V3(cos(t), 0.0, sin(t)) * 0.29; listOf(tube(rear, rear + d, 0.004, dot = 0.4, paint = flat(0xC8D0D8)), tube(front, front + d, 0.004, dot = 0.4, paint = flat(0xC8D0D8))) }
        }
        Morsel.DUCK -> {
            val y = 0xFFD21F
            listOf(
                ellipsoid(V3(-0.08, 0.0, -0.22), V3(0.66, 0.50, 0.40), paint = flat(y)), ellipsoid(V3(0.30, 0.0, 0.34), V3(0.34, 0.32, 0.33), paint = flat(y)),
                ellipsoid(V3(-0.66, 0.0, 0.02), V3(0.20, 0.20, 0.13), paint = flat(y)),
                ellipsoid(V3(-0.12, 0.44, -0.12), V3(0.34, 0.11, 0.22), paint = flat(0xF5BF10)), ellipsoid(V3(-0.12, -0.44, -0.12), V3(0.34, 0.11, 0.22), paint = flat(0xF5BF10)),
                ellipsoid(V3(0.68, 0.0, 0.29), V3(0.17, 0.16, 0.055), paint = flat(0xF2711C)), ellipsoid(V3(0.66, 0.0, 0.24), V3(0.13, 0.13, 0.04), paint = flat(0xD95B10)),
                ellipsoid(V3(0.53, 0.19, 0.44), V3(0.055, 0.045, 0.065), 0.9, flat(0x0B0B0C)), ellipsoid(V3(0.53, -0.19, 0.44), V3(0.055, 0.045, 0.065), 0.9, flat(0x0B0B0C)),
                ellipsoid(V3(0.575, 0.205, 0.465), V3(0.014, 0.014, 0.018), 0.4, flat(0xFFFFFF, 0.4f)), ellipsoid(V3(0.575, -0.205, 0.465), V3(0.014, 0.014, 0.018), 0.4, flat(0xFFFFFF, 0.4f)),
            )
        }
        Morsel.MUG -> {
            fun glaze(p: V3, n: V3, r: Random): FloatArray { val band = p.z in -0.12..0.22; val t = kotlin.math.atan2(p.y, p.x) * 5 / PI; val zig = band && abs(p.z - 0.05 - 0.10 * (abs(t - floor(t) - 0.5) * 4 - 1)) < 0.035; return shade(if (zig) rgb(0xF6EFE0) else rgb(0x1F6F78), 0.92 + 0.16 * r.nextDouble()) }
            listOf(
                tube(V3(0.0, 0.0, -0.58), V3(0.0, 0.0, 0.52), 0.46, 0.50, caps = false, paint = ::glaze), ring(V3(0.0, 0.0, -0.58), V3.Z, 0.0, 0.46, 1.0, flat(0x1F6F78)),
                Prim(2 * PI * 0.43 * 0.3, 1.0, { r -> val t = r.nextDouble(2 * PI); val d = V3(cos(t), sin(t), 0.0); Pair(d * 0.44 + V3(0.0, 0.0, r.nextDouble(0.28, 0.52)), -d) }, flat(0xF6EFE0)),
                torus(V3(0.0, 0.0, 0.52), V3.Z, 0.47, 0.03, paint = flat(0xF6EFE0)), ring(V3(0.0, 0.0, 0.34), V3.Z, 0.0, 0.44, 1.0) { p, _, _ -> shade(mix(rgb(0x3B1D0C), rgb(0xC79A63), smooth(0.44, 0.60, fbm(p * 6.0 + V3(2.0, 2.0, 2.0)))), 1.0) },
                torus(V3(0.52, 0.0, -0.02), V3.Y, 0.27, 0.055, paint = flat(0x1F6F78)),
            )
        }
    }

    private val made = HashMap<Morsel, Cloud>()

    @Synchronized
    fun cloud(m: Morsel): Cloud = made.getOrPut(m) {
        val rnd = Random(m.ordinal * 7919 + 11)
        val prims = parts(m)
        val weights = prims.map { it.area / (it.dot * it.dot) }
        val total = weights.sum()
        val shape = FloatArray(COUNT * 4); val skin = ByteArray(COUNT * 4); val norm = ByteArray(COUNT * 4)
        // dot radius so that the points just cover the surface
        val unit = sqrt(total / COUNT)
        var i = 0
        prims.forEachIndexed { k, p ->
            val n = if (k == prims.lastIndex) COUNT - i else min((weights[k] / total * COUNT).toInt().coerceAtLeast(12), COUNT - i)
            repeat(n) {
                val (x, nn) = p.pick(rnd); val c = p.paint(x, nn, rnd); val o = i * 4
                shape[o] = x.x.toFloat(); shape[o + 1] = x.y.toFloat(); shape[o + 2] = x.z.toFloat(); shape[o + 3] = rnd.nextDouble(0.2, 1.0).toFloat()
                for (q in 0..3) skin[o + q] = (c[q].coerceIn(0f, 1f) * 255f).toInt().toByte()
                skin[o + 3] = (c[3].coerceIn(0f, 1f) * 255f).toInt().toByte()
                norm[o] = ((nn.x * 0.5 + 0.5) * 255).toInt().toByte(); norm[o + 1] = ((nn.y * 0.5 + 0.5) * 255).toInt().toByte(); norm[o + 2] = ((nn.z * 0.5 + 0.5) * 255).toInt().toByte()
                norm[o + 3] = (unit * p.dot * 1.15 * 1000).toInt().coerceIn(1, 255).toByte()                // thousandths of the object's radius
                i++
            }
        }
        Cloud(shape, skin, norm)
    }

    /** A small lit picture of an object, for the tray. Returns ARGB pixels. */
    fun thumbnail(m: Morsel, n: Int): IntArray {
        val c = cloud(m); val out = IntArray(n * n); val depth = FloatArray(n * n) { -9f }
        val turn = M3.rot(V3.X, -1.15) * M3.rot(V3.Z, -0.65)
        val light = V3(-0.5, 0.65, 0.75).unit()
        for (i in 0 until COUNT) {
            val o = i * 4
            val p = turn * V3(c.shape[o].toDouble(), c.shape[o + 1].toDouble(), c.shape[o + 2].toDouble())
            val nn = turn * V3((c.norm[o].toInt() and 255) / 127.5 - 1, (c.norm[o + 1].toInt() and 255) / 127.5 - 1, (c.norm[o + 2].toInt() and 255) / 127.5 - 1)
            val glow = (c.skin[o + 3].toInt() and 255) / 255.0
            if (glow in 0.1..0.2) continue
            val lit = 0.30 + 0.95 * max(nn dot light, 0.0) + glow * 0.5
            val rad = max(((c.norm[o + 3].toInt() and 255) / 1000.0 * n * 0.45), 0.8)
            val cx = n / 2 + p.x * n * 0.46; val cy = n / 2 - p.y * n * 0.46
            for (y in (cy - rad).toInt()..(cy + rad).toInt()) for (x in (cx - rad).toInt()..(cx + rad).toInt()) {
                if (x < 0 || y < 0 || x >= n || y >= n) continue
                val k = y * n + x
                if (p.z > depth[k]) {
                    depth[k] = p.z.toFloat()
                    fun ch(q: Int): Int { val v = (c.skin[o + q].toInt() and 255) / 255.0; return ((v * lit).coerceIn(0.0, 1.0) * 255).toInt() }
                    out[k] = (255 shl 24) or (ch(0) shl 16) or (ch(1) shl 8) or ch(2)
                }
            }
        }
        return out
    }
}
