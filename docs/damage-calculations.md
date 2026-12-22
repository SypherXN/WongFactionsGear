# Damage & Defense Calculations

Reference for every damage- and defense-affecting enchantment, vanilla enchantment (+2 over vanilla max), and GearSet modifier in WongFactionsGear. Values shown are shipped defaults verified against code and configuration in this repository; per-enchant tuning can override them.

> **Shipped defaults vs configuration:** Per-enchant tunables live under `Enchantments.<Enchant>.Tuning.*` in `Enchantments.yml` (`ClassicEnchantSettings`, `ForkEnchantSettings`, and extended `*Settings` loaded by `TuningConfig`). Missing keys keep the default silently; invalid values warn and fall back. Legacy `CosmicEnchants.<Section>.*` keys in `config.yml` are still accepted with a deprecation warning when the new Tuning key is absent. The global damage-modifier caps (`CosmicEnchants.DamageModifiers.Incoming-Reduction-Cap-PP` and `Bonus-Damage-Cap-HP`) remain in `config.yml`. Proc-chance columns likewise come from `Enchantments.yml` `Chance-System: Base/Increase`. `Deathbringer`'s 1.5x multiplier, `Devour`'s formula, vanilla armor/weapon math, and GearSet base stats are fixed.

## 1. Calculation Pipeline Overview

1. **Vanilla Base Damage**: Weapon base damage, Sharpness/Smite/Bane/Power, critical hit (1.5x), and vanilla Strength (+3 HP/level in vanilla) enter the Bukkit `EntityDamageByEntityEvent`.
2. **Pre-`HIGHEST` Stages**:
   - **`LOWEST`**: `BowEnchantments.onVenomHit` resolves a melee or projectile hit via `WeaponHit.fromDamage` and adds Venom's flat burst (`1.25 * L` HP) to `event.getDamage()` via `DamageModifiers.applyOutgoingBonus` (becomes part of the `raw` baseline for `HitAccumulator` and consumes the shared `Bonus-Damage-Cap-HP` budget if enabled); its poison is staged for `MONITOR` and deferred `Virus` runs after it. `ArmorEnchantments.onPlayerFallDamage` cancels fall damage while Anti Gravity is worn and checks Rocket Escape fall immunity.
   - **`LOW`**: `ArmorEnchantments.onTenacity` reduces **final** damage (`targetFinalDamage`) by a flat amount when wearer HP `< 50%`.
   - **`NORMAL`**: `StrengthDamageListener.onStrengthDamage` (`StrengthModifier` module) trims the server jar's post-Strength excess down to `strength-damage-per-level: 1.0` HP/level (`max(0, damage - (3.0 - configured) * L)`). `ArmorEnchantments.onBulwark` absorbs **final** damage on first hit after cooldown.
   - **`HIGH`**: `ArmorEnchantments.onAegisHit` halves base damage (`0.5x`) from excess melee attackers; `ArmorEnchantments.onExplosionDamage` reduces **final** explosion damage for Creeper Armor.
3. **`HIGHEST` Shared `HitAccumulator` Cluster** (folded in registration order as `total = ((raw * m1 + a1) * m2 + a2) ...`):
   - **Negation gates**: `BlockListener` (reflects & cancels), `InversionListener` (heals & cancels).
   - **Shared CE layer (`DamageModifierListener`)**:
     - *Incoming reduction lane* (first lane): `sumPP(80.0, classPP, valorPP)` where `classPP` is exclusive (`Armored` for `*_SWORD`, `Tank` for `*_AXE`, `Heavy` for non-trident `AbstractArrow`) and `valorPP` applies if victim holds a sword. Multiplies `total` by `1 - reductionPP / 100`.
     - *Outgoing shared lane*: `Marksman` (arrow only, cap `25.0 pp`) * `Deathbringer` (`1.5x` fixed if >=1 piece procs), applied via `HitAccumulator.addBonus`.
   - **Shared `Rage` (`RageEnchantments`)**: `Rage` (`multiply`; application is `Sword` only). The runtime listener remains weapon-agnostic for existing or force-applied items. Registered right after `DamageModifierListener` and before the weapon lanes. Stacks live on `CEPlayer` (shared per player).
    - **Weapon stages** (kept separate to preserve the lane order; melee stages and the cross-delivery bow stages use the shared `WeaponHit.fromDamage` resolver):
     - `SwordEnchantments`: `Fast Turn` (`multiply`), then `Assassin * Enrage * Greatsword` (`addBonus`, or `multiply` if Assassin far penalty `0.9x`), `Execute` (`addBonus`), `Thundering Blow` (`addBonus` flat HP). (`Double Strike` queues a separate second hit at `MONITOR`).
     - `ArmorEnchantments`: `Crouch` (`multiply` per proc), `Diminish` (`multiply` 0.5x per proc), `Leadership` (`addFlat` +0.5 HP/ally).
     - `AxeEnchantments`: `Rekt` (`multiply` 2.0x), `Anti Gank` (`multiply`) * `Rogue` (`multiply`) (`Blacksmith` only rolls here; it never changes damage), then `Barbarian` / `Insanity` (`addBonus`), then `Devour` (`addBonus`, `(level + 1) * Bleed stacks%`).
     - `BowEnchantments`: projectile-only `Overdraw` (`multiply`), cross-delivery generic lanes `Piercing` (`multiply` 2.0x) / potion lanes, projectile-only `Sniper` (`addBonus`, needs arrow shot force + impact), projectile-only `Unfocus` (`multiply` for the unfocused shooter's arrows only), cross-delivery `Longbow` (`addBonus`, target holds `BOW`/`CROSSBOW`). Cross-delivery `Pull` moves the victim; `Virus`/`Tether` stage or apply on both hit kinds.
   - **GearSets (`GearSetsListeners`)**: `dealt` (+ `bowDamageDealt` for plain `BOW`) applied via `HitAccumulator.multiply`, then `taken` applied via `HitAccumulator.multiply`, then `HitAccumulator.clampNonNegative`.
   - **`DamageFinalizerListener`**: Last `HIGHEST` handler; writes `HitAccumulator.finish(event)` once, rounded to `0.01`.
4. **Vanilla Armor, Toughness, Resistance & EPF Mitigation**: Paper's `setDamage` recomputes vanilla armor/toughness, Resistance, blocking, and Protection EPF against the finalized base damage.
5. **`MONITOR` / Final-Damage Handlers**:
    - `SwordEnchantments.onDoubleStrikeResolved` claims the `1.0s` cooldown only when the first hit is uncancelled and `finalDamage > 0`, then schedules a separate real second hit next tick for `50%` of the captured post-shared-layer, pre-Rage and pre-sword-bonus `baseDamage`. The task verifies both entities and Folia regions, clears the victim's hurt window (`setNoDamageTicks(0)`) and calls `victim.damage(...)`; the second hit runs the full pipeline again (on-hit enchants, armor, protection, defenses) and a scoped thread-local flag prevents it from chaining Double Strike. The simulator mirrors this as a separate same-tick `MeleeResolver.resolve` pass seeded with the half base.
    - `Disintegrate` and `Demon Forged` use the landed hit's pre-armor damage for timed armor durability vulnerability. Bleed/Pummel/Cleave require a landed hit with a player damager. Blacksmith's wear and repair commit at `MONITOR` after Feign Death and Undying, before Tether/Venom/Lifesteal/Sticky Shot, and need a non-cancelled hit with positive finite final damage between two local players.
   - `BowEnchantments.onLandedBowDamage` runs for melee and projectile hits: it folds `Infernal` / `Explosive` blast HP (`BowBlastContext.fold`, impact at the arrow for projectiles or the target for melee), applies Hellfire's direct-target ignite and `Cauterize` healing reduction (no blast or bystanders), applies `Unfocus`/`Pacify`, stages `Arrow Lifesteal`, and runs `Eagle Eye` only for a projectile with a real shot origin; `DefensiveArmorListener.onFoldedBlastDamage` subtracts Creeper Armor's share of that folded blast. `BowEnchantments.onBowBlockImpact` folds block-impact blasts for projectiles (`Infernal`, plus `Explosive` when off cooldown, which spends its cooldown on a block impact too; Hellfire never blasts), and fires `Boom`'s separate synthetic blast at the impact point (`applyBoomAtBlock`, no direct victim, same radius, damage, knockback and drop clearing). Every victim of a Boom blast (landed hit: bystanders only) also gets the status-only bow enchants through `BowEnchantments.applyBlastStatuses` (`Poison Shot`, Venom's poison, `Snare`, `Virus`, `Tether`, `Hellfire`, `Unfocus`, `Pacify`), rolled per victim and applied directly, never as damage; damage-scaling, healing, blast, movement and arrow-bound enchants are excluded.
   - `ArmorEnchantments.onUndying` retargets **final** damage to leave `1.0` HP on lethal hits (`30s` cooldown).

### Global Damage Config (`config.yml` `CosmicEnchants.DamageModifiers`)

| Key | Value | Behavior |
| --- | --- | --- |
| `Incoming-Reduction-Cap-PP` | `80.0` | Max total percentage points removed by `Armored`/`Tank`/`Heavy` + `Valor`. |
| `Bonus-Damage-Cap-HP` | `0.0` | `0.0` disables the shared outgoing-bonus HP cap (`HitAccumulator.addBonus` / `applyOutgoingBonus` are uncapped). |

### StrengthModifier Config (`strength.yml`)

The `StrengthModifier` module (`dev.strengthmodifier`) owns Strength normalization, independent of CustomEnchantments. The server jar applies Strength as a multiplier (`1 + 0.65 * level`, crit `1.5x`, flat Sharpness after) before the plugin sees damage; `StrengthDamageListener` runs at `NORMAL` after that and before `HIGHEST` multipliers:

| Key | Default | Behavior |
| --- | --- | --- |
| `strength-damage-per-level` | `1.0` | Melee damage per Strength level (vanilla is `3.0`; valid range `0.0..3.0`, invalid/out-of-range falls back to `1.0`). Formula: `max(0, damage - (3.0 - configured) * level)`, skipped for non-positive damage/level. |

On first enable without `strength.yml`, the legacy `CosmicEnchants.DamageModifiers.Strength-Damage-Per-Level` value in `config.yml` seeds `strength-damage-per-level` (one-time migration). If `strength.yml` already exists, a leftover legacy key is ignored with a console warning in favor of `strength.yml`.

`/strengthmodifier reload` reloads `strength.yml` (permission `strengthmodifier.admin`, default OP).

### Worked Example (Sword vs. Armored Player)

- **Attacker**: Netherite Sword (`8` base) + Sharpness VII (`+4.0` flat) + Strength II (`+2.0` after `StrengthDamageListener` trim) + crit (`1.5x`), no Rage stacks yet, `Assassin V` (`<=2` blocks, `1.25x`), wearing `Deathbringer III` (procs, `1.5x`), full `Phantom` GearSet (`+25%` dealt).
- **Victim**: Full `Yijki` GearSet (`-20%` taken, `24` armor, `16` toughness), Protection VI on all 4 pieces (`24` EPF -> `80%` EPF cap), `Armored IV` x4 (`29.6 pp`) + `Valor V` x4 while holding a sword (`22.5 pp`).
- **Step-by-step**:
  1. Vanilla pre-CE base (crit): `(8 + 4) * 1.5 + 2 = 20.0`? *(Note: in Java Edition, Strength adds before crit, or in Paper `(8 + 2) * 1.5 + 4 = 19.0`; `StrengthDamageListener` trims `4.0` excess Strength II at `NORMAL` -> `15.0` or `16.0`; assume `raw = 16.0` entering `HIGHEST`.)*
  2. Incoming CE reduction: `29.6 + 22.5 = 52.1 pp` (under `80.0` cap) -> `16.0 * (1 - 0.521) = 7.664`.
  3. Deathbringer (`1.5x`): `7.664 * 1.5 = 11.496`.
  4. Assassin V (`1.25x`): `11.496 * 1.25 = 14.37`.
  5. GearSets: Phantom (`1.25x`) * Yijki (`0.80x`): `14.37 * 1.25 * 0.80 = 14.37`.
  6. Finalizer rounds to `14.37` base damage, then vanilla armor (`24` armor, `16` toughness) and `80%` EPF cap reduce `14.37` to final HP lost.

---

## 2. Assumptions & Enchant Limits

- **CE Slot & Level Limits**: `Settings.EnchantmentOptions.Limit.Default-Limit: 12` and `Default-Base-Limit: 9` (an item starts at 9 CE enchant slots; Slot Crystals raise it by 1 each up to the max of 12; `Check-Perms: false` uses permission nodes if granted; `IncludeVanillaEnchantments: false` means vanilla enchants do **not** consume CE's slot cap, though `TransmogScroll.Count-Vanilla-Enchantments: true` counts them for lore). `UnSafe-Enchantments: true` allows CE books/enchants above `MaxPower`.
- **Vanilla +2 Over Max Assumption**: CustomEnchantments has no anvil/enchant-table override raising vanilla caps. Vanilla enchants listed at `+2` over vanilla max (e.g., Sharpness VII, Power VII, Protection VI) assume server-provided kits/anvils/items.
- **Proc Chance Formula** (`CEnchantment.chanceSuccessful`): `chance% = Base + Increase * (level - 1)`. Standard enchants pass when `roll(0..99) <= scaledChance`; `Deathbringer` and `Rekt` use exact `roll < scaledChance`.
- **Weapon activation vs. application**: In the Rage, Sword, Axe and cross-delivery Bow combat stages, `WeaponHit.fromDamage` resolves the melee attacker's main-hand enchant map or a projectile's shooter and recorded firing weapon. Sword and Axe stages do not inspect `WeaponHit.Delivery`, so a projectile fired from an item carrying command-applied Execute/Assassin/Enrage/Greatsword/Rekt/Anti Gank/Rogue/Bleed/Cleave/Blacksmith and similar enchants still enters those stages; the Sword/Axe headings below describe normal book application, not a runtime material or delivery gate. This does not supply projectile data such as draw force or shot origin, or remove an effect's requirements for its victim, damage cause or landed damage. `Sniper`/`Eagle Eye`/`Overdraw` remain projectile-data only.
- **Projectile activation vs. application**: For projectile hits, `WeaponHit.fromDamage` resolves the projectile's player shooter and recorded firing weapon (`AbstractArrow#getWeapon`, `Trident#getItemStack`, else the defensive `BowUtils` shot snapshot) and reads stored enchants with `EnchantmentBookSettings`; there is no carrier-material gate. Generic cross-delivery bow effects (`Longbow`, `Pull`, `Piercing`, `Snare`, `Poison Shot`, `Venom`, `Virus`, `Tether`, `Unfocus` application, `Pacify`, `Arrow Lifesteal`, entity-hit `Infernal`/`Explosive` blasts, direct-target `Hellfire` and `Boom`'s post-hit explosion) work on melee and projectile hits whenever the held/fired weapon carries them, including a crossbow, trident, or command-enchanted item. `Unfocus`'s damage reduction still scales only the unfocused entity's projectile/arrow hits, never their melee hit, and preserves mob-shooter arrows; `Longbow`'s victim condition (target holding `BOW` or `CROSSBOW`) still applies. Mechanic-locked bow enchants keep their own events and never activate from the wrong delivery: draw/shot (`Quickdraw`, `Overdraw`, `Multi Arrow`, `Straight Shot`), projectile shot-data (`Sniper` needs captured shot force plus impact; `Eagle Eye` needs a real arrow shot origin in the impact world), projectile-impact (`Sticky Shot`, `Lightning`, `Healing`, `Teleportation`) and defensive (`Farcast`, `Arrow Break`, `Arrow Deflect`). `onLand`/`onBowBlockImpact` remain projectile-impact handlers on `WeaponHit.arrow`. The two `HIGHEST` bow damage lanes are explicitly ordered (`onArrowDamage` then `onBowDamageModifiers`, with a cancellation guard between them).
- **Tool / utility activation vs. application**: `Reforged`, `Telepathy`, `Haste`, `Oxygenate`, `Magnet`, `Obsidian Destroyer`, `Auto Sell`, `Skilling`, `Training`, and `Hell Forged` read stored enchants from the item actually used or held; there is no `Enchantment-Type`/`canEnchantItem`/carrier-material activation gate. Remaining guards are mechanics or missing data, not carrier type: the block/drop/wear event must exist, `Hell Forged` needs positive item damage to repair (`getDurability(item) > 0`), `Skilling`/`Training` route by mcMMO skill family (gathering vs combat), and `Overdraw` draw tracking still requires a real `BOW` draw. Death-credit enchants (`Headless`, `Revenge`, `Inquisitive`, `Bounty`, `Charge`, `Decapitation`, `Self Destruct`, `Recover`) read the killer's or wearer's stored enchants directly without material filters. `Enchantment-Types.yml`, `EnchantmentBookSettings`, and book-application checks still restrict how an enchant is applied.
- **Other weapon types**: `Enchantment-Types.yml` still has **no** book-application types for `CROSSBOW` or `TRIDENT` for CE `Bow` enchants, but that only restricts application. Trident hits use delivery kind `TRIDENT`; `DamageModifierListener` still treats only non-trident arrows as `Heavy`/`Marksman` arrow hits (outside this projectile-lane migration). Crossbow rockets are `Firework` projectiles rather than `AbstractArrow`, so they do not enter `WeaponHit.arrow`; they need a separate staging check.

---

## 3. Damage Chart (Per Weapon Type)

### 3.1 Sword

#### Custom Enchants (Sword)

| Enchant | Max | Kind | Exact Modifier (per level / at max) | Lane / Conditions | Proc Chance (`Base + Inc*(L-1)`) |
| --- | --- | --- | --- | --- | --- |
| Rage | VI | Multiplier (stacking) | Hit 1: `1.0x`; follow-ups add `+0.1 * L` per hit, hard-capped at `MaxRageLevel: 4` (max `4.0x`) | `RageEnchantments` (`HIGHEST`, `multiply`, after shared layer and before weapon lanes; `Sword` application type). Resets after 2s without hit; `Break-Rage-On-Damage: false`. | Always-on |
| Fast Turn | II | Multiplier | `1.5x` (`+1/2`, `1 + 1/2.0`) | `SwordEnchantments` (`HIGHEST`, `multiply`) | `10%` / `20%` (`10 + 10*(L-1)`) |
| Assassin | V | Budgeted bonus / Penalty | `<= 2.0` blocks: `1 + 0.05*L` (`1.05x`..`1.25x`); `> 2.0` blocks: `0.90x` | Any resolved weapon hit. Close bonus via `addBonus` (multiplies with Enrage & Greatsword); far penalty via `multiply`. | Always-on |
| Enrage | III | Budgeted bonus | `1 + 0.10 * L * (1 - HP/MaxHP)` (up to `+30%` at III at 0 HP; `+15%` at 50% HP) | Any resolved weapon hit. Combined with Assassin & Greatsword via `addBonus`. | Always-on |
| Greatsword | V | Budgeted bonus | `1 + 0.04*L` (`1.04x`..`1.20x`) | Any resolved weapon hit vs target holding `BOW` or `CROSSBOW`. Combined via `addBonus`. | Always-on |
| Execute | VII | Budgeted bonus | `+3% * L` of current running damage (`+3%`..`+21%`) | Any resolved weapon hit vs target at `<= 30%` max HP (`addBonus`). | Always-on |
| Thundering Blow | III | Budgeted flat HP | `+1.0 * L` HP (`+1`..`+3` HP) | Any resolved weapon hit, added after multipliers via `addBonus` (scaled by GearSets). | `5% + 3%*(L-1)` (`5%`/`8%`/`11%`) |
| Double Strike | III | Separate half-base hit | Schedules a separate real second hit next tick for `50%` of the captured post-shared-layer, pre-Rage and pre-sword-bonus `baseDamage`; the full pipeline runs again (on-hit procs, armor, protection, defenses) and the second hit cannot proc Double Strike. | Any resolved weapon hit, `1.0s` attacker cooldown. `MONITOR` claims the cooldown only if the first hit is uncancelled and `finalDamage > 0`; the task clears the victim's hurt window before the scheduled `victim.damage(...)`. | `5% + 3%*(L-1)` (`5%`/`8%`/`11%`) |
| Paralyze | III | AoE magic HP | `5.0` HP `INDIRECT_MAGIC` to living entities within `2.0` blocks + visual lightning + Mining Fatigue III (3s) on target (no Slowness) | `SwordEnchantments` (`HIGHEST`). | `15% + 5%*(L-1)` (`15%`..`25%`) |
| Poison (`VIPER`) | III | DoT potion | Poison `II`–`IV` (`amplifier = L`) for `5s` | Indirect potion DoT. | `10% + 5%*(L-1)` (`10%`..`20%`) |
| Block | III | Defensive reflect | Cancels incoming direct melee hit; reflects `25%` / `35%` / `45%` of pre-mitigation `event.getDamage()` | `BlockListener` (`HIGHEST`, before `DamageModifierListener`) via `SyntheticHit`. | `6% + 3%*(L-1)` (`6%`/`9%`/`12%`) |
| Inversion | IV | Defensive negate | Cancels incoming direct melee hit; heals `1` / `2` / `2` / `3` HP (`2.0s` cooldown) | `InversionListener` (`HIGHEST`, before `SwordEnchantments`). | `4% + 2%*(L-1)` (`4%`..`10%`) |

#### Vanilla Enchants (Sword)

| Enchant | Vanilla Max | Plan Max (+2) | Kind | Exact Modifier |
| --- | --- | --- | --- | --- |
| Sharpness | V | VII | Flat melee HP | `0.5 * L + 0.5`: `+3.0` HP at V, `+4.0` HP at VII |
| Smite | V | VII | Flat melee HP (vs Undead) | `+2.5 * L`: `+12.5` HP at V, `+17.5` HP at VII |
| Bane of Arthropods | V | VII | Flat melee HP (vs Arthropods) | `+2.5 * L`: `+12.5` HP at V, `+17.5` HP at VII |
| Sweeping Edge | III | V | Sweep ratio | Sweep deals `1 + base * (L / (L + 1))`: `75%` (`3/4`) at III, `83.33%` (`5/6`) at V |
| Fire Aspect | II | IV | Burn DoT | Ignites for `4 * L` seconds (`8s` at II, `16s` at IV); no direct hit bonus |
| Knockback | II | IV | Utility | Extra knockback impulse only; no damage modifier |

---

### 3.2 Axe

#### Custom Enchants (Axe)

| Enchant | Max | Kind | Exact Modifier (per level / at max) | Lane / Conditions | Proc Chance (`Base + Inc*(L-1)`) |
| --- | --- | --- | --- | --- | --- |
| Rekt | III | Multiplier | `2.0x` | `AxeEnchantments` (`HIGHEST`, `multiply`) | `10% + 5%*(L-1)` (`10%`/`15%`/`20%`) |
| Berserk | III | Potion buff | Grants Strength `I`–`III` (`+1`/`+2`/`+3` melee HP on subsequent hits) + Mining Fatigue `I`–`III` for `5 + L` seconds | `AxeEnchantments` (`HIGHEST`). Strength trimmed by `StrengthDamageListener` (`StrengthModifier`). | `10% + 1%*(L-1)` (`10%`..`12%`) |
| Blacksmith | V | Armor wear + Repair | No damage change; asks `1/1/1/2/2` extra wear on each worn enemy armor piece and repairs the wearer's damaged armor with the wear that actually landed (at most that many per piece) | Any resolved weapon hit vs player. Rolled at `HIGHEST`; wear and repair at the final `MONITOR` commit. | `6% + 3%*(L-1)` (`6%`..`18%`) |
| Anti Gank | IV | Multiplier | `+10%` per distinct attacker over `6 - L` in last `5.0s`, capped at `1.5x` (`+50%`) | Any resolved weapon hit (`HIGHEST`, `multiply`). At IV (`>2` attackers): 3 attackers = `1.1x`, 7+ = `1.5x`. | Always-on |
| Barbarian | IV | Budgeted bonus | `1 + 0.10*L` (`1.10x`..`1.40x`) | Any resolved weapon hit vs target holding an axe (`addBonus`). | Always-on |
| Insanity | VIII | Budgeted bonus | `1 + 0.05*L` (`1.05x`..`1.40x`) | Any resolved weapon hit vs target holding a sword (`addBonus`). | Always-on |
| Rogue | III | Multiplier | `1.10x` / `1.15x` / `1.20x` | Any resolved weapon hit from behind (`>= 135` deg horizontal angle), `2.0s` cooldown (`multiply`). | Always-on |
| Devour | IV | Budgeted bonus | `+((level + 1) × current Bleed stacks)%` of current running damage (I = `2%` per stack, IV = `5%` per stack; IV vs 5 stacks = `+25%`; 0 stacks = no bonus) | Any resolved weapon hit vs bleeding target (`addBonus`). | Always-on |
| Bleed | VI | DoT stack | Applies 1 Bleed stack (`0.5` HP/stack/sec before armor — ticks use the normal damage path so armor/protection apply; base cap 5 stacks, `5.0s` duration, `-5%`/stack speed up to `-60%`) | Any resolved weapon hit (`MONITOR`). Chance multiplied by `Deep Wounds` (`1.25x`/`1.50x`/`1.75x`), and `Deep Wounds` raises the stack cap by its level (`+1`/`+2`/`+3`, up to 8 at III). | `8% + 2%*(L-1)` (`8%`..`18%`) |
| Cleave | VII | AoE splash | Splashes `35%` of `event.getFinalDamage()` to up to `4` nearest enemies within `1.0 + 0.5*L` blocks (`1.5`..`4.5`) | Any resolved weapon hit (`MONITOR`) via `SyntheticHit.damage` (never chains). | `12% + 2%*(L-1)` (`12%`..`24%`) |
| Arrow Break | VI | Defensive negate | Cancels incoming `Arrow`/`SpectralArrow` hit and removes arrow | While held in main hand (`HIGHEST`, before `Arrow Deflect`). | `10% + 5%*(L-1)` (`10%`..`35%`) |

#### Vanilla Enchants (Axe)

Axes share Sharpness, Smite, and Bane of Arthropods with Swords (same modifiers: Sharpness `+3.0` at V / `+4.0` at VII; Smite/Bane `+12.5` at V / `+17.5` at VII).

---

### 3.3 Bow (and Other Weapon Notes)

#### Custom Enchants (Bow)

| Enchant | Max | Kind | Exact Modifier (per level / at max) | Lane / Conditions | Proc Chance (`Base + Inc*(L-1)`) |
| --- | --- | --- | --- | --- | --- |
| Venom | V | Flat HP burst + Poison | `+1.25 * L` HP (`+1.25`..`+6.25` HP) + Poison `I`–`V` (`2s`) | Melee or projectile hit via `WeaponHit.fromDamage`: burst at `LOWEST` via `applyOutgoingBonus` (becomes part of `raw` base); Poison at `MONITOR`, deferred `Virus` after it. | `10% + 5%*(L-1)` (`10%`..`30%`) |
| Overdraw | III | Multiplier | Up to `+25% * L` damage (hard cap `+75%`, `1.75x`) & `+5% * L` speed (cap `+20%`) | Projectile-only: needs a tracked bow draw; normally full draw (`>=0.999f`) held past `1.0s`, then ramps over `3.0s`. Available Quickdraw moves the ramp start to its threshold draw time, including a full-draw release; partial releases must proc Quickdraw. Missing/NaN force or hold time does not activate or roll. Applied at `HIGHEST` (`multiply`). | Always-on |
| Piercing | III | Multiplier | `2.0x` | Any melee or projectile hit whose weapon carries it (resolved via `WeaponHit.fromDamage`, any item); `BowEnchantments` (`HIGHEST`, `multiply`) | `5% + 5%*(L-1)` (`5%`/`10%`/`15%`) |
| Sniper | V | Budgeted bonus | `1.5x` / `2.0x` / `2.5x` / `3.0x` / `3.5x` | Projectile-only: needs captured arrow shot force and impact: draw `>= 0.9` (or Quickdraw) & impact in top `25%` of target bounding box (`addBonus`). | Always-on |
| Longbow | IV | Budgeted bonus | `+5% * L` (`1.05x`..`1.20x`) | Any melee or projectile hit whose weapon carries it (resolved via `WeaponHit.fromDamage`, any item); target holding `BOW` or `CROSSBOW` (`addBonus`). | Always-on |
| Multi Arrow | V | Extra projectiles | Spawns `1 * L` extra arrows (`0.2` spread) | Each extra arrow carries the bow's enchants separately. | `25% + 10%*(L-1)` (`25%`..`65%`) |
| Boom | III | AoE explosion after the hit | `5.0` HP explosion within `3.0` blocks + knockback, a separate extra explosion one tick after a landed melee or arrow hit (never folded into the hit's damage; the direct target's hurt window is cleared and the blast is attributed synthetic blast damage, so Creeper Armor reduces it and it cannot re-proc Boom). Rolls only for a hit that removed health and left the target alive; it also rolls on an arrow's block impact, firing at the impact point. | `EntityDamageByEntityEvent` (`MONITOR`, `onLandedBowDamage`), explosion on the victim's scheduler next tick; block impacts via `onBowBlockImpact` (`MONITOR`), blasting immediately in the arrow's region. | `20% + 10%*(L-1)` (`20%`/`30%`/`40%`) |
| Lightning | I | AoE synthetic HP | `5.0` HP within `2.0` blocks (skips direct arrow victim) | `ProjectileHitEvent` (`HIGHEST`, `onLand`) via `SyntheticHit.damage`. | `25%` |
| Infernal | III | AoE blast + fire | `1.0` HP within `2.0` blocks + `3/4/5s` fire | Entity-hit folding at `MONITOR` (`onLandedBowDamage`, melee or projectile) or projectile block impact (`onBowBlockImpact`); folded into direct hit via `BowBlastContext`. | `6% + 3%*(L-1)` (`6%`/`9%`/`12%`) |
| Explosive | V | AoE blast | `1.5 + 0.25*(L-1)` HP (`1.5`..`2.5` HP) within `2.0` blocks | `MONITOR` (`onLandedBowDamage`, melee or projectile); folded into direct hit via `BowBlastContext`. | None: always-on, one blast per `3.0s` per shooter (`Cooldown-Seconds`), spent by an eligible landed hit that removes health or by an arrow's block impact |
| Hellfire | V | Direct-target ignite + healing cut | Ignites the direct target for `3.0s`; reduces its healing received by `10 / 20 / 30 / 40 / 50%` at I–V for `5.0s` (`Cauterize`). No blast, no bystanders, no block impact. | `MONITOR` (`onLandedBowDamage`, melee or projectile; max 5 procs/sec/shooter); coexists with `Blight` using the strongest active reduction. | Always-on |
| Poison Shot | III | DoT potion | Poison `I`–`III` for `5s` | Generic lane on any melee or projectile hit whose weapon carries it (`WeaponHit.fromDamage`, `HIGHEST`). | `25% + 5%*(L-1)` (`25%`..`35%`) |
| Unfocus | V | Outgoing debuff | Target's projectile/arrow hits deal `10%/20%/30%/40%/50%` less damage (`0.9x`..`0.5x`) for `2/4/6/8/10s` (melee unaffected) | Debuff applied at `MONITOR` (`onLandedBowDamage`, melee or projectile); scales the victim's own projectile/arrow shots (including mob shooters) at `HIGHEST` (`multiply`, after `onArrowDamage`). | `8% + 3%*(L-1)` (`8%`..`20%`) |

#### Vanilla Enchants (Bow, Crossbow, Trident, Mace)

| Item | Enchant | Vanilla Max | Plan Max (+2) | Exact Modifier |
| --- | --- | --- | --- | --- |
| Bow | Power | V | VII | `+25% * (L + 1)` of base arrow damage: `+150%` (`2.5x`) at V, `+200%` (`3.0x`) at VII |
| Bow | Flame / Punch | I / II | III / IV | Flame ignites target (5s burn = ~4 HP DoT); Punch adds knockback (utility) |
| Crossbow | Piercing / Multishot / Quick Charge | IV / I / III | VI / III / V | CE Bow books do not normally apply to crossbows; force-applied effects can activate as described above. |
| Trident | Impaling | V | VII | `+2.5 * L` melee/thrown vs aquatic mobs (`+12.5` at V, `+17.5` at VII). Force-applied CE effects can activate as described above. |
| Mace | Density / Breach | V / IV | VII / VI | Density `+0.5 * L` HP/block fallen; Breach `-15% * L` armor effectiveness. Force-applied CE effects can activate as described above. |

---

## 4. Defense Chart (Per Armor Piece)

### 4.1 Shared `Armor` Enchants (Helmet, Chestplate, Leggings, Boots)

All enchants below can be applied to **any** of the 4 armor slots (`Enchantment-Type: Armor`).

| Enchant | Max | Kind | Exact Modifier (per piece / stacking) | Lane / Conditions | Proc Chance (`Base + Inc*(L-1)`) |
| --- | --- | --- | --- | --- | --- |
| Armored | IV | Incoming reduction (PP) | `-1.85 pp/level` (`-7.4 pp` at IV; `-29.6 pp` for 4x IV) | `DamageModifierListener` (`HIGHEST`) vs `*_SWORD` melee. Sums with `Valor`, cap `80.0 pp`. | Always-on |
| Tank | IV | Incoming reduction (PP) | `-1.85 pp/level` (`-7.4 pp` at IV; `-29.6 pp` for 4x IV) | `DamageModifierListener` (`HIGHEST`) vs `*_AXE` melee. Sums with `Valor`, cap `80.0 pp`. | Always-on |
| Heavy | V | Incoming reduction (PP) | `-2.0 pp/level` (`-10.0 pp` at V; `-40.0 pp` for 4x V) | `DamageModifierListener` (`HIGHEST`) vs non-trident `AbstractArrow`. Sums with `Valor`, cap `80.0 pp`. | Always-on |
| Valor | V | Incoming reduction (PP) | `-1.125 pp/level` (`-5.625 pp` at V; `-22.5 pp` for 4x V) | `DamageModifierListener` (`HIGHEST`) vs any entity hit while wearer holds `*_SWORD`. Cap `80.0 pp`. | Always-on |
| Aegis | VI | Base multiplier (cut) | `0.5x` base damage from attackers ranked beyond `8 - L` (`>2` at VI) in last `5.0s` | `ArmorEnchantments` (`HIGH`, before `HIGHEST`). Direct player melee; highest level only. | Always-on |
| Creeper Armor | III | Final explosion cut | `33%` / `67%` / `100%` per piece (sums, capped at `100%`) | `HIGH` for explosions, `MONITOR` for folded bow blasts. Level III also blocks blast KB & heals `1.0` HP (`3s` CD). | Always-on |
| Diminish | V | Base multiplier (cut) | `0.5x` per proccing piece (compounds across pieces) | `ArmorEnchantments` (`HIGHEST`, `multiply`) vs `LivingEntity` hit. | `15% + 5%*(L-1)` (`15%`..`35%`) |
| Crouch | III | Base multiplier (cut) | `1 - (10 + 5*L)/100` -> `0.85x` / `0.80x` / `0.75x` per proccing piece | `ArmorEnchantments` (`HIGHEST`, `multiply`) while sneaking vs `LivingEntity` hit. | `10% + 5%*(L-1)` (`10%`/`15%`/`20%`) |
| Dodge | III | Hit negation | Cancels incoming `LivingEntity` hit (`event.setCancelled(true)`) | `ArmorEnchantments` (`HIGHEST`). Each piece rolls. | `5% + 2%*(L-1)` (`5%`/`7%`/`9%`; roll effective `6%`/`8%`/`10%`) |
| Death God | III | Lethal save | If `HP <= finalDamage`, restores full HP and cancels hit | `ArmorEnchantments` (`HIGHEST`). Each piece rolls. | `10% + 5%*(L-1)` (`10%`/`15%`/`20%`) |
| Feign Death | IV | Hit negation + vanish | Cancels direct hit leaving wearer `<= 25%` max HP (`setDamage(0)`), hides for `6.0s` (`120s` CD) | `FeignDeathListener` (`HIGHEST` & `MONITOR`). Pieces combine odds into 1 roll. | `5% + 5%*(L-1)` (`5%`..`20%`) |
| Arrow Deflect | IV | Arrow immunity window | After taking `>0` enemy arrow damage, blocks enemy arrows for `0.75s * L` (`0.75s`..`3.0s`) | `DefensiveArmorListener` (`HIGHEST`). Highest worn level counts. | Always-on |
| Marksman | IV | Outgoing arrow bonus | `+1.5 pp/level` (`+6 pp` at IV; `+24 pp` for 4x IV; cap `25.0 pp`) | `DamageModifierListener` (`HIGHEST`, `addBonus`) on wearer's own arrows. | Always-on |
| Deathbringer | III | Outgoing multiplier | Fixed `1.5x` (`+50%`) on any hit dealt (never compounds across pieces) | `DamageModifierListener` (`HIGHEST`, `addBonus`). Exact-percent roll per piece. | `3% + 2%*(L-1)` (`3%`/`5%`/`7%`) |
| Leadership | V | Outgoing flat HP | `+0.5` HP per friendly player within `4 + L` blocks (`5`..`9` blocks) | `ArmorEnchantments` (`HIGHEST`, `addFlat`), per proccing piece. | `10% + 5%*(L-1)` (`10%`..`30%`) |
| Cyborg | I | Passive Strength II | Grants Strength `II` (`+2` melee HP) + Speed `I` + Jump Boost `I` | Worn potion effect (`CustomManager`: Strength offset `0` -> amplifier `1`). | Always-on |
| Cactus / Stormcaller | III / V | Retaliation HP | Cactus: `1.0 * L` HP (`1`..`3` HP), Protection/Resistance apply and armor points/toughness do not; Stormcaller: `5.0` HP + lightning | `ArmorEnchantments` (`HIGHEST`), per proccing piece vs `LivingEntity`; Stormcaller also has a `5.0s` per-wearer cooldown (shared by all pieces, checked before the roll, spent only when the bolt strikes). | Cactus `6% / 13% / 20%` (legacy thresholds `5/12/19`, inclusive); Stormcaller `10%+5%*(L-1)` |
| Molten / Poisoned / Wither / Voodoo / Self Destruct / Radiant / Intimidate / Acid Rain | V/IV/V/III/V/III/II/III | Retaliation / Aura | Molten: `2*L`s fire; Poisoned: Poison `II`–`V` (3s, amplifier = level + 0); Wither: Wither `III` (2s); Voodoo: Weakness `II`–`IV` (5s, amplifier = level + 0); Self Destruct: death blast; Radiant: 5s fire aura; Intimidate: Weakness `I`–`II` (3s) aura; Acid Rain: Poison `II` (4s) aura | `ArmorEnchantments` / `AuraListener`. | Molten `10+1*(L-1)`; Poisoned/Intimidate/etc. (see `Enchantments.yml`) |

### 4.2 Slot-Specific Armor Enchants

| Slot | Enchant | Max | Kind | Exact Modifier | Lane / Notes | Proc Chance |
| --- | --- | --- | --- | --- | --- | --- |
| Helmet | Destruction | V | Periodic AoE HP | `3.0` HP every `3.0s` to 1 random enemy within `4.0` blocks | Task-based; never hits wearer/allies. | `10% + 5%*(L-1)` (`10%`..`30%`) |
| Helmet | Drunk | III | Passive Strength | Grants Strength `I`–`III` (`+1`/`+2`/`+3` melee HP) + Mining Fatigue/Slowness `I`–`III` | Worn potion effect; highest copy counts. | Always-on |
| Chestplate | Hulk | II | Passive Resistance | Grants Resistance `I`–`II` (`-20%`/`-40%` damage) + Strength `I`–`II` + Slowness `I`–`II` | Worn potion effect; highest copy counts. | Always-on |
| Chestplate | Tenacity | III | Final damage cut | Flat `min(35%, 10% * L)` when HP `< 50%`, zero otherwise | `LOW` (`targetFinalDamage`). | Always-on |
| Chestplate | Bulwark | III | Final damage cut | `30% + 10%*(L-1)` (`30%`/`40%`/`50%`, cap `75%`) on first hit after `9s` CD | `NORMAL` (`targetFinalDamage`); CD spent at `MONITOR`. | Always-on |
| Chestplate | Last Stand | I | Low-HP buff | At `<= 20%` post-hit HP: flushes `HitAccumulator`, grants Absorption II (5s, +8 HP) & Resistance I (4s, -20%) | Separate `HIGHEST` handler `onLastStand` (`ArmorChestplateDefense`; `75s` CD). | Always-on |
| Chestplate | Undying | I | Lethal save | On lethal hit: retargets **final** damage to leave `1.0` HP (`30s` CD) | `MONITOR` (`targetFinalDamage`), after Feign Death & Creeper Armor; saves Totem. | Always-on |
| Chestplate | Curse | V | Attacker debuff | Gives the attacker Mining Fatigue (`3/4/5/6/7s`, amplifier `0/0/0/1/1`); deals no damage | `ArmorEnchantments` on-damaged, direct living attackers; never downgrades a stronger Mining Fatigue; `6.0s` per-wearer cooldown shared like Frozen's. | `10% + 5%*(L-1)` (`10%`..`30%`) |
| Leggings | Plague Carrier | VIII | Low-HP poison + creepers | At `<= 30%` HP (`60s` CD): Poison I (4s) in `4.0` blocks + passive creepers (`4.0` HP in `3.0` blocks) | Task-based. | Always-on |
| Boots | Ender Walker | V | DoT immunity | Cancels `POISON` and `WITHER` damage ticks; levels at/above `Min-Heal-Level` (default IV–V) heal `0.5` HP (`1s` CD) | `DefensiveArmorListener` (`HIGHEST`). | Always-on |
| Boots | Rocket Escape | III | Escape + heal + fall immunity | Direct hit at `<= 30%` HP launches up (`4.5/5.0/5.5` vel, `30/25/20s` CD), heals 10 HP (`0.2 HP/tick` for 50 ticks, capped at max) & grants fall immunity (`LOWEST`) | `ArmorEnchantments`. | Always-on |

### 4.3 Vanilla Defense Enchants & Armor/Toughness Notes

- **GearSets Base Stats (`ItemFactory.statsFor`)**: All GearSet pieces use Leather material (for dye) with explicit Netherite+ attributes:
  - Helmet: `4` armor, `4.0` toughness, `0.15` KB res, `480` durability
  - Chestplate: `9` armor, `4.0` toughness, `0.15` KB res, `680` durability
  - Leggings: `7` armor, `4.0` toughness, `0.15` KB res, `640` durability
  - Boots: `4` armor, `4.0` toughness, `0.15` KB res, `560` durability
  - **Full set**: `24` armor, `16.0` toughness, `0.60` KB res (vanilla Netherite: `20` armor, `12.0` toughness, `0.40` KB res). In vanilla's `min(20, max(armor/5, armor - 4*dmg/(toughness+8))) / 25` formula, the `20` numerator cap still caps max armor reduction at `80%`, while `24` armor + `16` toughness reduces armor-pierce on high-damage hits.
- **Vanilla Armor Enchants** (EPF capped at `20` = `80%` max reduction across all 4 pieces):

| Enchant | Slot | Vanilla Max | Plan Max (+2) | EPF / Effect |
| --- | --- | --- | --- | --- |
| Protection | All 4 | IV | VI | `1 * L` EPF/piece (`4% * L` per piece). 4x IV = `16` EPF (`64%`); 4x VI = `24` EPF -> capped at `20` EPF (`80%`). |
| Fire / Blast / Projectile Protection | All 4 | IV | VI | `2 * L` EPF/piece (`8% * L` per piece) vs matching type. 1x IV = `8` EPF (`32%`); 1x VI = `12` EPF (`48%`). Shares `20` EPF cap. |
| Feather Falling | Boots | IV | VI | `3 * L` EPF (`12% * L`) vs fall damage. IV = `12` EPF (`48%`); VI = `18` EPF (`72%`). Shares `20` EPF cap. |
| Thorns | All 4 | III | V | `15% * L` chance (`45%` at III, `75%` at V) to deal `1–4` HP to attacker. |

---

## 5. GearSet Bonuses (`sets.yml` & `GearSetsListeners.java`)

Requires all 4 matching pieces equipped. Applied in `GearSetsListeners` at the end of `HIGHEST` (after CE lanes, before `DamageFinalizerListener`), so `damage-dealt` / `bow-damage-dealt` scale CE flat bonuses, and `damage-taken` stays a separate multiplicative factor.

| Set | PvP `damage-dealt` | `damage-taken` | `mob-damage-dealt` | `bow-damage-dealt` | Other Combat Effects |
| --- | --- | --- | --- | --- | --- |
| Yeti | `+15%` (`1.15x`) | `-7.5%` (`0.925x`) | `0%` | `0%` | None |
| Phantom | `+25%` (`1.25x`) | `0%` | `0%` | `0%` | `SPEED:4` |
| Yijki | `0%` | `-20%` (`0.80x`) | `0%` | `0%` | None |
| Traveller | `+35%` (`1.35x`) | `0%` | `0%` | `0%` | None |
| Grinder | `0%` | `0%` | `+25%` (`1.25x`) | `0%` | `2.0x` mob XP & eligible drops |
| Ranger | `0%` | `-5%` (`0.95x`) | `0%` | `+40%` (`1.40x`, plain `BOW` only) | `SPEED:4` |

---

## 6. Durability Vulnerabilities (Not HP Damage)

See [durability-modifier.md](durability-modifier.md) for the base durability scaling pipeline. These three enchants do **not** add HP damage; on a landed player hit (`MONITOR`), they apply a timed `DurabilityModifier` vulnerability debuff (`1.0 + tier * Multiplier-Per-Tier`). Disintegrate and Demon Forged scale their tier from the finalized pre-armor damage (`event.getDamage()` after `HitAccumulator` finalization, before vanilla armor/Protection mitigation):

| Enchant | Item | Max | Tier Formula (`1..4` cap) | Multiplier Range (Tier 1..4) | Duration | Proc Chance |
| --- | --- | --- | --- | --- | --- | --- |
| Disintegrate | Sword | IV | `clamp(floor(preArmorDamage / 4.0), 1, 4)` | `1.25x` – `2.00x` (`+0.25`/tier) | `5.0s` | `5% + 3%*(L-1)` (`5%`..`14%`) |
| Demon Forged | Axe | IV | `clamp(floor(preArmorDamage / 4.0), 1, 4)` | `1.25x` – `2.00x` (`+0.25`/tier) | `4.0s` | `10% + 5%*(L-1)` (`10%`..`25%`) |
| Eagle Eye | Bow | V | `1` (<15b), `2` (<30b), `3` (<45b), `4` (>=45b) | `1.50x` – `3.00x` (`+0.50`/tier) | `6.0s` | `6% + 3%*(L-1)` (`6%`..`18%`); projectile-only, needs a real arrow shot origin in the impact world |

---

## 7. Not Damage-Affecting (Utility / Non-Damage)

- **Sword**: `Vampire` (flat delayed heal), `Lifesteal` (heal of a `Damage-Share` of the hit's actual health loss, resolved at `MONITOR` after Feign Death and Undying), `Ice Aspect` (Slowness), `Blind` (Blindness), `Featherweight` (Haste), `Nutrition` (saturation), `Obliterate` (launch KB), `Skill Swipe` (XP steal), `Trap` (player sprint stop/lock), `Insomnia` (Slowness/Mining Fatigue/Nausea), `Headless` (head drop), `Inquisitive` (XP mult), `Charge` (kill Speed), `Revenge` (ally-death buffs), `Shackle` (suppresses spawner-mob KB), `Blight` (healing reduction), `Bounty` (Vault payout), `Kill Aura` (WildStacker), `Reforged` (durability), `Training` (mcMMO combat XP), `Hell Forged` (repair).
- **Axe**: `Blessed` (clears debuffs), `Deep Wounds` (scales `Bleed` proc chance `1.25x/1.50x/1.75x` and raises the Bleed stack cap by its level, no direct damage), `Pummel` (AoE Slowness), `Ravenous` (hunger), `Confusion` (Nausea), `Cursed` (Mining Fatigue), `Tree Feller`, `Decapitation`, `Battle Cry` (AoE KB), `Stripper`, `Telepathy`, `Haste`, `Oxygenate`, `Magnet`, `Skilling`, `Reforged`, `Training`, `Hell Forged`.
- **Bow**: `Healing` (ally heal), `Snare` (Slowness), `Pull` (velocity), `Sticky Shot` (cobwebs), `Arrow Lifesteal` (heal), `Pacify` (freezes target Rage gain), `Virus` (extends Poison/Wither, raises their amplifier up to level III by default so they tick faster, & strips Regen), `Teleportation` (ally TP), `Farcast` (melee-defense KB), `Straight Shot` (no gravity), `Tether` (sprint lock / mob Slowness; shares the sprint lock with `Trap`), `Quickdraw` (early full-power release), `Reforged`, `Training`, `Hell Forged`.
- **Armor / Helmet / Chestplate / Leggings / Boots**: `Glowing`, `Aquatic`, `Obsidianshield` (Fire Resistance), `Overload` (+2 max hearts/lvl), `Springs` (Jump Boost I-III), `Gears` (Speed), `Ninja` (double-jump forward dash), `Anti Gravity` (Jump Boost III-V, fall immunity), `Wings` (flight), `Enlightened` (heal), `Frozen` (Slowness), `Nursery` (move heal), `Ender Shift` (low-HP Speed + Health Boost + Regeneration), `Protection` (ally Regen aura), `Hell Forged` (repair), `Commander` (Haste aura), `Implants` (passive heal/hunger), `Blizzard` (Slowness aura), `Sand Storm` (Blindness aura), `Tamer` / `Guardians` / `Infestation` / `Undead Ruse` / `Bee Keeper` (ally mob summons), `Shockwave` (attacker KB), `Blood Lust` (heal), `Recover` (killer buff on death), `Clarity` (blocks Blindness), `Hardened` (durability skip), `Ragdoll` (self KB), `Metaphysical` (Slowness resist), `Angelic` (HoT), `Spirits` (healing blazes), `Spirit Link` (ally heal), `Lifebloom` (death ally heal), `Wade` (water/land movement efficiency).
- **Tools / Hoes (non-combat)**: `Auto Smelt`, `Experience`, `Vein Miner`, `Detonate`, `Fuse`, `Auto Sell`, `Prospector`, `Obsidian Destroyer`, fishing rod `Bait`/`Auto Reel`/`Hook`/`Trophy`, `Excavator`, `Green Thumb`, `Harvester`, `Tiller`, `Planter`.

---

## 8. Gaps / Unverified

- **Vanilla Crit + Strength Ordering**: Exact Paper 1.21 internal ordering between vanilla Strength and critical hits (before `StrengthDamageListener.onStrengthDamage` runs at `NORMAL`) was not inspected in Paper server internals; the worked example notes this assumption.
- **`Inversion` / `Block` Interaction**: Both register at `HIGHEST` before `SwordEnchantments` (`Block` first, then `Inversion`); both check `ignoreCancelled = true`, so a hit cancelled by `Block` will not proc `Inversion`.
- **Crossbow rocket staging**: Crossbow fireworks are `Firework` projectiles, not `AbstractArrow`, so `onShoot`/on-hit bow handling does not see them (only `ShackleListener` stores the firing weapon in the firework PDC for its own enchant). Whether CE bow enchants should follow crossbow rockets, and any Paper `EntityShootBowEvent` force/origin values for crossbow vs bow shots, still need a live staging test.
- **Other projectile consumers**: `RageEnchantments`, `SwordEnchantments`/`AxeEnchantments`, the cross-delivery `BowEnchantments` combat stages (`WeaponHit.fromDamage`) and `ShackleListener` resolve arrows and thrown tridents through the shared `WeaponHit` resolver (with `ShackleListener` also keeping its firework PDC branch for crossbow rockets); `BowEnchantments`' projectile-impact handlers (`onLand`, `onBowBlockImpact`) still use `WeaponHit.arrow`. `GearSetsListeners.firedWeapon` still reads only `AbstractArrow#getWeapon()` (no `BowUtils` snapshot fallback; `bow-damage-dealt` still applies only to plain `BOW`). `DamageModifierListener` does not resolve a projectile weapon; it only classifies non-trident `AbstractArrow` hits as `arrow` for the `Heavy`/`Marksman` lanes.
