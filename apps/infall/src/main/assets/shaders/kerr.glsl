// Light around a spinning black hole. Units: G = M = c = 1, spin 0 <= a < 1, spin axis = +z.
//
// Every pixel fires one ray backwards in time and follows the real geodesic of the Kerr metric.
// The camera frame is the local frame of an observer who falls freely from rest far away (the Doran
// "rain" frame, regular through both horizons) or a hovering one (the Carter frame), plus any boost.
//
// In Mino time the motion separates. We integrate
//   u = 1/r            u'' = U'(u)/2           (a cubic, no square roots, no turning point trouble)
//   n = unit vector    n'' = c n.z z - (C + 2 c n.z^2) n    (motion on a sphere, regular at the poles)
//   psi = frame dragging angle, psi' = a (E - G(u))
// with a 4th order Runge-Kutta-Nystrom step. Direction at infinity = Rz(psi) n.

struct Ray {
    float E, L, K;       // energy, axial angular momentum, Carter constant
    float u, v;          // 1/r and its Mino derivative
    vec3 n, m;           // angular unit vector and derivative
    float psi;
    float b;             // a^2 E - a L
    float c, C;          // angular force constants
    float p0;            // frequency in the local frame / frequency at the camera
};

uniform float uSpin;
uniform int uFrame;      // 0 = rain (free fall) frame, 1 = Carter (hovering) frame, 2 = at rest far beyond the ring
uniform float uWay;      // +1 = the frame falls in, -1 = it is thrown out again (time run backwards)
uniform vec3 uBeta;      // extra camera velocity in the local (r, theta, phi) frame
uniform float uCamR, uCamMu, uCamPhi;

float uAcc(in Ray q, float u) {
    return u * ((2.0 * q.E * q.b - q.K) + u * (3.0 * q.K + 2.0 * u * (q.b * q.b - uSpin * uSpin * q.K)));
}
vec3 nAcc(in Ray q, vec3 n) {
    float cz = q.c * n.z;
    return vec3(0.0, 0.0, cz) - (q.C + 2.0 * cz * n.z) * n;
}
// d(psi)/d(tau)
float psiRate(in Ray q, float u, float v) {
    float a2u2 = uSpin * uSpin * u * u;
    float D = 1.0 - 2.0 * u + a2u2;
    float A = 1.0 + a2u2;
    float Pu = q.E + q.b * u * u;
    float beta = sqrt(max(2.0 * u, 0.0) / A);
    float G = v < 0.0
        ? (Pu * Pu / A + beta * beta * q.K * u * u) / max(Pu - beta * v, 1e-5)
        : (Pu + beta * v) / max(D, 1e-4);
    return uSpin * (q.E - G);
}

// d: view direction in the camera's own local axes (e_r, e_theta, e_phi)
Ray launch(vec3 d) {
    float a = uSpin, r = uCamR, mu = uCamMu;
    float b2 = dot(uBeta, uBeta);
    vec3 n = d; float p0 = 1.0;
    if (b2 > 1e-10) {                                   // relativistic aberration
        float g = inversesqrt(1.0 - b2);
        float bd = dot(uBeta, d);
        p0 = g * (1.0 - bd);
        n = (d + uBeta * ((g - 1.0) * bd / b2 - g)) / p0;
    }
    float s2 = max(1.0 - mu * mu, 1e-9), s = sqrt(s2);
    float ra = r * r + a * a, sra = sqrt(ra);
    float Sig = r * r + a * a * mu * mu, sS = sqrt(Sig);
    Ray q;
    float w, tn;                                        // dr/dtau, sin(theta) dphi/dtau (without dragging)
    if (uFrame == 0) {
        float al = uWay * sqrt(2.0 * r / Sig);
        q.E = 1.0 + al * n.x;
        q.L = s * (al * a * s * n.x - n.z * sra);
        float k = a * s + n.z * sra;
        q.K = n.y * n.y * Sig + k * k;
        w = sra * (sS * n.x + uWay * sqrt(2.0 * r)) + uWay * sqrt(2.0 * r) * a * s * n.z;
    } else if (uFrame == 2) {
        float D = r * r - 2.0 * r + a * a, f = sqrt(1.0 - 2.0 * r / Sig);
        q.E = f;
        q.L = -n.z * sqrt(D) * s / f - 2.0 * a * r * s2 / (Sig * f);
        float k = a * q.E * s - q.L / s;
        q.K = n.y * n.y * Sig + k * k;
        w = sqrt(D * Sig) * n.x;
    } else {
        float D = r * r - 2.0 * r + a * a;
        float P = sqrt(max(D, 0.0) * Sig);
        float S = -sS * s * n.z;
        q.E = (P + a * S) / Sig;
        q.L = S + a * q.E * s2;
        q.K = Sig * (n.y * n.y + n.z * n.z);
        w = P * n.x;
    }
    tn = -q.L / s;
    q.b = a * a * q.E - a * q.L;
    q.c = a * a * q.E * q.E;
    q.C = q.K + 2.0 * a * q.L * q.E - q.c;
    q.u = 1.0 / r;
    q.v = -w * q.u * q.u;
    float cp = cos(uCamPhi), sp = sin(uCamPhi);
    q.n = vec3(s * cp, s * sp, mu);
    q.m = n.y * sS * vec3(mu * cp, mu * sp, -s) + tn * vec3(-sp, cp, 0.0);
    q.psi = 0.0;
    q.p0 = p0;
    return q;
}

void kerrStep(inout Ray q, float h) {
    float hh = 0.5 * h, h8 = 0.125 * h * h;
    float a1 = uAcc(q, q.u);                 vec3 f1 = nAcc(q, q.n);
    float um = q.u + hh * q.v + h8 * a1;     vec3 nm = q.n + hh * q.m + h8 * f1;
    float a2 = uAcc(q, um);                  vec3 f2 = nAcc(q, nm);
    float ue = q.u + h * q.v + 0.5 * h * h * a2; vec3 ne = q.n + h * q.m + 0.5 * h * h * f2;
    float a3 = uAcc(q, ue);                  vec3 f3 = nAcc(q, ne);
    float p1 = psiRate(q, q.u, q.v);
    float p2 = psiRate(q, um, q.v + hh * a1);
    q.u += h * q.v + h * h / 6.0 * (a1 + 2.0 * a2);
    q.n += h * q.m + h * h / 6.0 * (f1 + 2.0 * f2);
    q.v += h / 6.0 * (a1 + 4.0 * a2 + a3);
    q.m += h / 6.0 * (f1 + 4.0 * f2 + f3);
    float p3 = psiRate(q, q.u, q.v);
    q.psi += h / 6.0 * (p1 + 4.0 * p2 + p3);
}

vec3 rotZ(vec3 p, float t) { float c = cos(t), s = sin(t); return vec3(c * p.x - s * p.y, s * p.x + c * p.y, p.z); }
