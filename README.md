# Reliquary

Custom items, abilities and bounties for a Minecraft **SMP** on **Java Edition 26.3**, Paper, Java 25.

## Download

**[Reliquary v0.15.2 — releases page](https://github.com/Waldas1981/jdtrhsdsger/releases/tag/v0.14.0)**

| Asset | What it is |
|---|---|
| `Reliquary-0.15.2.jar` | the plugin — drop it in `plugins/`. **The resource pack is inside it** |
| `Reliquary-ResourcePack.zip` | the same pack, for players/hosts that would rather deliver it another way |

Built by GitHub Actions on Temurin JDK 25 against `io.papermc.paper:paper-api:26.3.build.278-stable`
(Paper 26.3 build 278 = the newest STABLE 26.3 build). `api-version: '26.3'` is a *minimum*, so the
same jar also loads on 26.4 / 26.4.1 servers — but it is compiled and tested only against 26.3.
The build step asserts the packaged `plugin.yml` (expanded version, main class, `api-version: '26.3'`),
the entrypoint class, the class count, and that the embedded pack matches `resourcepack/` file for
file — so a green check means the jar is structurally correct, not merely that `javac` exited 0.

> **Status:** v0.15.2 — compiled successfully in CI. **It has not been run on a server yet.**
> See [TESTING.md](TESTING.md) for the exact in-game and exploit test steps.

## Item is black / missing model? Run `/reliquary doctor`

That symptom is almost never a texture problem - it means the client never received the pack. Since
0.10.0 the plugin can prove every link in that chain from inside the running server:

```
/reliquary doctor
```

It prints: which pack mode is active and the exact URL clients are given, whether that URL answers
from the server (real HTTP probe, run off-thread), whether `items.mjolnir.model` actually exists
inside the packaged zip, and what each online client did with the pack (`successfully_loaded`,
`failed_download`, `declined`, ...). One of those four lines is always the cause.

**Pack delivery, and why 0.9 and earlier failed on managed hosts.** The old default served the pack
from a small HTTP server inside the plugin on port 8123. On FalixNodes / Pterodactyl only the game
port is exposed, so clients could never fetch it - they downloaded nothing and rendered a missing
model. The default is now a **rolling release asset with a permanent URL**:

```
https://github.com/Waldas1981/jdtrhsdsger/releases/download/pack/Reliquary-ResourcePack.zip
```

The `pack` release is overwritten on every build, so the URL never goes stale. Self-hosting instead?
Clear `resource-pack.url` and set `resource-pack.embedded.enabled: true`.

## What is in here

| Path | What it is |
|---|---|
| `src/main/java/dev/reliquary/` | **The plugin** (45 classes): Mjölnir item, ability engine, cooldowns, worthy-pickup, built-in pack server, commands |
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
| `tools/texture_atlas.py` | Re-textures the 3D model: classifies every face colour into a material, paints a 64×64 pixel-art tile per material (brushed streaks, 2 px bevels, rim light, glowing gem) and remaps each face's UV onto it. Reads its colours from `tools/baseline/`, never from its own output, so running it twice changes nothing |
| `tools/build_item_models.py` | Generates the **60-item set**: ten role-tagged archetype shapes → six structural motifs (fork/jag/hook/leaf/facet/crown) → per-item jitter → 60 distinct models, 6 atlases, 60 item definitions and `items.yml`. Re-run after editing a shape, a motif or a colour |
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
./gradlew build                 # -> build/libs/Reliquary-0.11.0.jar (pack included)
# drop the jar into plugins/ on Paper 26.3 (build 278 is STABLE) + Java 25
/reliquary give <player> mjolnir
```

## The sixty items

Mjolnir is item #1 and the only bespoke one. Beside it: **ten archetypes × six aspects = 60 items**,
each with its own 3D model, atlas palette, name and numbers.

| | storm | ember | void | verdant | frost | gilded |
|---|---|---|---|---|---|---|
| sword · greatsword · dagger · greataxe · spear · staff · scythe · bow · shield · orb | 10 | 10 | 10 | 10 | 10 | 10 |

![sixty items](docs/images/item_set_contact_sheet.png)

*Every one of the sixty, rendered from its actual model file by `tools/preview_item_model.py`.*

**60 items, 60 unique geometries.** CI parses all sixty model files and fails the build if any two
share a mesh, so this is checked rather than claimed.

Six aspects are six **materials** — electric steel with cyan trim, molten orange, violet, living
green, pale ice, gold — and six **structural languages**, applied to every archetype through named
roles (`tip`, `blade`, `plate`, `shell`, `limb`, `guard`, `gem`) rather than hardcoded coordinates:

| Aspect | What it does to a shape |
|---|---|
| storm | forks every tip into two prongs with sparks above; splits shields into strips; opens the orb into a cage |
| ember | widens blades and grows sawtooth teeth; spikes shield rims; a glowing vent at the throat |
| void | curls points off the spine; cracks shields into two slid halves; fractures the orb; shards hang in the air |
| verdant | rebuilds blades as tapering leaf slabs, thorns on the slab that carries them, vine wraps on the grip |
| frost | crystallographic steps — four graduated facets per end, icicles under the guard, faceted collar |
| gilded | widened guards with finials, medallions, pommel rings, a crown of studs over the head |

Each item also gets its own proportion jitter, so the sixty are not six motifs stamped onto ten
shapes: element counts differ per item and no two silhouettes match.

| Behaviour | What it does |
|---|---|
| `bolt` | aimed strike at what you are looking at, chains up to 3 targets (60% per hop) |
| `burst` | self-centred nova over the item's radius |
| `rush` | charged dash that damages while it passes |
| `leech` | strike the nearest target and heal for 40% of the damage |
| `zone` | lingering field: three pulses over 1.5 s |

Bindings are one line: **right-click casts**, and the melee bonus applies while it is held. Nothing
to memorise, nothing hidden — the item's own lore prints its damage, radius and cooldown.

**Everything is data.** `plugins/Reliquary/items.yml` is written on first start and read on reload:

```yaml
items:
  sword_storm:
    material: IRON_SWORD
    name: "&bStorm Sabre"
    lore: ["&8Storm Sword &7- lightning", "&7Right-click: &fBolt &7(6.0 damage, 6 blocks)"]
    model: "reliquary:sword_storm"
    rarity: RARE
    ability: bolt
    damage: 6.0
    radius: 6
    cooldown-ms: 4000
    damage-bonus: 1
```

| Command | Effect |
|---|---|
| `/reliquary give <player> <id>` | hand out any of the sixty (ids: `sword_storm` … `orb_gilded`) |
| `/reliquary info` | item count and every id |
| `/reliquary reload` | re-read `config.yml` **and** `items.yml` |

Permissions: each item is gated by `reliquary.item.<id>`, or grant `reliquary.item.set` for the whole
set. Everything the set does runs through the same `StormDamage` path as the hammer, so Storm Marks,
damage numbers and the discharge behave the same whatever you are holding.

## Sixty abilities, sixty binds (0.15.0)

Minecraft has about twenty raw inputs, so sixty abilities cannot each own a key — that is precisely
how "more abilities" normally ends up with half of them silently dead. Binds are a grid instead:
**page × slot**.

| | |
|---|---|
| Cast | hold any Reliquary item, **sneak**, press hotbar key **1–9** |
| Plain 1–9 | still switches your hotbar — the wheel only listens for sneak + number |
| Pages | `/reliquary page <1-7\|next\|prev>`; page 1 storm, 2 ember, 3 void, 4 verdant, 5 frost, 6 gilded, 7 the six tenth abilities |
| List binds | `/reliquary wheel` shows the nine abilities on the current page with their numbers |
| Cast by name | `/reliquary cast <id>` |
| Permissions | `reliquary.wheel` to use the wheel, plus `reliquary.ability.<id>` per ability (or `reliquary.ability.*`) |

**60 abilities, 60 distinct binds.** The loader refuses a bind that two abilities claim and logs
which two clashed; CI checks the same thing against `abilities.yml` before the jar is built, along
with unique names and known kinds. Ten behaviours — `bolt`, `beam`, `nova`, `chain`, `quake`,
`vortex`, `meteor`, `rain`, `shrine`, `surge` — parameterised per ability across the six schools.

## The ultimates (0.14.0)

A plugin cannot add a shader, a camera shake or a screen effect — Bukkit has no such API. What it
*can* do is change a single player's client: their weather, their time of day, their title, their
boss bar, and the display entities in front of them. That is enough to make the sky change.

| Input | Ability | What happens |
|---|---|---|
| Sprint + F | **RAGNARÖK** | the caster's sky turns to midnight downpour (restored afterwards), six Mjölnir displays orbit them, lightning strikes enemies 2×/s for 12 s within 18 blocks, a bar counts it down, and it ends with an eight-point barrage |
| Sneak + Sprint + F | **THUNDER AVATAR** | two stretched shard displays sweep behind the shoulders as wings, an electrical sheath wraps the body, flight is granted, and anything within 5 blocks takes aura damage every half second |
| Sprint + Q | **METEOR** | Mjölnir falls 40 blocks onto the aimed point, growing as it drops, trailing fire and sparks with the thunder rising — 14 damage in 6 blocks on impact |
| F with no hammer in hand | **SUMMON MJÖLNIR** | calls the hammer home from mid-flight, off the ground (a display arcs it back through a lightning trail) or out of your own inventory |

Every one is permission-gated (`reliquary.item.mjolnir.<name>`), cooldowned, config-driven, and
listed in the item's lore, `/reliquary controls` and `/reliquary abilities`. Sky changes are
per-player and restored on expiry, on quit and on disable; displays are non-persistent and swept on
disable. The item set's atlases are animated (three frames) so trim and gems pulse.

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

### What it actually looks like

![Mjolnir at hand scale in daylight, at cave light level, and at hotbar size](docs/images/mjolnir_lighting_check.png)

Left: held in daylight. Middle: the same model multiplied down to roughly light level 3, i.e. a
cave with no torch. Right: how the 3D model reads when it is squeezed into a 16 px hotbar slot.

Read that honestly: the daylight view is good, the cave view is dark, and at hotbar size the 3D
model is a blob - which is exactly why the flat `mjolnir` / `mjolnir_hd` sprite variants exist and
why "make it look cool" cannot come from the texture alone. Minecraft item models have no emissive
channel, so the gem cannot actually glow; the bright core in the texture and the particle effects
are the whole budget. What sells the hammer in play is motion - the spark trail, the crackling
charge, the mark ring, the discharge - not the pixels.

## Making Minecraft not look like Minecraft — with only a plugin

A plugin cannot add a shader, a model renderer or a client animation. It *can* spawn **display
entities** (server-side objects whose only job is to be rendered) and drive their transformation, and
that is the whole trick behind everything below. All of it ships in the jar; no mod, no datapack.

| Technique | What it buys | Where |
|---|---|---|
| `ItemDisplay` + `Transformation` + `teleport_duration` | real 3D objects moving smoothly — **ghost hammers orbit you**, one per Stormcharge | `GhostHammerTask`, `DisplayRig` |
| `Display.Brightness(15, 15)` | a display that ignores world light — the closest a plugin gets to emissive, so ghosts read in a pitch-black cave | `DisplayRig` |
| `interpolation_duration` | client-side easing instead of per-tick packets: 10 updates/second looks like smooth motion and costs a third of the bandwidth | `DisplayRig.pose` |
| `TextDisplay` | **floating damage numbers** — vanilla never shows damage numerically. White with `x3` when the target is marked | `FloatingTextService`, `StormDamage` |
| `Particle.DUST_COLOR_TRANSITION` | particles that change colour along their life — helixes fade white → storm-teal instead of being one flat colour | `ParticleFX.helix/torus/cone` |
| `Particle.ITEM` | shards of the weapon's **own texture** on impact — the hammer visibly breaks into pieces of the hammer | `ParticleFX.shards` |
| `setDisplayWidth/Height` | a display's culling box defaults to 0×0, so a scaled-up one can vanish while still on screen. Set it or lose the effect at distance | `DisplayRig` |

Every display entity the plugin spawns is **non-persistent, silent, gravity-free and removed on
quit, swap, charge loss and `onDisable`** — a leaked display entity is an invisible object that stays
in the world forever, and that is the one mistake this design has to avoid.

`effects.ghost-hammers`, `effects.damage-numbers` and `effects.fx-density` (0.4 for a potato client,
2.0 to show off) control all of it.

## Storm Marks — a debuff the plugin invented

The hammer's damage is not a vanilla enchantment bonus and its debuff is not a potion effect. Both
are code:

- **Every Mjolnir hit marks its target.** A mark is 3 stacks max, 6 s, refreshed by each hit, held in
  the plugin's own memory — no `PotionEffect`, no enchantment, nothing in the target's inventory, and
  nothing `/effect` can copy or milk can remove.
- **Marked targets take +8% hammer damage per stack**, capped at 1.35x. Applied through one
  `StormDamage.hurt(...)` door that all seven damage sites call, so the rule cannot be forgotten in one
  ability and silently double another.
- **Marked deaths discharge.** A marked enemy killed by a player arcs lightning into everything within
  4 blocks (damage scales with stacks) and refunds Stormcharge to the killer. The discharge never
  re-marks, so it cannot cascade into a farm-wide chain reaction.
- **Chain Lightning prefers marked targets** before unmarked ones — the chain is a finisher, so it
  reaches the target you were already working on.
- **The mark is drawn, not granted**: a rotating ring of sparks above the target, one spark per stack,
  phase-locked to the wall clock so two players fighting the same mob see the same ring.

Everything is a config knob (`storm-marks.*`), it is off with `storm-marks.enabled: false`, and a
mark costs zero bytes of world save — it dies with the server, which is exactly what it should do.

## Storm HUD

Ten abilities on one item is ten cooldowns to hold in your head. While the hammer is in hand, a boss
bar shows Stormcharge and the readiness of `RMB`, `S+RMB`, `S+Q`, `F` and `AIR+S`:

```
Mjölnir | Stormcharge 2/3 | RMB ✓  S+RMB 12s  S+Q 4s  F ✓  AIR+S ✓
```

It is a real Adventure boss bar, so it does not fight the action bar (ability feedback still reads
there), it is hidden the moment you hold something else, and it is torn down on quit and on
`onDisable` — a leaked boss bar stays on a player's screen forever. `effects.hud` and
`effects.hud-interval-ticks` control it.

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
