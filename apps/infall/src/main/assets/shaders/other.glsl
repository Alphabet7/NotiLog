// What fills the sky beyond the ring: gas clouds, a different scatter of stars and a ringed world.
uniform samplerCube uNebula;
uniform mat3 uOtherRot;
uniform vec3 uPlanetDir, uPlanetPole, uSunDir;
uniform float uPlanetSize;

vec4 planet(vec3 d, vec3 dx) {
    vec3 c = uPlanetDir; float R = uPlanetSize;             // planet radius seen from distance 1
    float px = length(dx);
    float b = dot(d, c), h2 = 1.0 - b * b;
    vec4 res = vec4(0.0);
    float aa = 1.5 * px;
    float tHit = -1.0;
    if (b > 0.0 && h2 < R * R) {
        float t = b - sqrt(R * R - h2); tHit = t;
        vec3 n = (d * t - c) / R;
        float la = dot(n, uPlanetPole);
        vec3 ax = normalize(cross(uPlanetPole, vec3(0.3, 0.9, 0.1))); vec3 ay = cross(uPlanetPole, ax);
        float lon = atan(dot(n, ay), dot(n, ax)) / TAU;
        float turb = textureLod(uNoise, vec2(lon * 2.0, la * 0.8), 1.0).r - 0.5;
        float fine = textureLod(uNoise, vec2(lon * 6.0 + turb * 0.3, la * 2.5 + turb * 0.1), 1.0).b - 0.5;
        float bands = sin((la + turb * 0.05 + fine * 0.02) * 24.0) * 0.5 + 0.5;
        float storm = textureLod(uNoise, vec2(0.37, la * 1.7 + turb * 0.06), 2.0).g;
        vec3 base = mix(vec3(0.16, 0.30, 0.42), vec3(0.86, 0.74, 0.62), bands * 0.6 + 0.4 * storm);
        base = mix(base, vec3(0.55, 0.22, 0.20), sat(storm * 1.6 - 0.9)) * (0.85 + 0.7 * fine);
        float nl = dot(n, uSunDir), lit = smoothstep(-0.06, 0.35, nl) * max(nl, 0.0);
        // shadow of the rings on the clouds
        vec3 P = c + n * R; float ts = -dot(n * R, uPlanetPole) / dot(uSunDir, uPlanetPole);
        if (ts > 0.0) { float rr = length(n * R + uSunDir * ts) / R; if (rr > 1.35 && rr < 2.35) lit *= 1.0 - 0.75 * textureLod(uNoise, vec2(rr * 1.6, 0.13), 1.0).r; }
        float rim = pow(1.0 - max(dot(n, -d), 0.0), 3.0);
        vec3 col = base * base * lit * 2.6 + rim * (0.10 + 0.9 * lit) * vec3(0.35, 0.65, 1.0) * 0.8;
        col += 0.012 * base;
        float cov = smoothstep(0.0, aa, R - sqrt(h2));
        res = vec4(col, cov);
    }
    float den = dot(d, uPlanetPole);
    float t = dot(c, uPlanetPole) / den;
    if (t > 0.0 && (tHit < 0.0 || t < tHit)) {
        vec3 q = d * t - c; float rr = length(q) / R;
        if (rr > 1.3 && rr < 2.4) {
            float lod = clamp(log2(px / R * 512.0 * 3.0 / max(abs(den), 0.05)), 0.0, 6.0);
            float g = textureLod(uNoise, vec2(rr * 1.6, 0.13), lod).r * 0.6 + textureLod(uNoise, vec2(rr * 7.0, 0.61), lod + 1.0).b * 0.6;
            float al = sat(g * 1.5 - 0.25) * smoothstep(1.30, 1.42, rr) * (1.0 - smoothstep(2.2, 2.38, rr)) * (1.0 - 0.9 * smoothstep(0.03, 0.0, abs(rr - 1.98)));
            float bb = dot(q, uSunDir), cc = dot(q, q) - bb * bb;    // planet's shadow on the rings
            float sh = bb < 0.0 ? smoothstep(R * R * 0.94, R * R * 1.05, cc) : 1.0;
            vec3 col = mix(vec3(0.75, 0.62, 0.50), vec3(0.55, 0.62, 0.72), g) * (0.03 + 0.95 * sh);
            res.rgb = mix(res.rgb * res.a, col, al); res.a = al + res.a * (1.0 - al); res.rgb /= max(res.a, 1e-3);
        }
    }
    return res;
}

vec3 sampleOther(vec3 d, vec3 dx, vec3 dy, float shift, float pixArea) {
    float s = clamp(shift, 0.3, 2.5);
    vec3 g = uOtherRot * d, gx = uOtherRot * dx, gy = uOtherRot * dy;
    vec3 col = pow(textureGrad(uNebula, g, gx, gy).rgb, vec3(2.6)) * 1.7 * s * s;
    col += starPoints(g, gx, gy, shift, pixArea) * 0.8;
    // the light of a nearby sun
    float sd = max(dot(d, uSunDir), 0.0);
    col += vec3(0.75, 0.88, 1.0) * (smoothstep(0.99985, 0.99997, sd) * 90.0 + 1.1 * pow(sd, 3000.0) * 6.0 + 0.35 * pow(sd, 120.0) + 0.06 * pow(sd, 12.0));
    vec4 p = planet(d, dx);
    return mix(col, p.rgb, p.a);
}
