#!/usr/bin/env python3
"""Re-texture a cuboid item model: build a detailed material atlas and remap the model's UVs.

Why this exists
---------------
`tools/glb_to_item_model.py` keeps the glTF's baked colours by sampling a 1-2 pixel square of an
atlas per face. That is faithful to the source file, but in game every face is then a single flat
colour: a low-poly hammer in four shades. This tool turns that palette into actual textures:

  1. classify every face colour into a material (dark metal, gold, steel, wood, gem, accent)
  2. paint one 32x32 pixel-art tile per material (brushed metal, highlights, grain, glow)
  3. give every face a UV rectangle inside its material tile, sized from the face's real
     dimensions so texel density stays constant across the whole model

It is deterministic: same input -> byte-identical output, which matters because the resource pack
sha1 is what tells clients whether they need to download it again.

    python3 tools/texture_atlas.py                       # re-texture both variants in place
    python3 tools/texture_atlas.py --check               # report only, write nothing
"""
from __future__ import annotations

import argparse
import json
import math
import random
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
MODELS = ROOT / 'resourcepack' / 'assets' / 'reliquary' / 'models' / 'item'
TEXTURES = ROOT / 'resourcepack' / 'assets' / 'reliquary' / 'textures' / 'item'

ATLAS = 128          # atlas is 128x128 px = 16x16 uv units, 8 px per uv unit
TILE = 32            # 32x32 px per material = 4x4 uv units, 2 px per model unit

# UV size of one tile, in Minecraft's 0..16 uv space
TILE_UV = TILE / (ATLAS / 16.0)

VARIANTS = {
    'mjolnir_3d': {
        'model': MODELS / 'mjolnir_3d.json',
        'texture': TEXTURES / 'mjolnir_atlas.png',
    },
    'mjolnir_3d_steel': {
        'model': MODELS / 'mjolnir_3d_steel.json',
        'texture': TEXTURES / 'mjolnir_atlas_steel.png',
    },
}

# Tile order in the atlas: 3 tiles per row, 4 uv units apart.
MATERIALS = ['metal', 'gold', 'wood', 'gem', 'steel', 'accent']


def classify(r: int, g: int, b: int, a: int) -> str:
    """Map one baked glTF colour onto a material class.

    The glTF atlas was built by hand, so this is heuristic rather than exact. Anything that
    matches nothing lands in `metal`, which is the dominant surface of the hammer anyway.
    """
    if a < 32:
        return 'accent'
    mx, mn = max(r, g, b), min(r, g, b)
    sat = 0 if mx == 0 else (mx - mn) / mx
    lum = 0.299 * r + 0.587 * g + 0.114 * b

    # the gem: the only strongly green-blue thing on the model
    if g >= r + 12 and b >= r + 8 and sat > 0.25:
        return 'gem'
    # gold: warm, bright, red over blue by a wide margin
    if r > 120 and r - b > 55 and g > 60 and g < r:
        return 'gold'
    # wood: warm and dark-to-mid, clearly red over blue but not bright enough for gold
    if r - b > 35 and lum < 130:
        return 'wood'
    # steel: low saturation, light
    if sat < 0.22 and lum > 95:
        return 'steel'
    # navy / dark blue metal
    if b >= r and lum < 110:
        return 'metal'
    return 'metal' if lum < 110 else 'steel'


def shade(colour: tuple[int, int, int], factor: float) -> tuple[int, int, int]:
    return tuple(max(0, min(255, int(round(c * factor)))) for c in colour)


def paint_metal(base, rng: random.Random, brushed=True):
    """Brushed metal: per-column streaks, a bevel, and a few pits."""
    img = Image.new('RGBA', (TILE, TILE))
    px = img.load()
    columns = [1.0 + rng.uniform(-0.09, 0.09) for _ in range(TILE)]
    for x in range(TILE):
        for y in range(TILE):
            noise = rng.uniform(-0.035, 0.035)
            px[x, y] = shade(base, columns[x] + noise) + (255,)
    if brushed:
        for _ in range(3):
            x = rng.randrange(3, TILE - 3)
            y0 = rng.randrange(2, TILE // 2)
            y1 = y0 + rng.randrange(6, 16)
            for y in range(y0, min(y1, TILE - 2)):
                px[x, y] = shade(base, 1.22) + (255,)
    for _ in range(6):
        x, y = rng.randrange(1, TILE - 1), rng.randrange(1, TILE - 1)
        px[x, y] = shade(base, 0.72) + (255,)
    bevel(img, base)
    return img


def paint_gold(base, rng: random.Random):
    """Gold: brushed metal plus a diagonal specular band so it reads as shiny at item scale."""
    img = paint_metal(base, rng, brushed=False)
    px = img.load()
    for x in range(TILE):
        for y in range(TILE):
            d = abs((x + y) - TILE) / TILE
            if d < 0.18:
                px[x, y] = shade(base, 1.0 + (0.18 - d) * 1.4) + (255,)
            elif d < 0.30:
                px[x, y] = shade(base, 0.96) + (255,)
    bevel(img, base)
    return img


def paint_wood(base, rng: random.Random):
    """Wood: vertical grain with two knots - the handle needs to read as a handle."""
    img = Image.new('RGBA', (TILE, TILE))
    px = img.load()
    phase = rng.uniform(0, math.tau)
    for x in range(TILE):
        wave = math.sin(phase + x * 0.42) * 0.07
        for y in range(TILE):
            grain = math.sin(y * 1.9 + x * 0.7) * 0.035
            px[x, y] = shade(base, 1.0 + wave + grain + rng.uniform(-0.02, 0.02)) + (255,)
    for _ in range(2):
        cx, cy = rng.randrange(6, TILE - 6), rng.randrange(6, TILE - 6)
        for dx in range(-2, 3):
            for dy in range(-2, 3):
                if dx * dx + dy * dy <= 4:
                    px[cx + dx, cy + dy] = shade(base, 0.78) + (255,)
    bevel(img, base)
    return img


def paint_gem(base, rng: random.Random):
    """Gem: bright core, darker rim, and a couple of sparkle pixels."""
    img = Image.new('RGBA', (TILE, TILE))
    px = img.load()
    cx, cy = (TILE - 1) / 2, (TILE - 1) / 2
    maxd = math.hypot(cx, cy)
    for x in range(TILE):
        for y in range(TILE):
            d = math.hypot(x - cx, y - cy) / maxd
            glow = 1.35 - 0.75 * d
            px[x, y] = shade(base, glow + rng.uniform(-0.02, 0.02)) + (255,)
    for dx, dy in ((0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)):
        px[int(cx) + dx, int(cy) + dy] = shade(base, 1.65) + (255,)
    return img


def paint_accent(base, rng: random.Random):
    img = Image.new('RGBA', (TILE, TILE))
    px = img.load()
    for x in range(TILE):
        for y in range(TILE):
            px[x, y] = shade(base, 1.0 + rng.uniform(-0.04, 0.04)) + (255,)
    bevel(img, base)
    return img


def bevel(img: Image.Image, base):
    """1 px light top/left, 1 px dark bottom/right - the trick every vanilla block texture uses."""
    px = img.load()
    light = shade(base, 1.14) + (255,)
    dark = shade(base, 0.78) + (255,)
    for i in range(TILE):
        px[i, 0] = light
        px[0, i] = light
        px[i, TILE - 1] = dark
        px[TILE - 1, i] = dark


PAINTERS = {
    'metal': paint_metal,
    'gold': paint_gold,
    'wood': paint_wood,
    'gem': paint_gem,
    'steel': paint_metal,
    'accent': paint_accent,
}


def tile_origin(index: int) -> tuple[int, int]:
    return (index % 3) * TILE, (index // 3) * TILE


def face_extent(element: dict, face: str) -> tuple[float, float]:
    """Real world-space width/height of one face, in model units."""
    fx, fy, fz = element['from']
    tx, ty, tz = element['to']
    dx, dy, dz = max(tx - fx, 0.01), max(ty - fy, 0.01), max(tz - fz, 0.01)
    if face in ('up', 'down'):
        return dx, dz
    if face in ('east', 'west'):
        return dz, dy
    return dx, dy            # north / south


def sample_colour(atlas: Image.Image, uv) -> tuple[int, int, int, int]:
    w, h = atlas.size
    x0 = int(round(uv[0] / 16.0 * w))
    y0 = int(round(uv[1] / 16.0 * h))
    x1 = max(x0 + 1, int(round(uv[2] / 16.0 * w)))
    y1 = max(y0 + 1, int(round(uv[3] / 16.0 * h)))
    region = atlas.crop((x0, y0, min(x1, w), min(y1, h))).convert('RGBA')
    pixels = list(region.getdata())
    r = sorted(p[0] for p in pixels)[len(pixels) // 2]
    g = sorted(p[1] for p in pixels)[len(pixels) // 2]
    b = sorted(p[2] for p in pixels)[len(pixels) // 2]
    a = sorted(p[3] for p in pixels)[len(pixels) // 2]
    return r, g, b, a


def build(variant: str, check_only: bool) -> dict:
    cfg = VARIANTS[variant]
    model = json.loads(cfg['model'].read_text())
    atlas_in = Image.open(cfg['texture']).convert('RGBA')

    # 1. classify every face by the colour the glTF baked into it
    faces: list[tuple[dict, str, str, tuple[int, int, int]]] = []
    classes: dict[str, list[tuple[int, int, int]]] = {}
    for element in model['elements']:
        for face, data in element['faces'].items():
            r, g, b, a = sample_colour(atlas_in, data['uv'])
            kind = classify(r, g, b, a)
            classes.setdefault(kind, []).append((r, g, b))
            faces.append((element, face, kind, (r, g, b)))

    # 2. one base colour per material = the average of its faces
    bases = {}
    for kind, colours in classes.items():
        bases[kind] = tuple(sum(c[i] for c in colours) // len(colours) for i in range(3))

    # 3. paint the tiles
    atlas_out = Image.new('RGBA', (ATLAS, ATLAS), (0, 0, 0, 0))
    for index, kind in enumerate(MATERIALS):
        base = bases.get(kind)
        if base is None:
            continue
        rng = random.Random(f'reliquary:{variant}:{kind}')
        tile = PAINTERS[kind](base, rng)
        atlas_out.paste(tile, tile_origin(index))

    # 4. remap every face onto its tile, keeping texel density constant
    index_of = {kind: i for i, kind in enumerate(MATERIALS)}
    for element, face, kind, _colour in faces:
        ox, oy = tile_origin(index_of[kind])
        fw, fh = face_extent(element, face)
        # 2 px per model unit (TILE px per 16 units), clamped into the tile
        # TILE px cover 16 model units, so 2 px per unit keeps density constant everywhere
        pw = max(2, min(TILE, int(round(fw * TILE / 16.0))))
        ph = max(2, min(TILE, int(round(fh * TILE / 16.0))))
        u0 = ox / (ATLAS / 16.0)
        v0 = oy / (ATLAS / 16.0)
        u1 = (ox + pw) / (ATLAS / 16.0)
        v1 = (oy + ph) / (ATLAS / 16.0)
        element['faces'][face]['uv'] = [round(u0, 3), round(v0, 3), round(u1, 3), round(v1, 3)]

    if not check_only:
        atlas_out.save(cfg['texture'])
        cfg['model'].write_text(json.dumps(model, indent=2) + '\n')

    return {
        'variant': variant,
        'faces': len(faces),
        'materials': {k: len(v) for k, v in sorted(classes.items())},
        'bases': {k: '#%02x%02x%02x' % v for k, v in sorted(bases.items())},
        'colours_after': len(atlas_out.getcolors(maxcolors=1 << 20)),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='report only, write nothing')
    args = parser.parse_args()

    for variant in VARIANTS:
        report = build(variant, args.check)
        print(f"{report['variant']}: {report['faces']} faces -> {report['colours_after']} atlas colours")
        print(f"  materials: {report['materials']}")
        print(f"  base colours: {report['bases']}")
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
