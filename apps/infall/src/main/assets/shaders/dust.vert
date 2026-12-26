// Motes drifting on both sides of the glass: the cheapest, strongest proof that the window is deep.
#include "common.glsl"
uniform vec3 uEye;                        // viewer's eye, metres, screen centre = origin, +z towards the viewer
uniform vec2 uHalf;                       // half the screen size in metres
uniform float uClock, uViewH;
uniform vec3 uLampPos, uLampCol;
flat out vec4 vCol;
float h(float n) { return fract(sin(n * 12.9898) * 43758.5453); }
void main() {
    float i = float(gl_VertexID);
    vec3 p = vec3(h(i) * 2.0 - 1.0, h(i + 0.37) * 2.0 - 1.0, h(i + 0.71));
    p.xy *= uHalf * 1.7; p.z = mix(-0.30, 0.045, p.z);
    p += vec3(sin(uClock * 0.11 + i), cos(uClock * 0.09 + i * 1.7), sin(uClock * 0.07 + i * 2.3)) * 0.006;
    float t = uEye.z / (uEye.z - p.z);
    vec2 s = uEye.xy + (p.xy - uEye.xy) * t;
    gl_Position = vec4(s / uHalf, 0.0, 1.0);
    float size = mix(0.00016, 0.00055, pow(h(i + 0.13), 2.0)) * t / uHalf.y * uViewH * 0.5;
    float blur = abs(p.z + 0.05) * 0.010 / uHalf.y * uViewH * 0.5;
    float px = size + blur;
    gl_PointSize = clamp(px * 2.0, 2.0, 64.0);
    float d = length(p - uLampPos);
    vCol = vec4(uLampCol * 0.55 * (size * size / (px * px)) * (0.02 / (d * d + 0.01)), 0.0);
}
