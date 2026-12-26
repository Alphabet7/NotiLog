// The disc's memory of what it was fed: carried round at orbital speed, drifting inwards, fading.
#include "common.glsl"
in vec2 vUv; out vec4 o;
uniform sampler2D uField;
uniform float uDt, uSpin, uFlare;
void main() {
    float r = exp(vUv.y * log(64.0));
    float om = 1.0 / (r * sqrt(r) + uSpin);
    float drift = 0.010 * uDt / sqrt(r);
    vec2 q = vec2(vUv.x - om * uDt / TAU, vUv.y + drift / (r * log(64.0)) * r);
    vec4 f = texture(uField, q);
    vec2 px = 1.0 / vec2(textureSize(uField, 0));
    vec4 n = 0.25 * (texture(uField, q + vec2(px.x, 0)) + texture(uField, q - vec2(px.x, 0)) + texture(uField, q + vec2(0, px.y)) + texture(uField, q - vec2(0, px.y)));
    f = mix(f, n, sat(0.02 * uDt));
    f.r *= exp(-uDt * 0.0035); f.g *= exp(-uDt * 0.012);
    o = min(f, vec4(4.0));
}
