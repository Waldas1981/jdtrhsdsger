# Reliquary — Custom Items & Ability Design (v0.1)

**Working title:** `Reliquary` (plugin id `reliquary`) — a custom-item + bounty system for a survival multiplayer (SMP) server.
**Target:** Minecraft Java **26.4 / 26.4.1** ("Deep Freeze"), Paper, **Java 25**.
**Status of this document:** design + first art assets. No plugin code yet; Mjölnir's resource pack assets exist (§10). Numbers below are *starting* balance values, all config-driven so they can be tuned after playtests.

---

## 0. Verified technical ground (checked, not assumed)

| Fact | Value | Source |
|---|---|---|
| MC 26.4 "Deep Freeze" released | 8 Dec 2026; 26.4.1 hotfix 17 Dec 2026 | [Minecraft Wiki](https://minecraft.wiki/w/Java_Edition_26.4) |
| Java requirement | **Java 25** for every 26.x version | [Minecraft Wiki – Version formats](https://minecraft.wiki/w/Version_formats) |
| Paper builds for 26.4.x | **alpha/experimental** as of 19 Dec 2026; latest *stable* is 26.3 (build 277) | [space-node](https://space-node.net/blog/minecraft-26-version-numbers-explained) |
| Paper API artifact | `io.papermc.paper:paper-api:26.4.1-R0.1-SNAPSHOT` (javadoc: paper-api 26.4.1.build.88-beta) | [jd.papermc.io](https://jd.papermc.io/paper/26.4.1/org/bukkit/inventory/meta/ItemMeta.html) |
| Item data API | Data component API (`io.papermc.paper.datacomponent.DataComponentTypes`, `ItemStack#setData`), `ItemMeta#itemName(Component)`, `setItemModel(NamespacedKey)`; legacy `setItemName(String)` deprecated | [PaperMC Docs – Data components](https://docs.papermc.io/paper/dev/data-component-api/) |
| 26.4 effect we can use natively | `PotionEffectType.FREEZING` — "Freezes an entity as if it was in powdered snow" | [jd.papermc.io PotionEffectType](https://jd.papermc.io/paper/26.4.1/org/bukkit/potion/PotionEffectType.html) |
| Freezing rules (vanilla) | Slows to 50% over 7 s, then 1.5 dmg / 2 s. **Any leather armour piece nullifies it. Being on fire nullifies it.** Undead immune. Blaze/Magma Cube/Strider take ×5. | [Minecraft Wiki – Freezing](https://minecraft.wiki/w/Freezing) |
| Resource/data pack formats | resource pack **104.0**, datapack **129.0** | [mc-node](https://mc-node.net/blog/en/minecraft-26-4-snapshot-server/) |

**Two consequences that shape everything below:**

1. **Frost items have free, built-in counterplay.** Because Freezing is nullified by leather boots and by fire, a frost weapon is *strong against unprepared players and weak against prepared ones* — that is exactly the kind of balance you cannot fake with a "damage +2" item.
2. **Fire and frost counter each other by vanilla rules.** Any fire item that ignites a target cancels their Freezing. That gives the roster a real rock-paper-scissors layer with zero custom code.

> ⚠️ **Shipping reality:** Paper 26.4.x is alpha right now. My recommendation: **develop against the 26.4.1 API, launch when Paper marks a 26.4.x build stable** (or run the SMP on 26.3 stable and treat 26.4 as the test target). Everything here uses stable Bukkit/Paper API that has existed since 1.20.5+, so a 26.3↔26.4 fallback costs almost nothing.

---

## 1. Design pillars (the rules every item must pass)

1. **Every ability has a counter.** If a mechanic has no answer, it gets cut or reworked.
2. **Power is earned and risky.** No item is a straight stat upgrade; each one asks for something (health, hunger, positioning, timing, exposing yourself).
3. **Readable in combat.** Every ability announces itself: sound + particle + action-bar text. No silent burst damage, no chat spam.
4. **Vanilla PvP stays intact.** No item invalidates shields, sprint-hits, crits, potions. Items add *options*, not replacements.
5. **SMP longevity.** Items move between players (kill, trade, steal), never permanently vanish into one player's inventory, and are never account-bound power.
6. **Server-safe by construction.** Cooldowns persisted in item data, duplicate-proof, region-aware (Folia-safe scheduling), no main-thread stalls, no unbounded entity/block iteration.

---

## 2. Core systems these items require

| System | What it does | Why it's needed |
|---|---|---|
| **Item identity** | Custom items are a vanilla base item + `PersistentDataContainer` key `reliquary:item` = `rimecleaver`, plus components for `ITEM_NAME`, `LORE`, `RARITY`, `ITEM_MODEL`, `ATTRIBUTE_MODIFIERS`, `ENCHANTMENT_GLINT_OVERRIDE` | Renaming a vanilla sword in an anvil produces an *inert* item. Identity is server-side data, not a display name. |
| **Ability engine** | Triggers: right-click air/block, sneak + right-click. Guards: main-hand only, `event.useItemInHand() == DENY`, per-player rate limit, world/region blacklist, "no abilities in safe zone" flag | A single central engine means cooldowns, feedback and exploit protection are written once, not 18 times. |
| **Cooldowns** | Per-item, per-player, stored in the item's PDC (survives relog, dies with the item) + optional `Player#setCooldown` visual | Relog spam must not reset cooldowns. Storing on the item also stops "swap to second copy" abuse for non-stackable uniques. |
| **Focus (shared resource)** | 0–100 meter; +5/s out of combat, +2/s in combat; ultimate abilities cost 55–70. HUD in the action bar while holding a Reliquary item | Without a shared resource, a player carrying three items chains three bursts. Focus caps total burst without nerfing each item. |
| **Combat tag** | 12 s after dealing/receiving PvP damage; blocks escape items, logout-safety and bounty claims | Anti-cheese foundation. Designed once, reused by items, bounties and death handling. |
| **Attunement** | Per-item kill/use counter in PDC; 3 ranks (e.g. 0/25/100 takedowns) unlocking lore lines and a second ability | Retention: one drop grows with the player instead of needing a new drop every week. Config toggle, off = instant full power. |
| **Resource pack (optional)** | `ITEM_MODEL` components → custom 16×16 sprites + model JSON (format 104.0), served by the plugin | Items work fully without it (vanilla bases + recoloured names). The pack is identity, not function. |

**Trigger rule I want to flag now:** swords/axes cannot be "used", so right-click arrives as `PlayerInteractEvent`, which fires for **both hands** and again for `RIGHT_CLICK_BLOCK`. The engine must dedupe (main-hand only, cancel the item use, 1 ability per tick per player). Blocking `PlayerInteractEvent` wrong is the classic cause of "ability fires twice, cooldown set to zero" on custom-item plugins.

---

## 3. The roster

Tier = how hard it is to obtain, not just how strong. `T0` craftable by anyone, `T3` unique per season.

### T0 — Salvage (cheap, craftable, always available)

| Item | Base | Passive | Active (right-click) | Cost / CD | Counter |
|---|---|---|---|---|---|
| **Frostbite Shiv** | Iron sword, −1 dmg, attack speed 2.0 | Hit applies **Freezing 2 s**; stacks to 6 s max | **Cold Snap** — 3.5 block nova: Freezing 4 s + Slowness I 1 s | 12 s | Leather boots, fire, milk, keep distance |
| **Emberbrand** | Iron sword, +0.5 dmg | Hits build **Kindling** ×3 (6 s decay); 3rd stack ignites 3 s | **Flashfire** — 4-block / 60° cone: 4 dmg + ignite 3 s | 9 s | Water, Fire Resistance, and it cancels frost enemies' Freezing |
| **Field Kit** | Paper (stack 8) | — | 2 s channel, heal 2 ♥, **interrupted by any damage** | 20 s | Hit them mid-channel |
| **Prospector's Pick** | Iron pickaxe | Right-click **Survey**: briefly outlines ore within 12 blocks to *you only* | — | 30 s | No combat value (economy QoL item) |

### T1 — Forged (needs a mob/structure drop + a T0 item)

| Item | Base | Passive | Active | Cost / CD | Counter |
|---|---|---|---|---|---|
| **Bulwark Aegis** | Shield | — | **Perfect Parry** — block within 0.30 s of impact: reflect 40% dmg + Slow II 0.6 s on attacker | 6 s | Bait the parry, then hit; axes disable shields |
| **Grappleline** | Fishing rod model | — | **Hookshot** — pull yourself to a block ≤20 blocks | 8 s, 1 durability, 1.5 s windup, interrupted by damage | Windup is visible + interruptible; blocked in protected claims |
| **Bounty Hunter's Compass** | Compass | Sneak-use opens the **Bounty Board** GUI | Use: track nearest active bounty for 20 s (bearing + distance band) | 60 s per target | Only works on players with a *live* bounty; 5 min per-target lockout |
| **Tidebinder Trident** | Trident | +10% swim speed | **Undertow** — pull entities ≤8 blocks toward you (self + target must be wet or in rain) | 12 s | Stand on dry land; shield; stay out of water |
| **Sanguine Edge** | Iron sword | **Lifesteal:** fully-charged hits only, 0.5 ♥, capped 4 ♥/10 s | **Blood Pact** — pay 3 ♥: +30% damage, +10% speed, 8 s | 45 s | Burst them during the pact; if they die, killer gets ×1.5 of their bounty |

### T2 — Ascendant (boss / deep-structure drops; a handful per season)

| Item | Base | Passive | Active | Cost / CD | Counter |
|---|---|---|---|---|---|
| **Rimecleaver** *(26.4 hero item)* | Netherite sword, attack speed 1.2, dmg 10 | Hit: **Freezing 3 s**; +15% dmg to already-frozen targets ("shatter") | **Glacial Fracture** — 5-block cone: Freezing 6 s, lays 5 temporary brittle-ice patches that revert after 8 s, 2 dmg to anyone standing on them | 20 s + 60 Focus | Leather boots hard-counter it; fire cancels Freezing; don't fight it standing still |
| **Cinderwake Falchion** | Netherite sword | **Heat** 0–100 (+12/hit, −4/s): up to +25% damage | **Eruption** — needs Heat ≥60, consumes all: 4-block AoE, 6 dmg + fire 4 s; at full Heat you take 2 ♥ self-burn | 18 s | Bait the Eruption, then punish the self-burn; water |
| **Mjölnir** *(Thor relic — full spec in §10)* | Mace | **Stormcharge** (3 stacks → lightning on hit), **Worthy** (only the owner may lift it) | **Hammer Throw** / **Stormcall** | 7 s / 20 s + 60 Focus | Shields, roofs (Stormcall needs open sky), and the 3 s disarmed window after a throw |
| **Voidmark Daggers** | Iron sword, attack speed 2.4, dmg 4.5 | **Backstab:** +40% damage within a 120° rear arc | **Phase Step** — 8-block blink, costs 2 ♥ | 20 s | Costs health, can't blink into protected claims, loud + particle trail |
| **Black Ice Crown** | Netherite helmet | **Immune to Freezing**; attackers get Slowness I 1 s (once per 3 s) | — | — | Take **+20% fire damage**; fire users hard-counter it |

### T3 — Relics (one of each per season; announced on the server when found)

| Item | Base | Passive | Active | Limit | Counter |
|---|---|---|---|---|---|
| **Warden's Ledger** | Book | — | **Mark of the Hunted** — designate a player who has a live bounty: Glowing 60 s within 64 blocks, +15% your damage vs them, their bounty +25% | 1 use / hour, min bounty threshold | Loud server-wide broadcast; the marked player's allies know who is hunting |
| **The Wanted Man's Coin** | Gold nugget (consumable) | While your own bounty is live: **Infamy** — +1 dmg per 1,000 bounty (max +4) | Place/extend your own bounty | Burns with the bounty when claimed | You are the content: everyone can now track you |
| **Soul Vessel** | Amethyst shard | Captures 50% of your XP on death | Reclaim it | One active vessel per player | Dropped on death, so it can be stolen like everything else |

### Cursed (opt-in, config-off by default — high power, visible cost)

| Item | Base | Power | Cost |
|---|---|---|---|
| **Hungerbound Blade** | Netherite sword, +4 dmg | **Feast:** heal 3 ♥ on kill | Hunger drains while held; natural regeneration disabled; glows faintly (visible to nearby players) |

### v2 candidates (designed, deliberately deferred)

Thunderclap Maul (shockwave/knock-up hammer — Mjölnir now owns the hammer slot), Manacles (root on a wanted player — strongest griefing/anti-fun risk, needs careful test), Beacon Sigil (rally point), Echo Stone (recall, needs combat-tag + claim checks), Set bonuses (2-piece frost/fire sets), Bounty-seeded loot tables.

---

## 4. Why these and not "custom swords that do more damage"

- **Frost ↔ Fire ↔ Tempo triangle:** frost slows, fire cancels frost, both lose to a shield + movement build. The triangle is enforced by *vanilla* rules, so it can't break with a Paper update.
- **Three distinct skill expressions:** Rimecleaver (positioning + shatter combos), Bulwark Aegis (timing), Voidmark Daggers (angles + health economy).
- **Bounty items make the bounty system a gameplay loop, not a command:** Compass finds prey, Ledger marks prey, Coin makes *you* the prey. That trio is the actual product.
- **Every item has a cost axis:** health (Sanguine, Daggers), hunger (cursed), durability (Grappleline), exposure (Ledger broadcast, Coin), opportunity cost (shield slot, off-hand).
- **Nothing here needs a client mod.** All effects are server-side: attributes, `PotionEffectType.FREEZING`, velocity, particles, sounds, temporary blocks with revert.

---

## 5. Bounty system (the frame the items hang on)

> **Shipped in v0.7.0 (narrower than the design above, on purpose).** The core loop is live:
> `/bounty place|info|mine|cancel`, persistence to `bounties.yml`, expiry, per-poster cap, cooldown,
> an exemption permission, and payouts on a PvP kill, with a cosmetic storm claim when the killer
> holds Mjölnir.
>
> Deliberate deviations, and why:
> - **Experience levels, not money.** There is no economy plugin on the server, and inventing a
>   currency would mean inventing a shop. Levels leave the poster when the bounty is placed, so the
>   board is closed (no currency is created) with no economy dependency at all.
> - **No fee burn.** A fee on top of the reward would make the smallest bounty cost more than it
>   says; the sink is the expiry instead (`refund-on-expiry: false`).
> - **YAML, not SQLite/MySQL.** One file, one row per *open* bounty, written atomically. A survival
>   server with tens of contracts does not need a database, and a database the host does not back up
>   is worse than a file it does.
>
> Still designed, not built: the board GUI, escalation (+10% per kill), Warrant Marks, Infamy, the
> Hunters opt-in, and the anti-farm rules that need data we do not have yet (IP sharing, combat-log
> detection, damage attribution). Those matter before bounties carry *money*; with levels capped at
> 30 per contract the exposure is small, which is why the core could ship first.

- `/bounty place <player> <amount>` — 5% fee burned (money sink), min 100, one active bounty per target, self-bounty allowed only via the Coin.
- **Escalation:** +10% per PvP kill while the bounty is live, capped at ×3. Broadcast at thresholds.
- **Claim:** killer gets 90% of the pool, 10% burned; claim requires a *live* bounty and a valid PvP kill.
- **Anti-farm (must be right before launch):** no claim if the same killer killed the same victim in the last 10 min; no claim between accounts sharing an IP; no claim from spawn/safe-zone kills; no claim on combat-log kills; bounty money is not withdrawable as an item (no duplication surface).
- **Hunters:** `/bounty hunt` opt-in → board GUI → contract on one target → Compass tracking + a small assist reward if a *third party* kills them while you dealt ≥30% damage.
- **Warrant Marks:** claim reward gives Marks (secondary currency) spent on T1 crafting materials. Keeps PvP money inside the item economy.
- **Infamy:** your bounty level is a visible stat + drives the Coin; it decays slowly if you die or go quiet.

---

## 6. Anti-exploit checklist (per system, to be tested explicitly)

| Risk | Mitigation |
|---|---|
| Ability fires twice (main + off hand) | Main-hand-only guard + `useItemInHand(DENY)` + 1 ability/tick/player |
| Cooldown reset by relog / item swap | Cooldown stored in item PDC + in-memory map; swap abuse blocked for uniques |
| Item duplication (GUI, hopper, creative, item frames) | Custom items are unstackable; our GUIs never hand out items without removing the source; no ability spawns items |
| Fake items (renamed vanilla) | Every behaviour keyed on PDC, never on display name; invalid PDC = inert item |
| Macro/autoclicker spam | Server-side rate limit + Focus meter + cooldowns |
| Escape abuse | Combat tag gates teleports; Grappleline windup + interrupt; no abilities in safe zones |
| Griefing with temporary blocks | Brittle ice reverts on a timer, never in protected claims, never in unloaded chunks (checked before placement) |
| Damage stacking across items | Shared Focus + per-target damage caps in the engine, not per item |
| Server lag | Per-tick entity budgets, no `getNearbyEntities` over huge radii, no async world writes, block revert queue on the global/region scheduler |
| Bounty farming / alt abuse | 10-min pair cooldown, IP check, safe-zone block, no hostname-only checks |
| Losing items to a server crash | Items are ordinary items in player inventories/serialized containers; no custom-only storage |

---

## 7. Build roadmap (agreed order, each step shippable)

1. **v0.1 — Item engine:** identity + component rendering + 3 items (Shiv, Emberbrand, Field Kit) + config + `/reliquary give|reload|debug`. No abilities yet.
2. **v0.2 — Ability engine:** triggers, cooldowns, Focus HUD, rate limits, world/region guards; Bulwark Aegis + Grappleline.
3. **Bounty core — shipped in v0.7.0 as a levels-based board** (storage: `bounties.yml`, `/bounty place|info|mine|cancel`, claims, expiry, caps). Board GUI, escalation, anti-farm data and Compass hooks remain.
4. **v0.4 — Progression & bosses:** Attunement, T2 items, Frostmaw mini-boss in Ice Caves (buff-equipped Frostbite with scripted phases; drops Ice Balls + Rimecleaver fragment).
5. **v0.5 — Identity:** resource pack (format 104) with 16×16 sprites + `ITEM_MODEL` models, served by the plugin, versioned and bypassable. **Mjölnir art is already done (§10).**
6. **v1.0 — Hardening:** full exploit test matrix, performance profiling (tick timings), docs (install, permissions, config, troubleshooting), security report.

---

## 8. Decisions I need from you before I start writing code

1. **Resource pack — yes or no?** Yes = real custom item art (I can generate 16×16 pixel sprites + models); No = vanilla bases with coloured names only. *Recommended: yes, optional to players.*
2. **Launch scope:** 8 items (fastest to a playable SMP) vs all 18 (slower, needs more testing). *Recommended: 8 for v1.0, rest after playtest.*
3. **Death penalty:** do custom items drop on death like vanilla, or are T2/T3 items "returned to a shrine" (never permanently lost)? *Recommended: vanilla drop for T0/T1, shrine return for T2/T3 — keeps SMP grudges healthy without server-killing losses.*
4. **Paper target:** build against 26.4.1 API and wait for stable Paper, or ship on 26.3 stable now? *Recommended: code targets 26.4.1 API; you pick the runtime date.*
5. **Vanilla-plus or overhaul?** Keep vanilla PvP/enchants untouched, or also rebalance (e.g. nerf Protection, custom armour)? *Recommended: untouched for v1.*

---

## 10. Mjölnir — the Thor relic (T3) *and* how the 3D model is delivered

### 10.1 What the item is

| Field | Value |
|---|---|
| Base item | `minecraft:mace` — the mace already has a fall-smash, which is exactly the weight a hammer should have |
| Rarity / tier | T3 Relic, one per season, server-wide broadcast when it is found or claimed |
| Attack | Mace defaults, −10% attack speed, no extra flat damage (power comes from abilities, not numbers) |
| Visual | `item_model = reliquary:mjolnir` (flat 16×16) or `reliquary:mjolnir_3d` (true 3D cuboid model) |
| Acquisition | Frostmaw (Ice Cave mini-boss) drop on the *third* kill of the season — deliberately a grind, one hammer only |

**Passive — Stormcharge.** Every landed hit adds a charge (max 3, decays after 8 s). At 3 charges the next hit
draws a real `World#strikeLightningEffect` on the victim plus 2 damage in a 2-block radius. No fire is placed:
`strikeLightningEffect` is visual-only, so the hammer cannot burn a base down by accident.

**Passive — Worthy.** The first player to pick Mjölnir up becomes its owner (stored on the item). Anyone else
holding it takes Slowness I, cannot trigger abilities, and cannot pick it up from the ground. On the owner's death
the hammer drops normally, keeps a 60 s "unclaimed" window where nobody can take it, then the next player to grab it
becomes the new owner — the Thor rule, without a hard-coded permanent lock.

**Active — Hammer Throw** (right-click, 7 s, no Focus). Throws the hammer up to 20 blocks for 6 damage + knockback,
then it flies back. Implementation: a server-side `ItemDisplay` entity carrying the hammer item (visible to every
client with no mods, unlike packets), ray-traced in 1-tick steps. It returns to the owner's hand after 1.2 s or on
impact. While it is away you are **disarmed for 3 s** — that window is the entire counterplay.

**Active — Stormcall** (sneak + right-click, 20 s + 60 Focus). After a 1 s particle telegraph, lightning strikes a
targeted point within 24 blocks. Requires **open sky above the point** (block trace from y+256 down; any roof cancels
it), so it is a field weapon and not a base-wrecking tool. Damage: 5 to mobs, 3 to players, Slowness II for 1 s, no
fire. Mobs and blocks are untouched by the bolt unless they are in the 2-block damage radius.

**Counterplay summary.** Shields stop the throw; roofs stop Stormcall; the telegraph is visible and the strike point
is fixed once cast; the disarmed window is punishable; the mace's own smash attack needs a fall. And because real
lightning ignites, **Mjölnir is the natural counter to Rimecleaver** — fire cancels Freezing.

### 10.2 Why the `.glb` could not simply be dropped in

Vanilla Java Edition **cannot load glTF/`.glb` models** — items render from either a flat texture or a JSON model
made of cuboid `elements`, and there is no file path in the game that reads `.glb`, `.obj` or `.fbx`. That is a hard
engine limitation, not a choice. `minecraft-hammer.glb` therefore stays in the repo as the **source of truth**, and
two real Minecraft deliverables are generated from it:

1. **Inventory sprite** (`mjolnir`, 16×16) — the model is rasterised offline in an orthographic 3/4 view with
   nearest-neighbour atlas sampling, then reduced to pixel art per material (steel → navy ramp, gold, wood, gem) with
   a darkened rim, so it reads at Minecraft's real item size.
2. **True 3D item model** (`mjolnir_3d`) — every box in the GLB is extracted (43 cuboids), converted to Minecraft
   model space and written as a JSON model with per-face uvs from the GLB's own atlas. This is the closest vanilla
   gets to a real 3D hammer: it has genuine depth in the hand, in item frames and on the ground.

Both are regenerated from the GLB by committed tooling — nothing was hand-painted or eyeballed:

```
tools/glb_to_item_model.py   minecraft-hammer.glb -> JSON cuboid model + atlas PNG
tools/navy_atlas.py          steel atlas -> Reliquary navy atlas
tools/preview_item_model.py  renders a JSON model to a PNG (offline QA, no game needed)
tools/validate_resourcepack.py  checks pack.mcmeta, item definitions, models, textures
```

### 10.3 Resource pack layout (`resourcepack/`, format 104)

```
resourcepack/
├── pack.mcmeta                                  {"pack_format":104,"min_format":104,"max_format":104}
├── pack.png
└── assets/reliquary/
    ├── items/        mjolnir.json · mjolnir_hd.json · mjolnir_3d.json · mjolnir_3d_steel.json
    ├── models/item/  mjolnir.json (item/handheld) · mjolnir_hd.json · mjolnir_3d.json (43 elements) · mjolnir_3d_steel.json
    └── textures/item/ mjolnir.png (16×16) · mjolnir_hd.png (32×32) · mjolnir_atlas.png · mjolnir_atlas_steel.png
```

Pick the look with the item component — no plugin rebuild needed:

```
/give @s minecraft:mace[minecraft:item_model="reliquary:mjolnir"]      # flat
/give @s minecraft:mace[minecraft:item_model="reliquary:mjolnir_hd"]   # 32 px
/give @s minecraft:mace[minecraft:item_model="reliquary:mjolnir_3d"]   # 3D, navy
```

**Install:** drop `resourcepack/` into `.minecraft/resourcepacks/` (or zip its *contents* and host it; the plugin
will serve it via `Player#setResourcePack` later). Players who decline the pack still see a normal mace — the plugin
must therefore never depend on the pack for gameplay cues.

### 10.4 Verified vs. still-to-check

**Verified here (offline, deterministic):** GLB parses as glTF 2.0 (16 meshes, 6 materials, 1 atlas); all 43 boxes are
axis-aligned with 8 corners each; the model JSON is valid; every face references an existing texture; every uv is in
range; the pack validator passes with 0 warnings; the cuboid model re-renders as the same hammer from a second,
independent renderer (the preview tool) — geometry and uv rectangles are therefore self-consistent.

**Cannot be verified without the game:** how Minecraft's per-face uv orientation lines up with the GLB's quads (a face
may be mirrored or rotated 90°), the in-hand `item/handheld` display transform, and whether the navy atlas reads well
under 26.4's lighting. These are the first three things to check on your test server, and each is a one-line fix
(`uv` order or `display` block) once we see a screenshot.

## 11. Honest testing statement

Nothing in this document has been compiled or run — this is a design document, and this sandbox has **no JDK, no Maven Central access and no Minecraft server**, so I cannot compile against `paper-api` here or boot a server. When code starts, I will verify what is genuinely verifiable here (structure, configs, YAML/JSON, static cross-checks, syntax parsing) and everything that needs the real game — abilities, damage values, GUI behaviour, packet-level effects — will be listed explicitly as **needs in-game verification on your server**, with step-by-step test instructions and `/reliquary debug` output for you to paste back.
