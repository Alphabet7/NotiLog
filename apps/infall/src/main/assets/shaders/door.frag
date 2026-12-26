// The doorway in your room, or your room in the doorway once you've gone through. One pass, full resolution;
// a small copy (LOW) of the same picture feeds the glow.
#define DOOR
#include "common.glsl"
uniform sampler2D uNoise;
#include "sky.glsl"
#include "room.glsl"
#include "worlds.glsl"
vec3 roomLight(vec3 d) { return sampleRoom(d, uEnvR, 2.0).rgb; }
#include "door.glsl"
in vec2 vUv;
out vec4 o;
uniform vec3 uRay0, uRayX, uRayY; uniform vec2 uOutSize;
uniform mat3 uToHole;                      // y-up metres -> the room code's own axes
uniform float uPerM;                       // its units in a metre
#ifndef LOW
uniform sampler2D uBloom, uDepth; uniform float uBloomGain, uHasDepth, uHoleDist;
#include "film.glsl"
#endif
void main() {
    vec3 dir = normalize(uRay0 + vUv.x * uRayX + vUv.y * uRayY);
    vec3 m = uRay0 + 0.5 * uRayX + 0.5 * uRayY; float pixArea = length(cross(uRayX / uOutSize.x, uRayY / uOutSize.y)) / dot(m, m), pix = sqrt(pixArea);
    vec3 e = throughDoor(dir); vec3 col;
    vec3 ddx = dFdx(e), ddy = dFdy(e);
    if (gSide < 0.5) {
        vec3 X = gAt;                                        // on the wall, or on the floor if that is in the way
        if (uFloor < 0.0 && X.y < uFloor / uPerM && e.y < -1e-3) X += e * ((uFloor / uPerM - X.y) / e.y);
        vec3 v = uToHole * (X * uPerM) - (uSideNow < 0.5 ? uCamPos : vec3(0.0)); float dist = length(v); v /= dist;
        float lod = clamp(log2(max(max(length(ddx), length(ddy)) / pix, 1.0)) - 0.2, 0.0, 6.0);
        col = sampleRoom(v, dist, lod).rgb;
    } else col = shore(gAt, e, pix, pixArea);
    // a thin blue ring where paths wind round the throat
#ifdef LOW
    o = vec4(min(col, vec3(30.0)), 1.0);
#else
    vec3 bl = texture(uBloom, vUv).rgb; float bm = max(bl.r, max(bl.g, bl.b));
    float g = gSide > 0.5 || uSideNow > 0.5 ? uBloomGain : uBloomGain * 0.5;
    col = col * (1.0 - g) + bl * g * bm / (bm + 0.35);
    if (uHasDepth > 0.0 && uSideNow < 0.5) {                 // your hand in front of it stays in front of it
        vec3 hd = uToHole * dir; float ok; vec2 cuv = camUv(hd, ok); float z = texture(uDepth, cuv).r;
        float front = z > 0.05 ? smoothstep(uHoleDist * 0.94, uHoleDist * 0.86, z) * uHasDepth : 0.0;
        if (front > 0.0) col = mix(col, sampleRoom(hd, uEnvR, 0.0).rgb, front);
    }
    o = develop(col);
#endif
}
