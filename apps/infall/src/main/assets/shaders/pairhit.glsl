// Crossings of the gas round two holes: place in the plane, and the way the light was going there (x, y).
bool some(vec4 h) { return h.x != 0.0 || h.y != 0.0; }
bool seen(vec4 h) { float r = dot(h.xy, h.xy); return r > uSeen.x * uSeen.x && r < uSeen.y * uSeen.y; }
bool goes(float code) { return mod(code, 2.0) > 0.5; }
vec4 pack(vec4 h, float glow) { return h + vec4(0.0, 0.0, 0.0, 4.0); }
vec4 blended(vec4 s, vec4 z) { s.w -= 4.0; return s; }
vec3 dhit(vec4 a, vec4 b) { return vec3(a.xy - b.xy, 2.0 * (a.z - b.z)); }
vec4 mixHit(vec4 a, vec4 b, vec4 c, vec4 d, vec4 w) { a = a * w.x + b * w.y + c * w.z + d * w.w; a.w -= 4.0; return a; }
vec4 near_(vec4 a, vec4 z) { return a; }
