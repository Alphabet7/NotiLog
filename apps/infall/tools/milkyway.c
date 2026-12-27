// Draws the Milky Way as seen from the Sun, from a model: discs of stars, the bar, spiral arms, dust, and the
// known dark clouds, star clouds and neighbour galaxies at their real places. No picture goes in.
// build: gcc -O3 -march=native -ffast-math -fopenmp milkyway.c -lm -o milkyway     run: ./milkyway N out.f32   (6 cube faces, N x N x RGB float)
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
typedef struct { float x, y, z; } V;
static inline uint32_t hsh(int x, int y, int z, uint32_t s) {
    uint32_t h = (uint32_t)x * 0x8da6b343u ^ (uint32_t)y * 0xd8163841u ^ (uint32_t)z * 0xcb1ab31fu ^ s * 0x9e3779b9u;
    h ^= h >> 15; h *= 0x2c1b3c6du; h ^= h >> 12; h *= 0x297a2d39u; h ^= h >> 15; return h;
}
static inline float grad(uint32_t h, float x, float y, float z) {
    static const float g[16][3] = {{1,1,0},{-1,1,0},{1,-1,0},{-1,-1,0},{1,0,1},{-1,0,1},{1,0,-1},{-1,0,-1},{0,1,1},{0,-1,1},{0,1,-1},{0,-1,-1},{1,1,0},{-1,1,0},{0,-1,1},{0,-1,-1}};
    const float *k = g[h & 15]; return k[0] * x + k[1] * y + k[2] * z;
}
static inline float fade(float t) { return t * t * t * (t * (t * 6 - 15) + 10); }
static float noise(float x, float y, float z, uint32_t s) {           // about -1..1
    float fx = floorf(x), fy = floorf(y), fz = floorf(z); int i = (int)fx, j = (int)fy, k = (int)fz; x -= fx; y -= fy; z -= fz;
    float u = fade(x), v = fade(y), w = fade(z), c[2];
    for (int a = 0; a < 2; a++) {
        float p0 = grad(hsh(i, j, k + a, s), x, y, z - a), p1 = grad(hsh(i + 1, j, k + a, s), x - 1, y, z - a);
        float q0 = grad(hsh(i, j + 1, k + a, s), x, y - 1, z - a), q1 = grad(hsh(i + 1, j + 1, k + a, s), x - 1, y - 1, z - a);
        float p = p0 + u * (p1 - p0), q = q0 + u * (q1 - q0); c[a] = p + v * (q - p);
    }
    return 1.05f * (c[0] + w * (c[1] - c[0]));
}
// octaves from size `a` (kpc) down to `lim`
static float fbm(V p, float a, float lim, float gain, uint32_t s) {
    float f = 1 / a, g = 1, sum = 0; for (int o = 0; o < 14 && 1 / f > lim; o++) { float w = fminf(1, (1 / f - lim) / lim); sum += g * w * noise(p.x * f, p.y * f, p.z * f, s + o); f *= 2.03f; g *= gain; }
    return sum;
}
static float ridge(V p, float a, float lim, float gain, uint32_t s) { // threads
    float f = 1 / a, g = 1, sum = 0, prev = 1; for (int o = 0; o < 14 && 1 / f > lim; o++) { float w = fminf(1, (1 / f - lim) / lim); float n = 1 - fabsf(noise(p.x * f, p.y * f, p.z * f, s + o)) * 1.7f; n = n < 0 ? 0 : n * n; sum += g * w * (n * prev - 0.33f); prev = 0.4f + 0.6f * n; f *= 2.03f; g *= gain; }
    return sum;
}
#define D2R 0.017453292f
static V dir(float l, float b) { l *= D2R; b *= D2R; return (V){cosf(b) * cosf(l), cosf(b) * sinf(l), sinf(b)}; }
static inline float ss(float a, float b, float x) { x = (x - a) / (b - a); x = x < 0 ? 0 : x > 1 ? 1 : x; return x * x * (3 - 2 * x); }
// dark clouds: galactic l, b, half width along l, half height along b, tilt (deg), distance kpc, depth (mag)
static const float DC[][7] = {
    {303, -0.6, 3.6, 2.4, 25, .18, 2.8}, {22, 4.5, 9, 3.2, 28, .30, 3.6}, {34, 3.2, 8, 2.6, 20, .40, 3.4}, {12, 6.5, 6, 2.6, 35, .22, 2.4}, {45, 1.6, 8, 1.9, 6, .5, 2.6},
    {353, 16.5, 4.5, 3.6, -30, .14, 3.4}, {1, 4.8, 5, 1.1, -22, .15, 2.8}, {357, 6.8, 5, 1.3, 40, .15, 1.9}, {346, 7.5, 5, 2, 20, .16, 1.6}, {338, 14, 5, 3, 40, .16, 1.8},
    {78, 1.4, 8, 2.2, 4, .8, 2.8}, {91, 2.8, 5, 2.8, -20, .6, 2.4}, {84, -0.6, 2.4, 2.4, 0, .6, 1.9}, {62, 0.9, 9, 1.4, -5, .7, 1.8}, {172, -15, 7, 3.4, 25, .14, 2.8}, {159, -20, 4, 2.6, 10, .3, 2.0},
    {210, -19, 5, 2.2, 15, .41, 1.8}, {205, -14.5, 3, 2, 60, .41, 1.4}, {298, -15.5, 4, 3, 0, .18, 1.8}, {108, 13, 8, 4, 10, .35, 1.3}, {265, 0.6, 6, 1.6, 8, .8, 1.9}, {287, -2.2, 3, 1, 30, 1.2, 1.6},
    {318, -1.4, 6, 1.4, -14, .5, 2.0}, {330, 1.6, 7, 1.4, 10, .6, 2.0}, {342, -0.4, 6, 1.5, 12, .7, 2.2}, {8, -1.8, 5, 0.7, -25, .9, 1.5}, {133, 1.5, 7, 2, 15, .8, 1.6}, {120, -2, 6, 1.6, -10, .6, 1.4}, {148, 1, 7, 2.2, 5, .4, 1.6}, {190, 1, 8, 2.4, -8, .7, 1.5}, {225, -1, 7, 2, 10, .8, 1.4}, {245, 0.5, 7, 1.6, -6, .9, 1.4}};
// bright patches: l, b, radius deg, strength, r, g, b     star clouds, glowing gas
static const float BR[][7] = {
    {10, -2.8, 2.6, .55, 1, .86, .66}, {2.5, -4.2, 3.6, .55, 1, .80, .56}, {27, -2.9, 2.8, .50, 1, .86, .68}, {355, -4.6, 3.4, .40, 1, .80, .58}, {332, -2.6, 3.4, .38, 1, .88, .74}, {74, 2.2, 3.4, .42, .86, .93, 1.05}, {287, -0.9, 3, .45, .95, .92, 1},
    {287.6, -0.7, .55, 1.5, 1, .42, .52}, {209, -19.4, .42, 1.2, 1, .55, .72}, {6, -1.2, .30, 1.0, 1, .45, .50}, {85, -.9, .75, .42, 1, .42, .42}, {15.1, -.7, .2, .9, 1, .46, .5}, {17, .8, .2, .6, 1, .45, .48}, {206.4, -2, .4, .36, 1, .42, .46}, {135, 1, .7, .26, 1, .42, .44}, {160.5, -12.3, .5, .28, 1, .4, .4}, {78, 1.8, 1.1, .22, 1, .46, .46}, {353.2, .7, .3, .5, 1, .45, .45}, {345, 1.5, .5, .3, 1, .45, .45}, {305, 0, .5, .3, 1, .5, .5}, {265, -1.5, .5, .25, 1, .5, .5}};
int main(int c, char **v) {
    int N = atoi(v[1]); float *im = malloc(sizeof(float) * 6 * 3 * (size_t)N * N); int nd = sizeof DC / sizeof DC[0], nb = sizeof BR / sizeof BR[0]; float px = 1.6f / N;
    #pragma omp parallel for schedule(dynamic, 4)
    for (int row = 0; row < 6 * N; row++) {
        int f = row / N, j = row % N;
        for (int i = 0; i < N; i++) {
            float x = (i + .5f) / N * 2 - 1, y = (j + .5f) / N * 2 - 1; V d;
            switch (f) { case 0: d = (V){1, -y, -x}; break; case 1: d = (V){-1, -y, x}; break; case 2: d = (V){x, 1, y}; break; case 3: d = (V){x, -1, -y}; break; case 4: d = (V){x, -y, 1}; break; default: d = (V){-x, -y, -1}; }
            float k = 1 / sqrtf(d.x * d.x + d.y * d.y + d.z * d.z); d.x *= k; d.y *= k; d.z *= k;
            // nearby dark clouds stand in front as screens
            float scr[40], sd[40]; int ns = 0;
            for (int q = 0; q < nd; q++) {
                const float *D = DC[q]; V o = dir(D[0], D[1]); if (o.x * d.x + o.y * d.y + o.z * d.z < 0.88f) continue;
                V e = {-sinf(D[0] * D2R), cosf(D[0] * D2R), 0}, n = {o.y * e.z - o.z * e.y, o.z * e.x - o.x * e.z, o.x * e.y - o.y * e.x}; if (n.z < 0) { n.x = -n.x; n.y = -n.y; n.z = -n.z; }
                float a = (d.x * e.x + d.y * e.y + d.z * e.z) / D2R, b = (d.x * n.x + d.y * n.y + d.z * n.z) / D2R, t = D[4] * D2R, u = (a * cosf(t) + b * sinf(t)) / D[2], w = (-a * sinf(t) + b * cosf(t)) / D[3];
                V p = {d.x * 9, d.y * 9, d.z * 9}; float wx = fbm(p, 1, .05f, .5f, 700 + q), wy = fbm(p, 1, .05f, .5f, 740 + q); u += .9f * wx; w += .9f * wy;
                float r = u * u + w * w; if (r > 7) continue; p.x += .25f * wx; p.y += .25f * wy;
                float tex = fbm(p, .9f, px * 10, .66f, 800 + q) * 1.3f + ridge(p, .7f, px * 10, .70f, 860 + q) * 1.1f, body = expf(-r * .8f);
                float t2 = D[6] * .55f * body * expf(1.0f * tex - .30f); if (t2 > .01f && ns < 40) { scr[ns] = 5 * (1 - expf(-t2 / 5)); sd[ns++] = D[5]; }
            }
            float T[3] = {1, 1, 1}, C[3] = {0, 0, 0}, s = .03f, tau = 0; static const float EX[3] = {.76f, 1.0f, 1.32f}; int used[40] = {0};
            while (s < 24) {
                float ds = fmaxf(.004f, s * .038f); s += ds; V P = {s * d.x, s * d.y, s * d.z}; float X = P.x - 8.2f, Y = P.y, Z = P.z + .02f, R = sqrtf(X * X + Y * Y), lim = fmaxf(s * px * 1.4f, .0009f);
                if (fabsf(Z) > 4 || R > 22) break;
                for (int q = 0; q < ns; q++) if (!used[q] && s > sd[q]) { used[q] = 1; tau += scr[q]; }
                float az = fabsf(Z), th = atan2f(Y, X);
                float arm = cosf(4 * (th + logf(fmaxf(R, .5f) / 4.2f) / .222f)); arm = expf(2.2f * (arm - 1)); arm *= ss(2.6f, 4, R);
                float dust = 0;
                if (az < .9f) {
                    float ls = logf(s), F = 3.4f * powf(fmaxf(1, s / 1.0f), .50f) + .5f * ls + 1.6f; // clouds keep their threads: the pattern lies across the sky and changes slowly with distance
                    V w = {d.x * F, d.y * F, d.z * F * 1.7f}; float wx = fbm(w, 1.3f, .08f, .5f, 11), wy = fbm(w, 1.3f, .08f, .5f, 17); w.x += .34f * wx; w.y += .34f * wy; w.z += .24f * wx;
                    float n = fbm(w, 1.0f, px * 5, .70f, 121) * 1.35f + ridge(w, .7f, px * 5, .72f, 141) * .95f + .7f * noise(P.x * 1.9f, P.y * 1.9f, P.z * 3, 19), h = .095f + .012f * fmaxf(0, R - 8);
                    float warp = .035f * noise(P.x * .8f, P.y * .8f, 0, 14), base = expf(-(R - 8.2f) / 4.2f) * expf(-fabsf(Z - .034f * expf(-s * .7f) - warp) / h) * ss(.3f, 2.6f, R);
                    float rp = sqrtf(P.x * P.x + P.y * P.y), wv = .03f * noise(P.x * 5, P.y * 5, 0, 15);       // and the tilted ring of clouds we sit inside, up toward the centre, down behind us
                    float belt = 3.0f * expf(-fabsf(P.z - .29f * (P.x * .985f + P.y * .174f) - wv) / .034f) * expf(-(rp - .30f) * (rp - .30f) / .030f) * (1 - .55f * ss(.0f, .25f, fabsf(P.y) - .6f * fabsf(P.x)));
                    dust = (1.2f * base * (.7f + 1.3f * arm) * ss(.10f, .34f, s) + belt * ss(.09f, .16f, s)) * expf(1.75f * fminf(n, 1.9f) - 1.0f);
                }
                tau += dust * ds; if (tau > 14) break;
                float cl = 1, cy = 1; if (az < 1.2f) { float m = fbm(P, .8f, fmaxf(lim, .02f), .55f, 61); cl = expf(.30f * m); cy = expf(1.3f * m); }
                float old = 1.0f * expf(-(R - 8.2f) / 2.7f) * expf(-az / .25f) * cl * 1.15f + .05f * expf(-(R - 8.2f) / 3.6f) * expf(-az / .9f), yng = .75f * expf(-(R - 8.2f) / 3.2f) * expf(-az / .085f) * (.35f + 2.6f * arm) * cy;
                float ca = .891f, sa = .454f, xb = (X * ca - Y * sa), yb = (X * sa + Y * ca); // the bar, its near end at positive longitude
                float m = sqrtf(xb * xb / 2.1f + yb * yb / .46f + Z * Z / .20f), bar = 70 * expf(-1.9f * m), dm = sqrtf(R * R + Z * Z * 2.4f); bar += 1.6f * expf(-dm / 1.1f);
                float r[3] = {old * 1.0f + bar * 1.0f + yng * .84f, old * .90f + bar * .715f + yng * .93f, old * .80f + bar * .60f + yng * 1.10f};
                for (int q = 0; q < 3; q++) C[q] += r[q] * ds * expf(-.921f * tau * EX[q]) * fminf(1, s / .25f) + dust * ds * expf(-.921f * tau * EX[q]) * (q == 0 ? .034f : q == 1 ? .021f : .012f) * expf(-(R - 8.2f) / 6); // dust glows a little, brown, in borrowed starlight
            }
            for (int q = 0; q < nb; q++) {
                const float *B = BR[q]; V o = dir(B[0], B[1]); float dt = o.x * d.x + o.y * d.y + o.z * d.z; if (dt < .97f) continue; float a = acosf(fminf(1, dt)) / D2R / B[2]; if (a > 4) continue;
                V p = {d.x * 60, d.y * 60, d.z * 60}; float sc = B[2] < 1 ? 1.2f : 4; float n = fbm(p, sc, px * 80, .58f, 900 + q); a *= expf(.45f * n); float g = B[2] < 1 ? expf(-a * 1.5f) * expf(.9f * n) : expf(-a * a) * expf(.5f * n);
                float vis = expf(-.921f * .42f * fminf(tau, 5)); for (int u = 0; u < 3; u++) C[u] += B[3] * 2.4f * g * B[4 + u] * vis;
            }
            // the Magellanic Clouds and Andromeda, true place and size
            { static const float G[][9] = {{280.5f, -32.9f, 2.6f, 1.05f, -20, 1.7f, .86f, .92f, 1.06f}, {280, -32.5f, 5.0f, 3.9f, 0, .50f, .80f, .92f, 1.12f}, {302.8f, -44.3f, 1.9f, 1.0f, 60, .85f, .84f, .93f, 1.08f}, {121.2f, -21.6f, 1.35f, .36f, 35, .55f, 1, .88f, .72f}, {121.2f, -21.6f, .22f, .16f, 35, 1.8f, 1, .84f, .62f}};
              for (int q = 0; q < 5; q++) { const float *D = G[q]; V o = dir(D[0], D[1]); if (o.x * d.x + o.y * d.y + o.z * d.z < .96f) continue;
                V e = {-sinf(D[0] * D2R), cosf(D[0] * D2R), 0}, n = {o.y * e.z - o.z * e.y, o.z * e.x - o.x * e.z, o.x * e.y - o.y * e.x};
                float a = (d.x * e.x + d.y * e.y + d.z * e.z) / D2R, b = (d.x * n.x + d.y * n.y + d.z * n.z) / D2R, t = D[4] * D2R, u = (a * cosf(t) + b * sinf(t)) / D[2], w = (-a * sinf(t) + b * cosf(t)) / D[3]; V p = {d.x * 60, d.y * 60, d.z * 60};
                float nn = q < 3 ? fbm(p, 2.2f, px * 80, .66f, 950 + q) : 0, g = expf(-1.6f * sqrtf(u * u + w * w)) * expf(1.0f * nn); for (int z = 0; z < 3; z++) C[z] += D[5] * 1.5f * g * D[6 + z]; } }
            for (int q = 0; q < 3; q++) im[3 * ((size_t)row * N + i) + q] = C[q];
        }
    }
    FILE *o = fopen(v[2], "wb"); fwrite(im, sizeof(float), 6 * 3 * (size_t)N * N, o); fclose(o); return 0;
}
