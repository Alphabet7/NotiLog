// The same sky, later. Up to far later. The Milky Way and its stars grow old, Andromeda arrives, everything goes out.
uniform float uAge;            // log10 of years from now
uniform float uFlow;           // how far the stars have streamed, radians
uniform float uPop;            // clock of the supernovae
uniform float uFew;            // 1 when the whole sky is squeezed into a small circle
uniform float uBlue;           // how far light may be shifted up before the eye gives in
uniform sampler2D uGalaxy;
uniform vec3 uM31, uM31Pole;   // where Andromeda is, and how it's tilted, in galactic directions
uniform float uM31Size;        // its radius on the sky, radians

mat3 turnAbout(vec3 k, float t) { float c = cos(t), s = sin(t); vec3 q = k * (1.0 - c); return mat3(q * k.x, q * k.y, q * k.z) + mat3(c, s * k.z, -s * k.y, -s * k.z, c, s * k.x, s * k.y, -s * k.x, c); }
vec3 warpField(vec3 p) { return vec3(sin(3.1 * p.y + 1.3) + sin(5.3 * p.z), sin(2.7 * p.z + 0.7) + sin(4.9 * p.x), sin(3.7 * p.x + 2.1) + sin(5.9 * p.y)); }

vec3 galaxy(vec3 d, vec3 c, vec3 n, float R, float foot) {
    float b = dot(d, c); if (b <= 0.0) return vec3(0.0);
    float den = dot(d, n), t = dot(c, n) / den, k = sqrt(max(1.0 - b * b, 0.0)) / R;
    vec3 col = vec3(1.0, 0.74, 0.44) * (exp(-k * k * 260.0) * 1.6 + exp(-k * 13.0) * 0.5);
    if (t > 0.0) {
        vec3 q = d * t - c, u = normalize(cross(n, vec3(0.2, 0.3, 0.9))), v = cross(n, u);
        vec2 g = vec2(dot(q, u), dot(q, v)) / R; float e = dot(g, g);
        if (e < 1.0) { vec3 s = textureLod(uGalaxy, g * 0.5 + 0.5, clamp(log2(max(foot / R * 512.0, 1.0)), 0.0, 7.0)).rgb; col += pow(s, vec3(2.2)) * 2.6 * min(1.0 / max(abs(den), 0.3), 2.0) * (1.0 - smoothstep(0.6, 1.0, e)); }
    }
    return col;
}

// Where the sky is squeezed so small that the catalogue's stars would melt together, stand-ins take over: as many as fit,
// always about as far apart on the screen. When the sky shrinks, faint ones give way to fewer.
vec3 crowd(vec3 g, vec3 gx, vec3 gy, float big, float apart, float seed) {
    vec3 nrm = cross(gx, gy), col = vec3(0.0), fu = cubeUv(g); float area = dot(nrm, nrm); if (area < 1e-20) return col;
    float x = min(log2(1.57 / (apart * big)), 7.0), low = max(floor(x), 0.0), inv = 1.0 / area; if (x <= 0.0) return col;
    for (int i = 0; i < 2; i++) {
        float N = exp2(low + float(i)), w = i == 0 ? 1.0 - (x - low) : x - low; vec2 base = floor(fu.xy * N - 0.5);
        if (low < 0.5 && i == 0) w = 0.0;
        for (int k = 0; k < 4; k++) {
            vec2 c = base + vec2(k & 1, k >> 1); if (any(lessThan(c, vec2(0.0))) || any(greaterThanEqual(c, vec2(N)))) continue;
            float n = seed + N * 0.37, r1 = hash12(c + fu.z * 31.7 + n), r2 = hash12(c * 1.7 + fu.z * 13.1 + n + 5.0);
            vec3 e = normalize(faceDir((c + 0.1 + 0.8 * vec2(r1, r2)) / N, fu.z)) - g;
            vec2 px = vec2(dot(cross(e, gy), nrm), dot(cross(gx, e), nrm)) * inv; float off = dot(px, px); if (off > 60.0 * uStarSize * uStarSize) continue;
            float r3 = hash12(c * 2.3 + fu.z * 7.9 + n + 9.0), r4 = hash12(c * 0.7 + fu.z * 3.3 + n + 2.0);
            float T = 2700.0 + 1500.0 * r4 + 16000.0 * pow(r4, 5.0), f = 0.04 + 3.2 * pow(r3, 10.0);
            f *= 1.0 - smoothstep(gStarCut * 0.85, gStarCut * 1.15, T);
            float sig = uStarSize * (0.60 + 0.16 * log2(1.0 + f));
            col += w * blackbodyHue(T) * f * exp(-0.5 * off / (sig * sig)) / (sig * sig);
        }
    }
    return col;
}

vec3 agedSky(vec3 g, vec3 gx, vec3 gy, float shift, float pixArea) {
    float foot = max(length(gx), length(gy)), s = mix(clamp(shift, 0.0, uBlue), clamp(sqrt(shift) * 1.25, 0.7, 1.9), uFew); shift = s;
    float meet = smoothstep(9.30, 9.72, uAge), after = smoothstep(9.62, 9.95, uAge);        // Andromeda: near, and merged
    float old = smoothstep(10.2, 13.6, uAge), dark = smoothstep(13.3, 14.4, uAge);
    // stars stream past in three currents, each star keeping its own
    vec3 col = vec3(0.0);
    vec3 q = g + warpField(g) * 0.05 * min(uFlow, 3.0);
    float cut = mix(mix(60000.0, 6500.0, smoothstep(9.6, 10.8, uAge)), 2200.0, smoothstep(10.8, 14.0, uAge));
    gStarCut = cut;
    float gA = dot(gx, gx), gB = dot(gx, gy), gC = dot(gy, gy), big = sqrt(0.5 * (gA + gC) + sqrt(0.25 * (gA - gC) * (gA - gC) + gB * gB));    // the longest a pixel is out there
    float many = smoothstep(0.12, 0.45, big * CELLS / 1.4) * (0.45 + 0.55 * uFew); gStarBig = big;
    if (uFlow < 1e-3) { col += starPoints(g, gx, gy, shift, pixArea); if (many > 0.0) col += many * crowd(g, gx, gy, big, 9.0, 0.0); }
    else for (int i = 0; i < 3; i++) {
        mat3 m = turnAbout(i == 0 ? vec3(0.0, 0.0, 1.0) : i == 1 ? normalize(vec3(0.5, 0.3, 0.8)) : normalize(vec3(-0.4, 0.6, 0.7)), uFlow * (i == 0 ? 0.55 : i == 1 ? -0.38 : 1.0));
        gStarPart = i; vec3 mq = normalize(m * q), mx = m * gx, my = m * gy;
        col += starPoints(mq, mx, my, shift, pixArea); if (many > 0.0) col += many * crowd(mq, mx, my, big, 15.0, float(i) * 3.0);
    }
    gStarPart = -1;
    col *= (1.0 - dark) * (1.0 + 1.2 * after * (1.0 - old));
    // the band of the Milky Way, pulled apart as the two galaxies pass through each other
    vec3 b = normalize(g + warpField(g * 1.3 + uFlow * 0.1) * 0.22 * meet);
    vec3 mw = pow(textureGrad(uMilky, b, gx, gy).rgb, vec3(2.6)); float ml = dot(mw, vec3(0.3, 0.55, 0.15));
    mw = max(mix(vec3(ml), mw, 1.35), 0.0) * (ml / (ml + 0.05)) * uMilkyGain * (1.0 - after);
    // what's left: one great golden cloud of stars, with faint shells from the crash
    float c0 = acos(clamp(dot(g, normalize(vec3(1.0, 0.10, -0.12))), -1.0, 1.0)), el = c0 * (1.0 + 0.35 * abs(g.z));
    vec3 one = vec3(1.0, 0.70, 0.40) * (0.75 * exp(-el * 2.3) + 0.11 * exp(-el * 0.7)) * (1.0 + 0.16 * sin(el * 21.0 + 2.0 * g.z) * exp(-el));
    one = mix(one, one * vec3(0.95, 0.36, 0.13), old) * mix(1.0, 0.30, old);
    vec3 glow = mw + one * after * 1.5;
    // bursts of new stars while they collide
    float burst = meet * (1.0 - smoothstep(9.8, 10.1, uAge));
    vec4 nz = textureLod(uNoise, b.xy * 1.7 + b.z * vec2(0.9, -1.3), 1.0); float knot = pow(sat(nz.r * 1.5 + nz.g * 0.8 - 0.95), 2.0);
    glow += vec3(0.42, 0.60, 1.10) * burst * knot * (ml * 10.0 + 0.03) * 1.5;
    if (uM31Size > 0.0 && after < 1.0) glow += galaxy(g, uM31, uM31Pole, uM31Size, foot) * (1.0 - after) * mix(1.0, 0.55, smoothstep(0.5, 1.6, uM31Size));
    vec3 tint = blackbodyHue(5800.0 * s) / max(blackbodyHue(5800.0), 1e-3);
    col += glow * tint * s * s * mix(s * s, 1.0, uFew) * (1.0 - dark);
    // supernovae: a whole star's death is over between two blinks. Much later: small holes, evaporating.
    float sn = smoothstep(4.2, 5.4, uAge) * (1.0 - smoothstep(10.4, 11.2, uAge)), ev = smoothstep(30.0, 60.0, uAge) * 0.35;
    if (sn + ev > 0.0) for (int i = 0; i < 6; i++) {
        float tt = uPop * (0.55 + 0.09 * float(i)) + float(i) * 0.37, k = floor(tt), f = tt - k;
        float r1 = hash12(vec2(k, float(i) + 3.0)), r2 = hash12(vec2(k + 7.0, float(i) + 11.0)), r3 = hash12(vec2(float(i) + 5.0, k + 2.0));
        float lz = (r2 - 0.5) * (r3 > 0.6 || after > 0.5 || ev > 0.0 ? 1.4 : 0.22); vec3 p = vec3(sqrt(max(1.0 - lz * lz, 0.0)) * vec2(cos(r1 * TAU), sin(r1 * TAU)), lz);
        float an = length(g - p), w = max(foot * 1.3, 0.0016), br = smoothstep(0.0, 0.05, f) * exp(-f * 7.0) * (0.4 + 1.2 * r3) * (sn + ev * step(0.55, r3));
        col += (exp(-an * an / (w * w)) * 60.0 * min(1.0, 2.5e-5 / (w * w)) + exp(-an / 0.012) * 1.6 + exp(-an / 0.06) * 0.10) * br * mix(vec3(0.75, 0.86, 1.2), vec3(1.0, 0.8, 0.6), r2);
    }
    return col;
}
