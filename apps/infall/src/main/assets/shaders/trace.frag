// One pixel = one light ray followed backwards from the eye.
// o0: light picked up on the way (rgb) and how much of the sky still shows through (a)
// o1: how far the ray was bent (exit direction minus start direction) and its frequency shift
#include "common.glsl"
#include "kerr.glsl"
#include "disc.glsl"
in vec2 vUv;
layout(location = 0) out vec4 o0;
layout(location = 1) out vec4 o1;

uniform vec3 uRay0, uRayX, uRayY;      // view ray = uRay0 + x uRayX + y uRayY (off-axis friendly)
uniform vec3 uEr, uEth, uEph;          // local frame of the camera in the hole's Cartesian axes
uniform float uDelta;                  // angular step
uniform float uJitter;
uniform vec2 uSub;                     // sub-pixel shift for temporal anti-aliasing, in uv
#ifdef ROOM
uniform float uEnvR, uFloor;           // where the room's walls and floor are (M)
uniform vec3 uUpH, uCamPos;
#endif
#ifndef MAX_STEPS
#define MAX_STEPS 48
#endif

uniform float uTame;        // tones the blueshift down when hovering; 1 = as it is
void main() {
    gTemp = uTemp;
#ifdef WORLDS
    gSoft = 1.0 - 0.5 * uSoft;
#endif
    vec2 uv = vUv + uSub;
    vec3 dir = normalize(uRay0 + uv.x * uRayX + uv.y * uRayY);
    Ray q = launch(vec3(dot(dir, uEr), dot(dir, uEth), dot(dir, uEph)));
    q.p0 *= uTame;
    float uCap = 0.998 / (1.0 + sqrt(max(1.0 - uSpin * uSpin, 0.0)));
    float rh = 1.0 + sqrt(max(1.0 - uSpin * uSpin, 0.0));
    // Inside the horizon, light that never came from our side of it is simply dark.
    bool dark = q.E <= 0.0 || (uCamR < rh && q.E * (rh * rh + uSpin * uSpin) - uSpin * q.L <= 0.0);
    float h = uDelta / sqrt(q.K + 0.3);
    float jit = fract(ign(gl_FragCoord.xy) + uJitter);
    vec3 col = vec3(0.0); float tr = 1.0; bool out_ = false; int hits = 0;
    for (int i = 0; i < MAX_STEPS && !dark; i++) {
        Ray p = q;
        kerrStep(q, h);
#ifdef ROOM
        float uEnd = 1.0 / uEnvR;
#else
        const float uEnd = 0.0;
#endif
        bool last = q.u <= uEnd && q.v < 0.0;
        if (last) {
            float s = (p.u - uEnd) / (p.u - q.u);
            q = p; float hs = h * s; kerrStep(q, hs);
            hs = (uEnd - q.u) / q.v; if (abs(hs) < h) kerrStep(q, hs);
        }
        if (p.n.z * q.n.z < 0.0 && tr > 0.004 && hits < 4) {
            hits++;
            // where exactly does it cross the disc plane?
            float s = p.n.z / (p.n.z - q.n.z);
            Ray d = p; kerrStep(d, h * s);
            s = -d.n.z / d.m.z; if (abs(s) < h) kerrStep(d, s);
            if (d.u > 0.0) {
                vec4 c = shadeDisc(d, jit);
#ifdef WORLDS
                c.rgb /= 1.0 + max(c.r, max(c.g, c.b)) * 0.25 * uSoft;
#endif
                col += tr * c.rgb; tr *= 1.0 - c.a;
            }
        }
        if (last) { out_ = true; break; }
        if (q.v > 0.0 && q.u > uCap || tr < 0.004) break;
    }
    vec3 e = out_ ? normalize(rotZ(q.n, q.psi)) : dir;
    o0 = vec4(col, out_ ? tr : 0.0);
#ifdef ROOM
    float dist = uEnvR;
    if (out_) {
        float r = 1.0 / q.u;
        vec3 X = e * r;                                     // where the light left the wall
        vec3 T = normalize(rotZ(-q.v * r * r * q.n + r * q.m + r * psiRate(q, q.u, q.v) * vec3(-q.n.y, q.n.x, 0.0), q.psi));
        if (uFloor < 0.0) {                                 // or the floor, if that was in the way
            float hgt = dot(X, uUpH), dn = dot(T, uUpH);
            if (hgt < uFloor && dn < -1e-3) X += T * ((uFloor - hgt) / dn);
        }
        X -= uCamPos; dist = length(X); e = X / dist;
    }
    o1 = vec4(e - dir, dist / uEnvR);
#else
    float sh = 1.0 / max(q.p0 * q.E, 1e-3);
#ifdef WORLDS
    o1 = vec4(e - dir, sh / (1.0 + sh));              // same form as the inside: world 0
#else
    o1 = vec4(e - dir, sh);
#endif
#endif
}
