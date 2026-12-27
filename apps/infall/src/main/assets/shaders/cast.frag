// One pixel = one light ray followed backwards from the eye, but neighbours share the work: see lattice.glsl.
// OUT: outside a spinning hole. ROOM: the light ends on the walls of a room. WORLDS: during a fall.
// o0: light picked up on the way (rgb) and how much of the sky still shows through (a)
// o1: how far the ray was bent (exit direction minus start direction) and its frequency shift
#include "common.glsl"
#include "kerr.glsl"
#include "lattice.glsl"
#include "kerrhit.glsl"
in vec2 vUv;
uniform vec3 uRay0, uRayX, uRayY;      // view ray = uRay0 + x uRayX + y uRayY (off-axis friendly)
uniform vec3 uEr, uEth, uEph;          // local frame of the camera in the hole's Cartesian axes
uniform float uDelta;                  // angular step
uniform float uJitter;
uniform vec2 uSub;                     // sub-pixel shift for temporal anti-aliasing, in uv
uniform float uTame;                   // tones the blueshift down when hovering; 1 = as it is
#ifdef ROOM
uniform float uEnvR, uFloor;           // where the room's walls and floor are (M)
uniform vec3 uUpH, uCamPos;
#endif
#ifndef MAX_STEPS
#define MAX_STEPS 48
#endif

vec3 look(vec2 uv) { return normalize(uRay0 + uv.x * uRayX + uv.y * uRayY); }
Ray start(vec3 dir) { Ray q = launch(vec3(dot(dir, uEr), dot(dir, uEth), dot(dir, uEph))); q.p0 *= uTame; return q; }

Path follow(Ray q, vec3 dir) {
    Path P; P.bend = vec3(0.0); P.x = 0.0; P.code = 0.0; P.glow = vec2(0.0);
    for (int i = 0; i <= SLOTS; i++) P.hit[i] = vec4(0.0);
    float root = sqrt(max(1.0 - uSpin * uSpin, 0.0)), rh = 1.0 + root, cap = 0.998 / rh;
    // Inside the horizon, light that never came from our side of it is simply dark.
    if (q.E <= 0.0 || (uCamR < rh && q.E * (rh * rh + uSpin * uSpin) - uSpin * q.L <= 0.0)) return P;
    float h = uDelta / sqrt(q.K + 0.3); bool out_ = false; int n = 0;
#ifdef ROOM
    float end = 1.0 / uEnvR;
#else
    const float end = 0.0;
#endif
    for (int i = 0; i < MAX_STEPS; i++) {
        Ray p = q;
        kerrStep(q, h);
        bool last = q.u <= end && q.v < 0.0;
        if (last) {
            float s = (p.u - end) / (p.u - q.u);
            q = p; float hs = h * s; kerrStep(q, hs);
            hs = (end - q.u) / q.v; if (abs(hs) < h) kerrStep(q, hs);
        }
        if (p.n.z * q.n.z < 0.0 && n <= SLOTS) {
            // where exactly does it cross the disc plane?
            float s = p.n.z / (p.n.z - q.n.z);
            Ray d = p; kerrStep(d, h * s);
            s = -d.n.z / d.m.z; if (abs(s) < h) kerrStep(d, s);
            if (d.u > 0.0) P.hit[n] = vec4(d.u, d.v, atan(d.n.y, d.n.x) + d.psi, 0.0);
            n++;
        }
        if (last) { out_ = true; break; }
        if (q.v > 0.0 && q.u > cap) break;
    }
    if (!out_) return P;
    P.code = 1.0;
    vec3 e = normalize(rotZ(q.n, q.psi));
#ifdef ROOM
    float r = 1.0 / q.u;
    vec3 X = e * r;                                     // where the light left the wall
    vec3 T = normalize(rotZ(-q.v * r * r * q.n + r * q.m + r * psiRate(q, q.u, q.v) * vec3(-q.n.y, q.n.x, 0.0), q.psi));
    if (uFloor < 0.0) {                                 // or the floor, if that was in the way
        float hgt = dot(X, uUpH), dn = dot(T, uUpH);
        if (hgt < uFloor && dn < -1e-3) X += T * ((uFloor - hgt) / dn);
    }
    X -= uCamPos; float dist = length(X); e = X / dist; P.x = dist / (dist + uEnvR);
#else
    float sh = 1.0 / max(q.p0 * q.E, 1e-3); P.x = sh / (1.0 + sh);
#endif
    P.bend = e - dir;
    return P;
}

#if !defined(NODES) && !defined(CHECK)
#include "disc.glsl"
layout(location = 0) out vec4 o0;
layout(location = 1) out vec4 o1;
void paint(Ray q, vec3 dir, Path P, int bits) {
    gTemp = uTemp;
#ifdef WORLDS
    gSoft = 1.0 - 0.5 * uSoft;
#endif
    float jit = fract(ign(gl_FragCoord.xy) + uJitter), tr = 1.0; vec3 col = vec3(0.0);
    float side = uCamMu > 0.0 ? -1.0 : 1.0;
    for (int k = 0; k <= SLOTS; k++) {
        if ((bits & (1 << k)) != 0 && tr > 0.004 && P.hit[k].x > 0.0) {
            vec4 c = shadeHit(q, P.hit[k], side, jit);
#ifdef WORLDS
            c.rgb /= 1.0 + max(c.r, max(c.g, c.b)) * 0.25 * uSoft;
#endif
            col += tr * c.rgb; tr *= 1.0 - c.a;
        }
        side = -side;
    }
    bool out_ = P.code > 0.5;
    o0 = vec4(col, out_ ? tr : 0.0);
#ifdef ROOM
    o1 = vec4(P.bend, P.x / max(1.0 - P.x, 1e-4));
#elif defined(WORLDS)
    o1 = vec4(P.bend, P.x);                                 // same form as the inside: world 0
#else
    o1 = vec4(P.bend, out_ ? P.x / max(1.0 - P.x, 1e-4) : 1.0 / max(q.p0 * q.E, 1e-3));
#endif
}
#endif
#include "blend.glsl"
