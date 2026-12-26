in vec2 vUv; out vec4 o; uniform sampler2D uSrc, uHi; uniform vec2 uPx; uniform float uMix;
vec3 s(vec2 d) { return texture(uSrc, vUv + d * uPx).rgb; }
void main() {
    vec3 c = s(vec2(0)) * 4.0 + (s(vec2(-1, 0)) + s(vec2(1, 0)) + s(vec2(0, -1)) + s(vec2(0, 1))) * 2.0 + s(vec2(-1, -1)) + s(vec2(1, -1)) + s(vec2(-1, 1)) + s(vec2(1, 1));
    o = vec4(mix(texture(uHi, vUv).rgb, c / 16.0, uMix), 1.0);
}
