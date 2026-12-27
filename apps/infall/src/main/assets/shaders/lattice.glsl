// Light paths change smoothly from one pixel to the next, except along a few sharp lines. So the paths are worked out
// exactly on a lattice of points a few pixels apart (NODES), every square of the lattice is checked for how far a straight
// blend between its corners would be off (CHECK), and the picture blends where that can't be seen and follows the light
// itself, pixel by pixel, everywhere else. Whoever includes this provides follow().
#define CELL 4.0
#define SLOTS 3
struct Path {
    vec3 bend;             // exit direction minus start direction
    float x;               // what else is known about the exit, 0 .. 1
    float code;            // 0: dark. Otherwise 1 + where it came out, plus marks that must agree between neighbours
    vec4 hit[SLOTS + 1];   // where it went through the plane of the gas, in order; all zero if it didn't
    vec2 glow;
};
uniform sampler2D uN0, uN1, uN2, uN3, uMask;
uniform vec2 uGrid;        // size of the picture being traced
uniform vec4 uSeen;        // hits matter only between these two, and how strict to be: way out, gas
vec2 nodeUv(vec2 frag) { return (frag - 1.5) * CELL / uGrid; }
