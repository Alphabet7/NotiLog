// Matter that has settled into the disc is handed over to the disc's own (phi, log r) picture.
#include "common.glsl"
uniform sampler2D uPos, uVel;
uniform float uDiscOut, uDt;
flat out vec4 vCol;
void main() {
    ivec2 t = ivec2(gl_VertexID & 255, gl_VertexID >> 8);
    vec4 p = texelFetch(uPos, t, 0), v = texelFetch(uVel, t, 0);
    gl_Position = vec4(3.0, 3.0, 0.0, 1.0); gl_PointSize = 1.0; vCol = vec4(0.0);
    float r = length(p.xy);
    if (p.w < 2.0 || r < 1.7 || r > uDiscOut || abs(p.z) > 0.12 * r) return;
    float age = p.w - 2.0;
    gl_Position = vec4(fract(atan(p.y, p.x) / TAU) * 2.0 - 1.0, log(r) / log(64.0) * 2.0 - 1.0, 0.0, 1.0);
    gl_PointSize = 5.0;
    float k = smoothstep(5.0, 40.0, age) * uDt;
    vCol = vec4(0.0040, 0.0050 * (0.4 + v.w), 0.0, 0.0) * k;
}
