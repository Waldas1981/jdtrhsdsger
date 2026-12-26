# Reliquary

Custom items, abilities and bounties for a Minecraft **SMP** on **Java Edition 26.3**, Paper, Java 25.

## Download

**[Reliquary v0.7.0 — releases page](https://github.com/Waldas1981/jdtrhsdsger/releases/tag/v0.7.0)**

| Asset | What it is |
|---|---|
| `Reliquary-0.7.0.jar` | the plugin — drop it in `plugins/`. **The resource pack is inside it** |
| `Reliquary-ResourcePack.zip` | the same pack, for players/hosts that would rather deliver it another way |

Built by GitHub Actions on Temurin JDK 25 against `io.papermc.paper:paper-api:26.3.build.278-stable`
(Paper 26.3 build 278 = the newest STABLE 26.3 build). `api-version: '26.3'` is a *minimum*, so the
same jar also loads on 26.4 / 26.4.1 servers — but it is compiled and tested only against 26.3.
The build step asserts the packaged `plugin.yml` (expanded version, main class, `api-version: '26.3'`),
the entrypoint class, the class count, and that the embedded pack matches `resourcepack/` file for
file — so a green check means the jar is structurally correct, not merely that `javac` exited 0.

> **Status:** v0.7 — compiled successfully in CI. **It has not been run on a server yet.**
> See [TESTING.md](TESTING.md) for the exact in-game and exploit test steps.

## What is in here

| Path | What it is |
|---|---|
| `src/main/java/dev/reliquary/` | **The plugin** (26 classes): Mjölnir item, ability engine, cooldowns, worthy-pickup, built-in pack server, commands |
| `src/main/resources/plugin.yml`, `config.yml` | Command/permission declarations and every balance value |
| `build.gradle`, `gradlew` | Gradle 9.9.3 wrapper, Java 25 toolchain, `paper-api:26.3.build.278-stable` |
| `TESTING.md` | Step-by-step test matrix, including the exploit checks |
| `docs/custom-items-design.md` | The design spec: verified 26.4/Paper facts, 18 items, core systems, bounty frame, anti-exploit checklist, roadmap |
| `docs/images/` | Mjölnir art previews (3D model render, sprite sheet) |
| `resourcepack/` | Working resource pack (format 104) with Mjölnir as a 16×16 sprite, a 32×32 HD sprite and a real 3D cuboid item model |
| `tools/verify_glb_source.py` | Proves the shipped 3D model is still `minecraft-hammer.glb`: re-parses the GLB (header, JSON chunk, accessors, node transforms) and checks the model is a uniform scale of it with no geometry missing. Runs in CI |
| `tools/glb_to_item_model.py` | Converts a box-based `.glb` into a vanilla Minecraft JSON item model (the engine cannot load glTF) |
| `tools/navy_atlas.py` | Re-colours the hammer atlas from steel to the Reliquary navy palette |
| `tools/preview_item_model.py` | Renders a JSON item model to a PNG — offline QA without launching the game |
| `tools/validate_resourcepack.py` | Validates `pack.mcmeta`, item definitions, models, textures and uvs |
| `tools/validate_plugin.py` | Static checks: permissions declared, config paths real, imports clean, no `System.out`, package layout |
| `tools/build_resourcepack.py` | Zips `resourcepack/` with `pack.mcmeta` at the archive root (the Gradle `packZip` task does the same thing for the jar) |
| `tools/texture_atlas.py` | Re-textures the 3D model: classifies every face colour into a material, paints a 32×32 pixel-art tile per material (brushed streaks, 2 px bevels, rim light, glowing gem) and remaps each face's UV onto it. Reads its colours from `tools/baseline/`, never from its own output, so running it twice changes nothing |
| `tools/build_sprites.py` | Draws the flat `mjolnir` (16 px) and `mjolnir_hd` (32 px) sprites as pixel art - shapes, then an outline pass, then a clean 2× projection |
| `tools/preview_item_model.py --detail N` | Renders a model with per-texel subdivision, so texture detail is visible without launching the game |
| `minecraft-hammer.glb` | The source 3D model for Mjölnir |

## The resource pack is built in

There is nothing to upload and no web server to install. `./gradlew build` zips `resourcepack/` and
puts it **inside** the plugin jar at `pack/Reliquary-ResourcePack.zip`; on enable the plugin reads
that file, hashes it and serves it from a small HTTP server it starts itself
(`com.sun.net.httpserver`, part of JDK 25 - no shading, no extra dependency). Every player who joins
is offered the pack, and because the url id is derived from the pack's sha1 a client that already has
it does not download it again.

```
[Reliquary] Resource pack: serving the built-in pack (28774 bytes, sha1 3f2c…) on 0.0.0.0:8123
[Reliquary] Resource pack url sent to clients: http://203.0.113.10:8123/reliquary/pack.zip
```

`/reliquary pack` prints that state again, and `/reliquary pack <player>` re-sends it.

**The one thing that can break:** players must be able to reach that host and port. A managed host
that only forwards 25565, or a machine behind NAT/Docker, will hand clients an unreachable url -
which shows up in the console as `FAILED_DOWNLOAD` for that player. Your options:

| Situation | What to do |
|---|---|
| VPS with all ports open | nothing - the default just works |
| Behind NAT / Docker / proxy | set `resource-pack.embedded.public-host` (a hostname, or a full `https://` url if you proxy it) |
| Host only exposes the game port | host the attached zip anywhere over https and set `resource-pack.url` |
| Nobody wants the pack | `resource-pack.enabled: false` **and** `items.mjolnir.model: ''` - the hammer becomes a normal-looking mace |

Gameplay never depends on the pack: a player who declines still hits things with a working hammer,
they just see a plain mace (or the magenta *missing model* texture if `model` still names one, which
is why `model: ''` goes with `enabled: false`).

The HTTP server only ever serves one in-memory byte array plus a tiny info page: no file reads, no
path parsing, no directory listing, `GET` only.

## Build and run the plugin

```bash
./gradlew build                 # -> build/libs/Reliquary-0.7.0.jar (pack included)
# drop the jar into plugins/ on Paper 26.3 (build 278 is STABLE) + Java 25
/reliquary give <player> mjolnir
```

## The ten abilities

| Input | Ability | What it does | Default cooldown |
|---|---|---|---|
| Left-click a mob | **Stormcharge** | each hit stacks a charge; at 3 the next strike calls lightning + AoE damage | — (8 s decay) |
| Right-click | **Hammer Throw** | flies 20 blocks as a real ItemDisplay, 6 dmg + knockback, returns; disarms you for 3 s | 7 s |
| Sneak + right-click | **Stormcall** | marks a point under open sky for a 1 s telegraph, then lightning: 3 to players, 5 to mobs + Slowness | 20 s |
| Sprint + right-click | **Ride the Storm** | long leap forward, no fall damage for 4 s | 7 s |
| Sneak + left-click | **Ground Slam** | shockwave around your target: 5 dmg in 4 blocks + knockback | 9 s |
| **F** | **Skyward** | 6 s of *real* flight — steerable, and always taken back on expiry/quit/death | 45 s |
| **Sneak + F** | **Thunder Dash** | blink forward with 0.4 s of damage immunity | 8 s |
| **Q** | **Storm Ward** | −65% incoming damage for 5 s, as a damage multiplier (no potion icon) | 25 s |
| **Sneak + Q** | **Chain Lightning** | arcs to up to 3 enemies within 8 blocks, each hop dealing 60% of the last | 12 s |
| **Sneak in mid-air** | **Storm Dive** | dives at 1.4 and explodes on landing: 7 dmg in 4 blocks + knockback | 10 s |
| Pickup by a non-owner | Worthy | refused; after the owner dies it lies unclaimed for 60 s, then chooses a new owner | — |

`F` and `Q` are real key presses, not mouse clicks: the plugin cancels vanilla swap-hands / drop and
uses them as ability buttons (`items.mjolnir.controls` turns that off, after which Q drops the item
again like normal). `/reliquary controls` prints the bindings in game, `/reliquary abilities` prints
each ability with its current numbers, and the item's own tooltip lists all ten.

Balance notes that matter for an SMP: the throw disarms you for 3 s (so it is not a free hit), Skyward
is time-boxed and revoked on death, Storm Ward multiplies damage instead of granting Resistance, and
every ability can be disabled or re-priced in `config.yml`.

Visuals are all config-driven under `effects` (`particles`, `sounds`, `trail-particles`); turning
them off changes nothing but the looks.

Permissions: commands `reliquary.command.{give,reload,debug,pack}` (op), item use
`reliquary.item.mjolnir` plus one per ability — `reliquary.item.mjolnir.{stormcall,skyward,dash,ward,chain,slam,leap,dive}`
(all `true` by default, so you can hand a player the hammer but not, say, the flight), and
`reliquary.bypass.worthy` (op).

## Bounties

A second system, independent of the hammer: players put experience levels on each other's heads.

```
/bounty                              the board, biggest reward first
/bounty place <player> <levels>       pay levels from your own total
/bounty info <player>                 every contract on one player, and when each expires
/bounty mine                          what you have posted, with ids
/bounty cancel <id>                   admin only (reliquary.bounty.admin)
```

**Why it cannot be farmed.** Placing a bounty *removes* the levels from the poster at that moment.
A payout is exactly those levels, handed to the killer. The plugin never creates currency, so two
alts passing levels to each other can only lose them to an expiry or to a third player. That is what
makes a bounty system safe on a survival server with no economy plugin.

| Knob (`config.yml`) | Default | Meaning |
|---|---|---|
| `bounties.enabled` | `true` | master switch |
| `bounties.min-levels` / `max-levels` | `5` / `30` | allowed reward range |
| `bounties.expiry-seconds` | `604800` | one week; `0` never expires |
| `bounties.refund-on-expiry` | `false` | `false` turns unclaimed contracts into a sink |
| `bounties.cooldown-seconds` | `30` | gap between two posts from the same player |
| `bounties.max-active-per-placer` | `3` | how many you may have open |
| `bounties.broadcast` | `true` | announce placements and payouts server-wide |
| `bounties.allow-in-disabled-worlds` | `false` | respect `disabled-worlds` |

Contracts live in `plugins/Reliquary/bounties.yml`, written atomically on every change, so a crash
cannot lose a contract somebody paid for. `reliquary.bounty.exempt` makes a player un-huntable
(staff, or the creative plot owner); `reliquary.bounty.place` can be revoked to make bounties
read-only for a group.

**The storm claim.** If the killer is holding Mjölnir when the victim dies, the payout is announced
as claimed with the hammer and lightning strikes the corpse. Cosmetic only - it never changes the
amount, and it is read from the killer's main hand at the moment of death.

## Charged aura

Stormcharge used to be invisible unless you watched the action bar. Now the hammer crackles while it
holds a charge, with more sparks the closer it is to releasing, and a rune-and-rumble flare on the
last hit before release. `effects.charged-aura` and `effects.charged-aura-interval-ticks` control it;
it is one server-wide task, not one per player, and it costs nothing when particles are off.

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

- **The Freezing effect** (added in 26.4) is nullified by any leather armour piece and by fire, so
  frost items would get real vanilla mechanics with built-in counterplay - but it does **not** exist
  in the 26.3 API, so frost items are deferred until this plugin targets 26.4 again.
- **Every ability has a counter**; power always costs something (health, hunger, durability, exposure).
- **Vanilla cannot load `.glb`.** The GLB is the source of truth; the sprite and the 3D cuboid JSON model are generated from it.

## Licence / credits

Mjölnir art and model derived from `minecraft-hammer.glb` supplied for this project.
