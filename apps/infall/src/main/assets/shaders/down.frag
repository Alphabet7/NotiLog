in vec2 vUv; out vec4 o; uniform sampler2D uSrc; uniform vec2 uPx; uniform float uFirst;
vec3 s(vec2 d) { vec3 c = min(texture(uSrc, vUv + d * uPx).rgb, vec3(300.0)); return c; }
float k(vec3 c) { return uFirst > 0.5 ? 1.0 / (1.0 + max(c.r, max(c.g, c.b))) : 1.0; }   // tames fireflies
void main() {
    vec3 e = s(vec2(0)), a = s(vec2(-2, 2)), b = s(vec2(0, 2)), c = s(vec2(2, 2)), d = s(vec2(-2, 0)), f = s(vec2(2, 0)),
         g = s(vec2(-2, -2)), h = s(vec2(0, -2)), i = s(vec2(2, -2)), j = s(vec2(-1, 1)), l = s(vec2(1, 1)), m = s(vec2(-1, -1)), n = s(vec2(1, -1));
    vec3 g0 = (j + l + m + n) * 0.25, g1 = (a + b + d + e) * 0.25, g2 = (b + c + e + f) * 0.25, g3 = (d + e + g + h) * 0.25, g4 = (e + f + h + i) * 0.25;
    float w0 = 0.5 * k(g0), w1 = 0.125 * k(g1), w2 = 0.125 * k(g2), w3 = 0.125 * k(g3), w4 = 0.125 * k(g4);
    o = vec4((g0 * w0 + g1 * w1 + g2 * w2 + g3 * w3 + g4 * w4) / (w0 + w1 + w2 + w3 + w4), 1.0);
}
