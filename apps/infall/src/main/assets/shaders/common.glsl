#define PI 3.14159265359
#define TAU 6.28318530718
#define sat(x) clamp(x, 0.0, 1.0)

float hash12(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

// Interleaved gradient noise: cheap, well distributed dither.
float ign(vec2 p) { return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715)))); }

// Colour of a glowing black body (linear sRGB, brightest channel = 1), from the CIE-integrated table.
uniform sampler2D uPlanck;
vec3 blackbodyHue(float T) {
    return textureLod(uPlanck, vec2(log(clamp(T, 800.0, 40000.0) / 800.0) / 3.912023, 0.5), 0.0).rgb;
}
