// What the gas looks like at every temperature, once, instead of again for every ray: a row for each universe.
#include "common.glsl"
#include "kerr.glsl"
#include "disc.glsl"
in vec2 vUv; out vec4 o;
uniform vec3 uTemps;
void main() { int k = int(gl_FragCoord.y); gTemp = k == 0 ? uTemps.x : k == 1 ? uTemps.y : uTemps.z; o = vec4(glowOf(400.0 * exp(vUv.x * 6.9078)), 1.0); }
