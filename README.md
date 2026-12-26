# Reliquary

Custom items, abilities and bounties for a Minecraft **SMP** on **Java Edition 26.4 / 26.4.1 ("Deep Freeze")**, Paper, Java 25.

> **Status:** design complete, first art assets done, **plugin code not written yet**.
> Nothing in this repository has been compiled against `paper-api` or run on a server — that step needs a machine with a JDK and Maven access.

## What is in here

| Path | What it is |
|---|---|
| `docs/custom-items-design.md` | The design spec: verified 26.4/Paper facts, 18 items, core systems, bounty frame, anti-exploit checklist, roadmap |
| `docs/images/` | Mjölnir art previews (3D model render, sprite sheet) |
| `resourcepack/` | Working resource pack (format 104) with Mjölnir as a 16×16 sprite, a 32×32 HD sprite and a real 3D cuboid item model |
| `tools/glb_to_item_model.py` | Converts a box-based `.glb` into a vanilla Minecraft JSON item model (the engine cannot load glTF) |
| `tools/navy_atlas.py` | Re-colours the hammer atlas from steel to the Reliquary navy palette |
| `tools/preview_item_model.py` | Renders a JSON item model to a PNG — offline QA without launching the game |
| `tools/validate_resourcepack.py` | Validates `pack.mcmeta`, item definitions, models, textures and uvs |
| `minecraft-hammer.glb` | The source 3D model for Mjölnir |

## Quick start (art only, no plugin yet)

```bash
# regenerate the Minecraft model + atlas from the GLB
python3 tools/glb_to_item_model.py minecraft-hammer.glb \
  --out resourcepack/assets/reliquary/models/item/mjolnir_3d_steel.json \
  --texture reliquary:item/mjolnir_atlas_steel \
  --atlas-out resourcepack/assets/reliquary/textures/item/mjolnir_atlas_steel.png

# grade the atlas to the navy palette, eyeball it, then validate the pack
python3 tools/navy_atlas.py resourcepack/assets/reliquary/textures/item/mjolnir_atlas_steel.png \
                           resourcepack/assets/reliquary/textures/item/mjolnir_atlas.png
python3 tools/preview_item_model.py resourcepack/assets/reliquary/models/item/mjolnir_3d.json --out /tmp/preview.png
python3 tools/validate_resourcepack.py
```

Install on a client: copy the **contents** of `resourcepack/` into `.minecraft/resourcepacks/Reliquary/` (or zip them so `pack.mcmeta` sits at the archive root), enable it, then:

```
/give @s minecraft:mace[minecraft:item_model="reliquary:mjolnir"]      # flat 16x16
/give @s minecraft:mace[minecraft:item_model="reliquary:mjolnir_hd"]   # 32x32
/give @s minecraft:mace[minecraft:item_model="reliquary:mjolnir_3d"]   # 3D cuboid model
```

## Design anchors

- **26.4's Freezing effect** is nullified by any leather armour piece and by fire, and `PotionEffectType.FREEZING` exists in the 26.4.1 API — so frost items get real vanilla mechanics with built-in counterplay, and fire items counter them.
- **Every ability has a counter**; power always costs something (health, hunger, durability, exposure).
- **Vanilla cannot load `.glb`.** The GLB is the source of truth; the sprite and the 3D cuboid JSON model are generated from it.

## Licence / credits

Mjölnir art and model derived from `minecraft-hammer.glb` supplied for this project.
