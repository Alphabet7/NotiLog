// The ride past the inner horizon, through the ring singularity and out of the far side (r < 0),
// where the Kerr solution continues into a second universe with repulsive gravity.
// Near the ring we integrate r itself (its equation is a plain cubic, smooth through r = 0);
// far from it we switch back to 1/|r|. Azimuth is measured in ingoing Kerr coordinates.
#include "common.glsl"
#include "kerr.glsl"
#include "disc.glsl"
in vec2 vUv;
layout(location = 0) out vec4 o0;
layout(location = 1) out vec4 o1;      // w < 0 marks light from the second universe
uniform vec3 uRay0, uRayX, uRayY, uEr, uEth, uEph;
uniform float uDelta, uJitter, uRingGlow;
uniform vec2 uSub;

Ray gE;                                 // constants of this ray
float side = 1.0;                       // +1: our universe, -1: beyond the ring
float rAcc(float r) { return 2.0 * gE.E * r * (gE.E * r * r + gE.b) - (r - 1.0) * gE.K; }
float rPsi(float r, float w) {
    float P = gE.E * r * r + gE.b;
    float G = w >= 0.0 ? gE.K / max(P + w, 1e-5) : (P - w) / max(r * r - 2.0 * r + uSpin * uSpin, 1e-4);
    return uSpin * (gE.E - G);
}
float uAcc2(float u) {
    return u * ((2.0 * gE.E * gE.b - gE.K) + u * (3.0 * side * gE.K + 2.0 * u * (gE.b * gE.b - uSpin * uSpin * gE.K)));
}
float uPsi(float u, float v) {
    float w = -side * v;               // dr/dtau in units of r^2
    float P = gE.E + gE.b * u * u;
    float G = w >= 0.0 ? gE.K * u * u / max(P + w, 1e-5)
                       : (P - w) / max(1.0 - 2.0 * side * u + uSpin * uSpin * u * u, 1e-4);
    return uSpin * (gE.E - G);
}

void main() {
    vec2 uv = vUv + uSub;
    vec3 dir = normalize(uRay0 + uv.x * uRayX + uv.y * uRayY);
    Ray q = launch(vec3(dot(dir, uEr), dot(dir, uEth), dot(dir, uEph)));
    gE = q;
    float r = uCamR, w = -q.v / (q.u * q.u);
    vec3 col = vec3(0.0); float tr = 1.0; int res = 0;
    float jit = fract(ign(gl_FragCoord.xy) + uJitter);
    bool outer = abs(r) > 1.7;
    float u = 0.0, v = 0.0;
    if (outer) { side = sign(r); u = 1.0 / abs(r); v = -side * w * u * u; }
    for (int i = 0; i < 90; i++) {
        float h; vec3 n0 = q.n, m0 = q.m; float r0 = r, p0 = q.psi;
        float rate = sqrt(q.K);
        if (!outer) {
            h = uDelta * 0.7 / (rate + abs(q.E) * abs(r) + 0.35);
            float hh = 0.5 * h, h8 = 0.125 * h * h;
            float a1 = rAcc(r);              vec3 f1 = nAcc(q, q.n);
            float rm = r + hh * w + h8 * a1; vec3 nm = q.n + hh * q.m + h8 * f1;
            float a2 = rAcc(rm);             vec3 f2 = nAcc(q, nm);
            float re = r + h * w + 0.5 * h * h * a2; vec3 ne = q.n + h * q.m + 0.5 * h * h * f2;
            float a3 = rAcc(re);             vec3 f3 = nAcc(q, ne);
            float k1 = rPsi(r, w), k2 = rPsi(rm, w + hh * a1);
            r += h * w + h * h / 6.0 * (a1 + 2.0 * a2);  w += h / 6.0 * (a1 + 4.0 * a2 + a3);
            q.n += h * q.m + h * h / 6.0 * (f1 + 2.0 * f2); q.m += h / 6.0 * (f1 + 4.0 * f2 + f3);
            q.psi += h / 6.0 * (k1 + 4.0 * k2 + rPsi(r, w));
            // the ring itself: light trapped around it for ever
            float Sig = r * r + uSpin * uSpin * q.n.z * q.n.z;
            col += tr * h * (rate + 0.4) * uRingGlow * (exp(-Sig * 90.0) * vec3(2.6, 3.2, 4.6) + exp(-Sig * 22.0) * vec3(0.10, 0.17, 0.36));
            if (abs(r) > 1.9 && r * w > 0.0) { outer = true; side = sign(r); u = 1.0 / abs(r); v = -side * w * u * u; }
        } else {
            h = uDelta / (rate + 0.4);
            float hh = 0.5 * h, h8 = 0.125 * h * h, us = u, vs = v, ps = q.psi; vec3 ns = q.n, ms = q.m;
            for (int k = 0; k < 2; k++) {
                hh = 0.5 * h; h8 = 0.125 * h * h;
                float a1 = uAcc2(us);              vec3 f1 = nAcc(q, ns);
                float um = us + hh * vs + h8 * a1; vec3 nm = ns + hh * ms + h8 * f1;
                float a2 = uAcc2(um);              vec3 f2 = nAcc(q, nm);
                float ue = us + h * vs + 0.5 * h * h * a2; vec3 ne = ns + h * ms + 0.5 * h * h * f2;
                float a3 = uAcc2(ue);              vec3 f3 = nAcc(q, ne);
                float k1 = uPsi(us, vs), k2 = uPsi(um, vs + hh * a1);
                u = us + h * vs + h * h / 6.0 * (a1 + 2.0 * a2); v = vs + h / 6.0 * (a1 + 4.0 * a2 + a3);
                q.n = ns + h * ms + h * h / 6.0 * (f1 + 2.0 * f2); q.m = ms + h / 6.0 * (f1 + 4.0 * f2 + f3);
                q.psi = ps + h / 6.0 * (k1 + 4.0 * k2 + uPsi(u, v));
                if (u > 0.0) break;
                h *= us / (us - u);                // land on infinity
            }
            if (u <= 1e-4) res = side > 0.0 ? 1 : 2;
            if (side > 0.0 && n0.z * q.n.z < 0.0 && tr > 0.01) {
                float s = n0.z / (n0.z - q.n.z);
                Ray d = q; d.n = mix(n0, q.n, s); d.m = mix(m0, q.m, s); d.u = max(mix(us, u, s), 1e-4); d.v = mix(vs, v, s); d.psi = mix(p0, q.psi, s);
                vec4 c = shadeDisc(d, jit);
                col += tr * min(c.rgb, vec3(40.0)); tr *= 1.0 - c.a;
            }
            if (u > 0.55 && v > 0.0) { outer = false; r = side / u; w = -side * v / (u * u); if (side > 0.0) break; }
        }
        if (res > 0 || tr < 0.01) break;
    }
    vec3 e = res > 0 ? normalize(rotZ(q.n, q.psi)) : dir;
    if (res == 2) e.z = -e.z;           // z = r cos(theta) changes sign beyond the ring
    float sh = 1.0 / max(q.p0 * abs(q.E), 1e-3);
    o0 = vec4(col, res > 0 ? tr : 0.0);
    o1 = vec4(e - dir, res == 2 ? -sh : sh);
}
