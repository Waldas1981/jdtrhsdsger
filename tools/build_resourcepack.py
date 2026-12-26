#!/usr/bin/env python3
"""Zip resourcepack/ into dist/Reliquary-ResourcePack.zip with pack.mcmeta at the archive root.

That last part matters: a zip that contains the folder instead of its contents loads as "not a
valid resource pack" with no useful error. This script cannot make that mistake.

    python3 tools/build_resourcepack.py
"""
from __future__ import annotations

import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / 'resourcepack'
OUT = ROOT / 'dist' / 'Reliquary-ResourcePack.zip'


def main() -> int:
    if not (PACK / 'pack.mcmeta').is_file():
        return int(bool(sys.stderr.write('resourcepack/pack.mcmeta is missing\n')))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    files = sorted(p for p in PACK.rglob('*') if p.is_file())
    with zipfile.ZipFile(OUT, 'w', zipfile.ZIP_DEFLATED) as zf:
        for file in files:
            zf.write(file, file.relative_to(PACK).as_posix())
    with zipfile.ZipFile(OUT) as zf:
        names = zf.namelist()
    if 'pack.mcmeta' not in names:
        sys.stderr.write('pack.mcmeta is not at the archive root - Minecraft will reject the pack\n')
        return 1
    print(f'{OUT.relative_to(ROOT)}  ({len(files)} files, {OUT.stat().st_size / 1024:.0f} KiB)')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
