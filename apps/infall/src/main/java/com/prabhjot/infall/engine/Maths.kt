package com.prabhjot.infall.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = V3(x * k, y * k, z * k)
    operator fun div(k: Double) = V3(x / k, y / k, z / k)
    operator fun unaryMinus() = V3(-x, -y, -z)
    infix fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val len get() = sqrt(this dot this)
    fun unit(): V3 { val l = len; return if (l > 1e-12) this / l else V3(0.0, 0.0, 1.0) }
    companion object { val ZERO = V3(0.0, 0.0, 0.0); val X = V3(1.0, 0.0, 0.0); val Y = V3(0.0, 1.0, 0.0); val Z = V3(0.0, 0.0, 1.0) }
}

/** 3x3 matrix given by its columns. */
data class M3(val a: V3, val b: V3, val c: V3) {
    operator fun times(v: V3) = a * v.x + b * v.y + c * v.z
    operator fun times(m: M3) = M3(this * m.a, this * m.b, this * m.c)
    fun t() = M3(V3(a.x, b.x, c.x), V3(a.y, b.y, c.y), V3(a.z, b.z, c.z))
    fun inv(): M3 {
        val r0 = b cross c; val r1 = c cross a; val r2 = a cross b
        val d = 1.0 / (a dot r0)
        return M3(r0 * d, r1 * d, r2 * d).t()
    }
    /** Column-major floats for GL. */
    fun gl() = floatArrayOf(a.x.toFloat(), a.y.toFloat(), a.z.toFloat(), b.x.toFloat(), b.y.toFloat(), b.z.toFloat(), c.x.toFloat(), c.y.toFloat(), c.z.toFloat())
    /** Removes the drift that repeated rotation builds up. */
    fun ortho(): M3 { val x = a.unit(); val y = (b - x * (x dot b)).unit(); return M3(x, y, x cross y) }
    companion object {
        val I = M3(V3.X, V3.Y, V3.Z)
        fun rot(axis: V3, t: Double): M3 {
            val u = axis.unit(); val c = cos(t); val s = sin(t); val k = 1 - c
            return M3(
                V3(c + u.x * u.x * k, u.y * u.x * k + u.z * s, u.z * u.x * k - u.y * s),
                V3(u.x * u.y * k - u.z * s, c + u.y * u.y * k, u.z * u.y * k + u.x * s),
                V3(u.x * u.z * k + u.y * s, u.y * u.z * k - u.x * s, c + u.z * u.z * k),
            )
        }
    }
}

fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
fun clamp01(x: Double) = x.coerceIn(0.0, 1.0)
fun smooth(a: Double, b: Double, x: Double): Double { val t = clamp01((x - a) / (b - a)); return t * t * (3 - 2 * t) }
/** Frame-rate independent smoothing factor. */
fun ease(rate: Double, dt: Double) = 1 - exp(-rate * dt)

/** Facts about a hole of mass 1 and spin a. */
object Kerr {
    fun horizon(a: Double) = 1 + sqrt(max(1 - a * a, 0.0))
    fun inner(a: Double) = 1 - sqrt(max(1 - a * a, 0.0))
    fun isco(a: Double): Double {
        val z1 = 1 + (1 - a * a).pow(1.0 / 3) * ((1 + a).pow(1.0 / 3) + (1 - a).pow(1.0 / 3))
        val z2 = sqrt(3 * a * a + z1 * z1)
        return 3 + z2 - sqrt((3 - z1) * (3 + z1 + 2 * z2))
    }
    /** Energy, angular momentum and angular speed of gas on the innermost stable orbit. */
    fun iscoOrbit(a: Double): V3 {
        val r = isco(a); val s = sqrt(r); val q = sqrt(1 - 3 / r + 2 * a / (r * s))
        return V3((1 - 2 / r + a / (r * s)) / q, s * (1 - 2 * a / (r * s) + a * a / (r * r)) / q, 1 / (r * s + a))
    }
    fun orbitSpeed(r: Double, a: Double) = 1 / (r * sqrt(r) + a)
}

/**
 * The eye: where it is in the hole's axes (units of its mass) and what each pixel looks at.
 * [sheet] = -1 is the far side of the ring, where the radius counts down below zero.
 */
class Eye {
    var pos = V3(0.0, -46.0, 12.0)
    var sheet = 1
    var ray0 = V3.X; var rayX = V3.Y; var rayY = V3.Z
    var right = V3.X; var up = V3.Z; var fwd = V3.Y
    var projX = 1.0; var projY = 1.0; var offX = 0.0; var offY = 0.0
    /** 0 = freely falling frame, 1 = hovering frame. */
    var frame = 1
    var beta = V3.ZERO

    var r = 46.0; var mu = 0.0; var phi = 0.0
    var er = V3.X; var eth = V3.Y; var eph = V3.Z

    fun local(a: Double) {
        val r2 = pos dot pos; val b = r2 - a * a
        r = sheet * max(sqrt((b + sqrt(b * b + 4 * a * a * pos.z * pos.z)) / 2), 1e-3)
        mu = (pos.z / r).coerceIn(-0.99999, 0.99999)
        phi = atan2(pos.y, pos.x)
        val s = sqrt(1 - mu * mu); val ra = sqrt(r * r + a * a); val cp = cos(phi); val sp = sin(phi)
        er = V3(r / ra * s * cp, r / ra * s * sp, mu).unit()
        eth = V3(ra * mu * cp, ra * mu * sp, -r * s).unit()
        eph = V3(-sp, cp, 0.0)
    }

    /** Symmetric camera looking along [f]. [tanY] = tangent of half the vertical view angle. */
    fun look(f: V3, upHint: V3, tanY: Double, aspect: Double) {
        fwd = f.unit(); right = (fwd cross upHint).unit(); up = right cross fwd
        val tx = tanY * aspect
        ray0 = fwd - right * tx - up * tanY
        rayX = right * (2 * tx); rayY = up * (2 * tanY)
        projX = 1 / tx; projY = 1 / tanY; offX = 0.0; offY = 0.0
    }

    /** Angle covered by one pixel of a picture [h] pixels tall. */
    fun pixelAngle(h: Int): Double { val c = ray0 + rayX * 0.5 + rayY * 0.5; return rayY.len / h / c.len }

    fun copyFrom(o: Eye) {
        pos = o.pos; sheet = o.sheet; ray0 = o.ray0; rayX = o.rayX; rayY = o.rayY; right = o.right; up = o.up; fwd = o.fwd
        projX = o.projX; projY = o.projY; offX = o.offX; offY = o.offY; frame = o.frame; beta = o.beta
        r = o.r; mu = o.mu; phi = o.phi; er = o.er; eth = o.eth; eph = o.eph
    }

    /** Screen position (0..1, y up) of a direction, or null when it's behind the eye. */
    fun project(d: V3): Pair<Double, Double>? {
        val z = d dot fwd; if (z < 1e-3) return null
        return Pair(((d dot right) / z * projX + offX) * 0.5 + 0.5, ((d dot up) / z * projY + offY) * 0.5 + 0.5)
    }
}

fun angleBetween(a: V3, b: V3) = acos(((a dot b) / (a.len * b.len)).coerceIn(-1.0, 1.0))
fun wrapPi(x: Double): Double { var y = x; while (y > Math.PI) y -= 2 * Math.PI; while (y < -Math.PI) y += 2 * Math.PI; return y }
fun near(a: Double, b: Double, e: Double = 1e-4) = abs(a - b) < e

/** Past this the hole is smaller than a pixel, and single precision would start to tear the sky. */
const val FAR_OUT = 5000.0
