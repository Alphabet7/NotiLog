"""Builds the sky assets from public data (run by hand, results are committed).

milkyway.npy : NASA/GSFC SVS "Deep Star Maps 2020" milkyway_2020_8k.exr as float array (celestial, plate carree)
hyg.csv      : HYG star database v4.1 (astronexus, CC BY-SA 4.0)

usage: make_sky.py milkyway.npy hyg.csv out_dir
"""
import csv, sys
import numpy as np
from PIL import Image
from scipy import ndimage

N = 1024          # milky way cube face
C = 256           # star cells per cube face
# J2000 equatorial -> galactic
G = np.array([[-0.0548755604, -0.8734370902, -0.4838350155],
              [0.4941094279, -0.4448296300, 0.7469822445],
              [-0.8676661490, -0.1980763734, 0.4559837762]])

def face_dirs(f, n):
    s = (np.arange(n) + 0.5) / n * 2 - 1
    x, y = np.meshgrid(s, s)            # x = s coord, y = t coord (GL cube convention)
    o = np.ones_like(x)
    d = [(o, -y, -x), (-o, -y, x), (x, o, y), (x, -o, -y), (x, -y, o), (-x, -y, -o)][f]
    d = np.stack(d, -1)
    return d / np.linalg.norm(d, axis=-1, keepdims=True)

def main(mw, hyg, out):
    a = np.load(mw).astype(np.float32)
    H, W, _ = a.shape
    a = np.stack([ndimage.gaussian_filter(a[..., c], 2.0, mode=("nearest", "wrap")) for c in range(3)], -1)
    # A little deeper blacks: remove the flat airglow-like floor so space reads as black.
    floor = np.percentile(a, 25, axis=(0, 1))
    a = np.maximum(a - 0.75 * floor, 0)
    strip = []
    for f in range(6):
        d = face_dirs(f, N) @ G         # galactic -> equatorial (G is orthonormal: inverse = transpose)
        ra = np.arctan2(d[..., 1], d[..., 0]); dec = np.arcsin(np.clip(d[..., 2], -1, 1))
        u = (0.5 - ra / (2 * np.pi)) * W - 0.5
        v = (0.5 - dec / np.pi) * H - 0.5
        c = np.stack([ndimage.map_coordinates(np.pad(a[..., k], ((0, 0), (8, 8)), mode="wrap"),
                                              [np.clip(v, 0, H - 1), (u % W) + 8], order=1) for k in range(3)], -1)
        enc = np.clip(c * 1.6, 0, 1) ** (1 / 2.6)
        strip.append(enc)
        Image.fromarray((enc * 255 + 0.5).astype(np.uint8)).save(f"{out}/mw{f}.webp", quality=88, method=6)
    prev = np.concatenate([s[::4, ::4] for s in strip], 1)
    Image.fromarray((prev * 255).astype(np.uint8)).save("/tmp/mw_preview.png")

    # Star cells: one RGBA8 texel per cell = (offset x, offset y, magnitude, colour index)
    tex = np.zeros((6, C, C, 4), np.uint8); best = np.full((6, C, C), 99.0)
    kept = 0
    for r in csv.DictReader(open(hyg)):
        if r["proper"] == "Sol": continue
        mag = float(r["mag"])
        if mag > 10.5: continue
        ci = float(r["ci"] or 0.6)
        ra, de = float(r["rarad"]), float(r["decrad"])
        x, y, z = G @ np.array([np.cos(de) * np.cos(ra), np.cos(de) * np.sin(ra), np.sin(de)])
        ax, ay, az = abs(x), abs(y), abs(z)
        if ax >= ay and ax >= az: f, s, t, m = (0, -z, -y, ax) if x > 0 else (1, z, -y, ax)
        elif ay >= az:            f, s, t, m = (2, x, z, ay) if y > 0 else (3, x, -z, ay)
        else:                     f, s, t, m = (4, x, -y, az) if z > 0 else (5, -x, -y, az)
        cu, cv = (s / m * 0.5 + 0.5) * C, (t / m * 0.5 + 0.5) * C
        i, j = min(int(cu), C - 1), min(int(cv), C - 1)
        if mag >= best[f, j, i]: continue
        kept += best[f, j, i] == 99.0
        best[f, j, i] = mag
        tex[f, j, i] = (int((cu - i) * 255), int((cv - j) * 255),
                        int(np.clip((mag + 1.5) / 12.0, 0, 1) * 254) + 1, int(np.clip((ci + 0.4) / 2.4, 0, 1) * 255))
    tex.tofile(f"{out}/stars.bin")
    print("stars kept", kept)

main(*sys.argv[1:4])
