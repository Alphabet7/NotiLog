// Two holes about to become one. Light is bent by both at once: for either hole alone this is the exact path round
// a hole that doesn't spin, together it is their sum, which is close until they touch.
// The orbit shrinks and speeds up the way Einstein's equations say it must, and the waves it throws off are drawn
// where they'd be, only enormously stronger than you could ever feel.
#include "common.glsl"
#include "kerr.glsl"
#include "lattice.glsl"
#include "pairhit.glsl"
#include "disc.glsl"
in vec2 vUv;
uniform vec3 uRay0, uRayX, uRayY, uCamPos;
uniform float uJitter;
uniform vec2 uSub;
uniform vec3 uP1, uP2, uV1, uV2;       // places and speeds of the two
uniform float uM1, uM2, uSep;          // masses, distance between them
uniform float uTau, uWave, uShear, uRing;  // time left until they touch (negative after), strength of the waves, of the one passing you, wobble after
uniform float uShock;                  // radius of the ring of light racing out through the gas afterwards
uniform vec3 uGasR;                    // outer edge of either disc, inner edge of the shared one
uniform float uGas, uTemp2;
#ifdef ROOM
uniform float uEnvR, uFloor; uniform vec3 uUpH;
#endif
#ifndef MAX_STEPS
#define MAX_STEPS 90
#endif

// phase of the orbit [tau] before contact, and of the ringing after it
float orbitPhase(float tau) { float M = uM1 + uM2, eta = uM1 * uM2 / (M * M); return tau > 0.0 ? -pow(eta * max(tau, 0.0) / (5.0 * M), 0.625) / eta : 0.265 * -tau / M; }
float strain(float tau) { float M = uM1 + uM2, eta = uM1 * uM2 / (M * M); return tau > 0.0 ? min(pow(5.0 * M / (eta * (tau + 2.5 * M)), 0.25) * 0.42, 1.0) : exp(tau / (12.0 * M)); }

vec3 bend(vec3 x, vec3 v, vec3 c, float m) {
    vec3 q = x - c;
    // the new hole rings like a struck bell: squeezed one way, then the other
    if (uRing != 0.0) { float a = atan(q.y, q.x) * 2.0 - 2.0 * orbitPhase(uTau); q *= 1.0 + uRing * cos(a) * exp(-dot(q, q) * 0.012); }
    vec3 h = cross(q, v); float r2 = dot(q, q); return -3.0 * m * dot(h, h) * q / (r2 * r2 * sqrt(r2));
}

// gas circling one hole (or both): colour and cover where the light goes through the plane
vec4 sheet(vec3 x, vec3 v, vec3 c, vec3 vc, float m, float rin, float rout, float dens, float temp, float seed) {
    vec3 q = x - c; float r = length(q.xy); if (r < rin * 0.9 || r > rout * 1.1) return vec4(0.0);
    float ph = atan(q.y, q.x), lod = clamp(log2(uPix * length(uCamPos) / r * 800.0), 0.0, 5.0);
    vec2 g = gas(max(r / m, uIsco * 1.01), ph + seed, 0.0, lod);
    float edge = smoothstep(rin * 0.95, rin * 1.25, r) * (1.0 - smoothstep(rout * 0.60, rout, r));
    vec3 u = vec3(-q.y, q.x, 0.0) / r * sqrt(m / r) * 1.0 + vc; float s = min(dot(u, u), 0.8);
    float gf = sqrt((1.0 - s) * max(1.0 - 2.0 * m / r, 0.02)) / (1.0 + dot(u, v) / length(v));       // v runs backwards, away from the eye
    float T = temp * pow(rin / r, 0.62) * mix(0.85, 1.08, g.y) * gf;
    float lum = (exp(min(25900.0 / temp, 60.0)) - 1.0) / (exp(min(25900.0 / max(T, 300.0), 60.0)) - 1.0);
    float cover = 1.0 - exp(-g.x * edge * dens * 1.6 / max(abs(v.z) / length(v), 0.12));
    return vec4(blackbodyHue(T) * beam(lum) * uGain * g.y * cover, cover);
}

vec3 look(vec2 uv) { return normalize(uRay0 + uv.x * uRayX + uv.y * uRayY); }
Ray start(vec3 dir) {
    float D = length(uCamPos); vec3 toHole = -uCamPos / D;
    // the wave going through you: stretched one way, squeezed the other, in turn
    float hs = uShear * strain(uTau + D * 0.35), ps = 2.0 * orbitPhase(uTau + D * 0.35);
    vec3 e1 = normalize(cross(vec3(0.0, 0.0, 1.0), toHole) + vec3(1e-4, 0.0, 0.0)), e2 = cross(toHole, e1);
    float a1 = dot(dir, e1), a2 = dot(dir, e2);
    Ray q; q.n = normalize(dir + hs * (cos(ps) * (a1 * e1 - a2 * e2) + sin(ps) * (a1 * e2 + a2 * e1))); return q;
}

// The path through the pair. Its code: odd if it gets away, and twice the number of times it went through the gas's plane.
Path follow(Ray q, vec3 dir) {
    Path P; P.bend = vec3(0.0); P.x = 0.0; P.code = 0.0; P.glow = vec2(0.0);
    for (int i = 0; i <= SLOTS; i++) P.hit[i] = vec4(0.0);
    vec3 from = q.n;
    // the spiral of waves round the pair, met where the light passes closest
    vec3 bv = uCamPos - from * dot(uCamPos, from); float b = length(bv), tr = uTau + b;
    float wv = uWave * strain(tr) * smoothstep(uSep * 0.7 + 4.0, uSep * 1.4 + 12.0, b) * 14.0 / (b + 14.0) * smoothstep(0.0, 0.30, dot(bv.xy, bv.xy) / max(b * b, 1e-3)), wp = 2.0 * atan(bv.y, bv.x) - 2.0 * orbitPhase(tr);
    vec3 ripple = bv / max(b, 1e-3) * wv * cos(wp);

    vec3 x = uCamPos, v = from; float M = uM1 + uM2, R0 = max(2.6 * uSep, 42.0 * M) + 8.0;
    float d0 = dot(x, v), disc0 = d0 * d0 - dot(x, x) + R0 * R0;
    bool out_ = false, hit = false; int n = 0;
    if (dot(x, x) > R0 * R0) { if (disc0 > 0.0 && d0 < 0.0) x += v * (-d0 - sqrt(disc0)); else out_ = true; }
    for (int i = 0; i < MAX_STEPS && !out_; i++) {
        float r1 = length(x - uP1), r2 = length(x - uP2), near = min(r1 / uM1, r2 / uM2);
        if (r1 < 2.02 * uM1 || r2 < 2.02 * uM2) { hit = true; break; }
        float h = clamp(0.17 * min(r1, r2), 0.05, 6.0); if (near < 5.0) h *= 0.62;
        vec3 k1 = bend(x, v, uP1, uM1) + bend(x, v, uP2, uM2);
        vec3 xm = x + 0.5 * h * v + 0.125 * h * h * k1, k2 = bend(xm, v + 0.5 * h * k1, uP1, uM1) + bend(xm, v + 0.5 * h * k1, uP2, uM2);
        vec3 xe = x + h * v + 0.5 * h * h * k2, k3 = bend(xe, v + h * k2, uP1, uM1) + bend(xe, v + h * k2, uP2, uM2);
        vec3 nx = x + h * v + h * h / 6.0 * (k1 + 2.0 * k2), nv = v + h / 6.0 * (k1 + 4.0 * k2 + k3);
        if (x.z * nx.z < 0.0 && n <= SLOTS) {
            float s = x.z / (x.z - nx.z); vec3 p = x + (nx - x) * s, pv = normalize(mix(v, nv, s));
            P.hit[n++] = vec4(p.xy, pv.xy);
        }
        x = nx; v = nv;
        if (dot(x, x) > R0 * R0 && dot(x, v) > 0.0) out_ = true;
    }
    P.code = (out_ && !hit ? 1.0 : 0.0) + 2.0 * float(n);
    vec3 e = normalize(normalize(v) + ripple);
#ifdef ROOM
    float dist = uEnvR;
    { vec3 T = e; float k = dot(x, T); vec3 X = x + T * max(-k + sqrt(max(k * k - dot(x, x) + uEnvR * uEnvR, 0.0)), 0.0);
      if (uFloor < 0.0) { float hgt = dot(X, uUpH), dn = dot(T, uUpH); if (hgt < uFloor && dn < -1e-3) X += T * ((uFloor - hgt) / dn); }
      X -= uCamPos; dist = length(X); e = X / dist; }
    P.x = dist / (dist + uEnvR);
#endif
    if (out_ && !hit) P.bend = e - dir; else P.x = 0.0;
    return P;
}

#if !defined(NODES) && !defined(CHECK)
layout(location = 0) out vec4 o0;
layout(location = 1) out vec4 o1;
void paint(Ray q, vec3 dir, Path P, int bits) {
    gTemp = uTemp; vec3 col = vec3(0.0); float t = 1.0, M = uM1 + uM2;
    float dn = uCamPos.z > 0.0 ? -1.0 : 1.0;                          // light goes through the plane one way, then the other
    for (int k = 0; k <= SLOTS; k++) {
        if ((bits & (1 << k)) != 0 && t > 0.01 && some(P.hit[k])) {
            vec3 p = vec3(P.hit[k].xy, 0.0), pv = vec3(P.hit[k].zw, 0.0); pv.z = dn * sqrt(max(1.0 - dot(pv, pv), 1e-6));
            float rc = length(p.xy);
            // light that has gone right round a hole makes rings thinner than a pixel: soften them instead of letting them sparkle
            float soft = k > 1 ? 0.30 : 1.0;
            vec4 c = vec4(0.0);
            if (uGasR.x > 0.0) { c = sheet(p, pv, uP1, uV1, uM1, 4.3 * uM1, uGasR.x, uGas, uTemp, 0.0); col += t * soft * c.rgb; t *= 1.0 - c.a; }
            if (uGasR.y > 0.0) { c = sheet(p, pv, uP2, uV2, uM2, 4.3 * uM2, uGasR.y, uGas, uTemp2, 2.0); col += t * soft * c.rgb; t *= 1.0 - c.a; }
            // the shared disc, with the pair's spiral arms wound through it
            float arm = 0.62 + 0.75 * pow(0.5 + 0.5 * cos(2.0 * (atan(p.y, p.x) - orbitPhase(uTau)) + 5.5 * log(rc / max(uSep, 1.5) + 0.2)), 2.0);
            float hot = exp(-pow((rc - uShock) / (1.6 + 0.10 * uShock), 2.0)) * step(0.1, uShock);
            c = sheet(p, pv, vec3(0.0), vec3(0.0), M, uGasR.z, 24.0 * M, uGas * arm * 0.8, uTemp * (0.86 + 0.9 * hot), 4.0);
            c.rgb *= 1.0 + 5.0 * hot; col += t * soft * c.rgb; t *= 1.0 - c.a;
        }
        dn = -dn;
    }
    bool away = mod(P.code, 2.0) > 0.5;
    o0 = vec4(col, away ? t : 0.0);
#ifdef ROOM
    o1 = vec4(P.bend, P.x / max(1.0 - P.x, 1e-4));
#else
    o1 = vec4(P.bend, 1.0);
#endif
}
#endif
#include "blend.glsl"
