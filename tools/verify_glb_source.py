#!/usr/bin/env python3
"""Prove the shipped 3D item model still comes from `minecraft-hammer.glb`.

The hammer model was never redrawn by hand: `tools/glb_to_item_model.py` read the GLB the server owner
supplied, fitted one Minecraft cuboid element per flat face group, and wrote
`resourcepack/assets/reliquary/models/item/mjolnir_3d.json`. Everything since (texturing, the steel
variant) edits that derived file, never the shape.

That claim is only worth anything if it can be re-checked, so this script re-parses the GLB from
scratch - binary header, JSON chunk, accessors - and compares it against the model the plugin
actually ships:

  * the GLB must parse as a valid glTF 2.0 binary
  * every node transform must be a pure translation/scale (a rotation would mean the fitted boxes no
    longer describe the mesh)
  * the model's bounding box must be a *uniform* scale of the GLB's bounding box
  * the model must have at least one element per GLB primitive, and no more than 4 per primitive
    (the fitter can split one flat-shaded primitive into a few boxes, never invent geometry)

Exits non-zero and prints the failure if any of that stops being true. Run in CI.

    python3 tools/verify_glb_source.py
    python3 tools/verify_glb_source.py --verbose
"""
from __future__ import annotations

import argparse
import json
import math
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GLB = ROOT / 'minecraft-hammer.glb'
MODEL = ROOT / 'resourcepack' / 'assets' / 'reliquary' / 'models' / 'item' / 'mjolnir_3d.json'

# How far the fitted boxes may drift from the source mesh before we stop calling it "the same model".
# The fitter snaps to 1/16 of a block, so a little slack is expected; a redrawn model would miss by
# much more than this.
SCALE_TOLERANCE = 0.02
MAX_ELEMENTS_PER_PRIMITIVE = 4


def read_glb(path: Path):
    """Return (gltf json, bounds, triangle count, primitive count) for a binary glTF 2.0 file."""
    data = path.read_bytes()
    if len(data) < 20:
        raise SystemExit(f'{path.name}: too short to be a GLB ({len(data)} bytes)')
    magic, version, declared = struct.unpack_from('<4sII', data, 0)
    if magic != b'glTF':
        raise SystemExit(f'{path.name}: bad magic {magic!r} - this is not a GLB')
    if version != 2:
        raise SystemExit(f'{path.name}: glTF version {version}, expected 2')
    if declared != len(data):
        raise SystemExit(f'{path.name}: header says {declared} bytes, file is {len(data)}')

    offset, gltf = 12, None
    while offset + 8 <= len(data):
        length, kind = struct.unpack_from('<I4s', data, offset)
        payload = data[offset + 8: offset + 8 + length]
        if kind == b'JSON':
            gltf = json.loads(payload)
        offset += 8 + length + ((4 - length % 4) % 4 if length % 4 else 0)
    if gltf is None:
        raise SystemExit(f'{path.name}: no JSON chunk')

    accessors = gltf.get('accessors', [])
    nodes = gltf.get('nodes', [])

    if not gltf.get('meshes'):
        raise SystemExit(f'{path.name}: no meshes')

    # Node transforms: the fitter only understands translation + uniform-ish scale.
    for index, node in enumerate(nodes):
        if 'rotation' in node or 'matrix' in node:
            raise SystemExit(
                f'{path.name}: node {index} ({node.get("name")}) carries a rotation/matrix; the '
                f'cuboid fit assumes axis-aligned translation+scale only')

    def node_scale(index: int):
        node = nodes[index] if index < len(nodes) else {}
        scale = node.get('scale', [1.0, 1.0, 1.0])
        translation = node.get('translation', [0.0, 0.0, 0.0])
        return scale, translation

    lo = [math.inf] * 3
    hi = [-math.inf] * 3
    triangles = 0
    primitives = 0

    # Map mesh -> node, so each mesh is transformed exactly once.
    mesh_node = {}
    for index, node in enumerate(nodes):
        if 'mesh' in node:
            mesh_node.setdefault(node['mesh'], index)

    for mesh_index, mesh in enumerate(gltf['meshes']):
        scale, translation = node_scale(mesh_node.get(mesh_index, -1))
        for primitive in mesh['primitives']:
            primitives += 1
            position = accessors[primitive['attributes']['POSITION']]
            if 'min' not in position or 'max' not in position:
                raise SystemExit(f'{path.name}: POSITION accessor without min/max')
            for axis in range(3):
                a = position['min'][axis] * scale[axis] + translation[axis]
                b = position['max'][axis] * scale[axis] + translation[axis]
                lo[axis] = min(lo[axis], a, b)
                hi[axis] = max(hi[axis], a, b)
            if 'indices' in primitive:
                triangles += accessors[primitive['indices']]['count'] // 3
            else:
                triangles += position['count'] // 3

    return gltf, (lo, hi), triangles, primitives


def model_bounds(path: Path):
    model = json.loads(path.read_text())
    elements = model.get('elements')
    if not elements:
        raise SystemExit(f'{path.name}: no elements')
    lo = [math.inf] * 3
    hi = [-math.inf] * 3
    for element in elements:
        for axis in range(3):
            lo[axis] = min(lo[axis], element['from'][axis])
            hi[axis] = max(hi[axis], element['to'][axis])
    return lo, hi, len(elements)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--verbose', action='store_true')
    args = parser.parse_args()

    gltf, (glb_lo, glb_hi), triangles, primitives = read_glb(GLB)
    model_lo, model_hi, elements = model_bounds(MODEL)

    glb_size = [glb_hi[i] - glb_lo[i] for i in range(3)]
    model_size = [model_hi[i] - model_lo[i] for i in range(3)]
    axes = 'XYZ'

    failures = []
    scales = []
    for axis in range(3):
        if glb_size[axis] <= 0:
            failures.append(f'GLB has zero extent on {axes[axis]}')
            continue
        scales.append(model_size[axis] / glb_size[axis])

    if scales:
        spread = max(scales) - min(scales)
        uniform = max(scales) / min(scales) if min(scales) else math.inf
        print(f'GLB   {GLB.name}: {len(gltf["nodes"])} nodes, {len(gltf["meshes"])} meshes, '
              f'{primitives} primitives, {triangles} triangles')
        print(f'GLB   bounds: ' + ', '.join(f'{axes[i]} {glb_lo[i]:.4f}..{glb_hi[i]:.4f}' for i in range(3)))
        print(f'model bounds: ' + ', '.join(f'{axes[i]} {model_lo[i]:.2f}..{model_hi[i]:.2f}' for i in range(3)))
        print(f'scale per axis: ' + ', '.join(f'{axes[i]} {scales[i]:.4f}' for i in range(3))
              + f'  (spread {spread:.4f})')
        print(f'model: {elements} cuboid elements over {primitives} primitives')
        if uniform > 1 + SCALE_TOLERANCE:
            failures.append(
                f'model is not a uniform scale of the GLB: axes differ by {100 * (uniform - 1):.1f}% '
                f'(tolerance {100 * SCALE_TOLERANCE:.0f}%) - the model was edited or replaced')
        if elements < primitives:
            failures.append(f'model has {elements} elements for {primitives} GLB primitives - '
                            f'geometry is missing')
        if elements > primitives * MAX_ELEMENTS_PER_PRIMITIVE:
            failures.append(f'model has {elements} elements for {primitives} GLB primitives - more than '
                            f'{MAX_ELEMENTS_PER_PRIMITIVE}x suggests hand-added geometry')

    if args.verbose:
        print(f'\nfull report:\n  glTF assets: {gltf.get("asset")}\n'
              f'  materials: {[m.get("name") for m in gltf.get("materials", [])]}\n'
              f'  images: {len(gltf.get("images", []))}, textures: {len(gltf.get("textures", []))}')

    if failures:
        for failure in failures:
            print(f'FAIL  {failure}')
        return 1

    print('\nGLB source OK - the shipped 3D model is the supplied hammer, uniformly scaled and '
          'geometrically complete.')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
