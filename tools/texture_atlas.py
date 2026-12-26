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

# 64 px per material tile. The hammer fills a third of a first-person screen, so at 32 px each
# material face was being magnified roughly 4x by the client and every bevel was a fat 2 px smear.
# Doubling the tile doubles the texel density for ~4x the file size of a texture that is still under
# 100 KB - the cheapest visual upgrade there is, and it needs no shape change.
ATLAS = 256          # atlas is 256x256 px = 16x16 uv units, 16 px per uv unit
TILE = 64            # 64x64 px per material = 4x4 uv units, 4 px per model unit

# UV size of one tile, in Minecraft's 0..16 uv space
TILE_UV = TILE / (ATLAS / 16.0)

# The colours are always read from the pristine glTF-derived atlases in tools/baseline, never from
# this tool's own output: otherwise every run would brighten the model again and the tool would stop
# being idempotent (the pack sha1 - and therefore every client's cache - depends on that).
VARIANTS = {
    'mjolnir_3d': {
        'model': MODELS / 'mjolnir_3d.json',
        'texture': TEXTURES / 'mjolnir_atlas.png',
        'baseline': ROOT / 'tools' / 'baseline' / 'mjolnir_atlas.png',
        'baseline_model': ROOT / 'tools' / 'baseline' / 'mjolnir_3d.json',
        'flip_y': True,
    },
    'mjolnir_3d_steel': {
        'model': MODELS / 'mjolnir_3d_steel.json',
        'texture': TEXTURES / 'mjolnir_atlas_steel.png',
        'baseline': ROOT / 'tools' / 'baseline' / 'mjolnir_atlas_steel.png',
        'baseline_model': ROOT / 'tools' / 'baseline' / 'mjolnir_3d_steel.json',
        'flip_y': True,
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
    """Gem: a glow centred where the faces actually sample.

    Every face anchors its uv rectangle at its tile's top-left corner, so the bright core has to
    live there - a radial gradient centred in the middle of the tile would be sampled as the dark
    rim and the gem would read as a flat teal square. (Learned the hard way: the first version put
    a gold setting around the tile and every gem face sampled the setting.)
    """
    img = Image.new('RGBA', (TILE, TILE))
    px = img.load()
    core_x, core_y = TILE * 0.22, TILE * 0.22
    reach = TILE * 0.75
    for x in range(TILE):
        for y in range(TILE):
            d = math.hypot(x - core_x, y - core_y) / reach
            glow = max(0.45, 1.95 - 1.45 * d)
            px[x, y] = shade(base, glow + rng.uniform(-0.015, 0.015)) + (255,)
    for dx, dy in ((0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)):
        px[int(core_x) + dx, int(core_y) + dy] = shade(base, 2.6) + (255,)
    return img


def paint_accent(base, rng: random.Random):
    img = Image.new('RGBA', (TILE, TILE))
    px = img.load()
    for x in range(TILE):
        for y in range(TILE):
            px[x, y] = shade(base, 1.0 + rng.uniform(-0.04, 0.04)) + (255,)
    bevel(img, base)
    return img


def bevel(img: Image.Image, base, depth: int | None = None):
    """A bevel plus a rim light: what makes a cuboid read as a forged object rather than a slab.

    The bevel depth scales with the tile (16th of it), so the same code produces a 2 px bevel at
    32 px and a 4 px one at 64 px. A fixed 2 px bevel at 64 px would read as a hairline and the
    hammer would look flatter the higher the resolution went - the opposite of the point.
    """
    px = img.load()
    if depth is None:
        depth = max(2, TILE // 16)
    edge_light = shade(base, 1.30) + (255,)
    inner_light = shade(base, 1.10) + (255,)
    inner_dark = shade(base, 0.86) + (255,)
    edge_dark = shade(base, 0.66) + (255,)
    for i in range(TILE):
        for d in range(depth):
            shade_out = shade(base, 1.30 - 0.06 * d) + (255,)
            shade_in = shade(base, 0.66 + 0.05 * d) + (255,)
            px[i, d] = shade_out
            px[d, i] = shade_out
            px[i, TILE - 1 - d] = shade_in
            px[TILE - 1 - d, i] = shade_in
    for i in range(depth, TILE - depth):
        px[i, depth] = inner_light
        px[depth, i] = inner_light
        px[i, TILE - 1 - depth] = inner_dark
        px[TILE - 1 - depth, i] = inner_dark


# Brightness lift per material. The navy metal comes straight out of the glTF at #3b355c, which
# reads as a black blob at night; +28% keeps the colour but makes the shape legible in a cave.
LIFT = {
    'metal': 1.30,
    'gold': 1.10,
    'steel': 1.06,
    'wood': 1.14,
    'gem': 1.0,
    'accent': 1.12,
}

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
    if not cfg['baseline'].is_file():
        raise SystemExit(f"missing baseline atlas {cfg['baseline']} - it is the pristine glTF colour "
                         f'source this tool always starts from')
    model = json.loads(cfg['baseline_model'].read_text())
    atlas_in = Image.open(cfg['baseline']).convert('RGBA')

    # The live model must still be the same geometry, otherwise this tool would quietly throw away
    # somebody's shape edit. Fail loudly instead.
    if cfg['flip_y']:
        # The supplied GLB is authored head-down (head at low Y, haft climbing). Minecraft's
        # item/handheld rotates +Y toward the tool tip, so shipping it as-is puts the hammer in hand
        # upside down. Mirroring in Y here fixes the art once, in the pipeline, instead of shipping
        # a model that is quietly wrong.
        for element in model['elements']:
            low, high = element['from'], element['to']
            element['from'] = [low[0], 16 - high[1], low[2]]
            element['to'] = [high[0], 16 - low[1], high[2]]

    if cfg['model'].is_file():
        live = json.loads(cfg['model'].read_text())
        live_geo = [(e['from'], e['to']) for e in live.get('elements', [])]
        # Accept both the raw baseline geometry and its Y-mirror: flipping the model is this tool's
        # own job, so a live file that matches either form is ours, and anything else is somebody
        # else's edit that must not be silently overwritten.
        def flatten(elements):
            # compare on a grid finer than any real edit but coarse enough to survive float noise
            # from the 16 - y mirror arithmetic
            return tuple((tuple(round(float(v), 2) for v in e['from']),
                          tuple(round(float(v), 2) for v in e['to']))
                         for e in elements)

        accepted = {flatten(model['elements'])}
        if cfg.get('flip_y'):
            accepted.add(flatten([{'from': [e['from'][0], 16 - e['to'][1], e['from'][2]],
                                   'to': [e['to'][0], 16 - e['from'][1], e['to'][2]]}
                                  for e in model['elements']]))
        live_shape = tuple((tuple(round(float(v), 2) for v in a), tuple(round(float(v), 2) for v in b))
                           for a, b in live_geo)
        if live_shape not in accepted:
            raise SystemExit(f"{cfg['model'].name} geometry differs from the baseline - update "
                             f"tools/baseline/{cfg['baseline_model'].name} deliberately first")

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

    # 3. paint the tiles (brightness lifted per material first)
    atlas_out = Image.new('RGBA', (ATLAS, ATLAS), (0, 0, 0, 0))
    for index, kind in enumerate(MATERIALS):
        base = bases.get(kind)
        if base is None:
            continue
        rng = random.Random(f'reliquary:{variant}:{kind}')
        tile = PAINTERS[kind](shade(base, LIFT.get(kind, 1.0)), rng)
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
