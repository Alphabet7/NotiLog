// The gas is worked out once per spot on the disc, a quarter of the disc per frame, instead of again for every ray that
// goes through it. Rows are spaced the way the picture needs them: evenly in r where it's far away, in log r close by.
#define GAS_BANDS 4.0
uniform vec4 uGasRows;     // r where the spacing changes, raw value at the inner edge, 1 / raw length, rows of a band
uniform vec4 uGasAge;      // how long ago each band was drawn
float gasRaw(float r) { float k = r / uGasRows.x; return k < 1.0 ? k : 1.0 + log(k); }
float gasRad(float raw) { return uGasRows.x * (raw < 1.0 ? raw : exp(raw - 1.0)); }
