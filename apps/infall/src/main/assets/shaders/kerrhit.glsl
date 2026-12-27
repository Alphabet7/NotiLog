// Crossings of the gas round one spinning hole: 1/r, its rate, azimuth, a mark that neighbours must share.
bool seen(vec4 h) { return h.x > uSeen.x && h.x < uSeen.y; }
bool some(vec4 h) { return h.x != 0.0; }
bool goes(float code) { return code > 0.0; }
vec4 pack(vec4 h, float glow) { return vec4(h.xyz, h.w * 1024.0 + glow); }
vec4 blended(vec4 s, vec4 z) { return vec4(s.xyz, floor(z.w / 1024.0)); }
float wrap(float a) { return a - TAU * floor(a / TAU + 0.5); }
vec3 dhit(vec4 a, vec4 b) { return a.x * b.x == 0.0 ? vec3(0.0) : vec3(log(a.x / b.x), wrap(a.z - b.z), 0.0); }
vec4 mixHit(vec4 a, vec4 b, vec4 c, vec4 d, vec4 w) { b.z = a.z + wrap(b.z - a.z); c.z = a.z + wrap(c.z - a.z); d.z = a.z + wrap(d.z - a.z); float mark = floor(a.w / 1024.0); a = a * w.x + b * w.y + c * w.z + d * w.w; a.w = mark; return a; }
vec4 near_(vec4 a, vec4 z) { return vec4(a.xy, z.z + wrap(a.z - z.z), mod(a.w, 1024.0)); }      // a hit, on the same turn as z, with only the glow left in w
