# DurabilityModifier

Embedded armor-durability scaling module wired into `CustomEnchantments` (`DurabilityModule`). Uses `durability.yml` and preserves the legacy `durabilitymodifier` PDC namespace.

## Wiring & Legacy Migration

- Enabled in `CustomEnchantments.java` (`onEnable`) independently of GearSets; failures are caught and logged.
- `LegacyMigration` runs only when the plugin data directory is absent or empty, copying `DurabilityModifier/config.yml` → `durability.yml` if the destination does not exist (legacy files are kept).

## Configuration (`durability.yml`)

| Key | Default | Notes |
| --- | --- | --- |
| `max-loss-per-hit` | `-1` | Global cap per armor piece per event. `< 0` disables cap (default: no cap); `0` prevents all wear. |
| `multiplier` | `0.15` | Global wear multiplier, clamped to `>= 0`. |
| `floor` | `1.0` | Minimum wear before final cap/rounding, clamped to `>= 0`. |
| `skip-chance` | `0.0` | Probability in `[0, 1]` to skip durability loss completely. |
| `skip-elytra` | `true` | Elytra is only eligible when `false`. |
| `rules` | `[]` | List of conditional modifier rules (see below). |

### Rules

Each rule requires a finite numeric `multiplier` (numeric strings are rejected) and **at least one** match condition:

- `material` — exact material match
- `lore-contains` — case-insensitive plain-text substring match on lore
- `name-contains` — case-insensitive plain-text substring match on the custom display name (requires one to be set; the default item name, such as GearSets piece names, is not matched)
- `custom-model-data` — exact integer match
- `max-loss` *(optional)* — integer cap; invalid optional caps are ignored, while invalid required fields skip the rule.

**Matching & composition:**

- Conditions within a single rule are **ANDed**.
- **All** matching rules multiply together (there is no specificity winner or rule priority).
- The item's PDC tag multiplier (if present) multiplies with all matching rules.
- The **smallest non-negative cap** across global `max-loss-per-hit`, item PDC `max_loss`, and all matching rules' `max-loss` wins.

### PDC Tags (`ItemTags`)

| Key | Type | Effect |
| --- | --- | --- |
| `durabilitymodifier:multiplier` | `DOUBLE` | Multiplies with global multiplier and all matching rules. |
| `durabilitymodifier:max_loss` | `INTEGER` | Participates in smallest non-negative cap selection. |

## Scope & Calculation (`ArmorDamageListener` + `DurabilityMath`)

Listens on `PlayerItemDamageEvent` at priority **`NORMAL`** (`ignoreCancelled = true`).

**Eligibility:**

- Skips creative/spectator players and non-positive damage (`d <= 0`).
- Matches armor types by checking `isSimilar` against the player's expected armor slot for that material (`armorSlot(type)` in `ArmorDamageListener`); does not verify item identity.
- Elytra is eligible only when `skip-elytra: false`; shields are always excluded.
- Each damaged armor piece is calculated independently (not a shared per-hit budget).

**Timed vulnerability:** When `activeVulnerability(player)` is present, the global multiplier is multiplied by `vuln.multiplierFactor()` and the cap is adjusted with `DurabilityMath.applyCapBonus(cap, vuln.capBonus())` before the formula below runs.

**Formula (`DurabilityMath`):**

1. Roll `skip-chance` independently. If triggered, durability loss becomes `0`.
2. Let `d` be incoming event wear (`d > 0`) and `c` be the smallest non-negative cap (if any):
   - If capped: `x = min(d, c)`, else `x = d`.
3. `x = x * max(0, globalMultiplier) * max(0, itemTagMultiplier * product(matchingRuleMultipliers))`
4. `x = max(x, max(0, floor))`
5. If capped: `x = min(x, c)`.
6. **Stochastic rounding:** returns `floor(x) + 1` with probability `x - floor(x)`, otherwise `floor(x)`. There is no fractional carry across hits.

## Interactions with Vanilla, CE & GearSets

- **Vanilla / Unbreaking / Mending:** Transforms the wear already supplied by `PlayerItemDamageEvent`; has no separate Unbreaking, anvil, repair, or Mending handler. CustomEnchantments' `Methods.wearArmor` delegates to `player.damageItemStack`, which invokes vanilla Unbreaking and this event.
- **CustomEnchantments (`Hardened`):** Runs later at **`HIGH`** on eligible worn armor and rolls each remaining wear point after DurabilityModifier's `NORMAL` pass, further reducing or cancelling the event.
- **GearSets:** No special-case coupling. Rules can match GearSets items by material/lore, and `durabilitymodifier:*` PDC tags coexist with `gearsets:*` tags.
- **Extension events:** None currently exist (a proposed cancellable event in `ArmorDamageListener` is only a comment).

## Commands, Permissions & Reload

Permission for all subcommands: `durabilitymodifier.admin` (default: OP).

| Command | Scope | Behavior |
| --- | --- | --- |
| `/durabilitymodifier reload` | Console/Player | Atomically replaces settings snapshot on success (even if individual rules are skipped). Retains previous settings on missing/malformed file; falls back to defaults on initial load failure. |
| `/durabilitymodifier debug` | Player only | Toggles debug logging of calculations to the server logger. |
| `/durabilitymodifier tag <multiplier> [max_loss]` | Player only | Tags main-hand item with PDC multiplier (and optional cap). Omitting `max_loss` removes any previous cap tag. |
