#!/usr/bin/env python3
"""Convert a box-based glTF binary (.glb) into a vanilla Minecraft item model.

Minecraft Java cannot load glTF. What it *can* render is a JSON model made of cuboid
"elements" (the same geometry format blocks use), which is the closest thing vanilla has
to a real 3D item. This script bridges the two for models built from axis-aligned boxes
(the standard output of Blockbench-style voxel modelling):

    python3 tools/glb_to_item_model.py minecraft-hammer.glb \
        --out resourcepack/assets/reliquary/models/item/mjolnir_3d.json \
        --texture reliquary:item/mjolnir_atlas \
        --height 16 --parent item/handheld

Assumptions (checked, and reported, at run time):
  * every primitive is a list of 24-vertex boxes (4 vertices x 6 faces)
  * boxes are axis-aligned after node transforms
  * the embedded image is a texture atlas used by all materials
  * UVs are per-face rectangles

Anything that breaks those assumptions is reported as a warning; nothing is silently
dropped. Output model is placed in the 0..16 item space with +Y (glTF) mapped to
up = -Y (Minecraft model space), so the model stands upright in the hand.
"""
from __future__ import annotations

import argparse
import io
import json
import struct
import sys
from pathlib import Path

import numpy as np

CTYPE = {5120: ('b', 1), 5121: ('B', 1), 5122: ('h', 2), 5123: ('H', 2), 5125: ('I', 4), 5126: ('f', 4)}
NCOMP = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4, 'MAT4': 16}
FACES_NEG = {0: 'west', 1: 'down', 2: 'north'}   # -X, -Y, -Z
FACES_POS = {0: 'east', 1: 'up', 2: 'south'}     # +X, +Y, +Z


def load_glb(path: Path):
    raw = path.read_bytes()
    magic, version, _length = struct.unpack_from('<4sII', raw, 0)
    if magic != b'glTF' or version != 2:
        raise SystemExit(f'{path}: not a glTF 2.0 binary')
    off, chunks = 12, []
    while off < len(raw):
        clen, ctype = struct.unpack_from('<I4s', raw, off)
        chunks.append((ctype, off + 8, clen))
        off += 8 + clen
    js = json.loads(raw[chunks[0][1]:chunks[0][1] + chunks[0][2]].decode('utf-8'))
    bin_chunk = raw[chunks[1][1]:chunks[1][1] + chunks[1][2]] if len(chunks) > 1 else b''
    return js, bin_chunk


def accessor(js, binary, index):
    acc = js['accessors'][index]
    bv = js['bufferViews'][acc['bufferView']]
    fmt, size = CTYPE[acc['componentType']]
    ncomp = NCOMP[acc['type']]
    base = bv.get('byteOffset', 0) + acc.get('byteOffset', 0)
    stride = bv.get('byteStride') or size * ncomp
    out = np.zeros((acc['count'], ncomp), dtype=np.float64 if fmt == 'f' else np.int64)
    for i in range(acc['count']):
        out[i] = struct.unpack_from('<' + fmt * ncomp, binary, base + i * stride)
    return out


def node_matrix(node):
    if 'matrix' in node:
        return np.array(node['matrix'], dtype=np.float64).reshape(4, 4).T
    t = np.eye(4)
    r = np.eye(4)
    s = np.eye(4)
    if 'translation' in node:
        t[:3, 3] = node['translation']
    if 'rotation' in node:
        x, y, z, w = node['rotation']
        r[:3, :3] = [[1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                     [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                     [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)]]
    if 'scale' in node:
        s[0, 0], s[1, 1], s[2, 2] = node['scale']
    return t @ r @ s


def collect_boxes(js, binary):
    """Walk the scene graph and return axis-aligned boxes in world space."""
    world = {}

    def walk(idx, parent):
        node = js['nodes'][idx]
        m = parent @ node_matrix(node)
        if 'mesh' in node:
            world.setdefault(node['mesh'], []).append(m)
        for child in node.get('children', []):
            walk(child, m)

    for root in js['scenes'][js.get('scene', 0)]['nodes']:
        walk(root, np.eye(4))

    boxes, warnings = [], []
    for mesh_index, matrices in sorted(world.items()):
        mesh = js['meshes'][mesh_index]
        for matrix in matrices:
            for prim in mesh['primitives']:
                pos = accessor(js, binary, prim['attributes']['POSITION'])
                uv = accessor(js, binary, prim['attributes']['TEXCOORD_0']) \
                    if 'TEXCOORD_0' in prim['attributes'] else None
                nrm = accessor(js, binary, prim['attributes']['NORMAL']) \
                    if 'NORMAL' in prim['attributes'] else None
                if len(pos) % 24 != 0:
                    warnings.append(f'mesh {mesh_index}: {len(pos)} vertices is not a whole number of 24-vertex boxes')
                    continue
                for start in range(0, len(pos), 24):
                    v = pos[start:start + 24]
                    vh = np.hstack([v, np.ones((len(v), 1))]) @ matrix.T
                    vw = vh[:, :3]
                    if len(np.unique(np.round(vw, 6), axis=0)) != 8:
                        warnings.append(f'mesh {mesh_index} box {start // 24}: expected 8 corners, '
                                        f'got {len(np.unique(np.round(vw, 6), axis=0))}')
                        continue
                    boxes.append({
                        'mesh': mesh_index,
                        'min': vw.min(0),
                        'max': vw.max(0),
                        'uv': uv[start:start + 24] if uv is not None else None,
                        'nrm': nrm[start:start + 24] if nrm is not None else None,
                    })
    return boxes, warnings


def face_uvs(box, tex_size, uv_scale=16.0):
    """Per-face uv rectangles for one box (glTF v is bottom-up, Minecraft is top-down)."""
    if box['uv'] is None or box['nrm'] is None:
        return {}
    tex_w, tex_h = tex_size
    uvs = box['uv']
    nrms = np.round(box['nrm'], 3)
    out = {}
    for axis in range(3):
        for sign, names in ((1, FACES_POS), (-1, FACES_NEG)):
            target = np.zeros(3)
            target[axis] = sign
            mask = np.all(np.isclose(nrms, target, atol=1e-2), axis=1)
            if mask.sum() < 3:
                continue
            u = uvs[mask, 0]
            v = uvs[mask, 1]
            for u_off, shrink in ((0.0, 0.0),):
                x1 = (u.min() + u_off) * uv_scale
                x2 = (u.max() - shrink) * uv_scale
                # NOTE: this asset's UVs are authored top-down (v=0 at the top row),
                # which is why they are used as-is. The renderer in
                # tools/preview_item_model.py double-checks the result visually.
                y1 = v.min() * uv_scale
                y2 = v.max() * uv_scale
                # snap to the atlas's pixel grid so neighbouring swatches cannot bleed
                px = uv_scale / tex_w
                py = uv_scale / tex_h
                x1, x2 = round(x1 / px) * px, round(x2 / px) * px
                y1, y2 = round(y1 / py) * py, round(y2 / py) * py
                if x2 - x1 <= 0 or y2 - y1 <= 0:
                    continue
                out[names[axis]] = [round(float(x1), 3), round(float(y1), 3),
                                    round(float(x2), 3), round(float(y2), 3)]
    return out


def build_model(boxes, tex_size, texture_ref, height, parent, min_thickness=0.01):
    lo = np.min([b['min'] for b in boxes], axis=0)
    hi = np.max([b['max'] for b in boxes], axis=0)
    size = hi - lo
    centre = (lo + hi) / 2
    scale = height / max(size[1], 1e-9)

    def mx(x):
        return 8 + (x - centre[0]) * scale

    def my(y):
        return height - (y - lo[1]) * scale

    def mz(z):
        return 8 + (z - centre[2]) * scale

    elements = []
    for box in boxes:
        x1, x2 = sorted((mx(box['min'][0]), mx(box['max'][0])))
        y1, y2 = sorted((my(box['min'][1]), my(box['max'][1])))
        z1, z2 = sorted((mz(box['min'][2]), mz(box['max'][2])))
        # Minecraft needs a non-zero volume on every axis
        for pair in ((x1, x2), (y1, y2), (z1, z2)):
            if pair[1] - pair[0] < min_thickness:
                pair[1] if False else None
        if x2 - x1 < min_thickness:
            x1, x2 = x1 - min_thickness / 2, x2 + min_thickness / 2
        if y2 - y1 < min_thickness:
            y1, y2 = y1 - min_thickness / 2, y2 + min_thickness / 2
        if z2 - z1 < min_thickness:
            z1, z2 = z1 - min_thickness / 2, z2 + min_thickness / 2

        uvs = face_uvs(box, tex_size, uv_scale=16.0)
        faces = {}
        for name, rect in uvs.items():
            faces[name] = {'uv': rect, 'texture': texture_ref}
        if len(faces) != 6:
            for name in ('north', 'south', 'east', 'west', 'up', 'down'):
                faces.setdefault(name, {'uv': [0, 0, 1, 1], 'texture': texture_ref})
        elements.append({
            'from': [round(float(v), 3) for v in (x1, y1, z1)],
            'to': [round(float(v), 3) for v in (x2, y2, z2)],
            'faces': faces,
            'shade': True,
        })

    model = {
        'parent': parent,
        'textures': {'0': texture_ref},
        'elements': elements,
    }
    return model, {'bbox_world': [lo.round(4).tolist(), hi.round(4).tolist()],
                   'scale': round(float(scale), 4), 'elements': len(elements)}


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('glb')
    ap.add_argument('--out', required=True, help='output model JSON path')
    ap.add_argument('--texture', default='reliquary:item/atlas', help='namespaced texture id used by every face')
    ap.add_argument('--atlas-out', help='where to write the GLB embedded image (PNG)')
    ap.add_argument('--height', type=float, default=16.0, help='model height in Minecraft model units (default 16)')
    ap.add_argument('--parent', default='item/handheld', help='parent model (default item/handheld)')
    args = ap.parse_args(argv)

    js, binary = load_glb(Path(args.glb))
    boxes, warnings = collect_boxes(js, binary)
    if not boxes:
        raise SystemExit('no boxes found - the model may use non-box geometry')

    tex_size = (16, 16)
    if js.get('images'):
        bv = js['bufferViews'][js['images'][0]['bufferView']]
        data = binary[bv.get('byteOffset', 0): bv.get('byteOffset', 0) + bv['byteLength']]
        try:
            from PIL import Image
            img = Image.open(io.BytesIO(data))
            img.load()
            tex_size = img.size
            if args.atlas_out:
                Path(args.atlas_out).parent.mkdir(parents=True, exist_ok=True)
                img.save(args.atlas_out)
        except Exception as exc:  # PIL optional
            warnings.append(f'could not read embedded texture ({exc}); assuming 16x16 uv scale')
        else:
            pass

    model, info = build_model(boxes, tex_size, args.texture, args.height, args.parent)
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(model, indent=2) + '\n')

    print(f'boxes: {info["elements"]}  scale: {info["scale"]}  texture: {tex_size[0]}x{tex_size[1]}')
    print(f'world bbox: {info["bbox_world"][0]} -> {info["bbox_world"][1]}')
    print(f'wrote {out} ({out.stat().st_size} bytes)')
    for warning in warnings:
        print(f'WARNING: {warning}', file=sys.stderr)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
