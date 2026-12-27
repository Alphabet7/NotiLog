// Draws one band of the gas map: thickness and heat at four heights through the slab.
#include "common.glsl"
#include "kerr.glsl"
#include "disc.glsl"
#include "gasmap.glsl"
in vec2 vUv; layout(location = 0) out vec4 o; layout(location = 1) out vec4 p;
uniform float uBand;
void main() {
    float row = (vUv.y * (uGasRows.w + 2.0) - 1.0) / uGasRows.w;            // a row to spare on either side
    float r = max(gasRad(uGasRows.y + (uBand + row) / GAS_BANDS / uGasRows.z), 1.0), ph = vUv.x * TAU;
    float lod = clamp(log2(uPix * uCamR / r * 512.0 * 1.6), 0.0, 5.0);
    vec2 a = gas(r, ph, -0.9, lod), b = gas(r, ph, 0.3, lod), c = gas(r, ph, -0.3, lod), d = gas(r, ph, 0.9, lod);
    o = vec4(sqrt(a.x / 2.7), a.y * 0.5, sqrt(b.x / 2.7), b.y * 0.5); p = vec4(sqrt(c.x / 2.7), c.y * 0.5, sqrt(d.x / 2.7), d.y * 0.5);
}
