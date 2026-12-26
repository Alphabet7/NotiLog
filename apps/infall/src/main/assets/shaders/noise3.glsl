// Noise in three dimensions, for painting whole skies and whole worlds without seams.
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
