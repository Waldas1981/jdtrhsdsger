#!/usr/bin/env python3
"""Render a vanilla Minecraft item/block JSON model to a PNG preview.

This exists so a generated model (see tools/glb_to_item_model.py) can be eyeballed
*without* launching Minecraft. It is a preview tool, not a Minecraft renderer: it
draws element cuboids with per-face flat colour sampled from the face's uv rectangle,
sorted back-to-front (painter's algorithm). Textures with per-pixel detail will look
flatter than in game.

    python3 tools/preview_item_model.py resourcepack/assets/reliquary/models/item/mjolnir_3d.json \
        --out /tmp/mjolnir_3d_preview.png
"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
FACES = {
    # name: (axis, sign)
    'east': (0, 1), 'west': (0, -1),
    'up': (1, 1), 'down': (1, -1),
    'south': (2, 1), 'north': (2, -1),
}



def resolve_face_texture(ref: str, declared: dict, ns_root: Path):
    """Faces may reference "#key" into the model's textures map, or a full texture id."""
    if ref.startswith('#'):
        return declared.get(ref[1:])
    if ':' in ref:
        namespace, path = ref.split(':', 1)
        p = ns_root / namespace / 'textures' / f'{path}.png'
        if p.exists():
            return Image.open(p)
    return None


def face_quad(frm, to, name):
    x1, y1, z1 = frm
    x2, y2, z2 = to
    axis, sign = FACES[name]
    if axis == 0:
        x = x2 if sign > 0 else x1
        return [(x, y1, z1), (x, y2, z1), (x, y2, z2), (x, y1, z2)]
    if axis == 1:
        y = y1 if sign > 0 else y2   # y grows downwards in model space
        return [(x1, y, z2), (x2, y, z2), (x2, y, z1), (x1, y, z1)]
    z = z2 if sign > 0 else z1
    return [(x1, y2, z), (x2, y2, z), (x2, y1, z), (x1, y1, z)]


def sample_point(texture: Image.Image | None, u: float, v: float, fallback=(200, 200, 200)):
    """Colour of one uv point (u, v in 0..16) - used by --detail to show real texture detail."""
    if texture is None:
        return fallback
    w, h = texture.size
    x = min(w - 1, max(0, int(u / 16 * w)))
    y = min(h - 1, max(0, int(v / 16 * h)))
    r, g, b, a = texture.convert('RGBA').getpixel((x, y))
    if a <= 128:
        return fallback
    return r, g, b


def sample(texture: Image.Image | None, uv, fallback=(200, 200, 200)):
    if texture is None:
        return fallback
    u1, v1, u2, v2 = uv
    w, h = texture.size
    x1, x2 = sorted((u1 / 16 * w, u2 / 16 * w))
    y1, y2 = sorted((v1 / 16 * h, v2 / 16 * h))
    x1, y1 = max(0, int(x1)), max(0, int(y1))
    x2, y2 = min(w, max(x1 + 1, int(x2))), min(h, max(y1 + 1, int(y2)))
    crop = np.asarray(texture.convert('RGBA'), dtype=np.float32)[y1:y2, x1:x2]
    if crop.size == 0:
        return fallback
    rgb = crop[..., :3][crop[..., 3] > 128]
    if rgb.size == 0:
        return fallback
    return tuple(int(c) for c in rgb.mean(0))


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('model')
    ap.add_argument('--out', required=True)
    ap.add_argument('--size', type=int, default=512)
    ap.add_argument('--az', type=float, default=30.0)
    ap.add_argument('--el', type=float, default=18.0)
    ap.add_argument('--roll', type=float, default=0.0)
    ap.add_argument('--detail', type=int, default=1,
                    help='subdivide each face into an NxN grid and sample the texture per cell '
                         '(1 = flat average colour, 8 = visibly textured, slower)')
    args = ap.parse_args(argv)

    model = json.loads(Path(args.model).read_text())
    if 'elements' not in model:
        raise SystemExit('model has no elements (it is a parent/flat model)')
    ns_root = ROOT / 'resourcepack' / 'assets'
    textures = {}
    for key, ref in model.get('textures', {}).items():
        if ':' in ref:
            namespace, path = ref.split(':', 1)
            p = ns_root / namespace / 'textures' / f'{path}.png'
            if p.exists():
                textures[key] = Image.open(p)

    az, el, roll = math.radians(args.az), math.radians(args.el), math.radians(args.roll)
    eye = np.array([math.sin(az) * math.cos(el), math.sin(el), math.cos(az) * math.cos(el)])
    forward = -eye
    right = np.cross(np.array([0.0, 1.0, 0.0]), forward)
    right /= np.linalg.norm(right)
    up = np.cross(forward, right)
    up /= np.linalg.norm(up)
    if roll:
        r, u = right * math.cos(roll) + up * math.sin(roll), -right * math.sin(roll) + up * math.cos(roll)
        right, up = r, u

    # Model space is Y-UP, the same as block models: item/handheld rotates +Y toward the tip of the
    # tool, so a sword's blade lives at high Y. This used to negate Y ("y is down"), which mirrored
    # every preview vertically - the reason an upside-down hammer looked right in the docs for weeks.
    def to_world(p):
        return np.array([p[0] - 8.0, p[1] - 8.0, p[2] - 8.0])

    polys = []
    for el in model['elements']:
        frm, to = el['from'], el['to']
        for name, face in el.get('faces', {}).items():
            axis, sign = FACES[name]
            quad = [to_world(p) for p in face_quad(frm, to, name)]
            pts = np.array(quad)
            v0, v1 = pts[1] - pts[0], pts[2] - pts[0]
            fn = np.cross(v0, v1)
            ln = np.linalg.norm(fn)
            if ln < 1e-9:
                continue
            fn /= ln
            if np.dot(fn, -forward) <= 0:
                continue
            uv = face.get('uv', [0, 0, 16, 16])
            tex = resolve_face_texture(face.get('texture', ''), textures, ns_root)
            light = np.array([-0.45, 0.75, -0.5])
            light /= np.linalg.norm(light)
            shade = 0.45 + 0.6 * max(0.0, float(np.dot(fn, light)))

            n = max(1, args.detail)
            if n == 1:
                base = np.array(sample(tex, uv), dtype=np.float32) / 255.0
                colour = tuple(int(c) for c in np.clip(base * shade, 0, 1) * 255)
                depth = float(np.mean(pts @ forward))
                polys.append((depth, list(zip(pts @ right, pts @ up)), colour))
                continue

            # Bilinear subdivision: pts[0]..pts[3] are the quad corners in uv order
            # (u1,v1), (u2,v1), (u2,v2), (u1,v2).
            u1, v1, u2, v2 = uv
            c0, c1, c2, c3 = pts
            for i in range(n):
                for j in range(n):
                    ua, ub = i / n, (i + 1) / n
                    va, vb = j / n, (j + 1) / n

                    def at(uu, vv):
                        return (c0 * (1 - uu) * (1 - vv) + c1 * uu * (1 - vv)
                                + c2 * uu * vv + c3 * (1 - uu) * vv)

                    cell = [at(ua, va), at(ub, va), at(ub, vb), at(ua, vb)]
                    tex_colour = sample_point(tex, u1 + (u2 - u1) * (i + 0.5) / n,
                                              v1 + (v2 - v1) * (j + 0.5) / n)
                    base = np.array(tex_colour, dtype=np.float32) / 255.0
                    colour = tuple(int(c) for c in np.clip(base * shade, 0, 1) * 255)
                    depth = float(np.mean(np.array(cell) @ forward))
                    sx = np.array(cell) @ right
                    sy = np.array(cell) @ up
                    polys.append((depth, list(zip(sx, sy)), colour))

    allpts = np.concatenate([np.array(p[1]) for p in polys])
    lo, hi = allpts.min(0), allpts.max(0)
    span = max(hi - lo) * 1.06
    scale = args.size / span
    mid = (lo + hi) / 2

    img = Image.new('RGBA', (args.size, args.size), (26, 22, 44, 255))
    draw = ImageDraw.Draw(img)
    for depth, pts, colour in sorted(polys, key=lambda p: p[0]):
        screen = [((x - mid[0]) * scale + args.size / 2, args.size / 2 - (y - mid[1]) * scale) for x, y in pts]
        draw.polygon(screen, fill=colour)
    Path(args.out).parent.mkdir(parents=True, exist_ok=True)
    img.convert('RGB').save(args.out)
    print(f'{len(polys)} visible faces -> {args.out}')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
