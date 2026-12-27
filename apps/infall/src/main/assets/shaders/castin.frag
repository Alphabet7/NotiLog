// Inside. The complete Kerr solution, followed wherever the light really comes from:
//   I   outside, r > r+            (home, and a second outside that shares the same inside)
//   II  between the horizons       (falling in; later, its mirror image, being thrown out)
//   III inside the inner horizon   (the ring, where you can move freely again)
//   -   through the ring, r < 0    (gravity pushes)
// Rays run backwards in time, through both horizons if that is where they lead, round the ring and out of it.
// Azimuth uses ingoing or outgoing Kerr coordinates, whichever is smooth for this light, joined where the ray changes.
// Neighbouring rays share the work: see lattice.glsl.
#include "common.glsl"
#include "kerr.glsl"
#include "lattice.glsl"
#include "kerrhit.glsl"
#define GLOW
#ifndef MAX_STEPS
#define MAX_STEPS 120
#endif
in vec2 vUv;
uniform vec3 uRay0, uRayX, uRayY, uEr, uEth, uEph;
uniform float uDelta, uJitter, uRingGlow, uTempB, uTempX;
uniform float uPast;                    // how much of the light from before still comes out of the hole behind you
uniform vec2 uSub;
uniform int uExit;                      // the world outside when the eye is outside: 3 or 4

float E, b, K;
float side = 1.0;
float rAcc(float r) { return 2.0 * E * r * (E * r * r + b) - (r - 1.0) * K; }
float uAcc2(float u) { return u * ((2.0 * E * b - K) + u * (3.0 * side * K + 2.0 * u * (b * b - uSpin * uSpin * K))); }
float gF;                               // spin / sqrt(1 - spin^2)
vec2 gH;                                // the two horizons
// ingoing minus outgoing azimuth at radius r
float join(float r) { return gF * log(max(abs(r - gH.x), 1e-7) / max(abs(r - gH.y), 1e-7)); }
// mode +1: ingoing, -1: outgoing coordinates. Both forms are regular where they are used.
float psiR(float r, float w, float mode) {
    float P = E * r * r + b, q = P + mode * w;
    float D = r * r - 2.0 * r + uSpin * uSpin;
    float G = abs(q) > 1e-4 * (abs(P) + 1e-6) && (P * mode * w >= 0.0) ? K / q : (P - mode * w) / (abs(D) < 1e-5 ? 1e-5 : D);
    return uSpin * (E - G);
}


vec3 look(vec2 uv) { return normalize(uRay0 + uv.x * uRayX + uv.y * uRayY); }
Ray start(vec3 dir) { return launch(vec3(dot(dir, uEr), dot(dir, uEth), dot(dir, uEph))); }

// the light went through the plane of a disc somewhere in the last step: where?
vec4 hermite(float s) { float s2 = s * s, s3 = s2 * s; return vec4(2.0 * s3 - 3.0 * s2 + 1.0, s3 - 2.0 * s2 + s, 3.0 * s2 - 2.0 * s3, s3 - s2); }
vec4 hit(in Ray q, vec3 n0, vec3 m0, float psi0, float u0, float v0, float u1, float v1, float h, bool inside) {
    float s = n0.z / (n0.z - q.n.z);
    vec4 c0 = vec4(n0.z, h * m0.z, q.n.z, h * q.m.z);
    for (int k = 0; k < 2; k++) s = sat(s - dot(hermite(s), c0) / (abs(mix(m0.z, q.m.z, s)) < 1e-3 ? 1e9 : h * mix(m0.z, q.m.z, s)));
    vec4 H = hermite(s); vec3 n = H.x * n0 + H.y * h * m0 + H.z * q.n + H.w * h * q.m;
    float u = clamp(dot(H, vec4(u0, h * v0, u1, h * v1)), min(u0, u1) * 0.7, 1.0);
    return vec4(u, mix(v0, v1, s), atan(n.y, n.x) + mix(psi0, q.psi, s), inside ? 1.0 : 0.0);
}

Path follow(Ray q, vec3 dir) {
    Path P; P.bend = vec3(0.0); P.x = 0.0; P.code = 0.0; P.glow = vec2(0.0);
    for (int i = 0; i <= SLOTS; i++) P.hit[i] = vec4(0.0);
    E = q.E; b = q.b; K = q.K;
    float a = uSpin, root = sqrt(max(1.0 - a * a, 1e-6)); int n = 0;
    gH = vec2(1.0 + root, 1.0 - root); gF = a / root;
    float r = uCamR, w = -q.v / (q.u * q.u); int world = -1;
    bool inside = r < gH.x, outer = abs(r) > 1.95 && r != 0.0;
    float mode = uWay;
    float u = 0.0, v = 0.0;
    if (outer) { side = sign(r); u = 1.0 / abs(r); v = -side * w * u * u; }
    float rate = sqrt(K);
    for (int i = 0; i < MAX_STEPS; i++) {
        float h; vec3 n0 = q.n, m0 = q.m; float psi0 = q.psi, u0 = outer ? u : 1.0 / r, v0 = outer ? v : -w / (r * r), h0;
        if (!outer) {
            float want = (E * r * r + b) * w >= 0.0 ? 1.0 : -1.0;
            if (want != mode) { q.psi += want * join(r); mode = want; }
            h = uDelta * 0.7 / (rate + abs(E) * (abs(r) + 0.35) + 0.01);
            float hh = 0.5 * h, h8 = 0.125 * h * h, r1 = r, w1 = w;
            float a1 = rAcc(r);              vec3 f1 = nAcc(q, q.n);
            float rm = r + hh * w + h8 * a1; vec3 nm = q.n + hh * q.m + h8 * f1;
            float a2 = rAcc(rm);             vec3 f2 = nAcc(q, nm);
            float re = r + h * w + 0.5 * h * h * a2; vec3 ne = q.n + h * q.m + 0.5 * h * h * f2;
            float a3 = rAcc(re);             vec3 f3 = nAcc(q, ne);
            float k1 = psiR(r, w, mode), k2 = psiR(rm, w + hh * a1, mode);
            r += h * w + h * h / 6.0 * (a1 + 2.0 * a2);  w += h / 6.0 * (a1 + 4.0 * a2 + a3);
            q.n += h * q.m + h * h / 6.0 * (f1 + 2.0 * f2); q.m += h / 6.0 * (f1 + 4.0 * f2 + f3);
            q.psi += h / 6.0 * (k1 + 4.0 * k2 + psiR(r, w, mode));
            // the ring itself: light trapped around it for ever
            float Sig = r * r + a * a * q.n.z * q.n.z;
            P.glow += h * (rate + 0.4) * vec2(exp(-Sig * 60.0), exp(-Sig * 26.0));
            if (n0.z * q.n.z < 0.0 && max(1.0 / u0, r) > 1.9 && min(1.0 / u0, r) > gH.x) { if (n <= SLOTS) P.hit[n] = hit(q, n0, m0, psi0, u0, v0, 1.0 / r, -w / (r * r), h, inside); n++; }
            if (r < gH.x && !inside) inside = true;
            if (abs(r) > 2.02 && r * w > 0.0) { outer = true; side = sign(r); u = 1.0 / abs(r); v = -side * w * u * u; }
            else if (inside && r1 > gH.y && w < 0.0 && w1 >= 0.0) break;   // it came out of a horizon and turns back: dark
        } else {
            h = uDelta / (rate + 0.4 * abs(E) + 0.01);
            float us = u, vs = v, ps = q.psi; vec3 ns = q.n, ms = q.m;
            for (int k = 0; k < 2; k++) {
                float hh = 0.5 * h, h8 = 0.125 * h * h;
                float a1 = uAcc2(us);              vec3 f1 = nAcc(q, ns);
                float um = us + hh * vs + h8 * a1; vec3 nm = ns + hh * ms + h8 * f1;
                float a2 = uAcc2(um);              vec3 f2 = nAcc(q, nm);
                float ue = us + h * vs + 0.5 * h * h * a2; vec3 ne = ns + h * ms + 0.5 * h * h * f2;
                float a3 = uAcc2(ue);              vec3 f3 = nAcc(q, ne);
                h0 = h; u = us + h * vs + h * h / 6.0 * (a1 + 2.0 * a2); v = vs + h / 6.0 * (a1 + 4.0 * a2 + a3);
                q.n = ns + h * ms + h * h / 6.0 * (f1 + 2.0 * f2); q.m = ms + h / 6.0 * (f1 + 4.0 * f2 + f3);
                float k1 = psiR(side / us, -side * vs / (us * us), mode), k2 = psiR(side / um, -side * (vs + hh * a1) / (um * um), mode);
                float ux = max(u, 1e-4);
                q.psi = ps + h / 6.0 * (k1 + 4.0 * k2 + psiR(side / ux, -side * v / (ux * ux), mode));
                if (u > 0.0) break;
                h *= us / (us - u);                // land on infinity
            }
            if (side > 0.0 && n0.z * q.n.z < 0.0) { if (n <= SLOTS) P.hit[n] = hit(q, n0, m0, psi0, u0, v0, u, v, h0, inside); n++; }
            if (u <= 1e-4) { world = side < 0.0 ? 2 : inside ? (E * gH.x * gH.x + b > 0.0 ? 0 : 1) : uExit; break; }
            if (u > 0.50 && v > 0.0) { if (inside && side > 0.0) break;               // it only ever came out of a horizon: dark
                outer = false; r = side / u; w = -side * v / (u * u); }
        }
    }
    if (world < 0) return P;
    vec3 e = normalize(rotZ(q.n, q.psi));
    if (world == 2) e.z = -e.z;         // z = r cos(theta) changes sign beyond the ring
    float sh = min(1.0 / max(q.p0 * abs(E), 1e-4), 1e4);
    P.code = float(world + 1); P.x = sh / (1.0 + sh); P.bend = e - dir;
    return P;
}

#if !defined(NODES) && !defined(CHECK)
#include "disc.glsl"
layout(location = 0) out vec4 o0;
layout(location = 1) out vec4 o1;       // xyz: how far the ray was bent, w: 2 * world + shift / (1 + shift)
void paint(Ray q, vec3 dir, Path P, int bits) {
    gSoft = 1.0 - 0.5 * uSoft;
    float jit = fract(ign(gl_FragCoord.xy) + uJitter), tr = 1.0, rh = 1.0 + sqrt(max(1.0 - uSpin * uSpin, 1e-6)); vec3 col = vec3(0.0);
    float side = uCamMu > 0.0 ? -1.0 : 1.0; bool was = uCamR < rh;
    vec3 ring = uRingGlow * (P.glow.x * vec3(3.4, 4.0, 5.4) + P.glow.y * vec3(0.02, 0.04, 0.10));
    if (was) col = ring;
    for (int k = 0; k <= SLOTS; k++) {
        vec4 h = P.hit[k];
        if ((bits & (1 << k)) != 0 && tr > 0.01 && h.x > 0.0 && h.x <= 0.53) {
            bool in_ = h.w > 0.5; if (in_ && !was) { was = true; tr *= uPast; }
            gTemp = in_ || uExit == 0 ? uTemp : uTempX; ROW(in_ || uExit == 0 ? 0.0 : 2.0) Ray d = q;
            // the far side runs the other way round in our coordinates: look at it in its own
            if (in_ && q.E * rh * rh + q.b < 0.0) { d.E = -d.E; d.L = -d.L; d.b = -d.b; h.z = -h.z; gTemp = uTempB; ROW(1.0) }
            vec4 c = shadeHit(d, h, side, jit);
            c.rgb /= 1.0 + max(c.r, max(c.g, c.b)) * 0.25 * uSoft;            // the eye adapts: dazzling, never blank
            col += tr * c.rgb; tr *= 1.0 - c.a;
        }
        side = -side;
    }
    int world = int(P.code + 0.5) - 1;
    if (!was && world >= 0 && world != uExit) tr *= uPast;
    if (uCamR >= rh) col += tr * ring;
    o0 = vec4(col, world >= 0 ? tr : 0.0);
    o1 = vec4(P.bend, float(max(world, 0)) * 2.0 + P.x);
}
#endif
#include "blend.glsl"
