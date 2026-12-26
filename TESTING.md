# Reliquary — test plan

Everything here has to run on **your** machine. This repo's build environment has no JDK, no
Maven Central access and no Minecraft server, so the plugin has **never been compiled or run**.
Treat the first `./gradlew build` as a real test, not a formality.

Target: **Paper 26.3 build 278 (STABLE)** or newer, **Java 25** (26.3 requires Java 25 too -
confirmed from `https://piston-meta.mojang.com/.../26.3.json`, `javaVersion.majorVersion`).

---

## 0. Build

```bash
./gradlew build          # -> build/libs/Reliquary-0.1.0.jar
```

Expected: `BUILD SUCCESSFUL`, jar in `build/libs/`.

If Gradle cannot resolve the paper-api coordinate, pin an exact build in
`build.gradle`:

```groovy
compileOnly 'io.papermc.paper:paper-api:26.3.build.278-stable'
```

Report back: the full `compileJava` output, including any `-Xlint` warnings.

## 1. Server

```bash
mkdir mc-test && cd mc-test
echo "eula=true" > eula.txt
java -Xms2G -Xmx4G -jar paper.jar nogui     # Paper 26.3 build 278+
```

Copy `Reliquary-0.1.0.jar` into `plugins/`, restart.

Expected console lines:

```
[Reliquary] Resource pack: serving the built-in pack (28774 bytes, sha1 3f2c…) on 0.0.0.0:8123/reliquary/pack.zip
[Reliquary] Resource pack url sent to clients: http://<your-ip>:8123/reliquary/pack.zip
[Reliquary] Reliquary enabled | items=[mjolnir] | mjolnir model=reliquary:mjolnir_3d | resource pack=embedded, … | disabled worlds=[]
```

Any stack trace at load is a real bug — paste it whole.

## 2. Resource pack

```bash
python3 tools/build_resourcepack.py         # dist/Reliquary-ResourcePack.zip (same files Gradle embeds)
```

Either put the zip in `.minecraft/resourcepacks/` and enable it, or host it and set
`resource-pack.url` in `config.yml` (must be `https://`). By default no url is needed at all: the
pack ships inside the jar and the plugin serves it itself (see the delivery section below).

Then:

```
/reliquary give <you> mjolnir
```

| Check | Expected |
|---|---|
| Item in hand | 3D navy hammer (from `minecraft-hammer.glb`), name **Mjölnir** in aqua, epic rarity name colour |
| Inventory slot | same model at 16 px, legible silhouette |
| Item frame / ground | 3D model, correct proportions |
| Drop the pack, relog | plain vanilla **mace**, plugin still fully functional |
| Face orientation | no mirrored or 90°-rotated faces on the head, gem on the correct face |
| Texture detail | brushed streaks on the metal, grain on the handle, gold studs at the corners, gem glows brighter at its centre - not one flat colour per face |
| Both variants | `mjolnir_3d_steel` is the same shapes in steel greys (set `items.mjolnir.model` and `/reliquary reload`) |
| Brightness in a cave | the plate is still readable by torchlight - if it reads as a black blob, raise `LIFT['metal']` in `tools/texture_atlas.py` and rebuild |
| Gem | the teal centre has a visibly brighter core, not a flat square |
| Flat sprite variants | `items.mjolnir.model: 'reliquary:mjolnir'` (16 px) and `'reliquary:mjolnir_hd'` (32 px) show drawn pixel art that matches the 3D palette, not a blurry downscale |

If a face is mirrored/rotated, tell me which face and which element; the fix is a `uv` order change
in `resourcepack/assets/reliquary/models/item/mjolnir_3d.json`.

## 2b. Built-in pack delivery (new in 0.2.0, still current in 0.4.0)

The pack is inside the jar and the plugin serves it. Nothing to upload - but the port has to be
reachable, which is the part that differs per host.

| Step | Expected |
|---|---|
| Start with default config | console shows `serving the built-in pack (… bytes, sha1 …)` and a url line |
| Open that url from another machine | downloads the zip; `/` shows a short info page |
| Join with a client that never had the pack | download prompt appears, accepting yields the 3D hammer |
| Accept, then rejoin | no second download (url id is derived from the sha1, so the client keeps its copy) |
| Decline the prompt | console logs `-> DECLINED`; gameplay is unaffected |
| Firewall off port 8123, rejoin | console logs `-> FAILED_DOWNLOAD` with the url - that is the diagnostic working, not a new bug |
| `/reliquary pack` | one line: mode, byte size, url, sha1 |
| `/reliquary pack <player>` | pack is re-offered to that player |
| Change `resource-pack.embedded.port`, `/reliquary reload` | new port serves, old port refuses connections |
| `/reliquary reload` twice in a row | no `BindException`, still serving |
| `/stop` | port 8123 stops listening (the plugin releases it) |
| `resource-pack.url` set to an https zip | that url is used instead; the embedded server does not start |
| Host that only exposes the game port | set `public-host` to the name players connect to, or use `resource-pack.url` |

Known-unverified: this code has **never been started**, so treat every row above as untested until
you run it. The HTTP layer uses only `com.sun.net.httpserver` from JDK 25 (`GET` only, one in-memory
byte array, no file access).

## 2c. Particles, sounds and controls (0.4.0)

| Step | Expected |
|---|---|
| Right-click with the hammer in the air | spark + crit swirl in hand, throw sound, hammer flies with an ELECTRIC_SPARK trail |
| Watch the throw from another player's client | trail and the flying model are both visible (the trail is a real particle, not a packet) |
| Sneak + right-click | ENCHANT swirl around you, beacon sound, then the telegraph: rotating spark ring on the ground plus an END_ROD ring tightening above it, and a faint column |
| Walk into a Stormcall telegraph | you take damage and Slowness - the ring is the warning, not decoration |
| Third melee hit | lightning effect plus a spark/enchanted-hit ring around the victim |
| `effects.particles: false` + `/reliquary reload` | all of the above becomes silent on the particle side; damage numbers do not change |
| `effects.trail-particles: 0` | no trail, everything else normal |
| `effects.sounds: false` | no ability sounds |
| `/reliquary controls` | three lines naming left-click, right-click, sneak + right-click |

## 2d. The other seven abilities (0.5.0)

Each row is a separate button and a separate code path. `E` = expected.

| Step | E |
|---|---|
| F (skyward) | you fly for 6 s, then flight is removed; `/stop` mid-flight must not leave you flying |
| F, then quit and rejoin | no flight on rejoin |
| F while in creative | flight is *not* revoked when the 6 s end (creative keeps its own flight) |
| Sneak + F (dash) | you shoot forward ~1.6 blocks/tick with sparks; mob damage during the first 0.4 s is cancelled |
| Q (ward) | action bar reports −65%; incoming hits deal ~35%; sneaking + Q arcs lightning to up to 3 mobs |
| Q while the hammer is in the **off-hand** | the drop is *not* intercepted (off-hand drops stay vanilla) |
| Right-click to drop the hammer | nothing happens while `use-drop-key: true`; drag it out of the inventory to give it away |
| Sneak + left-click a mob (slam) | shockwave: nearby mobs take 5 and get knocked back, the victim is skipped |
| Sprint + right-click (leap) | you sail forward; falling after it does no damage for 4 s |
| Sneak while falling (dive) | you accelerate down, then explode on landing: 7 dmg in 4 blocks |
| Sneak while *rising* (jump) | no dive (the guard requires a real fall) |
| Dive, then land in water | no explosion damage, task cancels |
| Spam every button with no permission | each one refuses with an action bar line, nothing throws |
| `effects.particles: false` | all of the above still work, silently |
| Disable one ability in config, `/reliquary reload` | that button does nothing, the others still work |

Known gap: this is the least-tested area of the plugin. The flight, dive and dash paths change
player state, so test them on a throwaway account first.

## 2e. Bounties

| Test | Expected |
|---|---|
| `/bounty` with no contracts | "No open bounties" and the usage hint |
| `/bounty place <online player> 10` with 12 levels | 10 levels leave the poster instantly (`2` left), the target appears on `/bounty`, everyone sees one broadcast line |
| `/bounty place <yourself> 10` | refused: "cannot put a bounty on yourself" |
| `/bounty place <player> 2` (below `min-levels`) | refused, message names the allowed range |
| `/bounty place <player> 1000` | refused, same message - no levels are taken |
| `/bounty place <player> 10` with 5 levels | refused: "you need 10 levels, you have 5" |
| Repeat `/bounty place` twice inside `cooldown-seconds` | second refused with the remaining wait |
| Post a 4th bounty with `max-active-per-placer: 3` | refused |
| Kill the target as a player | killer gains exactly the total of all contracts on that player, contracts disappear from `/bounty`, one broadcast |
| Kill the target as the poster | payout to yourself, no loop, board clears |
| Target dies to a mob / falls | contracts stay open |
| Kill the target while holding Mjölnir | same payout, message says "claimed with Mjölnir", lightning effect plays |
| `bounties.broadcast: false`, then place + claim | only the poster/killer/victim see the messages |
| `/bounty info <player>` | total, each contract with its poster and "expires in ..." |
| `/bounty mine` | your open contracts with 8-character ids |
| `/bounty cancel <id>` as a non-op | refused |
| `/bounty cancel <id>` as op | contract removed, no refund, gone from the board |
| `expiry-seconds: 5`, wait 70s | contract expires on the next sweep; the placer is **not** refunded (`refund-on-expiry: false`) |
| `refund-on-expiry: true` and the placer online | levels returned with a message |
| Restart the server with open contracts | board is intact (check `plugins/Reliquary/bounties.yml`) |
| `/reliquary reload` | board unchanged, config knobs re-read |
| `reliquary.bounty.exempt` on a player, then place on them | refused |
| Hand-edit a broken entry into `bounties.yml` and restart | warning names how many entries were skipped, the rest load |

## 2i. Pack delivery (do this before judging any visual)

| Test | Expected |
|---|---|
| Fresh install on the managed host, join | `/reliquary doctor` reports **pack mode: external url**, the `/releases/download/pack/...` url, and `url probe: reachable: HTTP 200/302` |
| Open that url in a browser | it downloads `Reliquary-ResourcePack.zip` |
| Join with the pack | `pack status per player` shows `successfully_loaded` |
| Item in hand | the 3D hammer, textured - not a black/missing model |
| Decline the pack prompt | status shows `declined`, item is a vanilla mace-looking item, no crash, gameplay unaffected |
| Point `resource-pack.url` at a dead link and `/reliquary reload` | doctor's probe reports the HTTP code / unreachable, and players show `failed_download` |
| Rename the model id in config to something not in the pack, reload, doctor | "MISSING assets/reliquary/items/....json" - the config/pack mismatch is named explicitly |
| Self-hosted box: clear `url`, `embedded.enabled: true`, set `public-host` | doctor reports **built-in server** with the right url and sha1 |
| `/reliquary doctor` with 3 players online | one status line per player, no blocking (the probe is async and the server keeps ticking) |

## 2l. The ability wheel (0.15.0)

| Test | Expected |
|---|---|
| Hold Mjolnir, sneak, press 1 | an action bar line names the ability, it fires, and **the held slot does not change** |
| Press 1 without sneaking | normal hotbar switch, nothing casts |
| Sneak + 1 with a plain diamond sword in hand | normal hotbar switch — the wheel only arms for Reliquary items |
| `/reliquary wheel` | nine abilities with kind, damage, radius and cooldown for page 1 |
| `/reliquary page next` then sneak + 1 | a *different* ability fires (page 2 = ember) |
| `/reliquary page 7` | six abilities (one per school), slots 7-9 empty |
| Sneak + 7 on page 7 | "Page 7 slot 7 is empty", nothing casts, slot unchanged |
| `/reliquary cast storm_skyfall` | same ability, no key needed |
| Cast anything twice quickly | cooldown message naming the ability and the seconds left |
| Two players on different pages, both sneak + 1 | each casts from their own page |
| All 60 ids from `abilities.yml` | each casts exactly one distinct effect (script: `/reliquary cast <id>` for all 60) |
| Revoke `reliquary.ability.storm_skyfall`, sneak + 1 | "You lack reliquary.ability.storm_skyfall" |
| Revoke `reliquary.wheel` but grant one ability | that one ability still casts by `/reliquary cast` |
| `/reliquary reload` with an edited `abilities.yml` | new numbers apply; a duplicated bind is reported with both ids and the second is skipped |
| Disable the plugin mid-`vortex` | field stops, no console errors |

## 2k. Ultimates (0.14.0)

| Test | Expected |
|---|---|
| Sprint + F with Mjolnir in hand | **Ragnarök**: your own screen goes to midnight + rain, thunderclaps, six hammers orbit you, enemies within 18 blocks get struck twice a second, a red bar counts 12 s down |
| Watch another player cast Ragnarök | **your** sky does not change — the storm sky is per-player |
| Let Ragnarök end, or `/reload`, or log out mid-storm | sky and time are back to normal; no displays left behind (`/kill @e[type=item_display]` returns nothing of ours) |
| Look up during Ragnarök | the orbiting hammers move smoothly (client interpolation), not teleporting |
| Sneak + Sprint + F | **Avatar**: two shard "wings" appear behind the shoulders and sweep, flight is granted, nearby mobs take aura damage every 0.5 s |
| Fly out of range during Avatar | aura stops hitting; flight is still taken back when the timer ends |
| Sprint + Q looking at a block | **Meteor**: a hammer grows as it falls from 40 blocks, fire/spark trail, thunder rising; impact damages in 6 blocks and leaves a crater ring |
| Sprint + Q looking at the sky | the meteor lands along your look vector instead of failing |
| Press F with no hammer in hand, hammer on the ground 10 blocks away | the hammer lifts off and arcs into your hand through a lightning trail; the ground item is gone |
| Press F while the hammer is mid-throw | the throw ends early, the disarm clears, the hammer is in hand |
| Press F with another player's hammer on the ground beyond `summon.range` | nothing happens, no theft, no error |
| Press F repeatedly | cooldown message, no duplicate items (inventory count stays 1) |
| `/reliquary abilities` | 14 entries, all four ultimates with their numbers and cooldowns |
| Grant only `reliquary.item.mjolnir.ragnarok` | Ragnarök works, the other three refuse with the permission named |
| Cast any ultimate in a `disabled-worlds` world | refused |
| Disable the plugin mid-Ragnarök | sky restored, displays removed, no console errors |

## 2j. The sixty-item set (0.12.0)

| Test | Expected |
|---|---|
| Start with the shipped jar | console logs `Custom item set: 60 item(s) loaded from items.yml`, and `plugins/Reliquary/items.yml` exists |
| `/reliquary info` | `Items (61): mjolnir, sword_storm, sword_ember, ...` - the hammer plus sixty |
| `/reliquary give <you> sword_storm` | a sabre in hand with the **storm** palette: blue-grey blade, cyan trim, cyan gem, dark navy grip |
| Same for `sword_frost` / `greataxe_ember` / `orb_gilded` | visibly different **materials**, not one blade in four tints: ice-blue with white trim, molten orange, gold |
| Every one of the sixty in hand, one after another | 60 **distinct silhouettes**, none rendering as a missing model or a flat vanilla item. Compare the six swords side by side: storm forked, ember jagged, void hooked, verdant leafed, frost faceted, gilded crowned |
| The six bows in a row | all six read as bows, not as ladders: two limb clusters per bow, string meeting both tips |
| The six shields in a row | storm split into strips, ember plated with rim spikes, void cracked into two halves, verdant stepped leaf plates, frost faceted, gilded framed with a boss |
| Guess which aspect an item is from its shape alone, with the colour ignored | doable for every one — if not, the motif needs work, not the palette |
| Right-click with each of the five behaviours (`bolt`, `burst`, `rush`, `leech`, `zone`) | bolt hits/chains what you look at; burst novas around you; rush launches you and damages on the way; leech hits and heals you; zone leaves a field that pulses three times |
| Cast, then check the action bar | `Bolt in 3.9s` counting down; casting again before it ends does nothing |
| Relog mid-cooldown | cooldown is still there (it is stored on the item stack, not in memory) |
| Hit a mob with a set item | melee damage includes the item's `damage-bonus`, and Storm Marks accrue exactly as with the hammer |
| Hit a mob with a set item's ability | floating damage number appears (same `StormDamage` path as the hammer) |
| Give a player **no** `reliquary.item.*` | right-click does nothing and the action bar names the missing permission |
| Grant `reliquary.item.set` only | every set item casts, the hammer still needs `reliquary.item.mjolnir` |
| Disable the world in `disabled-worlds`, right-click | "Abilities are disabled in this world", no damage |
| Cast in a `disabled-worlds` world, then walk out mid-zone | the lingering field stops pulsing in the disabled world |
| Edit `damage: 6.0` to `3.0` for `sword_storm`, `/reliquary reload`, cast | 3.0 damage; no restart needed |
| Break a row in `items.yml` (unknown material, bad ability name) and reload | a warning naming the item id, the other rows still load, nothing crashes |
| Cast an ability, then `/reload` (server) or disable the plugin | no `Task ... generated an exception` in console; zone tasks are cancelled |
| Spam right-click with a `zone` item for a minute | no runaway tasks; at most one field per player at a time |
| Drop a set item and pick it up | still works (identity is the `reliquary:id` PDC tag, not the display name) |
| Rename a set item in an anvil, then cast | still casts - the tag survives renaming |
| Forge the tag onto a random diamond sword (`/data` or NBT editor) | it casts only if the id exists in `items.yml`; no crash, no free ability |

## 2h. Display-entity effects (ghost hammers, damage numbers, VFX)

| Test | Expected |
|---|---|
| Hold Mjolnir, hit a mob once | **one** ghost hammer appears and starts orbiting you; two after two hits |
| Watch the orbit | smooth rotation, not stuttering teleports (that is `teleport_duration` doing its job) |
| Charge a mark to release | the ghosts speed up and a dust ring appears around you |
| Release the charge | the ghost hammers disappear the same tick the charge is spent |
| Swap to another item while ghosts are out | they vanish immediately, no floating hammer left behind |
| Walk into a dark cave with ghosts up | they are still clearly visible (brightness override) - if they are black, the fullbright call was removed |
| Ride a minecart / log out | no orphans after relog; check with `/reliquary debug` (ghost count) |
| Hit anything with the hammer | a number floats up over the target and fades within a second |
| Hit a marked target | the number is white and shows `x2`/`x3` |
| Slam into a group of 10 mobs | numbers appear for each, and **never more than 48 on screen at once** |
| `effects.damage-numbers: false` | no numbers, everything else unchanged |
| `effects.fx-density: 0.4` | helixes/tori are visibly sparser, no missing effects |
| Throw the hammer at a mob | shard particles use the hammer's own texture, not generic grey |
| `/reload` with ghosts alive | all displays removed (check F3 entity count before/after) |
| Kill the plugin / stop the server with effects live | nothing left in the world on restart (displays are non-persistent) |

## 2g. Storm Marks and the HUD

| Test | Expected |
|---|---|
| Hit a mob once with Mjolnir | one spark appears above it; a second ring spark appears on the second hit, a third on the third |
| Hit it a 4th and 5th time | the ring stays at 3 sparks (cap) and the mark duration refreshes |
| Compare damage on hit 1 vs hit 3 | the third hit is clearly bigger (+16% at 2 stacks before it lands) |
| Wait `duration-ms` | the ring disappears and the damage bonus is gone |
| Kill a marked mob with 3 other mobs nearby | an arc jumps to each, they take damage, the killer's action bar says the mark discharged and Stormcharge went up |
| Kill 3 marked mobs with the same discharge | no infinite cascade - discharge damage never applies new marks |
| Kill a marked mob with a non-player (fall, lava, another mob) | no discharge, no charge |
| Kill a marked mob in a `disabled-worlds` world | no discharge |
| Stand in a group with Chain Lightning, mark one mob | the chain hits the marked mob first even if another is nearer |
| `storm-marks.enabled: false` | no marks, no rings, no discharge; hammer damage unchanged |
| `storm-marks.damage-per-stack: 0.02` and 3 stacks | the bonus is small but still applied |
| Hold the hammer | the HUD bar appears with Stormcharge and five inputs |
| Use an ability | that input flips to a red countdown, then back to a green tick |
| Swap to another item | the bar disappears immediately |
| Quit with the bar up and rejoin | no stale bar |
| `/reload` (or plugin restart) with the bar up | the bar is removed, not left on screen |
| `effects.hud: false` | no bar, everything else unchanged |
| `/reliquary debug` with a marked mob nearby | prints `marks: 1 | ZOMBIE x2 (...ms)` |

## 2f. Charged aura and the model

| Test | Expected |
|---|---|
| Hit a mob once with Mjolnir, then stand still | faint sparks crawl over the hammer at hand height |
| Build the charge up | sparks get denser; the last hit before release flares with a low rumble |
| Wait for `decay-ms` to pass | the aura stops (the charge is gone, not merely hidden) |
| `effects.particles: false` | no aura at all |
| `effects.charged-aura: false` | no aura, everything else unchanged |
| `python3 tools/verify_glb_source.py` | "the shipped 3D model is the supplied hammer, uniformly scaled" |
| Swap in a hand-redrawn `mjolnir_3d.json` (move one element 2 units) and run the verifier | fails with "not a uniform scale of the GLB" |

## 3. Worthiness

| Step | Expected |
|---|---|
| Second account / second player tries to pick it up off the ground | "Mjölnir refuses you.", item stays on the ground |
| Owner dies with the hammer | drops normally, "unclaimed for 60s" message to the owner |
| Non-owner tries during the 60 s window | still refused |
| Non-owner tries after 60 s | picks it up, server-wide broadcast "Mjölnir has chosen …", they become owner |
| Owner tries to pick up their own dropped hammer | allowed immediately |

## 4. Stormcharge (passive)

Hit a mob three times with the item. Expected after the third hit:

- action bar counts `Stormcharge 1/3`, `2/3`
- third hit calls a **visual** lightning bolt on the victim
- everything within 2 blocks takes 2 damage (the attacker does not)
- **no fire** anywhere
- charges reset to 0

Then: wait 9 s without hitting, hit once → counter restarts at `1/3` (decay works).

Throw the hammer at a mob → the throw damage must **not** add a charge (this is the
`AbilityGuard` doing its job).

## 5. Hammer Throw

| Step | Expected |
|---|---|
| Right-click air | hammer flies out, spinning, up to 20 blocks |
| Hit a mob on the way | 6 damage, knocked back, hammer returns to your hand |
| Throw into a wall | returns early |
| Right-click again immediately | "Disarmed for 2.9s" (grey action bar), no throw |
| Sneak + right-click during the disarm window | Stormcall also refused |
| After 7 s | throw available again |

## 6. Stormcall

| Step | Expected |
|---|---|
| Sneak + right-click at open ground | ring of electric sparks at the target for 1 s, then bolt, 3 dmg to players / 5 to mobs inside 3 blocks, Slowness II 1 s on players |
| Same, standing under a roof / in a cave | "The storm needs open sky." and **no cooldown consumed** |
| Target yourself | you take no damage |
| Cast twice quickly | second one shows "Stormcall: 19.x s" |

## 7. Exploit checks (the important ones)

| Attack | Expected |
|---|---|
| Rename a vanilla mace to "Mjölnir" in an anvil | completely inert — no abilities, no glow, no 3D model |
| Right-click once, check cooldown | only **one** cooldown is started (the double-fire bug) |
| Right-click while holding a chest | chest does not open, ability fires once |
| Relog during cooldown | cooldown **persists** (it is stored on the item) |
| Drop + pick up your own hammer during cooldown | still on cooldown |
| Give yourself a second Mjölnir via `/reliquary give` | each copy has its own cooldown — decide whether that is acceptable for your SMP |
| Throw the hammer then quit | no orphaned `item_display` entity left behind |
| `/reliquary reload` while a hammer is mid-flight | no exception in console |
| `/stop` with a hammer mid-flight | no exception, entity cleaned up |

## 8. Commands and permissions

| Command | Expected |
|---|---|
| `/reliquary` | help text |
| `/reliquary info` | plugin version, item list, disabled worlds |
| `/reliquary give NotAPlayer mjolnir` | "No online player named …" |
| `/reliquary give <you> nonexistent` | "Unknown item 'nonexistent'. Known: mjolnir" |
| `/reliquary reload` | "Reliquary reloaded." |
| `/reliquary debug` holding the hammer | `Held: type=MACE id=mjolnir owner=<uuid> charges=0 cd_throw=…` |
| As a non-op: `/reliquary give …` | "You do not have permission." |

## 9. What is verified in the repo vs. not

**Machine-checked here (no game):**

- `python3 tools/validate_plugin.py` — plugin.yml/config.yml valid, every permission used in code
  is declared, every config path read exists, only JDK/Paper/Adventure/project imports, no
  `System.out`, no empty catch blocks, package layout matches directories.
- every `.java` file parses with a Java parser (syntax only, **not** type checking).
- `python3 tools/validate_resourcepack.py` — pack format fields, item definitions, model
  references, textures, uv ranges: 0 errors.
- `python3 tools/preview_item_model.py` — the generated 3D model re-renders as the same hammer
  through an independent renderer.

**Never verified (needs your server):** compilation against `paper-api`, every runtime behaviour in
sections 2–8, GUI/action-bar rendering, the 3D model's in-game face orientation, performance under
load.

## 10. Reporting

Paste: the `gradlew build` output, the first 40 lines of the server log after `/reload`, a
screenshot of the item in hand and in the inventory, and `/reliquary debug` while holding it.
That is enough to fix almost anything in one pass.
