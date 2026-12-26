#include "common.glsl"
#include "lens.glsl"
uniform sampler2D uPos, uVel, uSkin, uNorm;
uniform vec3 uRight, uUp, uFwd;        // view basis; projection given as tangents
uniform vec4 uProj;                    // scale x, y, offset x, y : ndc = dir.xy / dir.z * scale + offset
uniform vec4 uV[4];
uniform mat3 uR[4];
uniform samplerCube uPano; uniform mat3 uToWorld; uniform float uShards;
uniform int uSolid;                    // 1: intact objects, 0: glowing debris
uniform float uViewH, uDiscIn, uDiscOut, uTemp, uLight, uSolidGain;
flat out vec4 vCol;
flat out float vSoft;
flat out vec3 vDir;                    // streak direction on screen, half width / half length
void main() {
    int id = gl_VertexID; ivec2 t = ivec2(id & 255, id >> 8);
    vec4 p = texelFetch(uPos, t, 0), v = texelFetch(uVel, t, 0);
    gl_Position = vec4(3.0, 3.0, 3.0, 1.0); gl_PointSize = 1.0; vCol = vec4(0.0); vSoft = 0.0; vDir = vec3(1.0, 0.0, 1.0);
    bool solid = p.w > 0.5 && p.w < 1.5;
    if (p.w < 0.5 || solid != (uSolid == 1)) return;
    vec3 ax, side; float al;
    vec4 d = lensDir(p.xyz, gl_InstanceID, ax, side, al);
    vec3 e = vec3(dot(d.xyz, uRight), dot(d.xyz, uUp), dot(d.xyz, uFwd));
    if (e.z < 0.02) return;
    vec2 ndc = e.xy / e.z * uProj.xy + uProj.zw;
    if (any(greaterThan(abs(ndc), vec2(1.1)))) return;
    // Is it behind the disc along its own bent ray?
    vec3 ch = -ax, N = cross(ch, side);
    vec3 l = cross(N, vec3(0, 0, 1)); float ll = length(l), front = 1.0;
    if (ll > 1e-3) {
        l /= ll; float pd = atan(dot(l, side), dot(l, ch)); if (pd < 0.0) pd += PI;
        if (pd < d.w) {
            float rd = 1.0 / max(sweepU(1.0 / length(uCam), al, pd), 1e-3);
            front = 1.0 - 0.8 * smoothstep(uDiscIn, uDiscIn * 1.3, rd) * (1.0 - smoothstep(uDiscOut * 0.5, uDiscOut * 0.95, rd));
        }
    }
    float dist = max(length(uCam - p.xyz), 0.2);
    // Lensing also magnifies: brighter near the Einstein ring
    float mag = clamp(abs(sin(d.w) / max(sin(al), 1e-3)) , 0.0, 1.0);
    int s = clamp(t.y / 64, 0, 3);
    vec4 skin = texelFetch(uSkin, t, 0), nn = texelFetch(uNorm, t, 0);
    float r = length(p.xyz);
    vec3 heatC = blackbodyHue(1200.0 + 4200.0 * sat(v.w * 0.6));
    if (solid) {
        float px = uV[s].w * nn.w * 0.255 * 2.0 / dist * uProj.y * 0.5 * uViewH;
        gl_PointSize = clamp(px, 1.5, 40.0);
        vec3 n = normalize(nn.xyz * 2.0 - 1.0);
        n = normalize(uR[s] * n);
        vec3 toHole = -p.xyz / r;
        float nl = dot(n, toHole);
        float wrap = sat(nl * 0.8 + 0.2);
        vec3 light = blackbodyHue(uTemp) * uLight * (30.0 / (r * r + 12.0));
        vec3 base = skin.rgb * skin.rgb;
        vec3 c = base * (light * wrap * wrap + vec3(0.05, 0.06, 0.09) * uSolidGain * (0.6 + 0.4 * n.z));
        c += base * skin.a * 5.0;                                 // things that shine by themselves
        c = mix(c, c * 0.4 + heatC * 1.6, sat(v.w * 0.9 - 0.12));        // the tide heats it
        vCol = vec4(c * front, front > 0.6 ? 1.0 : 0.35);
        vSoft = 0.0;
        gl_Position = vec4(ndc, clamp(dist / 200.0, 0.0, 1.0) * 2.0 - 1.0, 1.0);
    } else {
        float age = p.w - 2.0;
        float rnd = hash12(vec2(t) + 3.1);
        float px = (0.018 + 0.03 * rnd * rnd) / dist * uProj.y * 0.5 * uViewH;
        // Each spark is drawn as the short path it travels: along its motion in the direct view,
        // along the ring in the lensed one.
        vec2 dir; float len;
        if (gl_InstanceID == 0) {
            vec3 w = v.xyz - dot(v.xyz, d.xyz) * d.xyz;
            dir = vec2(dot(w, uRight), dot(w, uUp)); len = length(dir) + 1e-5; dir /= len;
            len = len * 1.5 / dist * uProj.y * 0.5 * uViewH;
        } else {
            vec3 w = cross(ax, side); dir = normalize(vec2(dot(w, uRight), dot(w, uUp)) + 1e-5);
            len = px * 5.0;
        }
        float wd = clamp(px, 0.9, 4.0), sz = clamp(len, wd, 22.0);
        gl_PointSize = 2.0 * sz + 2.0;
        vDir = vec3(dir.x, -dir.y, wd / sz);
        vec3 own = skin.rgb * skin.rgb * (0.35 + skin.a * 3.0);
        if (uShards > 0.5 && t.y >= 192) { vec4 pn = textureLod(uPano, uToWorld * p.xyz, 2.0); own = pn.rgb / max(pn.a, 0.05) * 1.1; }
        vec3 c = mix(own + heatC * 0.25, heatC * 1.5, sat(v.w * 0.55 + age * 0.004));
        // orbital Doppler, first order
        float dop = 1.0 / max(1.0 + dot(v.xyz, normalize(p.xyz - uCam)), 0.3); dop = dop * dop * dop;
        float fade = smoothstep(0.0, 3.0, age) * smoothstep(1.6, 3.2, r) * (1.0 - smoothstep(220.0, 420.0, age));
        fade = max(fade, 1.0 - smoothstep(0.0, 6.0, age));
        float br = min(px * px / (wd * sz), 1.0) * 1.6 * (gl_InstanceID == 1 ? 0.35 + 0.65 * mag : 1.0);
        vCol = vec4(c * dop * fade * front * br * uLight * 0.55, 0.0);
        vSoft = 1.0;
        gl_Position = vec4(ndc, clamp(dist / 200.0, 0.0, 1.0) * 2.0 - 1.0, 1.0);
    }
}
