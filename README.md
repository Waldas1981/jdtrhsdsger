# Reliquary

Custom items, abilities and bounties for a Minecraft **SMP** on **Java Edition 26.4 / 26.4.1 ("Deep Freeze")**, Paper, Java 25.

## Download

**[Reliquary v0.1.0 — releases page](https://github.com/Waldas1981/jdtrhsdsger/releases/tag/v0.1.0)**

| Asset | What it is |
|---|---|
| `Reliquary-0.1.0.jar` | the plugin — drop it in `plugins/` |
| `Reliquary-ResourcePack.zip` | the pack with the 16/32 px sprites and the 3D Mjölnir model |

Built by GitHub Actions on Temurin JDK 25 against `io.papermc.paper:paper-api:26.4.1.build.91-beta`.
The build step asserts the packaged `plugin.yml` (expanded version, main class, `api-version: '26.4'`),
the entrypoint class and the class count — so a green check means the jar is structurally correct,
not merely that `javac` exited 0.

> **Status:** v0.1 — compiled successfully in CI. **It has not been run on a server yet.**
> See [TESTING.md](TESTING.md) for the exact in-game and exploit test steps.

## What is in here

| Path | What it is |
|---|---|
| `src/main/java/dev/reliquary/` | **The plugin** (19 classes): Mjölnir item, ability engine, cooldowns, worthy-pickup, commands |
| `src/main/resources/plugin.yml`, `config.yml` | Command/permission declarations and every balance value |
| `build.gradle`, `gradlew` | Gradle 9.9.3 wrapper, Java 25 toolchain, `paper-api:26.4.1` |
| `TESTING.md` | Step-by-step test matrix, including the exploit checks |
| `docs/custom-items-design.md` | The design spec: verified 26.4/Paper facts, 18 items, core systems, bounty frame, anti-exploit checklist, roadmap |
| `docs/images/` | Mjölnir art previews (3D model render, sprite sheet) |
| `resourcepack/` | Working resource pack (format 104) with Mjölnir as a 16×16 sprite, a 32×32 HD sprite and a real 3D cuboid item model |
| `tools/glb_to_item_model.py` | Converts a box-based `.glb` into a vanilla Minecraft JSON item model (the engine cannot load glTF) |
| `tools/navy_atlas.py` | Re-colours the hammer atlas from steel to the Reliquary navy palette |
| `tools/preview_item_model.py` | Renders a JSON item model to a PNG — offline QA without launching the game |
| `tools/validate_resourcepack.py` | Validates `pack.mcmeta`, item definitions, models, textures and uvs |
| `tools/validate_plugin.py` | Static checks: permissions declared, config paths real, imports clean, no `System.out`, package layout |
| `tools/build_resourcepack.py` | Zips `resourcepack/` with `pack.mcmeta` at the archive root |
| `minecraft-hammer.glb` | The source 3D model for Mjölnir |

## Do I need the resource pack?

**For gameplay: no.** Every mechanic - Stormcharge, Hammer Throw, Stormcall, Worthy, cooldowns,
permissions - is server-side and works with a completely vanilla client.

**For looks: yes, otherwise set `model: ''`.** The item carries `minecraft:item_model =
reliquary:mjolnir_3d`; a client without the pack cannot resolve that model and renders the
magenta/black *missing model* texture. Two ways to avoid that:

| Situation | What to do |
|---|---|
| Players will install the pack | leave `model: 'reliquary:mjolnir_3d'` |
| Server serves the pack | set `resource-pack.url` in `config.yml`, or the vanilla `resource-pack=` in `server.properties` |
| Nobody wants the pack | set `items.mjolnir.model: ''` - the item becomes a normal-looking mace with the same abilities |

## Build and run the plugin

```bash
./gradlew build                 # -> build/libs/Reliquary-0.1.0.jar
# drop the jar into plugins/ on Paper 26.4.1 (beta) + Java 25
/reliquary give <player> mjolnir
```

Mjölnir in-game:

| Input | Ability |
|---|---|
| Melee hit | **Stormcharge** — 3 charges, then a lightning bolt and 2 AoE damage |
| Right-click | **Hammer Throw** — 20-block throw, 6 dmg + knockback, returns; 3 s disarm window |
| Sneak + right-click | **Stormcall** — telegraphed lightning, needs open sky, 20 s cooldown |
| Pickup by a non-owner | refused; after the owner dies it lies unclaimed for 60 s, then chooses a new owner |

Permissions: `reliquary.command.give`, `.reload`, `.debug` (op), `reliquary.item.mjolnir`,
`reliquary.item.mjolnir.stormcall` (true), `reliquary.bypass.worthy` (op).

## Quick start (resource pack)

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
