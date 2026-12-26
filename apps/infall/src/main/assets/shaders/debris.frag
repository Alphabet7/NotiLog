flat in vec4 vCol; flat in float vSoft; flat in vec3 vDir; out vec4 o;
void main() {
    vec2 q = gl_PointCoord * 2.0 - 1.0;
    if (vSoft < 0.5) { float r2 = dot(q, q); if (r2 > 1.0) discard; o = vec4(vCol.rgb * (1.0 - 0.25 * r2), vCol.a); return; }
    float a = dot(q, vDir.xy), b = (q.x * vDir.y - q.y * vDir.x) / max(vDir.z, 0.02);
    float g = exp(-3.0 * (a * a + b * b)) - 0.045;
    if (g <= 0.0) discard;
    o = vec4(vCol.rgb * g, 0.0);
}
