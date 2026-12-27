// Draws one band of the gas map: the clouds and the threads half way up the slab.
#include "common.glsl"
#include "kerr.glsl"
#include "disc.glsl"
#include "gasmap.glsl"
in vec2 vUv; out vec4 o;
uniform float uBand;
void main() {
    float row = (vUv.y * (uGasRows.w + 2.0) - 1.0) / uGasRows.w;            // a row to spare on either side
    float r = max(gasRad(uGasRows.y + (uBand + row) / GAS_BANDS / uGasRows.z), 1.0);
    o = vec4(gasParts(r, vUv.x * TAU, 0.0, clamp(log2(uPix * uCamR / r * 512.0 * 1.6), 0.0, 5.0)), 0.0, 1.0);
}
