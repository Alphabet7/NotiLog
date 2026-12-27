// Temporal anti-aliasing locked to the hole: each frame refines the last one, wherever you look from.
#include "common.glsl"
in vec2 vUv; out vec4 o;
uniform sampler2D uNow, uOld;
uniform vec3 uRay0, uRayX, uRayY;
uniform mat3 uToOld;                      // view ray -> last frame's (k, kx, ky)
uniform float uKeep;
// a single broken pixel must never spread through the history
vec4 enc(vec4 c) { if (!(abs(c.r) + abs(c.g) + abs(c.b) + abs(c.a) < 1e9)) c = vec4(0.0); float m = max(c.r, max(c.g, c.b)); return vec4(c.rgb / (1.0 + m), c.a); }
vec4 dec(vec4 c) { float m = max(c.r, max(c.g, c.b)); return vec4(c.rgb / max(1.0 - m, 0.004), c.a); }
void main() {
    vec4 c = enc(texture(uNow, vUv)); ivec2 p = ivec2(gl_FragCoord.xy), mx = textureSize(uNow, 0) - 1;
    vec4 m1 = c, m2 = c * c;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        if (x == 0 && y == 0) continue;
        vec4 s = enc(texelFetch(uNow, clamp(p + ivec2(x, y), ivec2(0), mx), 0)); m1 += s; m2 += s * s;
    }
    m1 /= 9.0; vec4 sd = m2 / 9.0 - m1 * m1;
    if (max(max(sd.r, sd.g), max(sd.b, sd.a)) < 1e-9) { o = dec(c); return; }           // nothing but empty sky or shadow all round: the past has nothing to add
    sd = sqrt(max(sd, 0.0));
    vec3 q = uToOld * (uRay0 + vUv.x * uRayX + vUv.y * uRayY);
    vec2 uv = q.yz / q.x;
    if (uKeep <= 0.0 || q.x <= 0.0 || any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) { o = dec(c); return; }
    // sharp (Catmull-Rom, 5 taps) history
    vec2 sz = vec2(textureSize(uOld, 0)), st = uv * sz, tc = floor(st - 0.5) + 0.5, f = st - tc;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f)), w1 = 1.0 + f * f * (-2.5 + 1.5 * f), w2 = f * (0.5 + f * (2.0 - 1.5 * f)), w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2, t12 = (tc + w2 / w12) / sz, t0 = (tc - 1.0) / sz, t3 = (tc + 2.0) / sz;
    vec4 h = enc(texture(uOld, t12)) * (w12.x * w12.y) + enc(texture(uOld, vec2(t0.x, t12.y))) * (w0.x * w12.y) + enc(texture(uOld, vec2(t3.x, t12.y))) * (w3.x * w12.y)
           + enc(texture(uOld, vec2(t12.x, t0.y))) * (w12.x * w0.y) + enc(texture(uOld, vec2(t12.x, t3.y))) * (w12.x * w3.y);
    h /= w12.x * w12.y + (w0.x + w3.x) * w12.y + w12.x * (w0.y + w3.y);
    h = clamp(h, m1 - 1.35 * sd, m1 + 1.35 * sd);
    o = dec(max(mix(c, h, uKeep), 0.0));
}
