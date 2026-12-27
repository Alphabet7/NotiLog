// The three passes over the lattice. Expects follow(), start(), look(), and for the last one paint().
#if defined(NODES)
layout(location = 0) out vec4 n0;
layout(location = 1) out vec4 n1;
layout(location = 2) out vec4 n2;
layout(location = 3) out vec4 n3;
void main() {
    vec3 dir = look(nodeUv(gl_FragCoord.xy)); Path P = follow(start(dir), dir);
    if (some(P.hit[SLOTS]) && seen(P.hit[SLOTS])) P.code = -1.0;           // too much going on to blend
    n0 = vec4(P.bend, P.code * 2.0 + P.x);
    n1 = pack(P.hit[0], P.glow.x); n2 = pack(P.hit[1], P.glow.y); n3 = pack(P.hit[2], 0.0);
}
#elif defined(CHECK)
// r: how this square is filled in: 0 a straight blend of its corners, 1 a cubic through the sixteen points around, 2 every ray for itself
// g: which hits matter (bits)
out vec4 o;
vec4 at(sampler2D t, ivec2 p) { return texelFetch(t, p, 0); }
void main() {
    ivec2 c = ivec2(gl_FragCoord.xy); vec4 a[16], b[16]; bool odd, wide = true;       // odd: the corners disagree. wide: all sixteen agree
    for (int j = 0; j < 16; j++) a[j] = at(uN0, c + ivec2((j & 3) - 1, (j >> 2) - 1));
    float code = floor(a[5].w * 0.5);
    for (int j = 0; j < 16; j++) wide = wide && floor(a[j].w * 0.5) == code;
    odd = floor(a[6].w * 0.5) != code || floor(a[9].w * 0.5) != code || floor(a[10].w * 0.5) != code || code < 0.0;
    float bad = 0.0, worse = 0.0; int bits = 0;           // how far off the two blends are, 1 = as much as may be
    if (!odd && goes(code)) {
        vec4 e = vec4(0.0), f = vec4(0.0);
        for (int m = 0; m < 4; m++) {                      // two rows and two columns through the square
            ivec4 s = m == 0 ? ivec4(4, 5, 6, 7) : m == 1 ? ivec4(8, 9, 10, 11) : m == 2 ? ivec4(1, 5, 9, 13) : ivec4(2, 6, 10, 14);
            vec4 d0 = a[s.y] - a[s.x], d1 = a[s.z] - a[s.y], d2 = a[s.w] - a[s.z];
            e += abs(d1 - d0) + abs(d2 - d1); f += abs(d2 - 2.0 * d1 + d0);
        }
        vec2 at0 = vec2(c - 1) * CELL / uGrid; vec3 d0 = look(at0);
        vec3 dx = look(at0 + vec2(CELL, 0.0) / uGrid) - d0 + a[6].xyz - a[5].xyz, dy = look(at0 + vec2(0.0, CELL) / uGrid) - d0 + a[9].xyz - a[5].xyz;
        float lim = max(min(length(dx), length(dy)) / CELL * uSeen.z, 2e-5);          // what a pixel is worth out there
        bad = max(length(e.xyz) / 32.0 / lim, e.w / 32.0 / 0.004); worse = max(length(f.xyz) / 64.0 / lim, f.w / 64.0 / 0.004);
    }
    if (!odd) for (int k = 0; k < SLOTS; k++) {
        bool any_ = false, all_ = true, full = true; float mark = 0.0;
        for (int j = 0; j < 16; j++) { ivec2 p = c + ivec2((j & 3) - 1, (j >> 2) - 1); b[j] = k == 0 ? at(uN1, p) : k == 1 ? at(uN2, p) : at(uN3, p); }
        mark = floor(b[5].w / 1024.0);
#ifdef GLOW
        if (k < 2) {
            float e = 0.0, f = 0.0, lim = k == 0 ? 0.004 + 0.02 * mod(b[5].w, 1024.0) : 0.2;
            for (int m = 0; m < 4; m++) {
                ivec4 s = m == 0 ? ivec4(4, 5, 6, 7) : m == 1 ? ivec4(8, 9, 10, 11) : m == 2 ? ivec4(1, 5, 9, 13) : ivec4(2, 6, 10, 14);
                vec4 g = mod(vec4(b[s.x].w, b[s.y].w, b[s.z].w, b[s.w].w), 1024.0); vec3 d = g.yzw - g.xyz; e += abs(d.y - d.x) + abs(d.z - d.y); f += abs(d.z - 2.0 * d.y + d.x);
            }
            bad = max(bad, e / 32.0 / lim); worse = max(worse, f / 64.0 / lim);
        }
#endif
        for (int j = 0; j < 16; j++) { bool ok = some(b[j]) && floor(b[j].w / 1024.0) == mark, in_ = j == 5 || j == 6 || j == 9 || j == 10; full = full && ok; if (in_) { any_ = any_ || seen(b[j]); all_ = all_ && ok; } }
        if (!any_) continue;
        bits |= 1 << k;
        if (!all_) { odd = true; break; }
        wide = wide && full;
        vec3 e = vec3(0.0), f = vec3(0.0);
        for (int m = 0; m < 4; m++) {
            ivec4 s = m == 0 ? ivec4(4, 5, 6, 7) : m == 1 ? ivec4(8, 9, 10, 11) : m == 2 ? ivec4(1, 5, 9, 13) : ivec4(2, 6, 10, 14);
            vec3 d0 = dhit(b[s.y], b[s.x]), d1 = dhit(b[s.z], b[s.y]), d2 = dhit(b[s.w], b[s.z]);
            e += abs(d1 - d0) + abs(d2 - d1); f += abs(d2 - 2.0 * d1 + d0);
        }
        float lim = max(max(length(dhit(b[6], b[5])), length(dhit(b[9], b[5]))) / CELL * uSeen.w, 1e-5);
        bad = max(bad, length(e) / 32.0 / lim); worse = max(worse, length(f) / 64.0 / lim);
    }
    o = vec4(odd ? 2.0 : bad <= 1.0 ? 0.0 : wide && worse <= 1.0 ? 1.0 : 2.0, float(bits), 0.0, 255.0) / 255.0;
}
#else
void main() {
    vec2 uv = vUv + uSub; vec3 dir = look(uv); Ray q; Path P;
    vec2 g = uv * uGrid / CELL + 1.0; ivec2 c = ivec2(floor(g)); vec2 f = g - vec2(c);
    vec4 m = texelFetch(uMask, c, 0); int bits = int(m.g * 255.0 + 0.5);
    int way = int(m.r * 255.0 + 0.5);
    if (way == 2 || bits != 0) q = start(dir);              // empty sky doesn't need it
    if (way == 2) { P = follow(q, dir); bits = 15; }
    else if (way == 1) {
        vec4 u = f.x * vec4(1.0, f.x, f.x * f.x, 0.0), v = f.y * vec4(1.0, f.y, f.y * f.y, 0.0);         // cubics through four points
        vec4 wx = vec4(-u.x / 3.0 + u.y * 0.5 - u.z / 6.0, 1.0 - u.x * 0.5 - u.y + u.z * 0.5, u.x + u.y * 0.5 - u.z * 0.5, (u.z - u.x) / 6.0);
        vec4 wy = vec4(-v.x / 3.0 + v.y * 0.5 - v.z / 6.0, 1.0 - v.x * 0.5 - v.y + v.z * 0.5, v.x + v.y * 0.5 - v.z * 0.5, (v.z - v.x) / 6.0);
        vec4 s0 = vec4(0.0), s1 = s0, s2 = s0, s3 = s0, z1 = texelFetch(uN1, c, 0), z2 = texelFetch(uN2, c, 0), z3 = texelFetch(uN3, c, 0);
        P.code = floor(texelFetch(uN0, c, 0).w * 0.5);
        for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) {
            ivec2 p = c + ivec2(i - 1, j - 1); float w = wx[i] * wy[j];
            s0 += w * texelFetch(uN0, p, 0);
#ifdef GLOW
            s1 += w * near_(texelFetch(uN1, p, 0), z1); s2 += w * near_(texelFetch(uN2, p, 0), z2);
#else
            if ((bits & 1) != 0) s1 += w * near_(texelFetch(uN1, p, 0), z1);
            if ((bits & 2) != 0) s2 += w * near_(texelFetch(uN2, p, 0), z2);
#endif
            if ((bits & 4) != 0) s3 += w * near_(texelFetch(uN3, p, 0), z3);
        }
        P.bend = s0.xyz; P.x = s0.w - 2.0 * P.code; P.glow = max(vec2(s1.w, s2.w), 0.0);
        P.hit[0] = blended(s1, z1); P.hit[1] = blended(s2, z2); P.hit[2] = blended(s3, z3);
    } else {
        vec4 w = vec4((1.0 - f.x) * (1.0 - f.y), f.x * (1.0 - f.y), (1.0 - f.x) * f.y, f.x * f.y);
        ivec2 X = ivec2(1, 0), Y = ivec2(0, 1);
        vec4 a = texelFetch(uN0, c, 0); float code = floor(a.w * 0.5); P.code = code;
        a = a * w.x + texelFetch(uN0, c + X, 0) * w.y + texelFetch(uN0, c + Y, 0) * w.z + texelFetch(uN0, c + X + Y, 0) * w.w;
        P.bend = a.xyz; P.x = a.w - 2.0 * code;
#ifdef GLOW
        P.glow = vec2(dot(w, mod(vec4(texelFetch(uN1, c, 0).w, texelFetch(uN1, c + X, 0).w, texelFetch(uN1, c + Y, 0).w, texelFetch(uN1, c + X + Y, 0).w), 1024.0)),
                      dot(w, mod(vec4(texelFetch(uN2, c, 0).w, texelFetch(uN2, c + X, 0).w, texelFetch(uN2, c + Y, 0).w, texelFetch(uN2, c + X + Y, 0).w), 1024.0)));
#endif
        if ((bits & 1) != 0) P.hit[0] = mixHit(texelFetch(uN1, c, 0), texelFetch(uN1, c + X, 0), texelFetch(uN1, c + Y, 0), texelFetch(uN1, c + X + Y, 0), w);
        if ((bits & 2) != 0) P.hit[1] = mixHit(texelFetch(uN2, c, 0), texelFetch(uN2, c + X, 0), texelFetch(uN2, c + Y, 0), texelFetch(uN2, c + X + Y, 0), w);
        if ((bits & 4) != 0) P.hit[2] = mixHit(texelFetch(uN3, c, 0), texelFetch(uN3, c + X, 0), texelFetch(uN3, c + Y, 0), texelFetch(uN3, c + X + Y, 0), w);
    }
    paint(q, dir, P, bits);
#ifdef SHOW
    o0.rgb += way == 2 ? vec3(0.0, 3.0, 0.0) : way == 1 ? vec3(0.0, 0.0, 1.0) : vec3(0.0);
#endif
}
#endif
