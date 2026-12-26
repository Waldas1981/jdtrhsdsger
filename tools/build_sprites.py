#!/usr/bin/env python3
"""Draw the flat sprite variants (`reliquary:mjolnir`, `reliquary:mjolnir_hd`) as pixel art.

The sprites are *drawn*, not photographed: downsampling a 3D render to 16 px produces mush (the
previous version of this file did exactly that and the result was a navy smear). A hand-built grid
keeps hard edges at 16 px, and the 32 px version is the same art at 2x with edge lighting added, so
the two variants cannot drift apart.

Palette matches the 3D model's textured atlas: navy plate, gold fittings, teal gem, wood haft.

    python3 tools/build_sprites.py            # write both sprites
    python3 tools/build_sprites.py --check    # report sizes only
"""
from __future__ import annotations

import argparse
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
TEXTURES = ROOT / 'resourcepack' / 'assets' / 'reliquary' / 'textures' / 'item'

PALETTE = {
    'K': (18, 16, 31, 255),       # outline
    'N': (74, 68, 120, 255),      # navy plate
    'L': (108, 100, 162, 255),    # navy highlight
    'D': (52, 47, 88, 255),       # navy shadow
    'G': (195, 137, 23, 255),     # gold
    'g': (140, 98, 16, 255),      # gold shadow
    'W': (107, 58, 34, 255),      # wood
    'w': (74, 39, 22, 255),       # wood shadow
    'T': (47, 212, 200, 255),     # gem bright
    't': (18, 129, 134, 255),     # gem body
}

# The sprite is assembled from filled shapes rather than typed as ASCII art: a hand-typed grid of
# this size is impossible to keep aligned, and every silhouette change means retyping 16 lines.
# Shapes are drawn on a 16x16 grid, then outlined and lit by the passes below.
SHAPES = [
    # (kind, x0, y0, x1, y1, palette key)
    ('rect', 5, 1, 14, 5, 'N'),      # hammer head
    ('rect', 5, 1, 14, 1, 'L'),      # lit top edge of the head
    ('rect', 7, 2, 11, 4, 'G'),      # gold bezel around the gem
    ('rect', 8, 2, 10, 3, 'T'),      # gem
    ('rect', 5, 5, 14, 5, 'D'),      # shadowed underside of the head
    ('rect', 9, 6, 10, 7, 'W'),      # neck of the haft
    ('rect', 8, 7, 9, 8, 'W'),
    ('rect', 7, 8, 8, 9, 'G'),       # gold grip band
    ('rect', 6, 9, 7, 10, 'W'),
    ('rect', 5, 10, 6, 11, 'W'),
    ('rect', 4, 11, 5, 12, 'W'),
    ('rect', 3, 12, 6, 13, 'N'),     # pommel
    ('rect', 3, 14, 6, 14, 'G'),     # gold cap
]

GRID = 16


def blank() -> Image.Image:
    return Image.new('RGBA', (GRID, GRID), (0, 0, 0, 0))


def draw_shapes() -> Image.Image:
    img = blank()
    px = img.load()
    for _kind, x0, y0, x1, y1, key in SHAPES:
        colour = PALETTE[key]
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                px[x, y] = colour
    return img


def add_outline(img: Image.Image) -> Image.Image:
    """Dark outline around the silhouette - without it a 16 px sprite has no read at all."""
    px = img.load()
    out = img.copy()
    dst = out.load()
    outline = PALETTE['K']
    for y in range(GRID):
        for x in range(GRID):
            if px[x, y][3] != 0:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < GRID and 0 <= ny < GRID and px[nx, ny][3] != 0:
                    dst[x, y] = outline
                    break
    return out


def project(img: Image.Image, scale: int) -> Image.Image:
    """Clean nearest-neighbour upscale.

    Deliberately *not* smoothed or edge-shaded: the first version added lighting at the silhouette,
    which produced chunky dark bands and looked worse than the 16 px art. A crisp 2x pixel-art
    upscale is what vanilla packs do for their own HD variants.
    """
    return img.resize((GRID * scale, GRID * scale), Image.NEAREST)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()

    art = add_outline(draw_shapes())
    small = project(art, 1)
    large = project(art, 2)
    if args.check:
        print(f'mjolnir.png {small.size}, mjolnir_hd.png {large.size}')
        return 0
    small.save(TEXTURES / 'mjolnir.png')
    large.save(TEXTURES / 'mjolnir_hd.png')
    print(f'mjolnir.png {small.size}, mjolnir_hd.png {large.size}')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
