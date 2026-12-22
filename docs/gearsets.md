# GearSets

Embedded full-armor set bonus module wired into `CustomEnchantments` (`GearSetsModule`). Uses `sets.yml` and preserves the legacy `gearsets` PDC namespace.

## Wiring & Legacy Migration

- Enabled in `CustomEnchantments.java` (`onEnable`) after `DurabilityModule` and immediately **before** `DamageFinalizerListener` so GearSets' damage lanes run last at `HIGHEST` among WongFactionsGear listeners.
- `LegacyMigration` runs only when the plugin data directory is absent or empty, copying `GearSets/sets.yml` → `sets.yml` if the destination does not exist (legacy files are kept).

## Configuration (`sets.yml`)

- **Set IDs:** Normalized to lowercase; must match `[a-z0-9_-]{1,32}`. `name` defaults to the ID.
- **Pieces:** Must define **all four** armor slots (`head`, `chest`, `legs`, `feet` — aliases supported in `SetConfig`) with slot-appropriate materials. There is no configurable required-piece count, no crystal piece support, and no configurable per-piece attributes. Optional **set weapons** are a separate, per-set `weapons` mapping (see [Set Weapons](#set-weapons)); they are never counted as set pieces.

### Effects & Bounds

| Key | Default | Valid Range / Notes |
| --- | --- | --- |
| `damage-dealt` | `0` | Finite `>= 0` (% PvP outgoing bonus). |
| `damage-taken` | `0` | `[0, 100]` (% incoming reduction). |
| `knockback` | `0` | `[0, 100]` (% knockback reduction). |
| `mob-damage-dealt` | `0` | Finite `>= 0` (% outgoing bonus vs `Mob`). |
| `mob-xp-multiplier` | `1` | `[0, 10]` (credited kill XP multiplier). |
| `mob-drops-multiplier` | `1` | `[1, 10]` (extra common drops multiplier). |
| `bow-damage-dealt` | `0` | Finite `>= 0` (% bonus for arrows shot from a `BOW`; stacks additively with PvP or mob dealt %). |
| `potion-effects` | `[]` | List of `TYPE[:level]` (default level `1`, valid `1–256`; invalid entries skipped). |

### Display

- `display.color` — required hex color.
- `particles.enabled` (`true`), `particles.type` (`DUST`, unknown falls back to `DUST`), `particles.count` (`8`, clamped `[0, 200]`), `particles.interval-ticks` (`10`, clamped `[10, 1200]`).
- `leather-tint` (`false`), `item-name-color` (`true`).
- Scoreboard glow is intentionally absent.

### Bundled Sets (`sets.yml`)

All bundled sets use four leather armor pieces with `DUST` particles (count `8`, interval `10`), `leather-tint: true`, `item-name-color: true`, and `knockback: 0`:

| Set | Color | Effects |
| --- | --- | --- |
| **Yeti** | `#9BE7FF` | `+15%` PvP dealt, `-7.5%` taken |
| **Phantom** | `#FF4E6A` | `+25%` PvP dealt, Speed IV |
| **Yijki** | `#FFCC33` | `-20%` taken |
| **Traveller** | `#8A6BFF` | `+35%` PvP dealt |
| **Grinder** | `#F07824` | `+25%` mob dealt, `2×` mob XP, `2×` mob drops |
| **Ranger** | `#4E9B40` | `-5%` taken, `+40%` bow dealt, Speed IV |

## Set Weapons

Set weapons are an optional framework layered on top of a set. **No weapons ship bundled:** the default `sets.yml` declares none and carries only a commented-out example at the bottom of the file; operators add their own.

### Rules

- **Armor bonuses never need a weapon.** The set's armor `effects` apply whenever the four-piece set is worn, regardless of what is held.
- **Weapon bonuses require the full matching armor set.** A weapon is active only while all four armor slots form a complete set (same `SetDetector`/`setFor` check as armor effects), the item's `gearsets:set` tag equals that active set's ID, its `gearsets:weapon` tag names one of that set's weapons, and the item's material equals the weapon's configured `material`. A weapon of another set, a wrong material, an unknown ID, or missing armor makes it inert (it is then an ordinary item).
- **Vanilla weapon attributes are preserved.** Issued weapons (`ItemFactory.createWeapon`) keep their vanilla attack damage/speed and durability; only the name, lore and PDC tags are added.
- **Held in main hand / fired from a bow.** Melee (`ENTITY_ATTACK`, `ENTITY_SWEEP_ATTACK`) uses the attacker's main hand. For arrows shot by a player, the firing item recorded on the arrow (`AbstractArrow#getWeapon`) is used. Other damage causes (thorns, explosions, etc.) resolve no weapon.

### Config Schema (`sets.yml`, under a set)

```yaml
weapons:
  <weapon-id>:
    material: DIAMOND_SWORD     # required
    name: Frostbrand            # optional
    effects:                    # optional; every key optional
      damage-dealt: 10.0
      mob-damage-dealt: 5.0
      damage-taken: 0.0
      potion-effects: ["SPEED:1"]
      enchantments: ["Ice Aspect:2"]
      suppress-victim-enchants: ["Valor"]
      ignore-reduction: 15.0
```

| Key | Default | Valid Range / Notes |
| --- | --- | --- |
| `weapons` | absent (no weapons) | Mapping of weapon ID → definition. A non-mapping value rejects the whole set. |
| weapon ID | — | Lowercased; must match `[a-z0-9_-]{1,32}`; unique within the set (case-insensitive); **reserved:** `all`, `full`, `head`, `chest`, `legs`, `feet`, `helmet`, `chestplate`, `leggings`, `boots`. Declaration order is kept. |
| `material` | required | Must resolve to a real item (`AIR`/non-items rejected). |
| `name` | `<set name> <weapon id>` | Display name (bold, set colour if `display.item-name-color`, otherwise white). |
| `effects.damage-dealt` | `0` | Finite `>= 0` (% PvP outgoing). |
| `effects.mob-damage-dealt` | `0` | Finite `>= 0` (% outgoing vs `Mob`). |
| `effects.damage-taken` | `0` | `[0, 100]` (% incoming reduction while held). |
| `effects.potion-effects` | `[]` | `TYPE[:level]`, same parsing as set `potion-effects` (level `1–256`; invalid entries skipped with a warning). |
| `effects.enchantments` | `[]` | List of `NAME:level`; level a whole number `>= 1`; no duplicates (after normalization); a bad entry rejects the set. |
| `effects.suppress-victim-enchants` | `[]` | List of non-blank enchantment names. |
| `effects.ignore-reduction` | `0` | `[0, 100]` (% of the victim's damage reduction ignored). |

Validation failures (bad ID, reserved ID, duplicate, missing/invalid material, out-of-range value, malformed list) throw during parse, so **only the set declaring the bad weapon is skipped** (logged); other sets still load. Enchantment names are normalized (trimmed, lowercased, whitespace/underscore runs → `_`) but are **not checked against the enchantment registry at load time**; names that do not resolve (or are inactive) are silently ignored when a hit is evaluated. Use the registered CE name (e.g. `Ice Aspect`, `Lifesteal`).

### PDC Tags

`ItemFactory.createWeapon` writes two String tags: `gearsets:set` (set ID, the same key armor uses) and `gearsets:weapon` (weapon ID). Matching lowercases/trims the weapon tag. Lore is a snapshot from issue time (`<Set> Weapon Bonus`, "Requires full `<Set>` armor set:", then non-neutral effects; an effect-free weapon gets no lore). Edits to a weapon's effects after a `/gs reload` take effect live (effects are read from config by ID), but lore and material mismatches are **not** rewritten on existing items.

### Held-Weapon Potions

While a weapon is active in the main hand, its `potion-effects` are pulsed together with the set's armor potions (same 40-tick refresh / 120-tick duration, never overriding an equal or stronger external effect). If armor and weapon grant the same type, the highest amplifier wins. The held weapon is re-evaluated on `PlayerItemHeldEvent`, `PlayerSwapHandItemsEvent` (both `MONITOR`, `ignoreCancelled`, evaluated against the incoming main-hand item), equipment changes, and the 10-tick tick. Swapping away stops refreshing the pulse; it expires naturally.

### Enchantments: Normal vs Set-Gated

- **Normal CE enchants always work.** Enchantments stored on the item (books, etc.) behave exactly as on any item, whether or not the set is complete.
- **Set-gated built-in enchants:** `effects.enchantments` are *virtual* enchants supplied through `WeaponEnchantProvider`, which `GearSetsModule.enable` registers on `EnchantmentBookSettings` (and clears on disable). They are never written to the item and exist only for the holder/firer while the weapon is active (full armor set + matching weapon). Names resolve case-insensitively with `_` read as space; unknown/inactive/non-positive entries are skipped. When the item already stores the same enchant, the **higher level wins** (max-merge). The provider is guarded by `Bukkit.isOwnedByCurrentRegion(holder)`. Virtual enchants only affect combat/hit listeners (melee, bow, trident, kill-aura, mcMMO XP); **REFORGED** (`ToolEnchantments`) and **HELLFORGED** (`ArmorProcessor`) deliberately do not see them.

### `suppress-victim-enchants` and `ignore-reduction`

Both are PvP-only (the victim must be a `Player` hit by a different `Player`, directly or via projectile) and are installed by `onDamagePrepare` through `HitOverrides.begin`, scoped to that one damage event on its region thread:

- **`suppress-victim-enchants`:** the named CE enchants do not trigger **on the victim** (armor/worn-enchant lanes and event-active checks) for that hit only. Names match with case/underscore/space-insensitivity. Nested hits spawned during the event are isolated by CE (`HitOverrides.isolateNested` at `LOWEST`) and the frame is cleared at `MONITOR` (`HitOverrides.finish`), including on cancellation.
- **`ignore-reduction`:** reduces the victim's reduction by that percentage in two places: CE `DamageModifierListener` scales its combined class (Heavy/Armored/Tank) + Valor reduction (after the cap) by `1 - ignore/100`, and GearSets scales the victim's effective `damage-taken` the same way (`DamageMath.effectiveTaken`). Vanilla armor/enchantments are unaffected.

### Damage Contributions

Inside `onDamage` (below), a matched attacker weapon adds its `damage-dealt` (PvP) or `mob-damage-dealt` (vs `Mob`) **additively** to the armor set's dealt percent (and the bow bonus, if applicable) before the single dealt multiplier. A matched weapon the *victim* holds adds its `damage-taken` to the victim's set `damage-taken` (sum clamped to `[0, 100]`) for all entity hits, including mob and self hits.

## Hard-Coded Item Stats & PDC Tags (`ItemFactory`)

Issued pieces receive fixed attributes and max durability regardless of configured material (explicit modifiers replace the item's default modifiers):

| Slot | Armor | Armor Toughness | Knockback Resistance | Max Durability |
| --- | --- | --- | --- | --- |
| `head` | `4` | `4` | `0.15` | `480` |
| `chest` | `9` | `4` | `0.15` | `680` |
| `legs` | `7` | `4` | `0.15` | `640` |
| `feet` | `4` | `4` | `0.15` | `560` |

- **PDC tags:** `gearsets:set` (String set ID) and `gearsets:piece` (String lowercase slot name) on armor; set weapons carry `gearsets:set` plus `gearsets:weapon` (String weapon ID) instead of `gearsets:piece`.
- Lore reflects configured bonuses at issuance; `/gearsets reload` does **not** rewrite lore or stats on existing items.
- Each piece uses per-slot attribute modifier keys. Pieces issued before this change keep the old shared keys, which can collide when several legacy pieces are worn together; reissue them to get the corrected modifiers. Set activation does not depend on modifier keys, so legacy pieces still activate the set.

## Activation, Potion Pulses & Aura (`GearSetsService`)

- **Detection (`SetDetector`):** All four worn armor slots must carry the same non-blank loaded `gearsets:set` ID, their matching `gearsets:piece` slot tag, and that slot's configured material.
- **State lifecycle:** Cached activation state updates on armor/equipment change, 1 tick after join/respawn, clears on death/quit, and rechecks every **10 ticks** for online living players. Cached state drives potion pulses and foot-level particle auras.
- **Potions (`PotionPulse`):** Applied immediately on activation and refreshed every **40 ticks** with a **120-tick** duration. Equal or stronger external effects are never overwritten; weaker ones may be replaced. On unequip, pulses expire naturally rather than being stripped.
- **Combat detection:** Reads worn equipment directly on hit rather than relying on the cached state.

## Combat, Knockback & Mob Rewards (`GearSetsListeners`)

### Damage Pipeline Integration

Placement is three-stage (`ignoreCancelled = true` on the first two, skipping bleed ticks and CE-ignored events/UUIDs):

1. **`LOWEST` — `onDamagePrepare`:** for a PvP hit (player attacker ≠ player victim, both owned by the current region) with a matched weapon that sets `suppress-victim-enchants` or `ignore-reduction`, installs `HitOverrides` **before** CE's damage listeners run.
2. **`HIGHEST` — `onDamage`:** registered after all CustomEnchantments damage listeners and right before `DamageFinalizerListener`; applies the multiplicative lanes below.
3. **`MONITOR`:** `onItemHeld` / `onSwapHands` refresh the cached held-weapon state (no damage work); CE's `MONITOR` handler clears the `HitOverrides` frame.

`onDamage` feeds `HitAccumulator` two separate multiplicative lanes, then clamps non-negative:

1. **Dealt lane:** `1 + dealtPercent / 100`
   - PvP (`Player` attacker vs `Player` victim, non-self): `damage-dealt` (+ `bow-damage-dealt` if arrow fired from a `BOW`) (+ matched weapon `damage-dealt`).
   - PvE (`Player` attacker vs `Mob`): `mob-damage-dealt` (+ `bow-damage-dealt` if arrow fired from a `BOW`) (+ matched weapon `mob-damage-dealt`).
   - Does **not** apply to self-hits.
2. **Taken lane:** `max(0, 1 - takenPercent / 100)` where `takenPercent` = set `damage-taken` + victim's matched held weapon `damage-taken` (clamped `[0, 100]`), then reduced by the attacker weapon's `ignore-reduction` (PvP only).
   - Applies to player, mob, and self entity hits.
   - Stays a **separate multiplicative factor** — never merged into CE's 80pp additive incoming reduction cap.
3. **Clamp:** `HitAccumulator.clampNonNegative(event)` (preserves `DamageMath.adjust`'s `max(0, ...)` floor).

**Important notes:**
- Because GearSets runs last among WongFactionsGear listeners, its multipliers scale all earlier CE flat bonuses. (Other external plugins at `HIGHEST` can still run before or after it depending on load order.)
- Unlike CE combat listeners, `GearSetsListeners` does **not** check `support.isFriendly`.

### Knockback & Mob Rewards

- **Knockback:** Scales velocity by `max(0, 1 - knockback / 100)`.
- **Mob Rewards (`MobRewards`):** On credited player kills, multiplies dropped XP (rounded) and adds rounded extra plain drops from an allowlist of common mob drops (capped at **64** extras per original drop entry; original drops kept).
- **Folia:** Rewards are skipped when the death is processed on a thread that does not own the killer's region.
- **Spawner mobs:** There is no spawn-origin check; XP and drop bonuses apply to any credited kill, including spawner mobs.

## Commands, Permissions & Reload

Command: `/gearsets` (alias `/gs`). Admin permission: `gearsets.admin` (default: OP).

| Command | Permission | Behavior |
| --- | --- | --- |
| `/gs` / `/gs info [set]` | Open | Shows set bonuses and, per set, each weapon (`Weapon: <name> (<id>)` plus its bonus lines). |
| `/gs give <player> <set> [all\|full\|head\|chest\|legs\|feet\|weapon-id]` | `gearsets.admin` | Gives items to an online player (drops overflow at their feet). Default and `all` = the four armor pieces only; `full` = armor **plus every configured weapon**; a slot name/alias (`head`/`helmet`/`hat`, etc.) = that piece; any other value = that weapon ID (case-insensitive). Unknown values list the valid options. Tab-completion offers `full` and weapon IDs only for sets that have weapons. |
| `/gs list` | `gearsets.admin` | Lists loaded sets with their bonuses and weapons. |
| `/gs reload` | `gearsets.admin` | Reloads `sets.yml`, skipping invalid individual sets. Keeps previous config on file failure or if non-empty input yields no valid sets (explicitly empty `sets` is allowed). Rebuilds online activation state and preserves potion tracking for unchanged set IDs. |
| `/gs debug` | `gearsets.admin` (player) | Shows the tags on each worn piece, the active set read from live gear (`service.setFor`, not the cached active map), and the main-hand weapon: `Active weapon: <id> (<name>)` or `none (<reason>)` — e.g. empty hand, no weapon tags, no full armor set, set has no weapons, belongs to another set, unknown weapon id, or material mismatch. |

## Folia Guarantees (Weapons)

- Weapon resolution, `HitOverrides` installation and the damage lanes only run for attackers/victims owned by the current region (`Bukkit.isOwnedByCurrentRegion`); otherwise that side is skipped rather than read cross-thread.
- The `WeaponEnchantProvider` returns no enchants unless the holder is owned by the calling region and the module is enabled.
- Held-weapon and potion state updates run on the player's own scheduler/region thread (event handlers, per-player ticker, `give` via the target's scheduler).
- `HitOverrides` frames are `ThreadLocal`, scoped to one event and cleared at `MONITOR`; nested hits are isolated.

## Code Extension Points

There is no external hook API; adding new set effects requires updating four internal touchpoints:

1. `dev/gearsets/config/GearSet.java` — add effect fields to the set record/model.
2. `dev/gearsets/config/SetConfig.java` — parse and validate the new YAML keys.
3. `dev/gearsets/listener/GearSetsListeners.java` and/or `service/GearSetsService.java` — apply the effect on events or the periodic tick.
4. `dev/gearsets/item/ItemFactory.java` — render the new bonus in generated piece lore.
