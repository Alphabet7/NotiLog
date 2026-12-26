// Paints the sky of a universe, one face of a cube map at a time. Every universe has a kind, a seed and its own colours.
#include "common.glsl"
#include "noise3.glsl"
in vec2 vUv; out vec4 o;
uniform float uFace;
uniform int uKind;                 // 0 river of gas, 1 city of stars, 2 web, 3 embers, 4 veils
uniform vec3 uSeed, uAxis;
uniform vec3 uC0, uC1, uC2, uC3;   // colours

vec3 warp(vec3 p, int n) { return vec3(fbm(p + 3.1, n), fbm(p + 17.7, n), fbm(p + 41.3, n)) - 0.5; }

vec3 river(vec3 d) {
    vec3 p = d * 1.7 + uSeed;
    vec3 w = warp(p, 5), w2 = warp(p * 1.6 + 4.0 * w + 6.1, 5);
    float a = fbm(p * 1.3 + 3.2 * w2, 8), b = rid(p * 1.5 + 2.4 * w + 5.0, 8), c = fbm(p * 2.4 + 2.6 * w2 + 60.0, 8);
    float band = exp(-3.0 * pow(dot(d, uAxis) + 0.55 * w.x, 2.0));
    float gas = smoothstep(0.36, 0.86, a); gas = gas * gas * (0.12 + 1.5 * band);
    float fil = pow(sat(b * 1.4 - 0.28), 3.6) * (0.10 + 1.6 * band);
    float dust = smoothstep(0.38, 0.60, c) * (0.35 + 0.65 * band);
    float m = smoothstep(0.35, 0.65, fbm(p * 0.9 + 1.7 * w + 11.0, 5));
    float m2 = smoothstep(0.42, 0.7, fbm(p * 1.1 + 2.0 * w2 + 31.0, 5));
    vec3 col = gas * mix(mix(uC3, uC0, m), uC1, m2) * 1.1;
    col += fil * mix(uC0 * 2.4, uC2 * 1.3, m2) * 0.9;
    col += pow(gas * fil, 1.2) * vec3(1.0, 0.85, 0.75) * 1.6;
    return col * (1.0 - 0.9 * dust);
}

// The middle of a great galaxy: a wall of old gold starlight, torn by lanes of soot, with knots of young blue suns.
vec3 city(vec3 d) {
    vec3 ax = uAxis, p = d * 2.0 + uSeed;
    vec3 side = normalize(cross(ax, vec3(0.31, 0.52, 0.80))), fw = cross(side, ax);
    vec3 w = warp(p * 1.1, 6), w2 = warp(p * 2.3 + 2.5 * w, 6);
    float lat = asin(clamp(dot(d, ax), -1.0, 1.0)) + 0.16 * w.x;
    float lon = 1.0 - dot(normalize(d - ax * dot(d, ax)), fw);     // 0 towards the core
    float core = exp(-length(vec2(lat * 2.4, lon * 1.7)) * 3.2);
    float plane = exp(-abs(lat) * (3.0 + 1.6 * lon));
    float clump = fbm(p * 3.0 + 2.6 * w2, 9);
    vec3 col = uC0 * (core * 3.0 + 0.55 * plane * smoothstep(0.30, 0.75, clump)) + uC1 * plane * (0.10 + 1.2 * clump * clump);
    col *= 0.86 + 0.30 * fbm(d * 60.0 + uSeed, 4);
    // soot: long torn filaments, thickest along the plane
    float soot = rid(p * 1.25 + 1.5 * w2 + 3.0, 9), veil = fbm(p * 2.6 + 3.2 * w2 + 21.0, 9);
    float dust = smoothstep(0.30, 0.62, soot * 0.75 + veil * 0.45 - 0.10 + 0.16 * exp(-abs(lat) * 7.0)) * exp(-abs(lat) * 2.0);
    vec3 thru = exp(-dust * vec3(2.2, 3.4, 5.2));
    col = col * thru + uC3 * dust * plane * 0.05;
    float knots = pow(sat(fbm(p * 6.0 + 30.0 + 2.6 * w2, 8) * 2.7 - 1.62), 2.0) * sqrt(plane);
    col += uC2 * knots * 1.0 + uC3 * pow(sat(fbm(p * 5.0 + 71.0 + 2.0 * w2, 8) * 2.6 - 1.45), 2.0) * plane * 2.4;
    return col;
}

// The great web that matter hangs on, seen from inside one of its threads.
vec3 web(vec3 d) {
    vec3 p = d * 2.1 + uSeed, w = warp(p * 0.9, 5);
    float n1 = 1.0 - abs(2.0 * fbm(p * 1.5 + 0.9 * w, 4) / 0.96 - 1.0), n2 = 1.0 - abs(2.0 * fbm(p * 1.5 + 0.9 * w + 23.0, 4) / 0.96 - 1.0);
    float t = pow(n1, 22.0), t2 = pow(n2, 22.0);
    float fine = rid(p * 4.0 + 2.0 * w, 7);
    float thread = max(t, t2) * (0.25 + 1.1 * fine) + 0.30 * pow(fine, 5.0) * smoothstep(0.45, 0.95, max(n1, n2));
    float node = pow(n1 * n2, 14.0);
    vec3 col = mix(uC3 * 2.0, uC0, sat(thread * 1.6)) * thread * 1.15;
    col += uC1 * pow(thread, 2.2) * 0.8 + (uC2 + 0.25) * pow(node, 0.9) * 3.0;
    col += uC3 * 0.10 * smoothstep(0.3, 0.8, fbm(p + w, 4));
    return col * 0.62;
}

// An old universe: nearly everything has gone out.
vec3 embers(vec3 d) {
    vec3 p = d * 1.6 + uSeed, w = warp(p, 5), w2 = warp(p * 2.1 + 3.0 * w + 8.0, 5);
    float smoke = fbm(p * 1.4 + 3.0 * w2, 8), vein = rid(p * 1.9 + 2.2 * w2 + 4.0, 8);
    float band = exp(-4.0 * pow(dot(d, uAxis) + 0.7 * w.y, 2.0));
    float hot = pow(sat(vein * 1.5 - 0.42), 4.0) * (0.08 + 1.4 * band);
    vec3 col = uC3 * pow(smoothstep(0.35, 0.9, smoke), 2.0) * (0.25 + 0.9 * band);
    col += uC0 * hot * 1.2 + uC1 * pow(hot, 1.8) * 2.2 + uC2 * pow(hot, 3.0) * 3.0;
    col *= 1.0 - 0.85 * smoothstep(0.42, 0.66, fbm(p * 2.6 + 2.0 * w + 50.0, 7));
    return col;
}

// Curtains of light that hang along one direction, like an aurora the size of a sky.
vec3 veils(vec3 d) {
    float up = dot(d, uAxis); vec3 fl = d - uAxis * up;
    vec3 q = fl / max(0.25 + 0.75 * sqrt(max(1.0 - up * up, 0.0)), 0.2) * 1.5 + uSeed;
    vec3 w = warp(q, 4) * 1.3; vec3 col = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float s = 1.0 - abs(2.0 * fbm(q * (1.0 + 0.35 * fi) + w + fi * 9.7, 4) / 0.96 - 1.0);
        float base = -0.35 + 0.22 * fi + 0.5 * (n3(q * 0.8 + fi * 5.0) - 0.5);
        float h = up - base;
        float curtain = pow(s, 14.0) * smoothstep(-0.02, 0.05, h) * exp(-max(h, 0.0) * 3.4);
        float rays = 0.45 + 0.9 * fbm(fl * 34.0 + w * 3.0 + fi, 3);
        vec3 c = mix(uC0, uC1, sat(h * 2.6)); c = mix(c, uC2, sat(h * 2.2 - 0.9));
        col += c * curtain * rays * (1.7 - 0.25 * fi);
        col += c * exp(-abs(h) * 5.0) * pow(s, 3.0) * 0.05;
    }
    float gas = pow(smoothstep(0.4, 0.85, fbm(d * 2.3 + uSeed + w * 0.6, 7)), 2.0);
    return col + uC3 * gas * 0.5;
}

void main() {
    vec3 d = normalize(face(vUv, uFace));
    vec3 col = uKind == 0 ? river(d) : uKind == 1 ? city(d) : uKind == 2 ? web(d) : uKind == 3 ? embers(d) : veils(d);
    col = mix(vec3(dot(col, vec3(0.3, 0.5, 0.2))), col, 0.86);
    col += vec3(0.002, 0.004, 0.010);
    o = vec4(pow(sat(col * 0.55), vec3(1.0 / 2.6)), 1.0);
}
