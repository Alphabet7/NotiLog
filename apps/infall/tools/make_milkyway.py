"""Turns the light worked out by milkyway.c into the six sky pictures of the edition for Google Play. No photograph or survey picture goes in.

gcc -O3 -march=native -ffast-math -fopenmp milkyway.c -lm -o milkyway && ./milkyway 1024 mw.f32
make_milkyway.py mw.f32 out_dir
"""
import sys
import numpy as np
from PIL import Image
from scipy import ndimage

GAIN = 0.0128
a = np.fromfile(sys.argv[1], np.float32); n = int((a.size / 18) ** .5); a = a.reshape(6, n, n, 3)
floor = np.percentile(a, 22, axis=(0, 1, 2)).mean(); l = a.mean(-1, keepdims=True); t = l / floor
a = a * (t / (t + 4)) ** 1.6 * 1.9                                                      # the sky off the band goes dark, softly
r = np.random.default_rng(7)
g = np.stack([ndimage.gaussian_filter(r.standard_normal((n, n)).astype(np.float32), .65) for _ in range(6)]); g /= g.std()
q = np.stack([ndimage.gaussian_filter((r.random((n, n)) < .012) * r.pareto(2.2, (n, n)).clip(0, 14), 1.1) for _ in range(6)]).astype(np.float32)
s = .22 * (1.6 * floor / (l[..., 0] + floor)) ** .5                                      # few stars in each spot away from the band, so it's grainier there
a = a * (np.exp(s * g - .5 * s * s) + .8 * q)[..., None] * GAIN
m = a.max(-1, keepdims=True) + 1e-9; a = a / m * .62 * (1 - np.exp(-m / .62))            # keeps the core from burning out
for f in range(6): Image.fromarray((np.clip(a[f] * 1.6, 0, 1) ** (1 / 2.6) * 255 + .5).astype(np.uint8)).save(f"{sys.argv[2]}/mw{f}.webp", quality=88, method=6)
