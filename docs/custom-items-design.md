# Reliquary — Custom Items & Ability Design (v0.1)

**Working title:** `Reliquary` (plugin id `reliquary`) — a custom-item + bounty system for a survival multiplayer (SMP) server.
**Target:** Minecraft Java **26.4 / 26.4.1** ("Deep Freeze"), Paper, **Java 25**.
**Status of this document:** design only. No code has been written yet. Numbers below are *starting* balance values, all config-driven so they can be tuned after playtests.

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
| **Thunderclap Maul** | Netherite axe, low speed, dmg 11 | Every 3rd hit: shockwave, knockback only, **no damage** | **Skyfall** — leap and slam: AoE knock-up + Slow I 1 s | 14 s | Shields block it; it deals no direct damage, so it's setup, not a win button |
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

Manacles (root on a wanted player — strongest griefing/anti-fun risk, needs careful test), Beacon Sigil (rally point), Echo Stone (recall, needs combat-tag + claim checks), Set bonuses (2-piece frost/fire sets), Bounty-seeded loot tables.

---

## 4. Why these and not "custom swords that do more damage"

- **Frost ↔ Fire ↔ Tempo triangle:** frost slows, fire cancels frost, both lose to a shield + movement build. The triangle is enforced by *vanilla* rules, so it can't break with a Paper update.
- **Three distinct skill expressions:** Rimecleaver (positioning + shatter combos), Bulwark Aegis (timing), Voidmark Daggers (angles + health economy).
- **Bounty items make the bounty system a gameplay loop, not a command:** Compass finds prey, Ledger marks prey, Coin makes *you* the prey. That trio is the actual product.
- **Every item has a cost axis:** health (Sanguine, Daggers), hunger (cursed), durability (Grappleline), exposure (Ledger broadcast, Coin), opportunity cost (shield slot, off-hand).
- **Nothing here needs a client mod.** All effects are server-side: attributes, `PotionEffectType.FREEZING`, velocity, particles, sounds, temporary blocks with revert.

---

## 5. Bounty system (the frame the items hang on)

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
3. **v0.3 — Bounty core:** storage (SQLite/MySQL), `/bounty`, board GUI, escalation, claims, anti-farm, Compass hooks.
4. **v0.4 — Progression & bosses:** Attunement, T2 items, Frostmaw mini-boss in Ice Caves (buff-equipped Frostbite with scripted phases; drops Ice Balls + Rimecleaver fragment).
5. **v0.5 — Identity:** optional resource pack (format 104.0) with 16×16 sprites + `ITEM_MODEL` models, served by the plugin, versioned and bypassable.
6. **v1.0 — Hardening:** full exploit test matrix, performance profiling (tick timings), docs (install, permissions, config, troubleshooting), security report.

---

## 8. Decisions I need from you before I start writing code

1. **Resource pack — yes or no?** Yes = real custom item art (I can generate 16×16 pixel sprites + models); No = vanilla bases with coloured names only. *Recommended: yes, optional to players.*
2. **Launch scope:** 8 items (fastest to a playable SMP) vs all 18 (slower, needs more testing). *Recommended: 8 for v1.0, rest after playtest.*
3. **Death penalty:** do custom items drop on death like vanilla, or are T2/T3 items "returned to a shrine" (never permanently lost)? *Recommended: vanilla drop for T0/T1, shrine return for T2/T3 — keeps SMP grudges healthy without server-killing losses.*
4. **Paper target:** build against 26.4.1 API and wait for stable Paper, or ship on 26.3 stable now? *Recommended: code targets 26.4.1 API; you pick the runtime date.*
5. **Vanilla-plus or overhaul?** Keep vanilla PvP/enchants untouched, or also rebalance (e.g. nerf Protection, custom armour)? *Recommended: untouched for v1.*

---

## 9. Honest testing statement

Nothing in this document has been compiled or run — this is a design document, and this sandbox has **no JDK, no Maven Central access and no Minecraft server**, so I cannot compile against `paper-api` here or boot a server. When code starts, I will verify what is genuinely verifiable here (structure, configs, YAML/JSON, static cross-checks, syntax parsing) and everything that needs the real game — abilities, damage values, GUI behaviour, packet-level effects — will be listed explicitly as **needs in-game verification on your server**, with step-by-step test instructions and `/reliquary debug` output for you to paste back.
