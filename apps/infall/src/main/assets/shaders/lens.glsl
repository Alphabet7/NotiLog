// Where does a point in space appear on the screen after its light has been bent?
// Solves the light path between camera and point (Schwarzschild, lens centre shifted by the spin).
uniform vec3 uCam;                     // camera position in the hole's frame, units of M
uniform vec3 uShiftDir;                // sideways offset of the lens caused by the spin

float sweepU(float uc, float al, float dphi) {
    float u = uc, s = uc * sqrt(1.0 - 2.0 * uc) / tan(al), h = dphi / 8.0;
    for (int i = 0; i < 8; i++) {
        float k1 = u * (3.0 * u - 1.0);
        float a = u + 0.5 * h * s + 0.125 * h * h * k1, k2 = a * (3.0 * a - 1.0);
        float b = u + h * s + 0.5 * h * h * k2, k3 = b * (3.0 * b - 1.0);
        u += h * s + h * h / 6.0 * (k1 + 2.0 * k2);
        s += h / 6.0 * (k1 + 4.0 * k2 + k3);
        if (u > 1.0) { u = 1.0; s = 0.0; }
    }
    return u;
}

// image: 0 = the direct view, 1 = the ghost on the other side of the hole
// returns view direction; w = angle swept (for sorting against the disc), or -1 if there is no image
vec4 lensDir(vec3 P, int image, out vec3 ax, out vec3 side, out float alpha) {
    vec3 C = uCam - uShiftDir, X = P - uShiftDir;
    float rc = length(C), rp = length(X), uc = 1.0 / rc, up = 1.0 / rp;
    ax = -C / rc;                                      // towards the hole
    vec3 ch = C / rc, xh = X / rp;
    float cd = clamp(dot(ch, xh), -1.0, 1.0);
    vec3 t = xh - ch * cd; float tl = length(t);
    side = tl > 1e-5 ? t / tl : normalize(cross(ch, vec3(0.3, 0.5, 0.8)));
    float d = atan(tl, cd);
    if (image == 1) { d = TAU - d; side = -side; }
    float x = rp * sin(d), z = rc - rp * cos(d);
    float beta = atan(x, z);
    float th2 = 4.0 * max(z - rc, 0.0) / (rc * max(z, 1e-3));
    float al = image == 0 ? 0.5 * (beta + sqrt(beta * beta + 4.0 * th2)) : 0.5 * (-abs(beta) + sqrt(beta * beta + 4.0 * th2));
    float acr = 5.196 * uc * sqrt(1.0 - 2.0 * uc);
    bool behind = d > 1.8;
    al = behind ? max(al, acr * 1.04) : max(al, 1e-3);
    float lo = behind ? acr * 1.0005 : 1e-4, hi = 3.1405;
    float f = sweepU(uc, al, d) - up, a0 = al, f0 = f;
    if (f > 0.0) lo = max(lo, al); else hi = al;
    al = clamp(al * (f > 0.0 ? 1.06 : 0.96), lo, hi);
    for (int i = 0; i < 4; i++) {
        f = sweepU(uc, al, d) - up;
        if (f > 0.0) lo = max(lo, al); else hi = min(hi, al);
        float df = f - f0;
        if (abs(df) < 1e-7 || abs(f) < 1e-6) break;
        float n = al - f * (al - a0) / df; a0 = al; f0 = f;
        al = (n > lo && n < hi) ? n : 0.5 * (lo + min(hi, lo * 1.6 + 0.05));
    }
    alpha = al;
    return vec4(ax * cos(al) + side * sin(al), d);
}
