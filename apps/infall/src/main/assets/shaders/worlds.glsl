// The skies the light can come from, and the one world in them that is close enough to visit.
// 0 the universe you fell from, 1 the one that shares its inside, 2 beyond the ring, 3 the one you are thrown out into.
uniform samplerCube uSky0, uSky1, uSky2, uSky3;
uniform mat3 uRot0, uRot1, uRot2, uRot3;
uniform vec4 uStars0, uStars1, uStars2, uStars3;      // star brightness, colour shift, sky brightness, is it home?
uniform samplerCube uMap;                              // surface of the world
uniform int uObjIn, uObjKind;                          // which sky it hangs in (-1: none); 0 ringed giant, 1 ocean world, 2 star
uniform vec4 uObj;                                     // direction from the eye, radius seen from distance 1
uniform vec3 uObjPole, uSunDir, uSunCol; uniform mat3 uObjRot;
uniform float uSunSize, uClock, uObjFade;

float mapLod(float px, float R) { return clamp(log2(max(px / R * 0.5 * 1024.0, 1e-3)), 0.0, 8.0); }

// everything below: eye at the origin, world centre at distance 1
bool ball(vec3 d, vec3 c, float R, out vec3 n, out float h2, out float b) {
    b = dot(d, c); h2 = max(1.0 - b * b, 0.0);
    if (b < 0.0 || h2 > R * R) { n = vec3(0.0); return false; }
    n = (d * (b - sqrt(R * R - h2)) - c) / R; return true;
}

vec4 ocean(vec3 d, float px) {
    vec3 c = uObj.xyz, n; float R = uObj.w, h2, b; vec4 res = vec4(0.0);
    bool on = ball(d, c, R, n, h2, b);
    float k = sqrt(h2) / R, H = 0.016;
    if (on) {
        vec3 m = uObjRot * n; float lod = mapLod(px, R);
        vec4 t = textureLod(uMap, m, lod);
        float cs = uClock * 0.0025; mat3 cr = mat3(cos(cs), sin(cs), 0, -sin(cs), cos(cs), 0, 0, 0, 1);
        float cloud = textureLod(uMap, cr * m, lod).g;
        float nl = dot(n, uSunDir), mu0 = max(nl, 0.0), muv = max(dot(n, -d), 0.02);
        vec3 toSun = uObjRot * uSunDir;
        float shade = textureLod(uMap, cr * normalize(m + toSun * 0.022), lod).g;
        float hgt = t.r / 2.2 + 0.3, land = smoothstep(0.500, 0.512, hgt), lat = abs(m.z);
        vec3 sea = mix(vec3(0.03, 0.09, 0.17), vec3(0.06, 0.24, 0.28), smoothstep(0.42, 0.505, hgt));
        vec3 soil = mix(vec3(0.13, 0.20, 0.09), vec3(0.42, 0.31, 0.19), smoothstep(0.30, 0.72, t.a + 0.35 * (hgt - 0.52) * 6.0 - 0.5 * abs(lat - 0.35)));
        soil = mix(soil, vec3(0.30, 0.26, 0.23), smoothstep(0.58, 0.66, hgt));
        float ice = smoothstep(0.80, 0.90, lat + 0.10 * (t.a - 0.5)); ice = max(ice, smoothstep(0.66, 0.72, hgt));
        vec3 g = mix(mix(sea, soil, land), vec3(0.62, 0.68, 0.73), ice);
        vec3 sunC = uSunCol * mix(vec3(1.0, 0.36, 0.12), vec3(1.0), smoothstep(-0.02, 0.32, nl));
        float day = smoothstep(-0.05, 0.12, nl) * mu0 + 0.012 * smoothstep(-0.16, 0.05, nl);
        vec3 hv = normalize(uSunDir - d); float sp = pow(max(dot(n, hv), 0.0), 220.0) * (1.0 - land) * (1.0 - ice);
        vec3 col = g * g * 2.6 * day * sunC * (1.0 - 0.62 * shade * smoothstep(0.0, 0.3, nl)) + sunC * sp * 2.2 * (1.0 - cloud) * step(0.0, nl);
        col = mix(col, vec3(0.86, 0.89, 0.94) * (day * sunC * 1.35 + 0.003), cloud * 0.92);
        float night = smoothstep(0.06, -0.10, nl);
        col += night * (1.0 - 0.80 * cloud) * t.b * mix(vec3(1.0, 0.42, 0.12), vec3(1.0, 0.80, 0.50), t.b) * 3.0 * smoothstep(0.02, 0.35, muv);
        col += night * g * vec3(0.030, 0.075, 0.085) * (0.5 + cloud) * (0.4 + 0.6 * muv);      // the sky's own glow on the dark side
        // air: thicker towards the edge
        float air = 1.0 - exp(-H * 3.6 / muv); vec3 blue = vec3(0.16, 0.42, 1.0) * uSunCol;
        float lit = smoothstep(-0.18, 0.35, nl);
        col = col * (1.0 - 0.55 * air) + mix(vec3(0.95, 0.30, 0.10), blue, smoothstep(-0.12, 0.22, nl)) * air * lit * 0.85;
        res = vec4(col, smoothstep(0.0, 1.4 * px, R - sqrt(h2)));
    }
    if (b > 0.0 && k > 0.985 && k < 1.12) {
        vec3 e = normalize(d * b - c); float nl = dot(e, uSunDir), lit = smoothstep(-0.30, 0.30, nl);
        float a = exp(-max(k - 1.0, 0.0) / H) * 0.9;
        vec3 halo = mix(vec3(1.0, 0.34, 0.12), vec3(0.20, 0.50, 1.0), smoothstep(-0.18, 0.15, nl)) * uSunCol * lit * a * 0.9;
        res.rgb = res.rgb * res.a + halo * (1.0 - res.a); res.a = max(res.a, 1e-3 + sat(a * lit * 0.8) * (1.0 - res.a)); res.rgb /= res.a;
    }
    return res;
}

vec4 giant(vec3 d, float px) {
    vec3 c = uObj.xyz, n; float R = uObj.w, h2, b; vec4 res = vec4(0.0);
    float tHit = -1.0;
    if (ball(d, c, R, n, h2, b)) {
        tHit = b - sqrt(R * R - h2);
        vec4 t = textureLod(uMap, uObjRot * n, mapLod(px, R));
        vec3 base = mix(vec3(0.13, 0.27, 0.42), vec3(0.90, 0.76, 0.62), smoothstep(0.2, 0.8, t.r * 0.8 + (t.g - 0.48) * 0.9));
        base = mix(base, vec3(0.50, 0.20, 0.17), sat((t.g - 0.50) * 3.2) * 0.65);
        base = mix(base, vec3(0.93, 0.62, 0.42), t.b * 0.8) * (0.72 + 0.75 * t.a);
        float nl = dot(n, uSunDir), lit = smoothstep(-0.06, 0.30, nl) * max(nl, 0.0);
        float ts = -dot(n * R, uObjPole) / dot(uSunDir, uObjPole);
        if (ts > 0.0) { float rr = length(n * R + uSunDir * ts) / R; if (rr > 1.35 && rr < 2.35) lit *= 1.0 - 0.75 * textureLod(uNoise, vec2(rr * 1.6, 0.13), 1.0).r; }
        float rim = pow(1.0 - max(dot(n, -d), 0.0), 3.0);
        vec3 col = base * base * lit * 2.4 * uSunCol + rim * (0.06 + 0.9 * lit) * vec3(0.35, 0.65, 1.0) * 0.7 + 0.010 * base;
        res = vec4(col, smoothstep(0.0, 1.5 * px, R - sqrt(h2)));
    }
    float den = dot(d, uObjPole), t = dot(c, uObjPole) / den;
    if (t > 0.0 && (tHit < 0.0 || t < tHit)) {
        vec3 q = d * t - c; float rr = length(q) / R;
        if (rr > 1.3 && rr < 2.4) {
            float lod = clamp(log2(px / R * 512.0 * 3.0 / max(abs(den), 0.05)), 0.0, 6.0);
            float g = textureLod(uNoise, vec2(rr * 1.6, 0.13), lod).r * 0.6 + textureLod(uNoise, vec2(rr * 7.0, 0.61), lod + 1.0).b * 0.6;
            float al = sat(g * 1.5 - 0.25) * smoothstep(1.30, 1.42, rr) * (1.0 - smoothstep(2.2, 2.38, rr)) * (1.0 - 0.9 * smoothstep(0.03, 0.0, abs(rr - 1.98)));
            float bb = dot(q, uSunDir), cc = dot(q, q) - bb * bb;
            float sh = bb < 0.0 ? smoothstep(R * R * 0.94, R * R * 1.05, cc) : 1.0;
            vec3 col = mix(vec3(0.75, 0.62, 0.50), vec3(0.55, 0.62, 0.72), g) * (0.03 + 0.95 * sh) * uSunCol;
            res.rgb = mix(res.rgb * res.a, col, al); res.a = al + res.a * (1.0 - al); res.rgb /= max(res.a, 1e-3);
        }
    }
    return res;
}

// A dying star: a boiling red surface, dark spots, arcs of fire standing off its edge.
vec4 dyingStar(vec3 d, float px, inout vec3 glow) {
    vec3 c = uObj.xyz, n; float R = uObj.w, h2, b;
    bool on = ball(d, c, R, n, h2, b);
    float k = b > 0.0 ? sqrt(h2) / R : 9.0;
    vec3 e = normalize(d * b - c); float at = 0.0;
    vec3 u = normalize(cross(c, uObjPole)), v = cross(u, c); vec2 q = vec2(dot(e, u), dot(e, v)); 
    float n1 = textureLod(uNoise, q * 0.35 + uClock * 0.0015, 0.0).r, n2 = textureLod(uNoise, q * (0.55 + 0.25 * k) - uClock * 0.002, 0.0).g;
    float h = max(k - 1.0, 0.0);
    glow += vec3(1.0, 0.16, 0.035) * (0.95 * exp(-h * 7.0) * (0.55 + 0.9 * n1) + 0.10 * exp(-h * 1.6) + 1.6 * exp(-h * 26.0)) * step(0.0, b);
    glow += vec3(1.0, 0.30, 0.08) * pow(sat(n2 * 1.9 - 0.95 - h * 2.6), 1.6) * 3.4 * smoothstep(0.0, 0.03, h) * step(0.0, b);
    if (!on) return vec4(0.0);
    vec3 m = uObjRot * n; float lod = mapLod(px, R);
    vec4 t = textureLod(uMap, m, lod), t2 = textureLod(uMap, normalize(m + 0.04 * vec3(sin(uClock * 0.05), cos(uClock * 0.04), 0.0)), lod);
    float mu = max(dot(n, -d), 0.0), cell = mix(t.r, t2.r, 0.5 + 0.5 * sin(uClock * 0.12));
    float T = 1750.0 + 1050.0 * smoothstep(0.05, 0.70, cell) + 900.0 * (t.g - 0.48) - 700.0 * t.b + 1500.0 * t.a;
    float lum = pow(T / 2600.0, 3.6) * (0.22 + 0.78 * mu);
    vec3 hot = blackbodyHue(T); hot = hot * hot * vec3(1.0, 0.85, 0.7);
    return vec4(hot * lum * 1.25, smoothstep(0.0, 1.5 * px, R - sqrt(h2)));
}

vec3 skyCube(int id, vec3 d, vec3 dx, vec3 dy) {
    if (id == 0) return textureGrad(uSky0, uRot0 * d, uRot0 * dx, uRot0 * dy).rgb;
    if (id == 1) return textureGrad(uSky1, uRot1 * d, uRot1 * dx, uRot1 * dy).rgb;
    if (id == 2) return textureGrad(uSky2, uRot2 * d, uRot2 * dx, uRot2 * dy).rgb;
    return textureGrad(uSky3, uRot3 * d, uRot3 * dx, uRot3 * dy).rgb;
}

// where you started: the Milky Way, or your own room
vec3 homeSky(vec3 d, vec3 dx, vec3 dy, float shift, float pixArea) {
#ifdef ROOM
    float foot = max(length(dx), length(dy)) / sqrt(max(pixArea, 1e-12));
    vec4 rm = sampleRoom(d, uEnvR, clamp(log2(max(foot, 1.0)) - 0.2, 0.0, 6.0));
    vec3 beyond = rm.a < 0.999 ? sampleSky(d, dx, dy, 1.0, pixArea) : vec3(0.0);
    return mix(beyond, rm.rgb, rm.a);
#else
    return sampleSky(d, dx, dy, min(shift, 8.0), pixArea);
#endif
}

vec3 sampleWorld(int id, vec3 d, vec3 dx, vec3 dy, float shift, float pixArea) {
    vec4 st = id == 0 ? uStars0 : id == 1 ? uStars1 : id == 2 ? uStars2 : uStars3;
    mat3 rot = id == 0 ? uRot0 : id == 1 ? uRot1 : id == 2 ? uRot2 : uRot3;
    if (st.w > 0.5) return homeSky(rot * d, rot * dx, rot * dy, shift, pixArea);
    float s = clamp(shift, 0.25, 12.0);
    vec3 col = pow(skyCube(id, d, dx, dy), vec3(2.6)) * 1.7 * st.z;
    col *= blackbodyHue(6000.0 * clamp(s, 0.4, 3.0)) / max(blackbodyHue(6000.0), 1e-3) * s * sqrt(s);
    col += starPoints(rot * d, rot * dx, rot * dy, s * st.y, pixArea) * st.x / max(st.y * st.y * st.y, 0.05);
    if (id != uObjIn) return col;
    float px = length(dx), sd = max(dot(d, uSunDir), 0.0), sr = uSunSize;
    vec3 glow = vec3(0.0);
    if (uObjKind != 2) {
        float ang = acos(min(sd, 1.0));
        glow = uSunCol * (smoothstep(sr * 1.05, sr * 0.95, ang) * 60.0 + 1.4 * exp(-ang / (sr * 1.6)) + 0.30 * exp(-ang * 9.0) + 0.05 * exp(-ang * 2.2));
    }
    vec4 p = uObjKind == 0 ? giant(d, px) : uObjKind == 1 ? ocean(d, px) : dyingStar(d, px, glow);
    return mix(col + glow * uObjFade, p.rgb, p.a * uObjFade);
}
