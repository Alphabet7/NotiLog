// Copies the camera picture into an ordinary texture, so it can be filtered when gravity squeezes it.
in vec2 vUv; out vec4 o; uniform samplerExternalOES uOes; uniform vec3 uTx, uTy;
void main() { vec3 q = vec3(vUv, 1.0); o = vec4(texture(uOes, vec2(dot(uTx, q), dot(uTy, q))).rgb, 1.0); }
