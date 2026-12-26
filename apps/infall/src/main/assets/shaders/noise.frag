// Four tiling fractal noises packed into one RGBA8 texture, made once at start-up.
#include "common.glsl"
in vec2 vUv;
out vec4 o;
float h(vec2 p, float per, float s) { p = mod(p, per); return hash12(p + s * 17.31); }
float vn(vec2 p, float per, float s) {
    vec2 i = floor(p), f = fract(p); f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(h(i, per, s), h(i + vec2(1, 0), per, s), f.x), mix(h(i + vec2(0, 1), per, s), h(i + vec2(1, 1), per, s), f.x), f.y);
}
float fbm(vec2 p, float per, float s, int oct) {
    float a = 0.5, r = 0.0, w = 0.0;
    for (int i = 0; i < oct; i++) { r += a * vn(p, per, s + float(i)); w += a; a *= 0.55; p *= 2.0; per *= 2.0; }
    return r / w;
}
float ridge(vec2 p, float per, float s, int oct) {
    float a = 0.5, r = 0.0, w = 0.0;
    for (int i = 0; i < oct; i++) { float n = 1.0 - abs(2.0 * vn(p, per, s + float(i)) - 1.0); r += a * n * n; w += a; a *= 0.55; p *= 2.0; per *= 2.0; }
    return r / w;
}
void main() {
    o = vec4(fbm(vUv * 6.0, 6.0, 1.0, 6), ridge(vUv * 8.0, 8.0, 9.0, 6), fbm(vUv * 24.0, 24.0, 21.0, 4), vn(vUv * 128.0, 128.0, 40.0));
    o = sat((o - 0.5) * vec4(1.7, 1.3, 1.6, 1.0) + 0.5);
}
