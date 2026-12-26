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
ARCHETYPES = {
    'sword': [
        (6.5, 0, 7, 9.5, 2, 9, 'accent'),    # pommel
        (7, 2, 7.25, 9, 6.5, 8.75, 'grip'),  # handle
        (3, 6.5, 6.5, 13, 8, 9.5, 'accent'),  # crossguard
        (6.5, 8, 6.75, 9.5, 13.5, 9.25, 'metal'),  # blade
        (6.5, 13.5, 7, 9.5, 14.5, 9, 'metal'),  # taper
        (7, 14.5, 7.25, 9, 16, 8.75, 'metal'),  # point
        (7.5, 9, 6.6, 8.5, 12.5, 6.9, 'gem'),  # fuller glow
    ],
    'greatsword': [
        (6.5, 0, 6.5, 9.5, 2, 9.5, 'grip'),
        (7, 2, 7, 9, 6, 9, 'grip'),
        (3.5, 6, 6, 12.5, 7.5, 10, 'accent'),
        (6, 7.5, 6.5, 10, 15, 9.5, 'metal'),
        (6.5, 15, 7, 9.5, 16, 9, 'metal'),
        (7.4, 8.5, 6.2, 8.6, 13.5, 6.5, 'gem'),
    ],
    'dagger': [
        (7.5, 0, 7.5, 8.5, 4, 8.5, 'grip'),
        (6, 4, 7, 10, 5, 9, 'accent'),
        (7.5, 5, 7.5, 8.5, 11, 8.5, 'metal'),
        (7, 11, 7.5, 9, 13, 8.5, 'metal'),
    ],
    'greataxe': [
        (7, 0, 7, 9, 12, 9, 'grip'),
        (4, 10, 6.5, 12, 11.5, 9.5, 'metal'),
        (3, 11.5, 6.5, 6, 15, 9.5, 'metal'),
        (10, 11.5, 6.5, 13, 15, 9.5, 'metal'),
        (5.5, 12, 6.2, 6.5, 14.5, 6.6, 'accent'),
        (9.5, 12, 6.2, 10.5, 14.5, 6.6, 'accent'),
        (7.5, 12, 9.4, 8.5, 14, 9.8, 'gem'),
    ],
    'spear': [
        (7.5, 0, 7.5, 8.5, 3, 8.5, 'accent'),
        (7.5, 3, 7.5, 8.5, 12, 8.5, 'grip'),
        (6.2, 12, 6.8, 9.8, 13, 9.2, 'accent'),   # collar
        (6.6, 13, 7.1, 9.4, 15, 8.9, 'metal'),    # leaf blade, wide
        (7.2, 15, 7.4, 8.8, 16, 8.6, 'metal'),    # point
        (7.2, 13.2, 6.9, 8.8, 14.8, 7.0, 'gem'),  # glowing fuller, front
        (7.2, 13.2, 9.0, 8.8, 14.8, 9.1, 'gem'),  # glowing fuller, back
    ],
    'staff': [
        (7.25, 0, 7.25, 8.75, 11, 8.75, 'grip'),   # shaft
        (6.5, 11, 6.5, 9.5, 12.5, 9.5, 'accent'),  # ferrule
        (7.5, 12, 7.5, 8.5, 13, 8.5, 'metal'),     # stem
        (5.5, 13, 5.5, 10.5, 14, 10.5, 'metal'),   # crown ring, flat
        (5.5, 14, 5.5, 6.5, 15, 6.5, 'metal'),     # crown prongs
        (9.5, 14, 5.5, 10.5, 15, 6.5, 'metal'),
        (5.5, 14, 9.5, 6.5, 15, 10.5, 'metal'),
        (9.5, 14, 9.5, 10.5, 15, 10.5, 'metal'),
        (7, 13.5, 7, 9, 15.5, 9, 'gem'),           # core gem
        (7.25, 15.5, 7.25, 8.75, 16, 8.75, 'accent'),
    ],
    'scythe': [
        (7.5, 0, 7.5, 8.5, 11, 8.5, 'grip'),
        (7, 11, 7, 9, 12.5, 9, 'accent'),
        (2, 12.5, 7, 9, 14.5, 9, 'metal'),
        (1, 14.5, 7, 5.5, 16, 9, 'metal'),
        (5.5, 15.5, 7.2, 7.2, 16, 8.8, 'metal'),
        (2.2, 13.2, 7.2, 5.2, 14.2, 8.8, 'gem'),
    ],
    'bow': [
        (7, 6, 7.4, 9, 10, 8.6, 'grip'),        # grip in the middle
        (6.8, 9, 7.4, 9.2, 12.5, 8.6, 'metal'),  # upper limb
        (5.6, 12.5, 7.4, 7.4, 14.5, 8.6, 'metal'),
        (3.8, 14.5, 7.4, 6.2, 16, 8.6, 'metal'),  # upper tip curls out
        (6.8, 3.5, 7.4, 9.2, 7, 8.6, 'metal'),   # lower limb
        (5.6, 1.5, 7.4, 7.4, 3.5, 8.6, 'metal'),
        (3.8, 0, 7.4, 6.2, 1.5, 8.6, 'metal'),   # lower tip curls out
        (4.2, 1.0, 8.05, 4.8, 15.0, 8.25, 'accent'),  # string
        (7.4, 7.1, 8.1, 8.5, 8.9, 8.3, 'gem'),   # nock gem
    ],
    'shield': [
        (4, 1, 7, 12, 9, 9, 'metal'),
        (5, 2, 6.8, 11, 8, 7, 'accent'),
        (7, 3, 6.6, 9, 7, 7, 'gem'),
        (7.5, 9, 7, 8.5, 12, 9, 'grip'),
        (6, 12, 7.2, 10, 14, 8.8, 'metal'),
    ],
    'orb': [
        (7, 2, 7, 9, 8, 9, 'grip'),            # staff shaft
        (6.5, 8, 6.5, 9.5, 9.5, 9.5, 'accent'),  # collar
        (5.5, 9.5, 5.5, 10.5, 11.5, 10.5, 'metal'),  # lower shell
        (5, 11.5, 5, 11, 13.5, 11, 'metal'),   # belly (widest)
        (5.5, 13.5, 5.5, 10.5, 15.5, 10.5, 'metal'),  # upper shell
        (4.9, 11.0, 6.4, 5.2, 14.0, 9.6, 'gem'),   # core seam, front
        (10.8, 11.0, 6.4, 11.1, 14.0, 9.6, 'gem'),  # core seam, back
        (7, 15.5, 7, 9, 16, 9, 'gem'),         # floating core
    ],
}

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


def paint_atlas(aspect: str) -> Image.Image:
    """Four 64 px material tiles in a 256 px row, reusing the hammer's painters."""
    cfg = ASPECTS[aspect]
    metal, accent, gem, grip = cfg['rgb']
    img = Image.new('RGBA', (ATLAS, ATLAS), (0, 0, 0, 0))
    painters = {
        'metal': lambda base, rng: atlas_lib.paint_metal(base, rng),
        'accent': lambda base, rng: atlas_lib.paint_gold(base, rng),
        'gem': lambda base, rng: atlas_lib.paint_gem(base, rng),
        'grip': lambda base, rng: atlas_lib.paint_wood(base, rng),
    }
    for index, (name, base) in enumerate(zip(MATERIALS, (metal, accent, gem, grip))):
        rng = random.Random(f'reliquary:set:{aspect}:{name}')
        lift = 1.5 if name == 'metal' else atlas_lib.LIFT.get(
            'gold' if name == 'accent' else name, 1.0)
        tile = painters[name](vivid(atlas_lib.shade(base, lift), 1.25), rng)
        # A 4 px bevel is right for the hammer's big faces; on these much thinner parts it turns
        # every face into a picture frame, so the set uses half of it.
        atlas_lib.bevel(tile, atlas_lib.shade(base, 1.05), depth=2)
        img.paste(tile, (index * TILE, 0))
    return img


def uv_for(material: str):
    """Full-tile uv box for one material."""
    index = MATERIALS.index(material)
    return [index * 4.0, 0.0, index * 4.0 + 4.0, 4.0]


def model_json(archetype: str, aspect: str) -> dict:
    elements = []
    for (x0, y0, z0, x1, y1, z1, material) in ARCHETYPES[archetype]:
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
