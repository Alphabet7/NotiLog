// A doorway: Ellis's wormhole, the simplest one Einstein's equations allow. Its two mouths are the same round window seen
// from two places. Which way a ray turns depends only on its angle to the mouth, so the paths are worked out once per
// frame for a few hundred angles; here each pixel just looks its own up.
uniform highp sampler2D uPaths;            // row 0: goes through, row 1: comes back. x: how far round, y: angle to the outward direction at the end
uniform float uTurnAt;                     // angle that separates the two
uniform vec3 uDoorPos;                     // the eye, seen from the mouth's centre (metres, y up), and
uniform float uDoorR, uDoorFar, uWallR;    // the mouth's radius, where a path ends on the far side and on this one
uniform float uSideNow;                    // 0: you stand in your room, 1: you stand on the far side
uniform float uLakeH, uRipple, uSkyGain;
uniform vec3 uWaterCol, uHazeCol;

float gSide; vec3 gAt;

/** Follows the ray from the eye. Returns its last direction; gSide: which world it ends in, gAt: where. */
vec3 throughDoor(vec3 d) {
    float r = length(uDoorPos); vec3 n = uDoorPos / r;
    float c = clamp(dot(d, n), -1.0, 1.0); vec3 t = d - n * c; float s = length(t); t = s > 1e-5 ? t / s : normalize(cross(n, vec3(0.31, 0.92, 0.17)));
    float al = atan(s, -c);                                   // 0 = straight at the middle of the mouth
    bool in_ = al < uTurnAt;
    float x = in_ ? 1.0 - al / uTurnAt : (al - uTurnAt) / (PI - uTurnAt);
    float last = float(textureSize(uPaths, 0).x - 1), u = log2(1.0 + x * 4095.0) / 12.0 * last; int i = int(min(u, last - 1.0)); float f = u - float(i); int row = in_ ? 0 : 1;
    vec4 p = mix(texelFetch(uPaths, ivec2(i, row), 0), texelFetch(uPaths, ivec2(i + 1, row), 0), f);
    float ph = p.x, be = p.y, far = in_ ? (uSideNow < 0.5 ? uDoorFar : uWallR) : (uSideNow < 0.5 ? uWallR : uDoorFar);
    vec3 er = cos(ph) * n + sin(ph) * t, et = -sin(ph) * n + cos(ph) * t;
    vec3 at = er * far, e = cos(be) * er + sin(be) * et;
    if (in_) { at -= 2.0 * dot(at, n) * n; e -= 2.0 * dot(e, n) * n; }          // both sides share your up and your ahead
    gSide = in_ ? 1.0 - uSideNow : uSideNow; gAt = at;
    return e;
}

vec2 drift(float s) { return vec2(s, s * 0.6) * uClock; }
float ridge(float a, float k) { float v = 0.0, w = 0.5; for (int i = 0; i < 5; i++) { v += w * (1.0 - abs(2.0 * textureLod(uNoise, vec2(a * k, 0.137 * k + float(i) * 0.21), 0.0).r - 1.0)); k *= 2.03; w *= 0.5; } return v; }

/** The far world above the water. */
vec3 above(vec3 d, vec3 dx, vec3 dy, float pixArea) {
    vec3 col = sampleWorld(3, d, dx, dy, 1.0, pixArea) * uSkyGain;
    float az = atan(d.z, d.x) / TAU, el = d.y / max(length(d.xz), 1e-3);
    float haze = exp(-max(el, 0.0) * 7.0);
    col = mix(col, uHazeCol, 0.55 * haze);
    float px = max(length(dx), 1e-4);
    // two lines of far mountains, the nearer one darker
    float far_ = 0.040 * ridge(az, 3.0) * smoothstep(0.30, 0.62, textureLod(uNoise, vec2(az * 2.0, 0.71), 2.0).r + 0.15) ;
    float near_ = 0.052 * ridge(az + 0.37, 5.0) * smoothstep(0.46, 0.66, textureLod(uNoise, vec2(az * 3.0 + 0.4, 0.33), 2.0).g + 0.08);
    vec3 sunH = normalize(vec3(uSunDir.x, 0.0, uSunDir.z)); float toward = pow(max(dot(normalize(vec3(d.x, 0.0, d.z)), sunH), 0.0), 6.0);
    col = mix(col, uHazeCol * (0.50 + 0.5 * toward) + uSunCol * toward * 0.05, smoothstep(px, -px, el - far_) );
    col = mix(col, uHazeCol * 0.17 + uSunCol * toward * 0.012, smoothstep(px, -px, el - near_));
    return col;
}

/** Everything on the far side: a lake a hand deep, still enough to stand the sky on its head. */
vec3 shore(vec3 at, vec3 d, float pix, float pixArea) {
    vec3 dx = dFdx(d), dy = dFdy(d);
    float w = max(length(dx), length(dy)); if (w > 0.6) { dx *= 0.6 / w; dy *= 0.6 / w; }
    float h = at.y + uLakeH;
    if (d.y > -1e-4) return above(d, dx, dy, pixArea);
    float t = h / -d.y; vec3 q = at + d * t; float dist = length(q), foot = max(pix, w) * dist / max(-d.y, 0.03);
    // ripples: a slow swell and a little wind, plus rings that spread from under the doorway
    vec2 wq = q.xz + 0.35 * (textureLod(uNoise, q.xz * 0.045 + drift(0.004), 1.0).rg - 0.5);
    vec2 g = vec2(0.0); float k = 1.7, a = 0.0052, th = 0.4;
    for (int i = 0; i < 7; i++) {
        vec2 dr = vec2(cos(th), sin(th)); float calm = exp(-foot * foot * k * k * 0.35);
        g += dr * a * k * cos(dot(wq, dr) * k + uClock * sqrt(9.8 * k) * 0.55 + th * 7.0) * calm; k *= 1.63; a *= 0.50; th += 2.18;
    }
    g *= 0.55 + 0.9 * textureLod(uNoise, q.xz * 0.018 + 0.3, 2.0).r;
    float R = length(q.xz), rk = 9.0; vec2 rn = q.xz / max(R, 1e-3);
    g += rn * uRipple * 0.045 * cos(R * rk - uClock * 3.1) * exp(-R * 0.42) * smoothstep(0.0, 0.25, R) * exp(-foot * rk * 0.9);
    vec3 n = normalize(vec3(-g.x, 1.0, -g.y));
    vec3 r = reflect(d, n); r.y = abs(r.y) + 1e-3; r = normalize(r);
    float cosi = max(dot(-d, n), 0.0), F = 0.05 + 0.95 * pow(1.0 - cosi, 3.6);       // a little more mirror than real water
    vec3 rx = vec3(dx.x, -dx.y, dx.z), ry = vec3(dy.x, -dy.y, dy.z);
    vec3 refl = above(r, rx, ry, pixArea);
    // the mouth, standing on its head in the water: light that meets it comes out in your room
    float b = dot(q, r), cc = dot(q, q) - uDoorR * uDoorR, D = b * b - cc;
    if (D > 0.0 && -b > 0.0) {
        vec3 m = (q + r * (-b - sqrt(D))) / uDoorR; float edge = sqrt(D) / uDoorR; vec3 e = r - 2.0 * dot(r, m) * m; vec3 hd = normalize(vec3(-m.x, 0.0, -m.z)); e -= 2.0 * dot(e, hd) * hd;
        refl = mix(refl, roomLight(e), smoothstep(0.0, 0.10, edge));
    }
    // the bottom, a hand deep: rippled sand under dancing light
    vec3 td = refract(d, n, 0.75); float deep = 0.14 + 0.30 * textureLod(uNoise, q.xz * 0.045 + 0.2, 1.0).r;
    vec2 s = q.xz + td.xz / max(-td.y, 0.2) * deep; float sl = log2(max(foot * 0.9 * 256.0, 1.0));
    float sand = textureLod(uNoise, s * 0.35, sl + 1.0).r, bars = 0.5 + 0.5 * sin(s.y * 17.0 + 9.0 * textureLod(uNoise, s * 0.16, 2.0).r + s.x * 3.0);
    float weed = smoothstep(0.58, 0.80, textureLod(uNoise, s * 0.23 + 0.3, sl + 2.0).b);
    vec2 cp = s * 0.45 + drift(0.022); float ca = 1.0 - abs(2.0 * textureLod(uNoise, cp, sl + 2.0).r - 1.0), cb = 1.0 - abs(2.0 * textureLod(uNoise, cp * 1.31 - drift(0.05) + 0.37, sl + 2.0).b - 1.0);
    float caust = pow(ca * cb, 6.0) * 2.0 * exp(-foot * 30.0);
    vec3 lightIn = uHazeCol * 1.1 + uSunCol * max(uSunDir.y, 0.0) * 1.2 * (0.6 + caust);
    vec3 bed = mix(vec3(0.30, 0.25, 0.19), vec3(0.10, 0.11, 0.09), weed * 0.8) * (0.62 + 0.42 * sand + 0.16 * bars * exp(-foot * 60.0)) * lightIn;
    vec3 body = mix(uWaterCol * lightIn * 1.6, bed, exp(-deep * 3.0 * vec3(2.4, 1.0, 0.75) / max(-td.y, 0.22)));
    vec3 col = mix(body, refl, F);
    // the sun's road on the water
    vec3 hv = normalize(uSunDir - d); col += uSunCol * pow(max(dot(n, hv), 0.0), 900.0) * 9.0 * F * step(0.0, uSunDir.y);
    float fog = 1.0 - exp(-dist * 0.0009); col = mix(col, uHazeCol, fog * 0.6);
    return col;
}
