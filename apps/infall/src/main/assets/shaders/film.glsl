// Developing the picture: flashes, exposure, a film curve, a little grain.
uniform float uExposure, uGrain, uHdrMax, uHdrOut;
uniform vec4 uFlash;
vec3 tone(vec3 x) {
    // Filmic shoulder on luminance with a gentle walk to white, keeps the oranges orange
    x *= uExposure;
    float l = max(max(x.r, x.g), max(x.b, 1e-6));
    float m = l * (1.0 + l / (uHdrMax * uHdrMax * 9.0)) / (1.0 + l / uHdrMax);
    vec3 c = x * (m / l);
    float w = sat(1.0 - 1.0 / (1.0 + 0.10 * max(l - 1.0, 0.0)));
    return mix(c, vec3(m), w * 0.75);
}
vec3 srgb(vec3 c) { return mix(12.92 * c, 1.055 * pow(max(c, 1e-5), vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)); }
vec4 develop(vec3 col) {
    if (uFlash.r > 0.0) {
        // light from every side at once: it closes in from the edges, and clears from the middle
        float edge = min(length(vUv * 2.0 - 1.0) * 0.72, 1.0);
        col *= 1.0 + 2.5 * uFlash.a * uFlash.a;
        col = mix(col, uFlash.rgb, smoothstep(0.0, 1.0, uFlash.a * 2.0 - 1.0 + edge));
    } else col *= 1.0 - uFlash.a;
    col = tone(col);
    if (uHdrOut > 0.5) return vec4(max(col + (hash12(gl_FragCoord.xy + uGrain * 61.7) - 0.5) * 0.004 * sqrt(col + 0.001), 0.0), 1.0);
    col = srgb(col);
    col += (ign(gl_FragCoord.xy) - 0.5) / 255.0 + (hash12(gl_FragCoord.xy + uGrain * 61.7) - 0.5) * 0.012;
    return vec4(col, 1.0);
}
