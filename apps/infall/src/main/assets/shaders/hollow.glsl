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
    float along = sx ? p.y : p.x, wide = sx ? uHalf.y : uHalf.x;
    // dark anodised metal, brushed along its depth: mostly black, alive only where the hole lights it
    float grain = textureLod(uNoise, vec2(along * 70.0, p.z * 1.7), 0.0).a - 0.5;
    float dif = max(dot(n, l), 0.0), fall = 0.02 / (l2 + 0.003);
    vec3 v = -d, hv = normalize(l + v);
    float nh = max(dot(n, hv), 0.0);
    float corner = smoothstep(0.0, 0.010, wide - abs(along)) * 0.75 + 0.25;
    vec3 lamp = uLampCol * vec3(1.15, 0.78, 0.50);
    vec3 c = lamp * fall * corner * (dif * 0.0030 * (1.0 + 0.4 * grain) + (pow(nh, 14.0) * 0.0035 + pow(nh, 90.0) * 0.010) * (1.0 + 0.7 * grain));
    // three fine engraved rings; their edges catch the light and make the depth readable
    float fw = 0.0011, e = 0.0;
    for (int i = 1; i <= 3; i++) { float z = uWall * (float(i) * 0.25 - 0.02); e += smoothstep(fw, 0.0, abs(-p.z - z)) * (1.15 - 0.25 * float(i)); }
    c = mix(c, c * 0.3, sat(e)) + lamp * e * fall * fall * (0.006 + 0.05 * dif);
    c += vec3(0.55, 0.65, 0.80) * smoothstep(0.0009, 0.0, -p.z) * 0.05;      // the lip of the glass
    return vec4(c, 1.0 - smoothstep(0.80, 1.0, depth));
}
