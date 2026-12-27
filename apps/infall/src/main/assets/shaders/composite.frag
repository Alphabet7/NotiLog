// Full resolution: put the real sky behind the traced light, add glow, develop the picture.
#include "common.glsl"
uniform sampler2D uNoise;
#include "sky.glsl"
#ifdef ROOM
#include "room.glsl"
uniform sampler2D uDepth;                  // real distance in metres, 0 = unknown
uniform float uHoleDist, uHasDepth;
#endif
#ifdef WORLDS
#include "worlds.glsl"
#endif
#ifdef HOLLOW
#include "hollow.glsl"
#endif
in vec2 vUv;
out vec4 o;
uniform sampler2D uTrace, uBend, uBloom;
uniform vec2 uTraceSize, uOutSize, uSub;
uniform vec3 uRay0, uRayX, uRayY;
uniform float uBloomGain;
#ifdef AGE
uniform vec3 uRadial; uniform float uLast;                       // the whole sky pressed into one line, just before the end
#endif

#include "film.glsl"

void main() {
    vec3 dir = normalize(uRay0 + vUv.x * uRayX + vUv.y * uRayY);
    vec4 L = texture(uTrace, vUv);
    // Bend is smooth except at the shadow's edge: blend only neighbours whose light escaped.
    vec2 p = (vUv - uSub) * uTraceSize - 0.5; ivec2 i = ivec2(floor(p)); vec2 f = p - vec2(i);
    ivec2 mx = ivec2(uTraceSize) - 1;
    vec4 sum = vec4(0.0); float ws = 1e-6;
    vec4 bs[4];
    for (int k = 0; k < 4; k++) bs[k] = texelFetch(uBend, clamp(i + ivec2(k & 1, k >> 1), ivec2(0), mx), 0);
    vec4 b0 = bs[(f.x >= 0.5 ? 1 : 0) + (f.y >= 0.5 ? 2 : 0)];
    for (int k = 0; k < 4; k++) {
        ivec2 c = ivec2(k & 1, k >> 1);
        vec4 b = bs[k];
        vec2 wv = mix(1.0 - f, f, vec2(c));
#ifdef WORLDS
        bool same = floor(b.w * 0.5) == floor(b0.w * 0.5);
#else
        bool same = b.w * b0.w >= 0.0;
#endif
        float w = (same ? 1.0 : 0.0) * wv.x * wv.y * exp(-12.0 * dot(b.xyz - b0.xyz, b.xyz - b0.xyz)) + 1e-5;
        sum += b * w; ws += w;
    }
    vec4 b = sum / ws;
    vec3 d = normalize(dir + b.xyz);
    vec3 col = L.rgb;
    vec3 dx = dFdx(d), dy = dFdy(d);
    float pixArea = length(cross(uRayX / uOutSize.x, uRayY / uOutSize.y)) / dot(uRay0 + 0.5 * uRayX + 0.5 * uRayY, uRay0 + 0.5 * uRayX + 0.5 * uRayY);
    if (L.a > 0.002) {
#ifdef WORLDS
        int world = int(b0.w * 0.5); float x = b.w - 2.0 * float(world);
        col += L.a * sampleWorld(world, d, dx, dy, x / max(1.0 - x, 1e-4), pixArea);
#else
#ifdef ROOM
        {
            float foot = max(length(dx), length(dy)) / sqrt(max(pixArea, 1e-12));
            float lod = clamp(log2(max(foot, 1.0)) - 0.2, 0.0, 6.0);
            vec4 rm = sampleRoom(d, b.w * uEnvR, lod);
            vec3 beyond = rm.a < 0.999 ? sampleSky(d, dx, dy, 1.0, pixArea) : vec3(0.0);
            col += L.a * mix(beyond, rm.rgb, rm.a);
        }
#else
        col += L.a * sampleSky(d, dx, dy, b.w, pixArea);
#endif
#endif
    }
#ifdef AGE
    if (uLast > 0.0) {
        // thinner than a pixel by now, so it's drawn as what it is: all the light there ever was, side by side
        float hgt = dot(dir, uRadial), w = max(length(vec2(dFdx(hgt), dFdy(hgt))), 1e-5), y = hgt / w; vec3 t1 = normalize(cross(uRadial, vec3(0.0, 0.0, 1.0)));
        float along = atan(dot(dir, cross(uRadial, t1)), dot(dir, t1)) / TAU;
        vec4 nz = textureLod(uNoise, vec2(along * 3.0, 0.31), 1.0); float b = 0.35 + 2.2 * nz.r * nz.g + 1.2 * smoothstep(0.55, 0.8, nz.b);
        vec3 hue = mix(vec3(0.72, 0.84, 1.12), vec3(1.10, 0.92, 0.74), smoothstep(0.35, 0.7, nz.a));
        col += uLast * (hue * b * 5.0 * exp(-0.5 * y * y / 0.9) + vec3(0.62, 0.74, 1.0) * (0.16 * exp(-abs(hgt) * 60.0) + 0.028 * exp(-abs(hgt) * 9.0)));
    }
#endif
    vec3 bl = texture(uBloom, vUv).rgb;
    // glow around bright gas, but no grey haze inside the shadow: on this screen black should be black
    float bm = max(bl.r, max(bl.g, bl.b));
    col = col * (1.0 - uBloomGain) + bl * uBloomGain * bm / (bm + 0.35);
#if defined(ROOM) && !defined(WORLDS)
    // Real things standing in front of the hole stay in front of it.
    if (uHasDepth > 0.0) {
        float ok; vec2 cuv = camUv(dir, ok);
        float z = texture(uDepth, cuv).r;
        float front = z > 0.05 ? smoothstep(uHoleDist * 0.86, uHoleDist * 0.78, z) * uHasDepth * (1.0 - uDevour) : 0.0;
        if (front > 0.0) col = mix(col, sampleRoom(dir, uEnvR, 0.0).rgb + bl * uBloomGain * 0.6, front);
    }
#endif
#ifdef HOLLOW
    vec4 hw = hollow(vUv);
    col = mix(col, hw.rgb + bl * 0.05, hw.a);
#endif
    o = develop(col);
}
