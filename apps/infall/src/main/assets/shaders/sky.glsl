// The real sky: NASA's Gaia-based Milky Way plus catalogue stars drawn as true points,
// so lensing moves, multiplies and brightens them without ever blurring them.
uniform samplerCube uMilky;
uniform sampler2DArray uStars;     // per cell: offset x, offset y, magnitude, colour index
uniform mat3 uSkyRot;              // hole frame -> galactic frame
uniform float uStarGain, uMilkyGain, uStarSize;
#define CELLS 256.0

vec3 cubeUv(vec3 d) {
    vec3 a = abs(d); float f, s, t, m;
    if (a.x >= a.y && a.x >= a.z) { m = a.x; f = d.x > 0.0 ? 0.0 : 1.0; s = d.x > 0.0 ? -d.z : d.z; t = -d.y; }
    else if (a.y >= a.z) { m = a.y; f = d.y > 0.0 ? 2.0 : 3.0; s = d.x; t = d.y > 0.0 ? d.z : -d.z; }
    else { m = a.z; f = d.z > 0.0 ? 4.0 : 5.0; s = d.z > 0.0 ? d.x : -d.x; t = -d.y; }
    return vec3(vec2(s, t) / m * 0.5 + 0.5, f);
}
vec3 faceDir(vec2 uv, float f) {
    vec2 q = uv * 2.0 - 1.0;
    if (f < 0.5) return vec3(1.0, -q.y, -q.x);
    if (f < 1.5) return vec3(-1.0, -q.y, q.x);
    if (f < 2.5) return vec3(q.x, 1.0, q.y);
    if (f < 3.5) return vec3(q.x, -1.0, -q.y);
    if (f < 4.5) return vec3(q.x, -q.y, 1.0);
    return vec3(-q.x, -q.y, -1.0);
}

#ifdef AGE
float gStarCut = 1e6, gStarBig = 0.0; int gStarPart = -1;      // stars hotter than this have burned out; which third of them to draw
#endif
// Catalogue stars near direction g (galactic frame); gx, gy: change per screen pixel; shift: frequency ratio
vec3 starPoints(vec3 g, vec3 gx, vec3 gy, float shift, float pixArea) {
    float foot = max(length(gx), length(gy));
    float s4 = shift * shift; s4 = clamp(s4 * s4, 0.0, 60.0);
    vec3 col = vec3(0.0);
    // Points: solve where each nearby star lands on the screen
    float area = length(cross(gx, gy));
    float cell = 1.4 / CELLS;
#ifdef AGE
    float fade = 1.0 - smoothstep(cell * 0.12, cell * 0.45, gStarBig);      // others take over from here
#else
    float fade = 1.0 - smoothstep(cell * 0.35, cell * 0.9, foot);
#endif
    if (fade > 0.0 && area > 1e-14) {
        vec3 fu = cubeUv(g);
        vec2 base = floor(fu.xy * CELLS - 0.5);
        vec3 nrm = cross(gx, gy);
        float inv = 1.0 / dot(nrm, nrm);
        float mag = clamp(pixArea / area, 0.0, 24.0);          // gravitational magnification
#ifdef AGE
        mag = max(mag, 0.7);                                    // the sky is squeezed small here: keep its stars in sight
#endif
        for (int k = 0; k < 4; k++) {
            vec2 c = base + vec2(k & 1, k >> 1);
            if (any(lessThan(c, vec2(0.0))) || any(greaterThanEqual(c, vec2(CELLS)))) continue;
            vec4 st = texelFetch(uStars, ivec3(ivec2(c), int(fu.z)), 0);
            if (st.b == 0.0) continue;
#ifdef AGE
            if (gStarPart >= 0 && int(hash12(c + fu.z * 17.0) * 2.999) != gStarPart) continue;
#endif
            vec3 sd = normalize(faceDir((c + st.rg) / CELLS, fu.z));
            vec3 e = sd - g;
            vec2 px = vec2(dot(cross(e, gy), nrm), dot(cross(gx, e), nrm)) * inv;
            float m = (st.b * 255.0 - 1.0) / 254.0 * 12.0 - 1.5;
            float flux = exp2(-1.3288 * (m - 4.5)) ;           // 10^(-0.4 dm)
            flux = pow(flux, 0.86) * mag * s4;
            float sig = uStarSize * (0.62 + 0.10 * log2(1.0 + flux));
            float off = dot(px, px) / (sig * sig);
            if (off > 40.0) continue;                          // nowhere near this pixel
            float sp = exp(-0.5 * off) / (sig * sig);
            float ci = st.a * 2.4 - 0.4;
            float T = 4600.0 * (1.0 / (0.92 * ci + 1.7) + 1.0 / (0.92 * ci + 0.62));
#ifdef AGE
            flux *= 1.0 - smoothstep(gStarCut * 0.85, gStarCut * 1.15, T);
#endif
            T *= clamp(shift, 0.2, 5.0);
            col += mix(vec3(1.0), blackbodyHue(T), 0.85) * min(flux * sp, 400.0) * uStarGain * fade;
        }
    }
    return col;
}

#ifdef AGE
#include "age.glsl"
#endif

vec3 sampleSky(vec3 d, vec3 dx, vec3 dy, float shift, float pixArea) {
    vec3 g = uSkyRot * d, gx = uSkyRot * dx, gy = uSkyRot * dy;
#ifdef AGE
    return agedSky(g, gx, gy, shift, pixArea);
#endif
    vec3 mw = pow(textureGrad(uMilky, g, gx, gy).rgb, vec3(2.6));
    float ml = dot(mw, vec3(0.3, 0.55, 0.15));
    mw = max(mix(vec3(ml), mw, 1.35), 0.0) * (ml / (ml + 0.05)) * uMilkyGain;   // darker haze, richer colour
    float s4 = shift * shift; s4 = clamp(s4 * s4, 0.0, 60.0);
    vec3 tint = blackbodyHue(5800.0 * clamp(shift, 0.15, 6.0)) / max(blackbodyHue(5800.0), 1e-3);
    return mw * tint * s4 + starPoints(g, gx, gy, shift, pixArea);
}
