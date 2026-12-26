// "Behind the glass": the phone is carved out, and the hole's light falls on the inside walls.
uniform vec3 uEye; uniform vec2 uHalf; uniform vec3 uLampPos, uLampCol; uniform float uWall;
vec4 hollow(vec2 uv) {
    vec3 s = vec3((uv * 2.0 - 1.0) * uHalf, 0.0), d = normalize(s - uEye);
    vec2 t = (sign(d.xy) * uHalf - s.xy) / (abs(d.xy) + 1e-6) * sign(d.xy) * sign(d.xy);
    t = abs(t);
    bool sx = t.x < t.y; float k = min(t.x, t.y);
    vec3 p = s + d * k; float depth = -p.z / uWall;
    if (depth > 1.0) return vec4(0.0);
    vec3 n = sx ? vec3(-sign(d.x), 0.0, 0.0) : vec3(0.0, -sign(d.y), 0.0);
    vec3 l = uLampPos - p; float l2 = dot(l, l); l /= sqrt(l2);
    float along = sx ? p.y : p.x;
    float grain = textureLod(uNoise, vec2(p.z * 60.0, along * 3.0), 0.0).a * 0.5 + textureLod(uNoise, vec2(p.z * 9.0, along * 1.1), 0.0).r * 0.5;
    float dif = max(dot(n, l), 0.0);
    vec3 v = -d, hv = normalize(l + v);
    float spec = pow(max(dot(n, hv), 0.0), 40.0);
    vec3 c = uLampCol * (dif * 0.05 * (0.5 + grain) + spec * 0.10 * grain) * 0.02 / (l2 + 0.002);
    // machined grooves at even depths, bright on the edge that faces the light
    float g = depth * 5.0, gf = abs(fract(g) - 0.5) * 2.0;
    c *= 1.0 - 0.75 * smoothstep(0.90, 0.97, gf);
    c += uLampCol * 0.0035 * smoothstep(0.80, 0.89, gf) * smoothstep(0.93, 0.89, gf) * dif / (l2 * 30.0 + 0.15);
    c += vec3(0.10, 0.12, 0.16) * smoothstep(0.03, 0.0, depth) * 0.35;      // the lip of the glass
    return vec4(c, 1.0 - smoothstep(0.80, 1.0, depth));
}
