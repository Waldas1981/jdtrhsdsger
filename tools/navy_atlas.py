#!/usr/bin/env python3
"""Re-colour a flat-colour item atlas from steel to the Reliquary navy palette.

The hammer's atlas is a grid of flat per-face colours (steel, gold, wood, gem). The
concept art for the relic is deep navy rather than steel, so the desaturated steel
swatches are remapped onto a navy-violet ramp while gold, wood and gem stay untouched.

    python3 tools/navy_atlas.py resourcepack/assets/reliquary/textures/item/mjolnir_atlas_steel.png \
        resourcepack/assets/reliquary/textures/item/mjolnir_atlas.png
"""
from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
from PIL import Image

DARK = np.array([0.045, 0.038, 0.080], dtype=np.float32)
MID = np.array([0.150, 0.130, 0.245], dtype=np.float32)
LIGHT = np.array([0.340, 0.310, 0.520], dtype=np.float32)


def grade(src: Path, dst: Path) -> None:
    img = Image.open(src).convert('RGBA')
    a = np.asarray(img, dtype=np.float32) / 255.0
    rgb, alpha = a[..., :3].copy(), a[..., 3]
    mx, mn = rgb.max(-1), rgb.min(-1)
    sat = np.where(mx > 1e-6, (mx - mn) / np.maximum(mx, 1e-6), 0.0)
    steel = (sat < 0.32) & (alpha > 0.5) & (mx > 0.02)
    lum = rgb @ np.array([0.299, 0.587, 0.114], dtype=np.float32)
    t = np.clip(lum / 0.55, 0, 1)[..., None]
    low = DARK * (1 - t / 0.55) + MID * (t / 0.55)
    high = MID * (1 - (t - 0.55) / 0.45) + LIGHT * ((t - 0.55) / 0.45)
    navy = np.where(t < 0.55, low, high)
    out = np.where(steel[..., None], navy, rgb)
    result = np.uint8(np.clip(np.concatenate([out, alpha[..., None]], -1), 0, 1) * 255)
    dst.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(result, 'RGBA').save(dst)
    print(f'{src.name}: {int(steel.sum())} steel px graded -> {dst.name}')


if __name__ == '__main__':
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    grade(Path(sys.argv[1]), Path(sys.argv[2]))
