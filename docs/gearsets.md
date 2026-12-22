# GearSets

Embedded full-armor set bonus module wired into `CustomEnchantments` (`GearSetsModule`). Uses `sets.yml` and preserves the legacy `gearsets` PDC namespace.

## Wiring & Legacy Migration

- Enabled in `CustomEnchantments.java` (`onEnable`) after `DurabilityModule` and immediately **before** `DamageFinalizerListener` so GearSets' damage lanes run last at `HIGHEST` among WongFactionsGear listeners.
- `LegacyMigration` runs only when the plugin data directory is absent or empty, copying `GearSets/sets.yml` → `sets.yml` if the destination does not exist (legacy files are kept).

## Configuration (`sets.yml`)

- **Set IDs:** Normalized to lowercase; must match `[a-z0-9_-]{1,32}`. `name` defaults to the ID.
- **Pieces:** Must define **all four** armor slots (`head`, `chest`, `legs`, `feet` — aliases supported in `SetConfig`) with slot-appropriate materials. There is no configurable required-piece count, no crystal/weapon piece support, and no configurable per-piece attributes.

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

## Hard-Coded Item Stats & PDC Tags (`ItemFactory`)

Issued pieces receive fixed attributes and max durability regardless of configured material (explicit modifiers replace the item's default modifiers):

| Slot | Armor | Armor Toughness | Knockback Resistance | Max Durability |
| --- | --- | --- | --- | --- |
| `head` | `4` | `4` | `0.15` | `480` |
| `chest` | `9` | `4` | `0.15` | `680` |
| `legs` | `7` | `4` | `0.15` | `640` |
| `feet` | `4` | `4` | `0.15` | `560` |

- **PDC tags:** `gearsets:set` (String set ID) and `gearsets:piece` (String lowercase slot name).
- Lore reflects configured bonuses at issuance; `/gearsets reload` does **not** rewrite lore or stats on existing items.
- Each piece uses per-slot attribute modifier keys. Pieces issued before this change keep the old shared keys, which can collide when several legacy pieces are worn together; reissue them to get the corrected modifiers. Set activation does not depend on modifier keys, so legacy pieces still activate the set.

## Activation, Potion Pulses & Aura (`GearSetsService`)

- **Detection (`SetDetector`):** All four worn armor slots must carry the same non-blank loaded `gearsets:set` ID, their matching `gearsets:piece` slot tag, and that slot's configured material.
- **State lifecycle:** Cached activation state updates on armor/equipment change, 1 tick after join/respawn, clears on death/quit, and rechecks every **10 ticks** for online living players. Cached state drives potion pulses and foot-level particle auras.
- **Potions (`PotionPulse`):** Applied immediately on activation and refreshed every **40 ticks** with a **120-tick** duration. Equal or stronger external effects are never overwritten; weaker ones may be replaced. On unequip, pulses expire naturally rather than being stripped.
- **Combat detection:** Reads worn equipment directly on hit rather than relying on the cached state.

## Combat, Knockback & Mob Rewards (`GearSetsListeners`)

### Damage Pipeline Integration

Runs at **`HIGHEST`** (`ignoreCancelled = true`), registered after all CustomEnchantments damage listeners and right before `DamageFinalizerListener`. Feeds `HitAccumulator` two separate multiplicative lanes, then clamps non-negative:

1. **Dealt lane:** `1 + dealtPercent / 100`
   - PvP (`Player` attacker vs `Player` victim, non-self): `damage-dealt` (+ `bow-damage-dealt` if arrow fired from a `BOW`).
   - PvE (`Player` attacker vs `Mob`): `mob-damage-dealt` (+ `bow-damage-dealt` if arrow fired from a `BOW`).
   - Does **not** apply to self-hits.
2. **Taken lane:** `max(0, 1 - takenPercent / 100)`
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
| `/gs` / `/gs info [set]` | Open | Shows plugin/set info. |
| `/gs give <player> <set> [piece\|all]` | `gearsets.admin` | Gives pieces to an online player (drops overflow at their feet). |
| `/gs list` | `gearsets.admin` | Lists loaded sets. |
| `/gs reload` | `gearsets.admin` | Reloads `sets.yml`, skipping invalid individual sets. Keeps previous config on file failure or if non-empty input yields no valid sets (explicitly empty `sets` is allowed). Rebuilds online activation state and preserves potion tracking for unchanged set IDs. |
| `/gs debug` | `gearsets.admin` (player) | Shows the tags on each worn piece and the active set read from live gear (`service.setFor`), not the cached active map. |

## Code Extension Points

There is no external hook API; adding new set effects requires updating four internal touchpoints:

1. `dev/gearsets/config/GearSet.java` — add effect fields to the set record/model.
2. `dev/gearsets/config/SetConfig.java` — parse and validate the new YAML keys.
3. `dev/gearsets/listener/GearSetsListeners.java` and/or `service/GearSetsService.java` — apply the effect on events or the periodic tick.
4. `dev/gearsets/item/ItemFactory.java` — render the new bonus in generated piece lore.
