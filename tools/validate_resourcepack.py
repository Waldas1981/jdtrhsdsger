#!/usr/bin/env python3
"""Validate the Reliquary resource pack without launching Minecraft.

Checks (all of these are real, deterministic checks - nothing here needs the game):
  * pack.mcmeta is valid JSON with the fields MC 1.21.9+/26.x requires
  * every assets/<ns>/items/*.json has a model.type + model.model
  * every referenced model file exists and its textures resolve to real PNGs
  * every model's element faces reference declared textures and in-range uvs
  * every PNG is RGBA-capable and a power-of-two size (Minecraft will still load
    non-power-of-two, but odd sizes are almost always a mistake)

Exit code 0 = clean, 1 = problems found.
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

try:
    from PIL import Image
except ImportError:  # pragma: no cover
    Image = None

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / 'resourcepack'
NS = 'reliquary'

errors: list[str] = []
warnings: list[str] = []


def load(path: Path):
    try:
        return json.loads(path.read_text())
    except Exception as exc:
        errors.append(f'{path.relative_to(ROOT)}: invalid JSON ({exc})')
        return None


def check_meta():
    meta = load(PACK / 'pack.mcmeta')
    if meta is None:
        return
    pack = meta.get('pack')
    if not isinstance(pack, dict):
        errors.append('pack.mcmeta: missing "pack" object')
        return
    fmt = pack.get('pack_format')
    if not isinstance(fmt, int):
        warnings.append('pack.mcmeta: pack_format should be an integer for 26.x (e.g. 104)')
    for key in ('min_format', 'max_format'):
        if not isinstance(pack.get(key), int):
            errors.append(f'pack.mcmeta: "{key}" must be an integer (required since 1.21.9 / 26.x)')
    if 'supported_formats' in pack:
        errors.append('pack.mcmeta: "supported_formats" is no longer allowed in 1.21.9+ / 26.x packs')
    if not isinstance(pack.get('description'), (str, list, dict)):
        errors.append('pack.mcmeta: missing description')


def resolve_texture(ref: str) -> Path | None:
    if ':' not in ref:
        return None
    namespace, path = ref.split(':', 1)
    return PACK / 'assets' / namespace / 'textures' / f'{path}.png'


def check_model(model_id: str):
    namespace, path = model_id.split(':', 1)
    model_path = PACK / 'assets' / namespace / 'models' / f'{path}.json'
    if not model_path.exists():
        errors.append(f'model {model_id}: file missing ({model_path.relative_to(ROOT)})')
        return
    model = load(model_path)
    if model is None:
        return
    declared = model.get('textures', {})
    for key, ref in declared.items():
        tex = resolve_texture(ref)
        if tex is None:
            warnings.append(f'{model_path.name}: texture "{key}" -> "{ref}" is not a namespaced texture id')
            continue
        if not tex.exists():
            errors.append(f'{model_path.name}: texture "{ref}" -> file missing ({tex.relative_to(ROOT)})')
    elements = model.get('elements')
    if elements is None:
        if 'parent' not in model:
            errors.append(f'{model_path.name}: has neither parent nor elements')
        return
    if not isinstance(elements, list):
        errors.append(f'{model_path.name}: elements must be a list')
        return
    for i, el in enumerate(elements):
        frm, to = el.get('from'), el.get('to')
        if not (isinstance(frm, list) and isinstance(to, list) and len(frm) == 3 == len(to)):
            errors.append(f'{model_path.name}: element {i} has a malformed from/to')
            continue
        for a, b in zip(frm, to):
            if b - a <= 0:
                errors.append(f'{model_path.name}: element {i} has zero/negative volume ({frm} -> {to})')
                break
        for name, face in el.get('faces', {}).items():
            uv = face.get('uv')
            if isinstance(uv, list) and len(uv) == 4:
                if any(v < -16 or v > 48 for v in uv):
                    errors.append(f'{model_path.name}: element {i} face {name} uv out of range {uv}')
            tex = face.get('texture', '')
            if tex.startswith('#') and tex[1:] not in declared:
                errors.append(f'{model_path.name}: element {i} face {name} uses undeclared texture {tex}')


def check_items():
    items_dir = PACK / 'assets' / NS / 'items'
    if not items_dir.exists():
        errors.append('assets/reliquary/items is missing')
        return
    for path in sorted(items_dir.glob('*.json')):
        data = load(path)
        if data is None:
            continue
        model = data.get('model')
        if not isinstance(model, dict):
            errors.append(f'{path.name}: missing "model" object')
            continue
        if model.get('type') != 'minecraft:model':
            warnings.append(f'{path.name}: model.type is {model.get("type")!r} (expected minecraft:model)')
        ref = model.get('model')
        if not isinstance(ref, str) or ':' not in ref:
            errors.append(f'{path.name}: model.model must be a namespaced id')
            continue
        check_model(ref)


def check_textures():
    tex_dir = PACK / 'assets' / NS / 'textures' / 'item'
    if not tex_dir.exists():
        errors.append('assets/reliquary/textures/item is missing')
        return
    for png in sorted(tex_dir.glob('*.png')):
        if Image is None:
            warnings.append('Pillow not installed - skipped PNG inspection')
            return
        img = Image.open(png)
        if img.mode not in ('RGBA', 'P'):
            warnings.append(f'{png.name}: mode {img.mode} (RGBA expected for items)')
        if png.name != 'pack.png' and (img.width & (img.width - 1) or img.height & (img.height - 1)):
            warnings.append(f'{png.name}: {img.width}x{img.height} is not a power of two')


def main() -> int:
    check_meta()
    check_items()
    check_textures()
    for warn in warnings:
        print(f'WARN  {warn}')
    for err in errors:
        print(f'ERROR {err}')
    if errors:
        print(f'\n{len(errors)} error(s), {len(warnings)} warning(s)')
        return 1
    print(f'\nresource pack OK ({len(warnings)} warning(s))')
    return 0


if __name__ == '__main__':
    sys.exit(main())
