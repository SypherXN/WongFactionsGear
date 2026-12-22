# Reusable Modules & Building Blocks

Inventory of concrete, reusable mechanics and systems already in `WongFactionsGear` that can be reused by new enchantments, features, or wired into `GearSets` later.

Unless prefixed with `dev/`, all paths live under `paper/src/main/java/dev/sypherxn/customenchantments/paper/`.

---

## 1. Damage Pipeline (`HitAccumulator` & `DamageModifiers`)

| Class | Role | Public / Key API |
| --- | --- | --- |
| `api/utils/HitAccumulator.java` | Per-hit ordered-lane accumulator (`ThreadLocal<WeakHashMap<EntityDamageEvent, Hit>>`). Folds lanes as `((raw*m1+a1)*m2+a2)…` and writes once at the end. | `current(event)`, `finalDamage(event)` (save/set/read/restore probe), `flush(event)`, `multiply(event, m)`, `addFlat(event, a)`, `addBonus(event, requested)`, `clampNonNegative(event)`, `finish(event)` |
| `api/utils/DamageModifiers.java` | Pure damage math + pre-HIGHEST outgoing bonus budget (`OutgoingBonus`, adopted by `HitAccumulator.hit()`). | `applyOutgoingBonus(event, base, requested)`, `reductionFor(...)`, `piecePP`, `sumPP`, `exactChance`, `deathbringerMultiplier`, `outgoingMultiplier`, `baseForFinal` (40-iter bisection), `roundDamage` (ulp guard) |
| `api/utils/DamageModifierSettings.java` | Validated damage-cap settings record (`incomingReductionCapPp = 80`, `bonusDamageCapHp = 0`). | Config-backed immutable record |
| `api/utils/SyntheticHit.java` | Attributed, Folia region-guarded, recursion-guarded re-hit helper (replaces legacy `EventUtils`). | `damage(...)`, `damageBlast(...)`, `isSynthetic()`, `isBlast()` |
| `listeners/DamageFinalizerListener.java` | Single `HIGHEST` finalizer registered after `GearSetsModule.enable()`. Calls `HitAccumulator.finish(event)` for one 2dp round and one `setDamage`. | Automatic |

**Wiring into GearSets:** Any new numeric damage modifier can append a lane (`multiply`, `addBonus`, `addFlat`) in `GearSetsListeners` (or any `HIGHEST` listener registered before `DamageFinalizerListener`) without calling `event.setDamage()`.

---

## 2. Armor, Equipment & Potion Application

| Class | Role | Key API |
| --- | --- | --- |
| `dev/gearsets/service/GearSetsService.java` + `dev/gearsets/logic/PotionPulse.java` | Owned short-duration potion pulsing (`40`-tick refresh, `120`-tick duration). Tracks `ownedPotions` and never overwrites equal/stronger external effects. | `pulsePotions(...)`, `PotionPulse.shouldRefresh(...)` |
| `enchantments/ArmorEnchantments.java` | Equipment-change re-evaluation (`EntityEquipmentChangedEvent`), infinite worn potion stacking (strongest wins), and transient attribute modifiers (e.g., `Wade`). | `onEquip`, `updateEffects`, `applyWornHealthBoost`, `getTopPotionEffects`, `setWadeModifier` / `removeWade` |
| `api/objects/PotionEffects.java` | Lightweight immutable potion descriptor. | `record PotionEffects(PotionEffectType, int duration, int amplifier)` |
| `api/managers/ArmorEnchantmentManager.java` & `BowEnchantmentManager.java` | Config-driven potion/damage descriptor registries for armor and bow enchants. | Manager lookups |

**Wiring into GearSets:** GearSets already uses `PotionPulse` for `potion-effects`. Transient attribute modifiers (like `Wade`'s `WATER_MOVEMENT_EFFICIENCY` / `MOVEMENT_EFFICIENCY`) can be copied cleanly onto `GearSetsService`'s equip/unequip lifecycle without modifying item NBT.

---

## 3. Combat Mechanics

| Mechanic | Where It Lives | How It Works | GearSets Reuse Notes |
| --- | --- | --- | --- |
| **Bleed DoT** | `api/bleed/BleedSystem.java` (`BleedState`, `BleedSettings`, `BleedTickEvent`, `BleedTickLandedEvent`) | Entity-scheduled per-victim `BleedLease`; deals ticks via `SyntheticHit.damage`, applies transient `customenchantments:bleed_slow` `MOVEMENT_SPEED` modifier. | Public `apply(...)`, `stacks(...)`, `isBleeding(...)` — directly callable from a GearSets on-hit handler. |
| **Lifesteal / Heal + Blight** | `SwordEnchantments` (Lifesteal, Vampire), `ArmorEnchantments` (Blood Lust, Enlightened), `BowEnchantments` (Arrow Lifesteal), `BlightState` | Lifesteal and Arrow Lifesteal stage a `HIGHEST` proc and heal at `MONITOR` from the hit's actual final health loss; Vampire and the armor heals use immediate or token-guarded delayed restores; all CE heals route through `BlightState.reduced(...)`. | Add heal calls in `GearSetsListeners` at `MONITOR` (or post-hit) and pass through `BlightState.reduced` so Blight still counters them. |
| **Block / Reflect / Inversion** | `listeners/BlockListener.java`, `listeners/InversionListener.java` | Two-pass cancel + `SyntheticHit` reflection (`Block`) or cancel + heal (`Inversion`). | Must run early in `HIGHEST` (before attacker bonuses) if a set grants block/inversion procs. |
| **Knockback / Pull / Shackle** | `GearSetsListeners` (KB reduction), `ShackleListener` / `ShackleSupport`, `SwordEnchantments` (Obliterate), `ArmorEnchantments` (Shockwave, Ragdoll), `BowEnchantments` (Pull, Farcast) | Velocity scaling or directional fling; custom velocity pushes check `ShackleSupport.suppressesKnockback`. | GearSets already supports `knockback` % reduction; push/pull procs can reuse `ShackleSupport`. |
| **Lethality Saves & Shields** | `api/utils/ChestplateDamageLogic.java`, `ArmorEnchantments` (Tenacity `LOW`, Bulwark `NORMAL`, Last Stand `HIGHEST`, Undying `MONITOR`, Death God, Feign Death), `FeignDeathListener` | Pure `ChestplateDamageLogic.resolve(...)` + `consumesTotem(...)`; `HitAccumulator.finalDamage` probe for mid-hit lethality checks; `HitAccumulator.flush` before granting Resistance/Absorption. | `ChestplateDamageLogic` is pure and directly reusable; any save that grants Resistance/Absorption mid-`HIGHEST` must call `HitAccumulator.flush(event)` first. |
| **AoE / Splash / Allies** | `api/utils/ExplosionHelper.java`, `api/utils/BowBlastContext.java`, `Methods.getNearbyLivingEntities`, `api/managers/AllyManager.java` | Planned explosions (`Blast`, `planImpact`, `explode`), folded bow splash, ally-safe radius queries, and temporary combat summons. | `ExplosionHelper` and `Methods.getNearbyLivingEntities` + `SupportUtils.isFriendly` are ready to call from set procs. |

---

## 4. Durability & Strength Modifiers

- **DurabilityModifier:** `dev/durabilitymodifier/DurabilityModule`, `ArmorDamageListener` (`NORMAL`), `DurabilityMath` (`scale`, `smallestCap`, `probabilisticRound`), `Rule`, `ItemTags`.
  - *Note:* `ArmorDamageListener` has a commented extension point for a future `ArmorDurabilityCalcEvent`, not yet implemented.
- **Timed durability vulnerability:** `enchantments/VulnerabilityHit.java` shares the landed-player-hit proc gate for Disintegrate and Demon Forged. Their settings share tier math through `api/utils/VulnerabilityMath.java`; Eagle Eye shares the multiplier formula but keeps its distance-based trigger. Callers still choose their own settings and apply the effect through `DurabilityModule`.
- **StrengthModifier:** `dev/strengthmodifier/StrengthModule`, `StrengthDamageListener` (`NORMAL`), `StrengthDamage.strengthDamage(damage, level, perLevel)` = `max(0, damage - (3.0 - configured) * level)` (returns damage unchanged for non-positive damage/level; `configured` outside `0.0..3.0` falls back to `1.0`), `Settings` (`strength-damage-per-level`, default `1.0`, clamped range `0.0..3.0`, invalid fallback `1.0`).
  - Owns the post-server-jar Strength trim at `NORMAL` (the jar applies Strength as a `1 + 0.65 * level` multiplier, crit `1.5x`, flat Sharpness after). The module is independent of `dev.sypherxn`; `CustomEnchantments` injects the skip predicate `event -> SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)`.
  - Config `strength.yml` is written to the plugin data folder and reloaded with `/strengthmodifier reload` (permission `strengthmodifier.admin`, default OP).
- **CE durability utilities:** `ToolEnchantments.preventsWear` (`Reforged`), `ArmorEnchantments.onArmorWear` (`Hardened` at `HIGH`), `Methods.wearArmor` (region-guarded vanilla `damageItemStack`), `Methods.removeDurability`.
- **Tool areas:** Package-private `enchantments/ToolAreaSupport.java` shares oriented area geometry for Detonate, Excavator, Tiller and Harvester. Detonate, Vein Miner, Excavator and TreeFeller share its cancellable mass-break event dispatch. Its `loadedBlock` and `ownedAndLoaded` guards check region ownership and chunk load before reading blocks (used by TreeFeller, Vein Miner and Stripper traversal). Traversal, protection, payout and item wear stay with each listener.
- **Wiring into GearSets:** GearSets pieces can already be tagged with `durabilitymodifier:multiplier` / `durabilitymodifier:max_loss` PDC keys or matched via `durability.yml` rules without code changes.

---

## 5. PDC Tagging & Item Identification

| Namespace | Keys & Types | Owner |
| --- | --- | --- |
| `customenchantments` | `DataKeys` enum (e.g., `customenchantments:customenchants` JSON string, `customenchantments:stored_enchantments` for books) | `api/enums/pdc/DataKeys.java`, `EnchantmentBookSettings.java` |
| `gearsets` | `gearsets:set` (`STRING`), `gearsets:piece` (`STRING`) | `GearSetsService` (`tagsOf`, `setFor`), `SetDetector.resolve`, `ItemFactory.create` |
| `durabilitymodifier` | `durabilitymodifier:multiplier` (`DOUBLE`), `durabilitymodifier:max_loss` (`INTEGER`) | `dev/durabilitymodifier/ItemTags.java` |

All three namespaces coexist safely on the same `ItemStack`.

---

## 6. Faction, PvP, Region & Recursion Guards

- **`support/SupportUtils.java`:** Service-registry wrapper (`ModRegistry`) over GriefPrevention, WorldGuard, mcMMO, FactionsUUID, PlotSquared, Towny, Lands, and SuperiorSkyBlock.
  - Key methods: `isFriendly`, `isTerritory`, `isOwner`, `isMember`, `isCombatEnabled`.
  - Adding a new territory/faction provider only requires registering a `TerritorySupport` / `FactionsSupport` implementation — no edits to `SupportUtils`.
- **Recursion guards:** Prefer `SyntheticHit` for all new damage-dealing mechanics. Legacy `api/utils/EventUtils` (`ignoredEvents`/`ignoredUUIDs`) exists for older `Methods.entityEvent` paths.
- **Folia thread safety:** `Bukkit.isOwnedByCurrentRegion(...)` guards live entity/item reads across listeners, with cross-region mutations hopped via entity schedulers through public `EntityUtils.scheduleTerminal(...)` (e.g., `ArmorEnchantments.runOnOwner` delegates to it).

---

## 7. Cooldowns, Proc RNG & Visuals

- **Proc & permission gate:** `EnchantUtils.isEventActive(...)` (checks active state + `ProcTest` bypass + deny permission + `CEnchantments.chanceSuccessful` + cancellable `EnchantmentUseEvent` + `ProcNotify`). `EnchantUtils.isAuraActive` adds a 3s per-enchant cooldown.
- **Cooldown convention:** `api/utils/Cooldowns.java` provides a monotonic millisecond clock, inclusive readiness and atomic claims. Settings define timing; the listener owns storage and decides what survives reload or reconnect. Keep clock units consistent and leave staged hit reservations and success-only commits in their own paths.
- **Testing & feedback:** `ProcTest` (atomic forced-proc toggle) and `ProcNotify` (`OFF`/`ACTIONBAR`/`CHAT`, 100ms dedupe).
- **Visuals:** `Methods.spawnExplodeParticles`, `Methods.fireWork`, `Methods.playItemBreak`, and `GearSetsModule.spawnAura` (feet-level `DUST` or configured particle). *(Note: `dev/gearsets/visual/GlowManager.java` is a comment-only placeholder; scoreboard glow is intentionally omitted to avoid name-tag team conflicts.)*

---

## 8. How to Add New Effects to GearSets

`GearSet.Effects` is a closed Java `record`. Adding a new configurable set effect requires updating four internal places:

1. `dev/gearsets/config/GearSet.java` — add field(s) to `GearSet.Effects`.
2. `dev/gearsets/config/SetConfig.java` — parse and validate the new YAML key(s) in `parseEffects`.
3. `dev/gearsets/item/ItemFactory.java` — display the bonus in generated piece lore.
4. `dev/gearsets/listener/GearSetsListeners.java` and/or `dev/gearsets/service/GearSetsService.java` — consume the field on combat/tick events (using `HitAccumulator` for damage lanes, `BleedSystem` / `ExplosionHelper` / `SupportUtils` / `BlightState` as needed).
