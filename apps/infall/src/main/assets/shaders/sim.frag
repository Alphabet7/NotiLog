// Everything you throw in is a cloud of particles on its own relativistic orbit. While the object holds
// together they ride along; once the tide beats its strength they let go, one by one, and gravity does
// the rest. Nothing here is animated by hand: the stretching and the streams come out of the orbits.
#include "common.glsl"
layout(location = 0) out vec4 oPos;    // xyz, state: 0 gone, 1 attached, 2+ free (2 + age)
layout(location = 1) out vec4 oVel;    // xyz, heat
uniform sampler2D uPos, uVel, uShape;  // uShape: local position, strength
uniform vec4 uC[4];                    // object centre, tide (1 = starts to break)
uniform vec4 uV[4];                    // velocity, size
uniform mat3 uR[4];
uniform vec4 uSpin4[4];                // angular velocity, mode: 0 idle, 1 spawn, 2 fly
uniform float uDt, uSpin, uDiscOut, uIsco;
uniform float uFront, uEnvR, uSeed;     // the room being swallowed: how far, how big, a changing number

vec3 pull(vec3 x, vec3 v) {
    float r2 = dot(x, x), r = sqrt(r2);
    vec3 L = cross(x, v);
    vec3 a = -x / (r2 * r) * (1.0 + 3.0 * dot(L, L) / r2);
    // frame dragging (gravitomagnetic part)
    vec3 rh = x / r;
    vec3 B = -2.0 * uSpin / (r2 * r) * (vec3(0, 0, 1) - 3.0 * rh.z * rh);
    return a + 0.5 * cross(v, B) * smoothstep(1.5, 4.0, r);
}
void main() {
    ivec2 id = ivec2(gl_FragCoord.xy);
    int s = clamp(id.y / 64, 0, 3);
    vec4 p = texelFetch(uPos, id, 0), v = texelFetch(uVel, id, 0);
    vec4 sh = texelFetch(uShape, id, 0);
    vec4 c = uC[s], cv = uV[s]; float mode = uSpin4[s].w;
    float rnd = hash12(vec2(id) + 7.3);
    if (mode > 0.5 && mode < 1.5) { p = vec4(0, 0, 0, sh.w > 0.0 ? 1.0 : 0.0); v = vec4(0); }
    if (mode > 2.5 && p.w < 0.5) {
        // shards of the room: a few new ones each step, from all around, already falling
        float roll = hash12(vec2(id) * 0.71 + uSeed);
        if (roll < 0.030 * uDt) {
            float zz = hash12(vec2(id) + uSeed * 3.1) * 2.0 - 1.0, an = hash12(vec2(id) * 1.3 + uSeed * 5.7) * TAU;
            vec3 n = vec3(sqrt(1.0 - zz * zz) * vec2(cos(an), sin(an)), zz);
            float r0 = uEnvR * (0.25 + 0.5 * rnd);
            vec3 tan_ = normalize(cross(vec3(0, 0, 1), n) + 1e-4);
            p = vec4(n * r0, 2.0); v = vec4(-n * (0.35 + 0.25 * roll * 33.0) + tan_ * (4.6 / r0) * (0.6 + rnd), 0.1);
        }
    }
    if (p.w > 0.5 && p.w < 1.5) {
        vec3 rh = normalize(c.xyz);
        vec3 off = uR[s] * sh.xyz * cv.w;
        float along = dot(off, rh), t = c.w;
        float st = 1.0 + 0.55 * t * t;
        vec3 o2 = rh * along * st + (off - rh * along) / sqrt(st);
        vec3 np = c.xyz + o2;
        vec3 nv = cv.xyz + cross(uSpin4[s].xyz, o2) + rh * along * 0.16 * t;
        p.xyz = np; v.xyz = nv;
        v.w = t * t * 0.5;
        float hold = 0.55 + 0.75 * sh.w * rnd + 0.55 * (1.0 - abs(along) / cv.w);
        if (t > hold) { p.w = 2.0; v.xyz += (vec3(hash12(vec2(id) + 1.1), hash12(vec2(id) + 2.2), rnd) - 0.5) * 0.012; }
    } else if (p.w > 1.5) {
        float dt = uDt * 0.25;
        for (int i = 0; i < 4; i++) {
            float r = length(p.xyz);
            vec3 a = pull(p.xyz, v.xyz);
            // friction with the gas already in orbit
            float z = p.z / (0.09 * r + 0.05);
            float in_ = exp(-z * z) * smoothstep(uDiscOut * 1.3, uDiscOut * 0.7, r) * smoothstep(1.6, 2.4, r);
            vec3 orb = normalize(vec3(-p.y, p.x, 0.0) + 1e-5) / sqrt(r) * (1.0 - 0.25 / r);
            float age = p.w - 2.0;
            vec3 rel = orb - v.xyz;
            float k = in_ * (0.05 + 0.10 * rnd) * smoothstep(0.0, 25.0, age);
            a += rel * k + vec3(0, 0, -p.z * 0.03 * k);
            a -= p.xyz / r * k * 0.012;
            v.w = mix(v.w, 0.35 + 6.0 * dot(rel, rel) * in_ + 0.9 * smoothstep(12.0, 2.5, r), 0.05);
            v.xyz += a * dt; p.xyz += v.xyz * dt;
        }
        p.w += uDt;
        float r = length(p.xyz);
        float vl = length(v.xyz); if (vl > 1.0) v.xyz /= vl;
        if (r < 2.15 || r > 220.0 || p.w > 420.0 + 300.0 * rnd) p.w = 0.0;
    }
    oPos = p; oVel = v;
}
