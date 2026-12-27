// The accretion disc: a thin turbulent slab of gas on circular geodesics, plunging inside the ISCO.
// Each crossing takes a few samples through the slab along the real ray, so it has depth and parallax.

uniform sampler2D uNoise;
uniform sampler2D uField;      // live matter simulation: r = fresh gas, g = heat, over (phi, log r)
uniform float uIsco, uDiscIn, uDiscOut, uTemp, uDensity, uThick, uTime, uGain;
uniform float uPix;            // angle of one traced pixel
uniform vec3 uIscoEL;          // energy, angular momentum, ISCO angular velocity
float gSoft = 1.0;             // < 1 holds back the blinding blueshift near and inside the hole, so there is something to see
uniform float uSoft;           // 0 far outside .. 1 inside
float gTemp;                   // temperature of the disc being drawn (each universe has its own)

#ifndef DISC_SAMPLES
#define DISC_SAMPLES 6
#endif

float omega(float r) { return 1.0 / (r * sqrt(r) + uSpin); }

// frequency of the light in the gas frame (camera frame = p0 = 1 before aberration)
float gasFreq(in Ray q, float r, float w) {
    float a = uSpin;
    if (r >= uIsco) {
        float sr = sqrt(r);
        float ut = (r * sr + a) / sqrt(max(r * r * r - 3.0 * r * r + 2.0 * a * r * sr, 1e-3));
        return ut * (q.E - omega(r) * q.L);
    }
    float D = max(r * r - 2.0 * r + a * a, 1e-3);
    float Ei = uIscoEL.x, Li = uIscoEL.y;
    float ut = ((r * r * r + a * a * r + 2.0 * a * a) * Ei - 2.0 * a * Li) / (r * D);
    float up = (2.0 * a * Ei + (r - 2.0) * Li) / (r * D);
    float ur = -sqrt(2.0 / (3.0 * uIsco)) * pow(max(uIsco / r - 1.0, 0.0), 1.5);
    return max(ut * q.E - up * q.L + w / D * ur, 0.02);
}

// Brightness with a soft knee: the approaching side stays dazzling without erasing its own detail.
float beam(float l) { l = pow(l, 0.72); return l / (1.0 + 0.10 * l); }

float discRow(float r) { return log(r) / log(64.0); }   // field texture row, r = 1 .. 64

// x: density, y: heat variation
vec2 gas(float r, float phi, float z, float lod) {
    float lr = log(r), om = omega(max(r, uIsco));
    float p = phi / TAU;
    // Two copies of the turbulence, each sheared by the real orbital speed, fading over one another
    // before the shear winds them up too far.
    const float T = 110.0;
    float c = uTime / T;
    float f0 = fract(c), f1 = fract(c + 0.5);
    float w1 = abs(2.0 * f0 - 1.0), w0 = 1.0 - w1;
    float k0 = floor(c) * 0.37, k1 = floor(c + 0.5) * 0.37 + 0.19;
    float q0 = p - om * (f0 - 0.5) * T / TAU, q1 = p - om * (f1 - 0.5) * T / TAU;
    float zz = z * 0.02;
    vec4 a0 = textureLod(uNoise, vec2(q0 * 2.0 + lr * 0.6, lr * 0.9 + k0 + zz), lod);
    vec4 a1 = textureLod(uNoise, vec2(q1 * 2.0 + lr * 0.6, lr * 0.9 + k1 + zz), lod);
    float norm = 1.0 / sqrt(w0 * w0 + w1 * w1);
    vec4 big = ((a0 - 0.5) * w0 + (a1 - 0.5) * w1) * norm + 0.5;
    // Fine threads that shear freely: neighbouring lanes slide past each other for ever.
    float lane = lr * 7.0 + 0.9 * (big.r - 0.5), li = floor(lane), lf = lane - li; lf = lf * lf * (3.0 - 2.0 * lf);
    float r0 = exp(li / 7.0), r1 = exp((li + 1.0) / 7.0);
    float warp = 0.10 * (big.b - 0.5) + 0.05 * (big.r - 0.5);
    vec4 t0 = textureLod(uNoise, vec2((p - omega(r0) * uTime / TAU) * 3.0 + li * 0.713, lr * 2.6 + li * 0.37 + warp + zz), lod + 0.5);
    vec4 t1 = textureLod(uNoise, vec2((p - omega(r1) * uTime / TAU) * 3.0 + (li + 1.0) * 0.713, lr * 2.6 + (li + 1.0) * 0.37 + warp + zz), lod + 0.5);
    vec4 th = ((t0 - 0.5) * (1.0 - lf) + (t1 - 0.5) * lf) / sqrt(lf * lf + (1.0 - lf) * (1.0 - lf)) + 0.5;
    float cloud = sat(big.r * 0.75 + big.g * 0.35 - 0.05);
    float strand = sat(th.g * 0.8 + th.r * 0.35 - 0.1);
    float d = sat(cloud * 0.55 + strand * 0.6 - 0.12);
    d = d * d * (3.0 - 2.0 * d);
    d = pow(d, 1.7) * 2.6 + 0.015;
    float heat = 0.35 + 1.15 * strand * strand + 0.5 * cloud * strand;
    return vec2(d, heat);
}

vec4 shadeDisc(in Ray q, float jitter) {
    float r = 1.0 / q.u;
    if (r < uDiscIn * 0.8 || r > uDiscOut * 1.05) return vec4(0.0);
    float w = -q.v * r * r;
    float dphi = (q.n.x * q.m.y - q.n.y * q.m.x) / max(dot(q.n.xy, q.n.xy), 1e-4) + psiRate(q, q.u, q.v);
    float phi = atan(q.n.y, q.n.x) + q.psi;
    float dz = r * q.m.z;
    float H = uThick * r * smoothstep(uDiscIn * 0.7, uDiscIn * 2.5, r) + 0.015;
    float ds = 2.0 * H / max(abs(dz), 1e-3);
    ds = min(ds, 0.7 * r / max(abs(w), 1e-3));
    ds = min(ds, 0.8 / max(abs(dphi), 1e-3));
    float g = pow(max(1.0 / (gasFreq(q, r, w) * q.p0), 1e-4), gSoft);

    float lod = clamp(log2(uPix * uCamR / r * 512.0 * 1.6), 0.0, 5.0);
    vec3 col = vec3(0.0); float tr = 1.0;
    float len = ds * max(abs(dz), 0.02 * r) / H;          // slab units
    for (int i = 0; i < DISC_SAMPLES; i++) {
        float t = ((float(i) + jitter) / float(DISC_SAMPLES) - 0.5) * ds;
        float ri = max(r + w * t, 1.05), ph = phi + dphi * t, z = dz * t / H;
        vec2 gs = gas(ri, ph, z, lod);
        vec4 fld = textureLod(uField, vec2(ph / TAU, discRow(ri)), 0.0);
        float wob = (gs.x - 0.6) * 0.10;
        float edge = smoothstep(uDiscIn * 0.96, uDiscIn * 1.22, ri * (1.0 + wob))
                   * (1.0 - smoothstep(uDiscOut * 0.45, uDiscOut, ri * (1.0 + wob * 2.0)));
        float dens = (gs.x * edge * uDensity + fld.r * 1.6) * exp(-2.2 * z * z);
        // Page-Thorne style temperature, softened so the outer disc stays visible
        float x = uDiscIn / ri;
        float prof = pow(max(1.0 - sqrt(min(x, 0.985)), 0.0) * x * x * x, 0.25) / 0.4880;
        float T = gTemp * pow(prof, 1.15) * mix(0.88, 1.06, gs.y) * (1.0 + 0.9 * fld.g);
        float To = T * g;
        float lum = (exp(min(25900.0 / gTemp, 60.0)) - 1.0) / (exp(min(25900.0 / To, 60.0)) - 1.0);
        vec3 S = blackbodyHue(To) * beam(lum) * uGain * gs.y;
        // very hot gas is nearly white to the eye; lean into its blue a little so it doesn't read as grey
        S = max(mix(vec3(dot(S, vec3(0.30, 0.55, 0.15))), S, 1.0 + smoothstep(6500.0, 14000.0, gTemp)), 0.0);
        float al = 1.0 - exp(-dens * 2.4 * len / float(DISC_SAMPLES));
        col += tr * al * S;
        tr *= 1.0 - al;
    }
    return vec4(col, 1.0 - tr);
}

#ifdef GASMAP
#include "gasmap.glsl"
uniform highp sampler2DArray uGasMap;     // four heights through the slab: layer 0 = -0.9 and 0.3, layer 1 = -0.3 and 0.9
vec4 gasAt(float raw, float ph, float om, float layer) {
    float b = sat((raw - uGasRows.y) * uGasRows.z) * GAS_BANDS, k = min(floor(b), GAS_BANDS - 1.0);
    return textureLod(uGasMap, vec3((ph - om * uGasAge[int(k)]) / TAU, (k * (uGasRows.w + 2.0) + 1.0 + (b - k) * uGasRows.w) / (GAS_BANDS * (uGasRows.w + 2.0)), layer), 0.0);
}
// the slab again, from the map
vec4 slab(in Ray q, float r, float phi, float dz, float w, float dphi, float jitter) {
    float H = uThick * r * smoothstep(uDiscIn * 0.7, uDiscIn * 2.5, r) + 0.015;
    float ds = 2.0 * H / max(abs(dz), 1e-3);
    ds = min(ds, 0.7 * r / max(abs(w), 1e-3));
    ds = min(ds, 0.8 / max(abs(dphi), 1e-3));
    float g = pow(max(1.0 / (gasFreq(q, r, w) * q.p0), 1e-4), gSoft);
    float len = ds * max(abs(dz), 0.02 * r) / H, ref = exp(min(25900.0 / gTemp, 60.0)) - 1.0, lean = 1.0 + smoothstep(6500.0, 14000.0, gTemp);
    vec2 fld = textureLod(uField, vec2(phi / TAU, discRow(max(r, 1.05))), 0.0).rg;
    vec3 col = vec3(0.0); float tr = 1.0;
    for (int i = 0; i < DISC_SAMPLES; i++) {
        float t = ((float(i) + jitter) / float(DISC_SAMPLES) - 0.5) * ds;
        float ri = max(r + w * t, 1.05), ph = phi + dphi * t, z = dz * t / H;
        // the gas a little higher or lower in the slab is much the same gas a little further in or out
        float raw = gasRaw(ri), step_ = 0.0077 * min(ri / uGasRows.x, 1.0), turn_ = omega(max(ri, uIsco));
        float zl = clamp((z + 0.9) / 0.6, 0.0, 2.999), zi = floor(zl), zf = zl - zi, z0 = z - (zi * 0.6 - 0.9);
        vec4 lo = gasAt(raw + step_ * z0, ph, turn_, mod(zi, 2.0)), hi = gasAt(raw + step_ * (z0 - 0.6), ph, turn_, mod(zi + 1.0, 2.0));
        vec2 m = mix(zi < 1.5 ? lo.xy : lo.zw, zi < 0.5 ? hi.xy : hi.zw, zf);
        vec2 gs = vec2(m.x * m.x * 2.7, m.y * 2.0);
        float wob = 1.0 + (gs.x - 0.6) * 0.10, wo2 = 2.0 * wob - 1.0;
        float edge = smoothstep(uDiscIn * 0.96, uDiscIn * 1.22, ri * wob) * (1.0 - smoothstep(uDiscOut * 0.45, uDiscOut, ri * wo2));
        float dens = (gs.x * edge * uDensity + fld.x * 1.6) * exp(-2.2 * z * z);
        float x = uDiscIn / ri;
        float T = gTemp * pow(max(1.0 - sqrt(min(x, 0.985)), 0.0) * x * x * x, 0.2875) * 2.28245 * mix(0.88, 1.06, gs.y) * (1.0 + 0.9 * fld.y);
        float To = T * g;
        float lum = ref / (exp(min(25900.0 / To, 60.0)) - 1.0);
        vec3 S = blackbodyHue(To) * (beam(lum) * uGain * gs.y);
        S = max(mix(vec3(dot(S, vec3(0.30, 0.55, 0.15))), S, lean), 0.0);
        float al = 1.0 - exp(-dens * 2.4 * len / float(DISC_SAMPLES));
        col += tr * al * S;
        tr *= 1.0 - al;
    }
    return vec4(col, 1.0 - tr);
}
#endif
// The same for a crossing that is only known by where it was: h = (1/r, its rate, azimuth); side: which way through the plane
vec4 shadeHit(in Ray q, vec4 h, float side, float jitter) {
    float r = 1.0 / h.x;
    if (r < uDiscIn * 0.8 || r > uDiscOut * 1.05) return vec4(0.0);
    float a = uSpin, k = a * q.E - q.L;
#ifdef GASMAP
    return slab(q, r, h.z, side * r * sqrt(max(q.K - k * k, 0.0)), -h.y * r * r, psiRate(q, h.x, h.y) - q.L, jitter);
#endif
    q.u = h.x; q.v = h.y; q.psi = 0.0; q.n = vec3(cos(h.z), sin(h.z), 0.0);
    q.m = vec3(q.L * q.n.y, -q.L * q.n.x, side * sqrt(max(q.K - k * k, 0.0)));
    return shadeDisc(q, jitter);
}
