// A spiral galaxy seen from straight above, painted once: arms, dust lanes, pink nurseries, a golden heart.
#include "common.glsl"
#include "noise3.glsl"
in vec2 vUv; out vec4 o;
void main() {
    vec2 q = vUv * 2.0 - 1.0; float r = length(q) + 1e-4, th = atan(q.y, q.x);
    vec3 w = vec3(fbm(vec3(q * 3.0, 1.0), 5), fbm(vec3(q * 3.0, 7.0), 5), 0.0) - 0.5;
    float lr = log(r + 0.02);
    float ph = th * 2.0 + lr * 4.4 + 2.6 * w.x;                       // two grand arms
    float ph2 = th * 4.0 + lr * 7.0 + 3.4 * w.y + 1.0;                // and spurs between them
    float arm = pow(0.5 + 0.5 * cos(ph), 1.9), spur = pow(0.5 + 0.5 * cos(ph2), 3.0);
    float lane = pow(0.5 + 0.5 * cos(ph + 1.05 + 0.6 * w.y), 9.0);    // dust sits on the inside edge
    vec2 sw = vec2(cos(lr * 2.2), sin(lr * 2.2)); vec2 qs = vec2(q.x * sw.x - q.y * sw.y, q.x * sw.y + q.y * sw.x);
    float cl = 0.5 * fbm(vec3(qs * 9.0, 3.0), 6) + 0.5 * fbm(vec3(q * 11.0, 13.0), 6), fine = 0.5 * rid(vec3(qs * 9.0, 5.0), 6) + 0.5 * rid(vec3(q * 10.0, 25.0), 6), st = pow(n3(vec3(q * 170.0, 2.0)), 5.0);
    float disc = exp(-r * 3.3) * smoothstep(1.0, 0.72, r + 0.25 * (w.x + 0.0));
    float bulge = exp(-r * r * 160.0) * 1.6 + exp(-r * 13.0) * 1.3;
    float bar = exp(-pow(length(vec2(q.x * 0.5 + q.y * 0.87, (q.y * 0.5 - q.x * 0.87) * 3.2)) * 9.0, 2.0)) * 0.7;
    float young = disc * (arm * 1.7 + spur * 0.5) * smoothstep(0.36, 0.62, cl) * 2.6;
    float haze = disc * (0.55 + 0.9 * arm);
    vec3 col = vec3(1.0, 0.70, 0.42) * (bulge + bar) + mix(vec3(0.95, 0.72, 0.55), vec3(0.55, 0.66, 1.0), smoothstep(0.10, 0.45, r)) * haze * 0.65;
    col += vec3(0.42, 0.60, 1.25) * young * (0.6 + 0.9 * st + 0.5 * fine);
    float hii = pow(sat(fbm(vec3(qs * 26.0, 9.0), 4) * 2.6 - 1.45), 1.5) * arm * disc;
    col += vec3(1.6, 0.35, 0.55) * hii * 3.2;
    float dust = sat(lane * 1.15 * smoothstep(0.05, 0.16, r) + 0.75 * smoothstep(0.42, 0.60, fine) * smoothstep(0.06, 0.2, r)) * smoothstep(1.0, 0.5, r);
    col *= mix(vec3(1.0), vec3(0.20, 0.12, 0.08), dust * 0.85);
    float a = sat((haze * 0.8 + bulge + bar + young) * 2.0);
    o = vec4(pow(sat(col * 0.42), vec3(1.0 / 2.2)), a);
}
