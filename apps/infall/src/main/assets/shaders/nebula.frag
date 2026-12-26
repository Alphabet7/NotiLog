// The sky of the second universe: domain-warped gas in 3D, drawn once into a cube map face.
#include "common.glsl"
in vec2 vUv; out vec4 o;
uniform float uFace;
float h31(vec3 p) { p = fract(p * vec3(0.1031, 0.1030, 0.0973)); p += dot(p, p.yxz + 33.33); return fract((p.x + p.y) * p.z); }
float n3(vec3 p) {
    vec3 i = floor(p), f = fract(p); f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec2 e = vec2(0, 1);
    return mix(mix(mix(h31(i), h31(i + e.yxx), f.x), mix(h31(i + e.xyx), h31(i + e.yyx), f.x), f.y),
               mix(mix(h31(i + e.xxy), h31(i + e.yxy), f.x), mix(h31(i + e.xyy), h31(i + e.yyy), f.x), f.y), f.z);
}
const mat3 M = mat3(0.00, 0.80, 0.60, -0.80, 0.36, -0.48, -0.60, -0.48, 0.64);
float fbm(vec3 p, int oct) { float a = 0.5, r = 0.0; for (int i = 0; i < oct; i++) { r += a * n3(p); p = M * p * 2.03; a *= 0.52; } return r; }
float rid(vec3 p, int oct) { float a = 0.5, r = 0.0; for (int i = 0; i < oct; i++) { float n = 1.0 - abs(2.0 * n3(p) - 1.0); r += a * n * n; p = M * p * 2.05; a *= 0.52; } return r; }
vec3 face(vec2 uv, float f) {
    vec2 q = uv * 2.0 - 1.0;
    if (f < 0.5) return vec3(1.0, -q.y, -q.x);
    if (f < 1.5) return vec3(-1.0, -q.y, q.x);
    if (f < 2.5) return vec3(q.x, 1.0, q.y);
    if (f < 3.5) return vec3(q.x, -1.0, -q.y);
    if (f < 4.5) return vec3(q.x, -q.y, 1.0);
    return vec3(-q.x, -q.y, -1.0);
}
void main() {
    vec3 d = normalize(face(vUv, uFace));
    vec3 p = d * 1.7;
    vec3 w = vec3(fbm(p + 3.1, 5), fbm(p + 17.7, 5), fbm(p + 41.3, 5)) - 0.5;
    vec3 w2 = vec3(fbm(p * 1.6 + 4.0 * w + 9.2, 5), fbm(p * 1.6 + 4.0 * w + 28.4, 5), fbm(p * 1.6 + 4.0 * w + 77.0, 5)) - 0.5;
    float a = fbm(p * 1.3 + 3.2 * w2, 8), b = rid(p * 1.5 + 2.4 * w + 5.0, 8), c = fbm(p * 2.4 + 2.6 * w2 + 60.0, 8);
    // a broad river of gas across the sky
    float band = exp(-3.0 * pow(dot(d, normalize(vec3(0.35, 0.25, 1.0))) + 0.55 * w.x, 2.0));
    float gas = smoothstep(0.36, 0.86, a); gas = gas * gas * (0.12 + 1.5 * band);
    float fil = pow(sat(b * 1.4 - 0.28), 3.6) * (0.10 + 1.6 * band);
    float dust = smoothstep(0.38, 0.60, c) * (0.35 + 0.65 * band);
    vec3 teal = vec3(0.02, 0.30, 0.38), rose = vec3(0.62, 0.07, 0.26), gold = vec3(1.0, 0.48, 0.12), violet = vec3(0.16, 0.05, 0.42);
    float m = smoothstep(0.35, 0.65, fbm(p * 0.9 + 1.7 * w + 11.0, 5));
    float m2 = smoothstep(0.42, 0.7, fbm(p * 1.1 + 2.0 * w2 + 31.0, 5));
    vec3 col = gas * mix(mix(violet, teal, m), rose, m2) * 1.1;
    col += fil * mix(teal * 2.4, gold * 1.3, m2) * 0.9;
    col += pow(gas * fil, 1.2) * vec3(1.0, 0.85, 0.75) * 1.6;
    col *= 1.0 - 0.9 * dust;
    col = mix(vec3(dot(col, vec3(0.3, 0.5, 0.2))), col, 0.82);
    col += vec3(0.002, 0.004, 0.010);
    o = vec4(pow(sat(col * 0.55), vec3(1.0 / 2.6)), 1.0);
}
