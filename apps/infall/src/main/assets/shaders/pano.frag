// Paints what the camera sees now into the picture of the surroundings.
#include "common.glsl"
in vec2 vUv; out vec4 o;
uniform sampler2D uNoise;
#include "room.glsl"
uniform float uFace, uBlend;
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
    float ok; vec2 uv = camUv(normalize(face(vUv, uFace)) * uToWorld, ok);
    if (ok <= 0.0) discard;
    float a = ok * uBlend;
    o = vec4(textureLod(uCamTex, uv, 1.0).rgb * a, a);     // blended over what was there
}
