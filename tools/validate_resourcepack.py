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
    # Since 1.21.9 (resource pack format 65) a pack declares min_format/max_format. pack_format and
    # supported_formats survive only for packs that also support pre-65 formats - we do not, so
    # having them present is a mistake, not just noise.
    def fmt_pair(value):
        if isinstance(value, int):
            return value, None
        if isinstance(value, list) and len(value) == 2 and all(isinstance(v, int) for v in value):
            return value[0], value[1]
        return None

    if 'pack_format' in pack:
        errors.append('pack.mcmeta: "pack_format" must be absent - this pack does not support '
                      'pre-1.21.9 formats, so only min_format/max_format are allowed')
    if 'supported_formats' in pack:
        errors.append('pack.mcmeta: "supported_formats" is no longer allowed in 1.21.9+ / 26.x packs')

    lo, hi = fmt_pair(pack.get('min_format')), fmt_pair(pack.get('max_format'))
    for key, pair in (('min_format', lo), ('max_format', hi)):
        if pair is None:
            errors.append(f'pack.mcmeta: "{key}" must be an integer or [major, minor] (required since 26.x)')
    if lo and hi:
        lo_val = (lo[0], lo[1] if lo[1] is not None else 0)
        hi_val = (hi[0], hi[1] if hi[1] is not None else 1 << 31)
        if hi_val < lo_val:
            errors.append(f'pack.mcmeta: max_format {hi_val} is below min_format {lo_val}')
        # 26.3 is resource pack format 97.1; the range has to contain it or the game refuses the pack.
        if not (lo_val <= (97, 1) <= hi_val):
            errors.append('pack.mcmeta: the declared range does not include 26.3 (format 97.1)')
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


def _declared_frames(meta_path):
    """Frame count a .mcmeta animation implies, or None when it says nothing useful."""
    try:
        data = json.loads(meta_path.read_text())
    except (OSError, ValueError):
        errors.append(f'{meta_path.name}: not valid JSON')
        return None
    animation = data.get('animation')
    if isinstance(animation, dict):
        height = animation.get('height')
        if isinstance(height, int) and height > 0:
            return height
    return None


def _frames(texture):
    """How many square frames an image holds: height / width, or 0 when it is not a frame strip."""
    width, height = texture.size
    if width <= 0 or height % width != 0:
        return 0
    frames = height // width
    return frames if frames > 1 else 0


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
        # Animated textures stack square frames vertically, so a 256x768 atlas is three 256x256
        # frames - measuring the whole strip against "power of two" would flag a perfectly legal
        # sprite sheet. Judge the frame, not the strip.
        frames = _frames(img)
        frame_w, frame_h = img.width, (img.width if frames else img.height)
        meta = png.with_name(png.name + '.mcmeta')
        if frames and meta.is_file():
            if img.height % img.width != 0:
                errors.append(f'{png.name}: animated texture height must be a multiple of width')
            declared = _declared_frames(meta)
            if declared is not None and declared != frames:
                errors.append(f'{png.name}: .mcmeta declares {declared} frames but the image holds '
                              f'{frames}')
        elif png.name != 'pack.png' and (frame_w & (frame_w - 1) or frame_h & (frame_h - 1)):
            warnings.append(f'{png.name}: {frame_w}x{frame_h} is not a power of two')
        # The material atlases are the model's whole surface. Regression guard: at 128 px the hammer
        # was magnified so hard in first person that every bevel smeared, so anything smaller than
        # 256 px is treated as a mistake rather than a style choice.
        if 'atlas' in png.name and (frame_w < 256 or frame_h < 256):
            errors.append(f'{png.name}: {frame_w}x{frame_h} is below the 256x256 atlas floor '
                          f'(regenerate with tools/texture_atlas.py)')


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
