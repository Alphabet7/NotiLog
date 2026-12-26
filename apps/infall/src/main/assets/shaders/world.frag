// Paints the surface of a world into a cube map: r height or bands, g clouds, b lights or heat, a detail.
#include "common.glsl"
#include "noise3.glsl"
in vec2 vUv; out vec4 o;
uniform float uFace; uniform int uKind; uniform vec3 uSeed;
vec3 warp(vec3 p, int n) { return vec3(fbm(p + 3.1, n), fbm(p + 17.7, n), fbm(p + 41.3, n)) - 0.5; }
void main() {
    vec3 d = normalize(face(vUv, uFace)), s = uSeed;
    if (uKind == 0) {                                                  // gas giant: sheared belts and storms
        vec3 q = vec3(d.x * 2.0, d.y * 2.0, d.z * 11.0) + s;
        vec3 w = warp(vec3(d.xy * 3.0, d.z * 7.0) + s, 6);
        float bands = fbm(vec3(s.x, s.y, d.z * 7.0 + 0.9 * w.x), 5);
        float curl = fbm(q * 1.3 + vec3(3.4, 3.4, 0.9) * w, 8);
        float fil = rid(vec3(d.xy * 5.0, d.z * 26.0) + 3.5 * w + s, 7);
        float spot = 0.0;
        for (int i = 0; i < 5; i++) { float fi = float(i); vec3 c = normalize(vec3(sin(fi * 2.4 + s.x), cos(fi * 2.4 + s.x), 0.75 * sin(fi * 1.7 + s.z))); vec3 e = d - c; float k = length(vec3(e.xy, e.z * 1.9)) * (5.0 + 3.0 * fi); spot = max(spot, exp(-k * k)); }
        o = vec4(sat(bands * 1.3 - 0.15), curl, spot, fil);
    } else if (uKind == 1) {                                           // ocean world with someone on it
        vec3 p = d * 1.35 + s, w = warp(p, 6);
        float h = fbm(p * 1.5 + 1.1 * w, 10) + 0.10 * (rid(p * 4.0 + w, 7) - 0.45);
        float land = smoothstep(0.500, 0.515, h);
        vec3 cw = warp(vec3(d.xy, d.z * 1.7) * 1.6 + s + 9.0, 6);
        float swirl = fbm(vec3(d.xy * 2.6, d.z * 4.0) + s + 3.4 * cw, 9);
        float cloud = smoothstep(0.50, 0.74, swirl + 0.10 * (fbm(d * 26.0 + 6.0 * cw, 5) - 0.5));
        // lights: along coasts and rivers, in clusters, joined by threads
        float coast = exp(-pow((h - 0.525) * 34.0, 2.0)) + 0.35 * exp(-pow((h - 0.56) * 18.0, 2.0));
        float region = smoothstep(0.44, 0.62, fbm(d * 3.1 + s + 13.0, 4));
        float town = 0.0;                                              // cities: bright hearts, thinning suburbs
        for (int k = 0; k < 3; k++) {
            float f = 15.0 * exp2(float(k)); vec3 q = d * f + s * 3.0, id = floor(q);
            for (int m = 0; m < 8; m++) {
                vec3 c = id + vec3(m & 1, (m >> 1) & 1, m >> 2) - 0.0 * id;
                float r1 = h31(c + 0.5), r2 = h31(c + 7.5), r3 = h31(c + 13.5), size = h31(c + 29.5);
                float dd = length(q - c - 0.5 * (vec3(r1, r2, r3) - 0.5));
                town += step(0.60, size) * (exp(-dd * dd * 70.0) * 1.6 + exp(-dd * 9.0) * 0.40) * size / (1.0 + 0.4 * float(k));
            }
        }
        float grid = pow(n3(d * 300.0 + s), 2.0) * 1.5 + 0.7 * pow(n3(d * 150.0 - s), 2.0);
        float road = pow(1.0 - abs(2.0 * fbm(d * 11.0 + s + 5.0, 5) / 0.96 - 1.0), 60.0) + pow(1.0 - abs(2.0 * fbm(d * 13.0 + s + 35.0, 5) / 0.96 - 1.0), 60.0);
        float lights = land * region * (0.30 + 0.9 * coast) * (town * (0.03 + 1.7 * grid) + road * 0.13 * (0.3 + grid));
        o = vec4(sat((h - 0.3) * 2.2), cloud, sat(lights * 1.6), fbm(d * 40.0 + s, 5));
    } else {                                                           // a star's boiling skin
        vec3 p = d * 5.0 + s, w = warp(p, 4);
        float cell = 0.0, a = 0.6; vec3 pp = p * 3.4 + 1.3 * w;
        for (int i = 0; i < 4; i++) { float n = abs(2.0 * n3(pp) - 1.0); cell += a * n; pp = M * pp * 2.1; a *= 0.5; }
        float big = fbm(d * 1.6 + s + 0.6 * w, 6), spot = smoothstep(0.60, 0.72, fbm(d * 2.6 + s + 20.0, 5));
        float arc = pow(rid(p * 1.3 + 1.2 * w, 7), 3.0);
        o = vec4(sat(cell), big, spot, arc);
    }
}
