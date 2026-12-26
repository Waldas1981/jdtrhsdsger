#!/usr/bin/env python3
"""Generate the Reliquary weapon/armour set: archetype shapes x aspect palettes.

50+ hand-modelled items is not a thing one person does in a sitting, and 50 recolours of one sword
looks like 50 recolours. The answer is a small *matrix*: a handful of carefully shaped archetypes
(sword, greataxe, spear, staff, scythe, bow, shield, orb, dagger, greatsword) crossed with a set of
aspect palettes (storm, ember, void, verdant, frost, gilded). Every combination gets its own model
file and its own item definition, so the game has 60 genuinely different-looking items while the art
stays consistent - the same reason real games ship weapon families instead of 60 unique meshes.

Outputs, all derived and safe to regenerate:
  resourcepack/assets/reliquary/textures/item/<aspect>_atlas.png   one 256x256 atlas per aspect
  resourcepack/assets/reliquary/models/item/<archetype>_<aspect>.json
  resourcepack/assets/reliquary/items/<archetype>_<aspect>.json     item model definitions
  src/main/resources/items.yml                                      the data the plugin reads

    python3 tools/build_item_models.py
    python3 tools/build_item_models.py --check
"""
from __future__ import annotations

import argparse
import json
import random
from pathlib import Path

from PIL import Image

import texture_atlas as atlas_lib

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / 'resourcepack' / 'assets' / 'reliquary'
MODELS = PACK / 'models' / 'item'
ITEMS = PACK / 'items'
TEXTURES = PACK / 'textures' / 'item'
ITEMS_YML = ROOT / 'src' / 'main' / 'resources' / 'items.yml'

TILE = 64
ATLAS = TILE * 4  # four material tiles in a row: metal, accent, gem, grip

# Material index -> tile slot in the atlas. Faces reference these by tile, so one atlas serves every
# model of an aspect.
MATERIALS = ('metal', 'accent', 'gem', 'grip')

# (metal, accent, gem, grip) base colours per aspect.
#
# The first pass used gold trim on every aspect, which made all sixty items read as the same object
# in six shades of blade - the exact "recoloured sword" look this set exists to avoid. Trim now takes
# the aspect's own element colour (electric white for storm, molten orange for ember, and so on) and
# only Gilded actually gets gold; grips are dark tinted leather rather than one shared brown.
ASPECTS = {
    'storm':   dict(rgb=((0x3E, 0x46, 0x86), (0xBF, 0xE9, 0xFF), (0x3A, 0xE0, 0xFF), (0x26, 0x24, 0x3A)),
                    code='&b', word='Storm',   element='lightning'),
    'ember':   dict(rgb=((0x7A, 0x30, 0x20), (0xFF, 0x9A, 0x3A), (0xFF, 0x6A, 0x14), (0x3A, 0x1B, 0x12)),
                    code='&6', word='Ember',   element='fire'),
    'void':    dict(rgb=((0x3A, 0x2A, 0x5C), (0xC7, 0x7D, 0xFF), (0xE4, 0x9C, 0xFF), (0x1C, 0x14, 0x2C)),
                    code='&5', word='Void',    element='shadow'),
    'verdant': dict(rgb=((0x33, 0x5C, 0x30), (0xB6, 0xE0, 0x5A), (0x7C, 0xFF, 0x6A), (0x2E, 0x24, 0x14)),
                    code='&a', word='Verdant', element='nature'),
    'frost':   dict(rgb=((0x44, 0x6E, 0x92), (0xE6, 0xFB, 0xFF), (0x8C, 0xF2, 0xFF), (0x26, 0x33, 0x3E)),
                    code='&3', word='Frost',   element='ice'),
    'gilded':  dict(rgb=((0x8A, 0x6E, 0x24), (0xFF, 0xE2, 0x8A), (0xFF, 0xC8, 0x36), (0x4A, 0x2E, 0x1E)),
                    code='&e', word='Gilded',  element='light'),
}

# Shape recipes: (x0,y0,z0,x1,y1,z1, material). Minecraft item space is 0..16 on every axis and the
# item hangs from its grip, so every archetype is built bottom-up along Y.
# Shapes with roles. Each box is (x0, y0, z0, x1, y1, z1, material, role).
#
# The role is what lets one motif rule work on ten different objects: "fork the tip" has to fork a
# sword's point, a spear's head and a bow's limb ends, and they are different boxes. Roles also mean
# a motif never has to know an archetype's coordinates.
ARCHETYPES = {
    'sword': [
        (6.5, 0, 7, 9.5, 2, 9, 'accent', 'pommel'),
        (7, 2, 7.25, 9, 6.5, 8.75, 'grip', 'grip'),
        (3, 6.5, 6.5, 13, 8, 9.5, 'accent', 'guard'),
        (6.5, 8, 6.75, 9.5, 13.5, 9.25, 'metal', 'blade'),
        (6.6, 13.5, 7.1, 9.4, 14.4, 8.9, 'metal', 'blade'),
        (7, 14.4, 7.25, 9, 16, 8.75, 'metal', 'tip'),
        (7.5, 9, 6.6, 8.5, 12.5, 6.9, 'gem', 'gem'),
    ],
    'greatsword': [
        (6.5, 0, 6.5, 9.5, 2, 9.5, 'grip', 'pommel'),
        (7, 2, 7, 9, 6, 9, 'grip', 'grip'),
        (3.5, 6, 6, 12.5, 7.5, 10, 'accent', 'guard'),
        (6, 7.5, 6.5, 10, 13, 9.5, 'metal', 'blade'),
        (6.2, 13, 6.8, 9.8, 15, 9.2, 'metal', 'blade'),
        (6.5, 15, 7, 9.5, 16, 9, 'metal', 'tip'),
        (7.4, 8.5, 6.2, 8.6, 12.5, 6.5, 'gem', 'gem'),
    ],
    'dagger': [
        (7.5, 0, 7.5, 8.5, 4, 8.5, 'grip', 'grip'),
        (6, 4, 7, 10, 5, 9, 'accent', 'guard'),
        (7.4, 5, 7.4, 8.6, 10.5, 8.6, 'metal', 'blade'),
        (7, 10.5, 7.5, 9, 13, 8.5, 'metal', 'tip'),
    ],
    'greataxe': [
        (7, 0, 7, 9, 12, 9, 'grip', 'grip'),
        (4, 10, 6.5, 12, 11.5, 9.5, 'metal', 'collar'),
        (3, 11.5, 6.5, 6, 15, 9.5, 'metal', 'head'),
        (10, 11.5, 6.5, 13, 15, 9.5, 'metal', 'head'),
        (5.5, 12, 6.2, 6.5, 14.5, 6.6, 'accent', 'rim'),
        (9.5, 12, 6.2, 10.5, 14.5, 6.6, 'accent', 'rim'),
        (7.5, 12, 9.4, 8.5, 14, 9.8, 'gem', 'gem'),
    ],
    'spear': [
        (7.5, 0, 7.5, 8.5, 3, 8.5, 'accent', 'pommel'),
        (7.5, 3, 7.5, 8.5, 12, 8.5, 'grip', 'grip'),
        (6.2, 12, 6.8, 9.8, 13, 9.2, 'accent', 'collar'),
        (6.6, 13, 7.1, 9.4, 15, 8.9, 'metal', 'blade'),
        (7.2, 15, 7.4, 8.8, 16, 8.6, 'metal', 'tip'),
        (7.2, 13.2, 6.9, 8.8, 14.8, 7.0, 'gem', 'gem'),
    ],
    'staff': [
        (7.25, 0, 7.25, 8.75, 11, 8.75, 'grip', 'grip'),
        (6.5, 11, 6.5, 9.5, 12.5, 9.5, 'accent', 'collar'),
        (7.5, 12, 7.5, 8.5, 13, 8.5, 'metal', 'blade'),
        (5.5, 13, 5.5, 6.5, 15, 6.5, 'metal', 'prong'),
        (9.5, 13, 5.5, 10.5, 15, 6.5, 'metal', 'prong'),
        (5.5, 13, 9.5, 6.5, 15, 10.5, 'metal', 'prong'),
        (9.5, 13, 9.5, 10.5, 15, 10.5, 'metal', 'prong'),
        (7, 13.5, 7, 9, 15.5, 9, 'gem', 'gem'),
        (7.25, 15.5, 7.25, 8.75, 16, 8.75, 'accent', 'tip'),
    ],
    'scythe': [
        (7.5, 0, 7.5, 8.5, 11, 8.5, 'grip', 'grip'),
        (7, 11, 7, 9, 12.5, 9, 'accent', 'collar'),
        (2, 12.5, 7, 9, 14.5, 9, 'metal', 'blade'),
        (1, 14.5, 7, 5.5, 16, 9, 'metal', 'blade'),
        (5.5, 15.5, 7.2, 7.2, 16, 8.8, 'metal', 'tip'),
        (2.2, 13.2, 7.2, 5.2, 14.2, 8.8, 'gem', 'gem'),
    ],
    'bow': [
        (7, 6, 7.4, 9, 10, 8.6, 'grip', 'grip'),
        (6.8, 10, 7.4, 9.2, 11.6, 8.6, 'metal', 'limb'),
        (6.2, 11.6, 7.4, 8.6, 13.0, 8.6, 'metal', 'limb'),
        (5.2, 13.0, 7.4, 7.6, 14.2, 8.6, 'metal', 'limb'),
        (3.9, 14.2, 7.4, 6.3, 15.2, 8.6, 'metal', 'limb'),
        (3.0, 15.2, 7.4, 5.0, 16.0, 8.6, 'metal', 'tip'),
        (6.8, 4.4, 7.4, 9.2, 6.0, 8.6, 'metal', 'limb'),
        (6.2, 3.0, 7.4, 8.6, 4.4, 8.6, 'metal', 'limb'),
        (5.2, 1.8, 7.4, 7.6, 3.0, 8.6, 'metal', 'limb'),
        (3.9, 0.8, 7.4, 6.3, 1.8, 8.6, 'metal', 'limb'),
        (3.0, 0.0, 7.4, 5.0, 0.8, 8.6, 'metal', 'tip'),
        (3.25, 0.7, 8.05, 3.75, 15.3, 8.25, 'accent', 'string'),
        (7.2, 7.0, 8.1, 8.8, 9.0, 8.4, 'gem', 'gem'),
    ],
    'shield': [
        (4, 1, 7, 12, 9, 9, 'metal', 'plate'),
        (5, 2, 6.8, 11, 8, 7, 'accent', 'plate'),
        (7, 3, 6.6, 9, 7, 7, 'gem', 'gem'),
        (7.5, 9, 7, 8.5, 12, 9, 'grip', 'grip'),
        (6, 12, 7.2, 10, 14, 8.8, 'metal', 'collar'),
    ],
    'orb': [
        (7, 2, 7, 9, 8, 9, 'grip', 'grip'),
        (6.5, 8, 6.5, 9.5, 9.5, 9.5, 'accent', 'collar'),
        (5.5, 9.5, 5.5, 10.5, 11.5, 10.5, 'metal', 'shell'),
        (5, 11.5, 5, 11, 13.5, 11, 'metal', 'shell'),
        (5.5, 13.5, 5.5, 10.5, 15.5, 10.5, 'metal', 'shell'),
        (4.9, 11.0, 6.4, 5.2, 14.0, 9.6, 'gem', 'gem'),
        (10.8, 11.0, 6.4, 11.1, 14.0, 9.6, 'gem', 'gem'),
        (7, 15.5, 7, 9, 16, 9, 'gem', 'tip'),
    ],
}

# Roles that count as the "business end" - the part a motif restyles.
END_ROLES = ('tip', 'blade', 'head', 'limb', 'plate', 'shell', 'prong', 'rim')


def _mirror(part):
    """The same box reflected through the model's horizontal mid-plane."""
    p = list(part)
    p[1], p[4] = 16.0 - part[4], 16.0 - part[1]
    return p


def _end_region(parts):
    """Bounding box of the business end, used to place decorations that fit any archetype."""
    ends = [p for p in parts if p[7] in END_ROLES]
    if not ends:
        ends = parts
    return (min(p[0] for p in ends), min(p[1] for p in ends), min(p[2] for p in ends),
            max(p[3] for p in ends), max(p[4] for p in ends), max(p[5] for p in ends))


def _widen(part, factor):
    """Scale a box's cross-section around its own centre - keeps the spine where it is."""
    cx, cz = (part[0] + part[3]) / 2.0, (part[2] + part[5]) / 2.0
    half_x, half_z = (part[3] - part[0]) / 2.0 * factor, (part[5] - part[2]) / 2.0 * factor
    part[0], part[3] = cx - half_x, cx + half_x
    part[2], part[5] = cz - half_z, cz + half_z
    return part


def _teeth(parts, role, material, rng, count=3):
    """Sawtooth teeth along both sides of every part with that role."""
    added = []
    for part in [p for p in parts if p[7] == role]:
        y0, y1 = part[1], part[4]
        span = y1 - y0
        if span < 2.0:
            continue
        for i in range(count):
            y = y0 + span * (i + 0.5) / count
            size = min(0.9, span / count * 0.55)
            for side in (-1, 1):
                x = part[0] - size * 0.8 if side < 0 else part[3]
                added.append([x, y - size / 2, part[2], x + size * 0.8, y + size / 2, part[5] - 0.3,
                              material, role])
    return added


# --- the six structural motifs ---------------------------------------------------------------
# One rule per aspect, applied to every archetype through *roles*: "fork the tip" has to fork a
# sword's point, a spear's head and a bow's limb ends, and those are different boxes. A motif that
# rebuilds a role deletes it first - keeping the old geometry and adding new on top is what made the
# first attempt look like a ladder instead of a leaf.


def _take(parts, roles):
    """Split a part list into (matching, rest) by role."""
    keep, taken = [], []
    for p in parts:
        (taken if p[7] in roles else keep).append(p)
    return taken, keep


def _clusters(parts, gap=1.2):
    """Group parts into vertical clusters - a bow has two limb clusters, a sword has one blade."""
    ordered = sorted(parts, key=lambda p: p[1])
    clusters = []
    for part in ordered:
        if clusters and part[1] - max(p[4] for p in clusters[-1]) <= gap:
            clusters[-1].append(part)
        else:
            clusters.append([part])
    return clusters


def _stacked(out, ends, steps, material='metal', role='blade'):
    """Rebuild each vertical cluster as slabs of differing cross-section - facets, leaves, steps.

    Clusters matter: a bow is two limb clusters, and stacking both as one column turns it into a
    ladder. Each cluster is stacked in its own bounding box, and a cluster hanging below the model's
    mid-plane gets its steps reversed so the taper points outward (down the limb, not back up it).
    """
    if not ends:
        return
    clusters = _clusters(ends)
    flip = len(clusters) > 1
    for cluster in clusters:
        x0 = min(p[0] for p in cluster)
        x1 = max(p[3] for p in cluster)
        z0 = min(p[2] for p in cluster)
        z1 = max(p[5] for p in cluster)
        y0 = min(p[1] for p in cluster)
        y1 = max(p[4] for p in cluster)
        cx, cz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
        span = max(0.4, y1 - y0)
        downward = flip and (y0 + y1) / 2.0 < 8.0
        for a, b, width, depth in steps:
            if downward:
                a, b = 1.0 - b, 1.0 - a
            hx = max(0.2, (x1 - x0) / 2.0 * width)
            hz = max(0.2, (z1 - z0) / 2.0 * depth)
            out.append([cx - hx, y0 + span * a, cz - hz, cx + hx, y0 + span * b, cz + hz,
                        material, role])


def _flagged(part):
    """Whether this part sits at the bottom of the model (so a symmetric end needs mirroring)."""
    return part[4] < 4.0


def motif_storm(parts, rng):
    tips, out = _take(parts, ('tip',))
    for tip in tips:
        width = tip[3] - tip[0]
        prong = max(0.4, width * 0.30)
        for low, high in ((tip[0], tip[0] + prong), (tip[3] - prong, tip[3])):
            out.append([low, tip[1], tip[2], high, tip[4] + 0.55, tip[5], 'metal', 'tip'])
            if _flagged(tip):  # bow: fork the bottom end as well
                h = 16.0 - tip[4]
                base = 16.0 - tip[1]
                out.append([low, tip[1] - 0.55, tip[2], high, tip[1], tip[5], 'metal', 'tip'])
    plates, out = _take(out, ('plate',))
    for plate in plates:  # split shield face into strips with visible gaps
        span = plate[3] - plate[0]
        for i, (a, b) in enumerate(((0.05, 0.34), (0.38, 0.62), (0.66, 0.95))):
            out.append([plate[0] + span * a, plate[1] + 0.2, plate[2] - 0.05,
                        plate[0] + span * b, plate[4] - 0.2, plate[5] + 0.05, 'metal', 'plate'])
    shells, out = _take(out, ('shell',))
    for shell in shells:  # open the orb into a cage of vertical prongs
        cx, cz = (shell[0] + shell[3]) / 2.0, (shell[2] + shell[5]) / 2.0
        for dx, dz in ((-1, -1), (1, -1), (-1, 1), (1, 1)):
            out.append([cx + dx * 0.9 - 0.35, shell[1], cz + dz * 0.9 - 0.35,
                        cx + dx * 0.9 + 0.35, shell[4], cz + dz * 0.9 + 0.35, 'metal', 'shell'])
    x0, y0, z0, x1, y1, z1 = _end_region(out)
    cx, cz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
    out.append([cx - 2.0, y1 + 0.4, cz - 0.35, cx - 1.2, y1 + 1.2, cz + 0.35, 'gem', 'gem'])
    out.append([cx + 1.2, y1 + 0.9, cz - 0.35, cx + 2.0, y1 + 1.7, cz + 0.35, 'gem', 'gem'])
    return out


def motif_ember(parts, rng):
    out = [list(p) for p in parts]
    for part in out:
        if part[7] in ('blade', 'head', 'shell', 'plate', 'limb'):
            _widen(part, 1.14)
    for role in ('blade', 'head', 'limb'):
        out.extend(_teeth(out, role, 'metal', rng, count=3))
    for plate in [p for p in out if p[7] == 'plate'][:1]:  # rim spikes on a shield face
        for frac in (0.15, 0.5, 0.85):
            y = plate[1] + (plate[4] - plate[1]) * frac
            for x in (plate[0] - 0.55, plate[3]):
                out.append([x, y - 0.35, plate[2] + 0.5, x + 0.55, y + 0.35, plate[5] - 0.5,
                            'metal', 'rim'])
    x0, y0, z0, x1, y1, z1 = _end_region(out)
    cx = (x0 + x1) / 2.0
    out.append([cx - 1.5, y0 - 0.2, z0 - 0.15, cx + 1.5, y0 + 0.55, z1 + 0.15, 'gem', 'gem'])
    return out


def motif_void(parts, rng):
    out = [list(p) for p in parts]
    for part in out:
        if part[7] == 'tip':
            part[0] += 1.6      # the point curls away from the spine
            part[3] += 1.6
    plates, rest = _take(out, ('plate',))
    out = rest
    for plate in plates:        # a shield split in two, halves slid apart
        span = plate[3] - plate[0]
        for a, b, dx in ((0.0, 0.44, -0.35), (0.52, 1.0, 0.35)):
            out.append([plate[0] + span * a + dx, plate[1], plate[2], plate[0] + span * b + dx,
                        plate[4], plate[5], 'metal', 'plate'])
    shells, rest = _take(out, ('shell',))
    out = rest
    if shells:                  # fractured orb: the top shell slid off the stack
        low = min(p[1] for p in shells)
        high = max(p[4] for p in shells)
        mid = (low + high) / 2.0
        cx = (min(p[0] for p in shells) + max(p[3] for p in shells)) / 2.0
        cz = (min(p[2] for p in shells) + max(p[5] for p in shells)) / 2.0
        out.append([cx - 2.6, low, cz - 2.6, cx + 2.6, mid, cz + 2.6, 'metal', 'shell'])
        out.append([cx - 2.0 + 1.4, mid + 0.4, cz - 2.0, cx + 2.0 + 1.4, high, cz + 2.0,
                    'metal', 'shell'])
    x0, y0, z0, x1, y1, z1 = _end_region(out)
    cx, cz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
    out.append([cx - 2.7, y1 - 1.0, cz - 0.3, cx - 2.0, y1 + 0.1, cz + 0.3, 'metal', 'tip'])
    out.append([cx + 2.0, y1 - 2.1, cz - 0.3, cx + 2.7, y1 - 0.8, cz + 0.3, 'metal', 'tip'])
    out.append([cx - 0.35, y1 + 0.6, cz + 0.9, cx + 0.35, y1 + 1.5, cz + 1.6, 'gem', 'gem'])
    return out


def motif_verdant(parts, rng):
    tips, out = _take(parts, ('tip', 'blade'))
    leaf = ((0.0, 0.34, 0.55, 0.45), (0.34, 0.62, 1.20, 0.95), (0.62, 0.86, 0.85, 0.7),
            (0.86, 1.0, 0.30, 0.3))
    _stacked(out, tips, leaf)
    plates, out = _take(out, ('plate',))
    _stacked(out, plates, ((0.0, 0.4, 0.85, 1.0), (0.4, 0.75, 1.15, 1.0), (0.75, 1.0, 0.5, 0.9)))
    shells, out = _take(out, ('shell',))
    _stacked(out, shells, ((0.0, 0.35, 0.4, 0.4), (0.35, 0.7, 1.2, 1.2), (0.7, 1.0, 0.5, 0.5)))
    # Thorns sit on the slab that carries them. Eyeballing a single "widest" slab and hanging
    # thorns at fixed heights off it left them floating in mid-air wherever the leaf tapered.
    for slab in [p for p in out if p[7] == 'blade']:
        if slab[3] - slab[0] < 0.85 or slab[4] - slab[1] < 0.5:
            continue
        y = (slab[1] + slab[4]) / 2.0
        for x in (slab[0] - 0.42, slab[3] - 0.08):
            out.append([x, y - 0.24, slab[2] + 0.22, x + 0.5, y + 0.24, slab[5] - 0.22,
                        'accent', 'rim'])
    for shaft in [p for p in out if p[7] == 'grip'][:1]:   # vine wraps
        for frac in (0.35, 0.7):
            y = shaft[1] + (shaft[4] - shaft[1]) * frac
            out.append([shaft[0] - 0.25, y - 0.25, shaft[2] - 0.25, shaft[3] + 0.25, y + 0.25,
                        shaft[5] + 0.25, 'accent', 'rim'])
    return out


def motif_frost(parts, rng):
    ends, out = _take(parts, ('tip', 'blade'))
    _stacked(out, ends, ((0.0, 0.42, 0.95, 1.0), (0.42, 0.74, 1.18, 1.12), (0.74, 0.92, 0.72, 0.8),
                         (0.92, 1.0, 0.26, 0.34)))
    plates, out = _take(out, ('plate',))
    _stacked(out, plates, ((0.0, 0.22, 0.72, 1.0), (0.22, 0.62, 1.05, 1.0), (0.62, 0.85, 0.85, 1.0),
                           (0.85, 1.0, 0.45, 1.0)))
    shells, out = _take(out, ('shell',))
    _stacked(out, shells, ((0.0, 0.3, 0.6, 0.6), (0.3, 0.52, 1.15, 1.15), (0.52, 0.78, 1.3, 1.3),
                           (0.78, 1.0, 0.45, 0.45)))
    for collar in [p for p in parts if p[7] in ('collar', 'guard')][:1]:   # icicles
        for x in (collar[0] - 0.35, collar[3] - 0.25):
            out.append([x, collar[1] - 1.7, collar[2] + 0.4, x + 0.55, collar[1], collar[5] - 0.4,
                        'metal', 'rim'])
    x0, y0, z0, x1, y1, z1 = _end_region(out)
    cx = (x0 + x1) / 2.0
    out.append([cx - 0.5, y0 + 0.2, z0 - 0.25, cx + 0.5, y0 + 1.2, z1 + 0.25, 'gem', 'gem'])
    return out


def motif_gilded(parts, rng):
    out = [list(p) for p in parts]
    for part in out:
        if part[7] in ('guard', 'collar'):
            _widen(part, 1.35)
            for x in (part[0] - 0.6, part[3] - 0.1):   # finials
                out.append([x, part[1] - 0.35, part[2] + 0.3, x + 0.7, part[4] + 0.35,
                            part[5] - 0.3, 'accent', 'rim'])
    for pommel in [p for p in out if p[7] == 'pommel'][:1]:
        out.append([pommel[0] - 0.35, pommel[1] - 0.55, pommel[2] - 0.35, pommel[3] + 0.35,
                    pommel[1], pommel[5] + 0.35, 'accent', 'rim'])
    for plate in [p for p in out if p[7] == 'plate'][:1]:   # gilded frame, inset boss
        out.append([plate[0] - 0.3, plate[1] - 0.3, plate[2] - 0.25, plate[3] + 0.3,
                    plate[4] + 0.3, plate[2], 'accent', 'rim'])
        out.append([plate[0] + 1.2, plate[1] + 1.2, plate[2] - 0.45, plate[3] - 1.2,
                    plate[4] - 1.2, plate[2], 'gem', 'gem'])
    x0, y0, z0, x1, y1, z1 = _end_region(out)
    cx, cz = (x0 + x1) / 2.0, (z0 + z1) / 2.0
    for dx in (-0.95, 0.0, 0.95):   # crown of studs floating above the head
        out.append([cx + dx - 0.3, y1 + 0.35, cz - 0.3, cx + dx + 0.3, y1 + 1.05, cz + 0.3,
                    'accent', 'gem'])
    out.append([cx - 0.75, y0 + 0.4, z0 - 0.35, cx + 0.75, y0 + 1.5, z0 + 0.1, 'gem', 'gem'])
    return out


MOTIFS = {
    'storm': motif_storm,
    'ember': motif_ember,
    'void': motif_void,
    'verdant': motif_verdant,
    'frost': motif_frost,
    'gilded': motif_gilded,
}


def jitter(parts, rng):
    """Per-item proportion jitter, so 60 items are not six motifs stamped onto ten shapes."""
    out = []
    for part in parts:
        p = list(part)
        if p[7] not in ('gem', 'string'):
            cx, cz = (p[0] + p[3]) / 2.0, (p[2] + p[5]) / 2.0
            sx = 1.0 + rng.uniform(-0.075, 0.075)
            sz = 1.0 + rng.uniform(-0.075, 0.075)
            hx = max(0.18, (p[3] - p[0]) / 2.0 * sx)
            hz = max(0.18, (p[5] - p[2]) / 2.0 * sz)
            p[0], p[3] = cx - hx, cx + hx
            p[2], p[5] = cz - hz, cz + hz
            length = p[4] - p[1]
            grow = length * rng.uniform(-0.05, 0.09)
            p[1] = max(0.0, p[1] - grow / 2.0)
            p[4] = min(16.0, p[4] + grow / 2.0)
        p[0] = min(max(p[0], 0.0), 15.5)
        p[2] = min(max(p[2], 0.0), 15.5)
        p[3] = min(max(p[3], p[0] + 0.2), 16.0)
        p[5] = min(max(p[5], p[2] + 0.2), 16.0)
        p[1] = min(max(p[1], 0.0), 15.5)
        p[4] = min(max(p[4], p[1] + 0.2), 16.0)
        out.append(p)
    return out


def shape_for(archetype: str, aspect: str):
    """The part list for one item: archetype shape, restyled by the aspect's motif, then jittered."""
    rng = random.Random(f'reliquary:shape:{archetype}:{aspect}:v3')
    parts = [list(p) for p in ARCHETYPES[archetype]]
    parts = MOTIFS[aspect](parts, rng)
    return jitter(parts, rng)


# What each archetype does. Parameters are the *shape* of the ability; the aspect scales the numbers.
ABILITIES = {
    'sword':      dict(kind='bolt',  damage=6.0, range=6.0, cooldown=4000),
    'greatsword': dict(kind='burst', damage=7.0, radius=3.5, cooldown=7000),
    'dagger':     dict(kind='rush',  damage=4.0, speed=1.3, cooldown=5000),
    'greataxe':   dict(kind='burst', damage=9.0, radius=2.5, cooldown=8000),
    'spear':      dict(kind='bolt',  damage=7.5, range=9.0, cooldown=5000),
    'staff':      dict(kind='zone',  damage=3.0, radius=4.0, cooldown=9000),
    'scythe':     dict(kind='leech', damage=5.0, range=4.0, cooldown=6000),
    'bow':        dict(kind='bolt',  damage=5.0, range=14.0, cooldown=3500),
    'shield':     dict(kind='burst', damage=2.0, radius=4.5, cooldown=10000),
    'orb':        dict(kind='zone',  damage=4.0, radius=3.5, cooldown=8000),
}

# Aspect multipliers keep the six families feeling different without new code.
ASPECT_TUNING = {
    'storm':   dict(damage=1.0, cooldown=1.0),
    'ember':   dict(damage=1.15, cooldown=1.1),
    'void':    dict(damage=1.05, cooldown=0.95),
    'verdant': dict(damage=0.9, cooldown=0.85),
    'frost':   dict(damage=0.95, cooldown=1.05),
    'gilded':  dict(damage=0.85, cooldown=0.8),
}

NAMES = {
    'sword': ('Blade', 'Sabre', 'Edge'), 'greatsword': ('Greatsword', 'Claymore'),
    'dagger': ('Dagger', 'Knife'), 'greataxe': ('Greataxe', 'Cleaver', 'Axe'),
    'spear': ('Spear', 'Lance'), 'staff': ('Staff', 'Rod'), 'scythe': ('Scythe', 'Reaper'),
    'bow': ('Bow', 'Longbow'), 'shield': ('Aegis', 'Bulwark'), 'orb': ('Orb', 'Focus'),
}

PREFIX = {
    'storm': ('Thunder', 'Storm', 'Tempest'), 'ember': ('Ember', 'Cinder', 'Ash'),
    'void': ('Void', 'Null', 'Umbral'), 'verdant': ('Verdant', 'Briar', 'Grove'),
    'frost': ('Frost', 'Glacial', 'Rime'), 'gilded': ('Gilded', 'Auric', 'Dawn'),
}

MATERIALS_BY_ARCHETYPE = {
    'sword': 'IRON_SWORD', 'greatsword': 'IRON_SWORD', 'dagger': 'IRON_SWORD',
    'greataxe': 'IRON_AXE', 'spear': 'TRIDENT', 'staff': 'STICK', 'scythe': 'IRON_HOE',
    'bow': 'BOW', 'shield': 'SHIELD', 'orb': 'ENDER_EYE',
}


def vivid(rgb, amount: float):
    """Push a colour away from grey so six palettes read as six materials, not six brightnesses."""
    r, g, b = rgb
    grey = (r + g + b) / 3.0
    def out(v):
        return max(0, min(255, int(round(grey + (v - grey) * amount))))
    return (out(r), out(g), out(b))


FRAMES = 3  # animated trim: gem/glow tiles pulse, so nothing in the set is a static image


def paint_atlas(aspect: str) -> Image.Image:
    """Four 64 px material tiles in a 256 px row, reusing the hammer's painters."""
    cfg = ASPECTS[aspect]
    metal, accent, gem, grip = cfg['rgb']
    img = Image.new('RGBA', (ATLAS, ATLAS * FRAMES), (0, 0, 0, 0))
    painters = {
        'metal': lambda base, rng: atlas_lib.paint_metal(base, rng),
        'accent': lambda base, rng: atlas_lib.paint_gold(base, rng),
        'gem': lambda base, rng: atlas_lib.paint_gem(base, rng),
        'grip': lambda base, rng: atlas_lib.paint_wood(base, rng),
    }
    for index, (name, base) in enumerate(zip(MATERIALS, (metal, accent, gem, grip))):
        for frame in range(FRAMES):
            rng = random.Random(f'reliquary:set:{aspect}:{name}')
            lift = 1.5 if name == 'metal' else atlas_lib.LIFT.get(
                'gold' if name == 'accent' else name, 1.0)
            # Gems and trim breathe across the frames; metal and wood stay put so the object does
            # not look like it is boiling. Frame 0 is the flat brightness, 1 brighter, 2 dimmer.
            if name in ('gem', 'accent'):
                lift *= (1.0, 1.22, 0.86)[frame]
            tile = painters[name](vivid(atlas_lib.shade(base, lift), 1.25), rng)
            # A 4 px bevel is right for the hammer's big faces; on these much thinner parts it turns
            # every face into a picture frame, so the set uses half of it.
            atlas_lib.bevel(tile, atlas_lib.shade(base, 1.05), depth=2)
            img.paste(tile, (index * TILE, frame * ATLAS))
    return img


def uv_for(material: str):
    """Full-tile uv box for one material."""
    index = MATERIALS.index(material)
    return [index * 4.0, 0.0, index * 4.0 + 4.0, 4.0]


def model_json(archetype: str, aspect: str) -> dict:
    elements = []
    shape = shape_for(archetype, aspect)
    for (x0, y0, z0, x1, y1, z1, material, role) in shape:
        uv = uv_for(material)
        faces = {face: {'uv': list(uv), 'texture': f'#{material}'}
                 for face in ('north', 'east', 'south', 'west', 'up', 'down')}
        elements.append({
            'from': [x0, y0, z0],
            'to': [x1, y1, z1],
            'faces': faces,
        })
    return {
        'parent': 'item/handheld',
        'textures': {
            'metal': f'reliquary:item/{aspect}_atlas',
            'accent': f'reliquary:item/{aspect}_atlas',
            'gem': f'reliquary:item/{aspect}_atlas',
            'grip': f'reliquary:item/{aspect}_atlas',
        },
        'display': {'thirdperson_righthand': {'rotation': [0, -90, 55], 'translation': [0, 4, 0.5]}},
        'elements': elements,
    }


def item_definition(model_id: str) -> dict:
    return {'model': {'type': 'minecraft:model', 'model': model_id}}


def yaml_line(text: str) -> str:
    return json.dumps(text)


def build_items_yml() -> str:
    lines = [
        '# Reliquary item set - generated by tools/build_item_models.py, edit freely.',
        '#',
        '# Each entry becomes a real item: /reliquary give <player> <id>.',
        '#   material   vanilla material the item is built on',
        '#   name       display name (use & colour codes)',
        '#   lore       list of lore lines',
        '#   model      item model id from the bundled pack (blank = vanilla look)',
        '#   rarity     COMMON / UNCOMMON / RARE / EPIC',
        '#   ability    bolt | burst | rush | leech | zone  (right-click)',
        '#   damage     ability damage',
        '#   radius     AoE radius, or range for bolt/leech',
        '#   cooldown-ms cooldown in milliseconds',
        '#   damage-bonus  extra melee damage while held',
        'items:',
    ]
    count = 0
    for archetype, shape_ability in ABILITIES.items():
        kind = shape_ability['kind']
        for aspect, cfg in ASPECTS.items():
            count += 1
            item_id = f'{archetype}_{aspect}'
            tuning = ASPECT_TUNING[aspect]
            prefix = PREFIX[aspect]
            nouns = NAMES[archetype]
            name = prefix[count % len(prefix)] + " " + nouns[count % len(nouns)]
            damage = round(shape_ability['damage'] * tuning['damage'], 1)
            cooldown = int(shape_ability['cooldown'] * tuning['cooldown'])
            radius = shape_ability.get('radius', shape_ability.get('range', 4.0))
            lore1 = '&8' + cfg['word'] + ' ' + archetype.title() + ' &7- ' + cfg['element']
            lore2 = '&7Right-click: &f' + kind.title() + ' &7(' + str(damage) + ' damage, ' + format(radius, 'g') + ' blocks)'
            bonus = damage_bonus_for(archetype)
            lore3 = '&8Cooldown ' + format(cooldown / 1000, '.1f') + 's &7- held bonus &f+' + format(bonus, 'g') + ' melee'
            lines.append('  ' + item_id + ':')
            lines.append('    material: ' + MATERIALS_BY_ARCHETYPE[archetype])
            lines.append('    name: ' + yaml_line(cfg['code'] + name))
            lines.append('    lore:')
            for lore in (lore1, lore2, lore3):
                lines.append('      - ' + yaml_line(lore))
            lines.append('    model: ' + yaml_line('reliquary:' + item_id))
            lines.append('    rarity: ' + rarity_for(archetype))
            lines.append('    ability: ' + kind)
            lines.append('    damage: ' + str(damage))
            lines.append('    radius: ' + format(radius, 'g'))
            lines.append('    cooldown-ms: ' + str(cooldown))
            lines.append('    damage-bonus: ' + format(bonus, 'g'))
    return '\n'.join(lines) + '\n'


def rarity_for(archetype: str) -> str:
    if archetype in ('greatsword', 'greataxe', 'scythe', 'staff', 'orb'):
        return 'EPIC'
    if archetype in ('sword', 'spear', 'shield', 'bow'):
        return 'RARE'
    return 'UNCOMMON'


def damage_bonus_for(archetype: str) -> float:
    return {'greatsword': 2.0, 'greataxe': 2.5, 'sword': 1.0, 'spear': 1.5,
            'dagger': 0.5, 'scythe': 1.5, 'staff': 0.0, 'bow': 0.0,
            'shield': 0.0, 'orb': 0.5}[archetype]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()

    for directory in (MODELS, ITEMS, TEXTURES):
        directory.mkdir(parents=True, exist_ok=True)

    written_models = 0
    for aspect in ASPECTS:
        atlas = paint_atlas(aspect)
        if not args.check:
            (TEXTURES / f'{aspect}_atlas.png.mcmeta').write_text(json.dumps(
                {'animation': {'frametime': 4, 'interpolate': True}}, indent=2) + '\n')
            atlas.save(TEXTURES / f'{aspect}_atlas.png')
        for archetype in ARCHETYPES:
            model_id = f'{archetype}_{aspect}'
            if not args.check:
                (MODELS / f'{model_id}.json').write_text(json.dumps(model_json(archetype, aspect), indent=2) + '\n')
                (ITEMS / f'{model_id}.json').write_text(json.dumps(item_definition(f'reliquary:item/{model_id}'), indent=2) + '\n')
            written_models += 1

    yml = build_items_yml()
    if not args.check:
        ITEMS_YML.write_text(yml)
        entries = len(ARCHETYPES) * len(ASPECTS)
        print(f'{written_models} models, {len(ASPECTS)} atlases, {entries} item entries')
        print(f'wrote {ITEMS_YML.relative_to(ROOT)}')
    else:
        print(f'would write {written_models} models across {len(ASPECTS)} aspects')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
