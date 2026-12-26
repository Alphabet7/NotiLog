// The live room as the sky: the current camera picture where the bent ray ends up inside it,
// otherwise a picture of the surroundings that builds up as you look around.
uniform sampler2D uCamTex;
uniform samplerCube uPano;                 // in the room's own directions, premultiplied: alpha = how well we know that one
uniform mat3 uToWorld;                     // hole axes -> room directions
uniform mat3 uToView;                      // hole axes -> camera view axes (x right, y up, -z forward)
uniform vec4 uViewProj;                    // P00, P11, P02, P12
uniform mat3 uNdcToTex;                    // screen position -> camera texture position
uniform vec2 uCamSize;
uniform vec3 uCamPos, uUpH;                // camera position and "up" in the hole's axes (M)
uniform float uEnvR, uFloor;               // distance of the walls, height of the floor (M; > 0 = none)
uniform float uRoomDim, uRoomLight, uRoomTemp, uDevour, uHdrRoom;

vec3 toLin(vec3 c) { return c * (c * (c * 0.305306011 + 0.682171111) + 0.012522878); }

#ifdef DOOR
uniform float uLive;                       // 0 = you've stepped out: the room is only remembered
#endif
vec2 camUv(vec3 d, out float ok) {
#ifdef DOOR
    if (uLive < 0.5) { ok = 0.0; return vec2(0.5); }
#endif
    vec3 v = uToView * d;
    if (v.z > -0.05) { ok = 0.0; return vec2(0.5); }
    vec2 ndc = v.xy * uViewProj.xy / -v.z - uViewProj.zw;
    vec2 uv = (uNdcToTex * vec3(ndc, 1.0)).xy;
    vec2 e = min(uv, 1.0 - uv);
    ok = smoothstep(0.0, 0.035, min(e.x, e.y));
    return uv;
}

float gKnown = 1.0;
vec3 pano(vec3 d) {
    d = uToWorld * d;
    vec4 a = textureLod(uPano, d, 0.0);
    for (int i = 1; i < 5 && a.a < 0.97; i++) a += (1.0 - a.a) * textureLod(uPano, d, float(i) * 1.8);
    gKnown = smoothstep(0.10, 0.60, a.a);
    if (a.a < 0.6) {
        vec4 m = textureLod(uPano, vec3(1, 0, 0), 9.0) + textureLod(uPano, vec3(-1, 0, 0), 9.0) + textureLod(uPano, vec3(0, 1, 0), 9.0)
               + textureLod(uPano, vec3(0, -1, 0), 9.0) + textureLod(uPano, vec3(0, 0, 1), 9.0) + textureLod(uPano, vec3(0, 0, -1), 9.0);
        a += (1.0 - a.a) * vec4(m.rgb / max(m.a, 0.01) * 0.8, 1.0);
    }
    return a.rgb / max(a.a, 0.02);
}

// how soon each part of the room lets go when it is being swallowed (0 .. 1)
float devourOrder(vec3 n) {
    // projected from three sides, so there is no seam or pinch anywhere
    vec3 w = n * n * n * n; w /= w.x + w.y + w.z;
    vec2 a = n.yz * 0.28 + 0.13, b = n.zx * 0.28 + 0.47, c = n.xy * 0.28 + 0.81;
    float big = textureLod(uNoise, a, 1.0).r * w.x + textureLod(uNoise, b, 1.0).r * w.y + textureLod(uNoise, c, 1.0).r * w.z;
    float fine = textureLod(uNoise, a * 3.1, 0.5).g * w.x + textureLod(uNoise, b * 3.1, 0.5).g * w.y + textureLod(uNoise, c * 3.1, 0.5).g * w.z;
    return sat((big * 0.74 + fine * 0.26 - 0.45) * 2.0 + 0.60);
}

// d: direction from the camera, dist: how far the light travelled before hitting the room (M)
vec4 sampleRoom(vec3 d, float dist, float lod) {
    vec3 P = uCamPos + d * dist;           // the point in the room, hole at the origin
    float r = length(P); vec3 n = P / r;
    float ord = devourOrder(n), pull = 0.0;
    float left = ord - uDevour * 1.08;     // < 0: gone
    if (uDevour > 0.0) {
        pull = smoothstep(0.16, 0.0, left);
        P *= 1.0 + 0.35 * pull * pull;     // the surface is dragged inwards before it tears
        d = normalize(P - uCamPos);
    }
    float ok; vec2 uv = camUv(d, ok);
    vec3 c = vec3(0.0);
    if (ok < 1.0) c = pano(d);
    if (ok > 0.0) c = mix(c, textureLod(uCamTex, uv, lod).rgb, ok);
    c = toLin(c);
    // the hole is a lamp: its light falls off across the room and tints what it touches
    float fall = 1.0 / (1.0 + r * r / (uEnvR * uEnvR * 0.16));
    float flat_ = 0.35 + 0.65 * abs(n.z);
    vec3 lamp = blackbodyHue(uRoomTemp) * uRoomLight * fall * flat_;
    c *= uRoomDim + lamp;
    if (uDevour > 0.0) {
        float edge = exp(-pow(left / 0.022, 2.0));
        c += blackbodyHue(2400.0) * edge * 1.6 + c * pull * blackbodyHue(1900.0) * 2.0;
    }
    float m = max(c.r, max(c.g, c.b));
    c /= max(1.0 - 0.93 * min(m, 1.0) / uHdrRoom, 0.07);   // undo the film curve so the room looks like itself
    float there = uDevour > 0.0 ? smoothstep(-0.004, 0.004, left) : 1.0;
#ifdef OTHER
    there *= mix(gKnown, 1.0, ok);         // on the way in, parts of the room nobody has looked at yet are open sky
#endif
    return vec4(c, there);
}
