flat in vec4 vCol; out vec4 o;
void main() { vec2 q = gl_PointCoord * 2.0 - 1.0; float r = dot(q, q); if (r > 1.0) discard; o = vec4(vCol.rgb * (1.0 - r * r), 0.0); }
