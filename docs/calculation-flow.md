# Overall Calculation Flow

End-to-end order of damage, durability, healing, and re-entry calculations across `CustomEnchantments`, `GearSets`, `DurabilityModifier`, and `StrengthModifier`.

> **Configurable defaults:** Effect numbers in this document are shipped defaults unless marked fixed. Per-enchant tunables live under `Enchantments.<Enchant>.Tuning.*` in `Enchantments.yml`; missing keys keep the default, and invalid values warn and fall back. Legacy `CosmicEnchants.<Section>.*` keys in `config.yml` remain as deprecated fallbacks. See [damage-calculations.md](damage-calculations.md) for the full caveat.

> **Ordering note:** Bukkit/Paper dispatches priority buckets `LOWEST → LOW → NORMAL → HIGH → HIGHEST → MONITOR`, running listeners within each bucket in registration order (`CustomEnchantments`). At `NORMAL`, `StrengthModule.enable()` is called before `ArmorEnchantments` is registered so Strength trimming runs before Bulwark. `GearSetsListeners` is the last `HIGHEST` damage lane only because `GearSetsModule.enable()` runs immediately before `DamageFinalizerListener` is registered.

---

## 1. High-Level Combat Hit Pipeline

```mermaid
flowchart TD
    A["LOWEST: Venom burst (spends first slice of outgoing budget)"] --> B["LOW: Tenacity (final-damage retarget)"]
    B --> C["NORMAL: StrengthModifier trim (after server jar Strength) + Bulwark (stages claim, retargets final damage)"]
    C --> D["HIGH: Aegis, Creeper Armor, KillAura unstack"]
    D --> E["HIGHEST: Block / Inversion (early cancel)"]
    E --> F["HIGHEST Lanes/Handlers:<br/>DamageModifier -> Rage -> Sword -> FeignDeath -> Armor -> Ally -> Axe -> Bow -> Deflect -> GearSets"]
    F --> G["HIGHEST Final: DamageFinalizerListener<br/>(HitAccumulator.finish: single 2dp round + setDamage)"]
    G --> H["MONITOR: Double Strike (queues separate next-tick second hit),<br/>Disintegrate, Demon Forged, Bleed/Pummel/Cleave, Blast Fold, FeignDeath retry,<br/>Bulwark commit, Undying, Blacksmith wear and repair commit, Tether, Venom,<br/>Arrow Lifesteal, Sword Lifesteal, Sticky Shot, Anti Gank tracking, Aegis/Ragdoll/Farcast/Eagle Eye records"]
```

---

## 2. Core `HitAccumulator` & Math Rules

- **Ordered lane folding:** Lanes fold strictly in registration order as `((raw * m1 + a1) * m2 + a2)…` inside `HitAccumulator` (`ThreadLocal<WeakHashMap<EntityDamageEvent, Hit>>`).
- **Single write & single round:** `DamageFinalizerListener` (`HIGHEST`, registered last) calls `HitAccumulator.finish(event)`, which rounds once to 2 decimal places (`DamageModifiers.roundDamage` with a `Math.ulp(damage) >= 0.01` guard) and skips `event.setDamage()` on a no-op.
  - *Exception:* When `Last Stand` triggers in `ArmorEnchantments`, it calls `HitAccumulator.flush(event)` before granting Absorption/Resistance so vanilla mitigation sees the accumulated damage; a `Last Stand` proc therefore writes twice (flush + finalizer).
- **Shared outgoing bonus budget:** `Venom` (`LOWEST`) calls `DamageModifiers.applyOutgoingBonus(...)`, creating an `OutgoingBonus` budget (`bonusDamageCapHp`, `0` = uncapped). `HitAccumulator.hit()` adopts that budget so every `HIGHEST` `addBonus(...)` lane (`Marksman×Deathbringer`, `Assassin×Enrage×Greatsword`, `Execute`, `Thundering Blow`, `Longbow`, `Sniper`, `Barbarian`/`Insanity`, `Devour`) shares one cap per hit. Penalties below `1.0` (e.g., `Assassin` penalty) use `multiply(...)` and never draw from the budget.
- **Mid-hit final-damage probes:** `HitAccumulator.finalDamage(event)` temporarily writes the current accumulated base damage, reads `event.getFinalDamage()`, and restores the original value in `finally`. Used by `Insomnia`, `Feign Death`, `Death God`, `Last Stand`, and `Arrow Deflect`.
- **Base-space vs final-space:**
  - `Crouch` is a **base-space** `HitAccumulator.multiply` in `HIGHEST` (deliberately *not* a final-damage scale).
  - `Tenacity` (`LOW`), `Bulwark` (`NORMAL`), and `Undying` (`MONITOR`) retarget **final damage** using `DamageModifiers.baseForFinal` (40-iteration bisection).

---

## 3. Step-by-Step `EntityDamageEvent` Dispatch Order

`WeaponHit.fromDamage` resolves the player attacker, their main-hand item and its stored enchant levels for melee stages (`ENTITY_ATTACK`/`ENTITY_SWEEP_ATTACK`), and the projectile's player shooter and recorded firing weapon (`AbstractArrow#getWeapon`, `Trident#getItemStack`, falling back to the `BowUtils` shot snapshot) for `PROJECTILE` `AbstractArrow`/`Trident` hits, classifying delivery as `MELEE`, `ARROW` or `TRIDENT`. It checks Folia region ownership of victim, direct damager and shooter before any live weapon/enchant read. Item types restrict book application, not these procs: Execute works on an axe, Rekt works on a sword, and a melee swing or projectile fired from an item can trigger any generic combat effect stored on it. Each stage still checks its own mechanics (e.g. direct hit, victim type or held item), and a missing attacker, shooter, weapon or enchant map never activates and never rolls.

Rage, Sword, Axe and the cross-delivery Bow combat stages (below) share `WeaponHit.fromDamage`. Generic combat bow effects (`Pull`, `Piercing`, `Snare`, `Poison Shot`, `Venom`, `Virus`, `Tether`, `Longbow`, `Unfocus` application, `Pacify`, `Arrow Lifesteal`, `Infernal` and cooldown-gated (`3.0s`, no chance roll) `Explosive` entity-hit splash, direct-target `Hellfire` and `Boom`'s post-hit explosion) therefore work on both melee and projectile hits. Mechanic-locked bow enchants still require their own event/data and are not cross-delivered: draw/shot (`Quickdraw`, `Overdraw`, `Multi Arrow`, `Straight Shot`), projectile shot-data (`Sniper`, `Eagle Eye`), projectile-impact (`Sticky Shot`, `Lightning`, `Healing`, `Teleportation`) and defensive (`Farcast`, `Arrow Break`, `Arrow Deflect`). `Unfocus`'s outgoing reduction still applies only when the reduced attacker fires an arrow/projectile (not on their melee hit). `WeaponHit.arrow` remains for the projectile-impact handlers (`onLand`, `onBowBlockImpact`); `onBowBlockImpact` also fires `Boom` and `Explosive` (spending its cooldown) when an arrow hits a block. Boom's blast passes each struck victim (not the landed hit's direct target) to `applyBlastStatuses`, which applies the status-only bow enchants directly.

Rage, Sword and Axe remain separate listeners: Block resolution, Feign Death and Armor run between the Sword and Axe stages at `HIGHEST`. Sharing the resolver does not move any item read or proc into an earlier priority. Bleed/Pummel/Cleave keep their `HIGHEST` weapon context rather than re-reading the hand at `MONITOR`. Light bow stages also keep their Bukkit priorities: `onVenomHit` at `LOWEST`, `Quickdraw` at `LOW`, `onLand` at `HIGHEST` (`ProjectileHitEvent`), and the `MONITOR` callbacks stay explicit. `onArrowHit` keeps its cancellation guard between `onArrowDamage` and `onBowDamageModifiers`.

### `LOWEST`
1. `ArmorEnchantments.onPlayerFallDamage` — fall damage only.
2. `BowEnchantments.onVenomHit` — resolves a melee or projectile hit via `WeaponHit.fromDamage`, rolls `Venom` once, spends the first slice of the outgoing bonus budget via `DamageModifiers.applyOutgoingBonus`, and stages `PendingVenom` (poison lands at `MONITOR`; deferred `Virus` runs after it).

### `LOW`
3. `ArmorEnchantments.onTenacity` — final-damage cut via `targetFinalDamage`.

### `NORMAL`
4. `StrengthDamageListener.onStrengthDamage` (`StrengthModifier`) — trims the server jar's post-Strength damage to `strength-damage-per-level` HP/level (default `1.0`, valid `0.0..3.0`, fallback `1.0`) via `StrengthDamage.strengthDamage` = `max(0, damage - (3.0 - configured) * L)`, before `HIGHEST` multipliers. Registered before ArmorEnchantments so Bulwark sees the trimmed final damage.
5. `ArmorEnchantments.onBulwark` — retargets final damage and records `BulwarkClaim` (cooldown is not spent yet).

### `HIGH`
6. `ArmorEnchantments.onAegisHit` & `onExplosionDamage` (`Creeper Armor`).
7. `KillAuraListener.onUnstack` (when WildStacker is present).

### `HIGHEST` (Accumulator Lanes)
8. `BlockListener.onHit` — cancels hit and stages reflection.
9. `InversionListener.onInversion` — cancels hit and heals victim before any attacker procs run.
10. `DamageModifierListener.onDamage` — **first `HitAccumulator` lane**:
    - Incoming reduction: `Heavy` (arrows only) / `Armored` / `Tank` (via `DamageModifiers.reductionFor`) + `Valor`, summed and capped at `incomingReductionCapPp` (`80pp`), applied via `HitAccumulator.multiply(event, 1 - pp / 100)`.
    - Outgoing: `Marksman` × `Deathbringer` via `HitAccumulator.addBonus`.
11. `RageEnchantments.onDamage` runs after the shared layer, saving the current base before `Rage` multiplies; then `SwordEnchantments.onPlayerDamage`:
    - Reads the saved post-shared-layer, pre-Rage and pre-sword-bonus base for Double Strike, falling back to the current base when Rage did not multiply; a landed hit later seeds its second hit with half that value.
    - `Fast Turn`, `Insomnia` (gated on `finalDamage > 0`), `Lifesteal` proc (staged; the heal waits for `MONITOR`), `Vampire` delayed flat heal.
    - Duel enchants: `Assassin×Enrage×Greatsword` (`addBonus`), `Assassin` < 1 penalty (`multiply`), `Execute` (`addBonus`), `Thundering Blow` flat (`addBonus`, still budgeted), `Double Strike` (stages `PendingStrike(baseDamage)`; `MONITOR` claims the cooldown and schedules a separate real next-tick second hit for `50%` of it, clearing the victim's hurt window so the full pipeline, on-hit procs and defenses apply again; the second hit cannot chain Double Strike).
12. `BlockListener.onHitResolved` — fires `SyntheticHit.damage` reflection only if the hit is still cancelled.
13. `FeignDeathListener.onDamage` — calls the trigger predicate, which probes `finalDamage`, cancels + zeroes if lethal, and records a retry flag (`TRUE` or absent).
14. `ArmorEnchantments.onPlayerDamage` — armor potion/damage enchants (`multiply`), `Dodge` cancel, **`Crouch`** base-space `multiply`, `Shockwave`, `Death God` (`health <= finalDamage`), `Rocket Escape`, `Wither`, `Enlightened`, `Molten`, `Diminish` (`multiply 0.5`), `Cactus`, `Curse` (between `Cactus` and `Stormcaller`), `Stormcaller` (per-wearer `5.0s` cooldown), attacker `Leadership` (`addFlat`). **`Last Stand`** is a separate registered `HIGHEST` handler `ArmorEnchantments.onLastStand(EntityDamageEvent)` delegating to `ArmorChestplateDefense` (probe + `HitAccumulator.flush` + Absorption/Resistance).
15. `AllyEnchantments` (`onAllySpawn` cancel path), then `AxeEnchantments.onPlayerDamage` — `Rekt` (`multiply`), `Anti Gank×Rogue` (`multiply`), `Barbarian`/`Insanity` matchup bonus (`addBonus`), then `Devour` (`addBonus`, `(level + 1) * Bleed stacks%`). `Blacksmith` only rolls here and never changes damage; its enemy armor wear and repair commit at `MONITOR` after Feign Death and Undying (before Tether/Venom/Lifesteal/Sticky Shot), and Bleed/Pummel/Cleave defer to `MONITOR`. A separate `HIGHEST` handler `AxeEnchantments.onArrowBreak` cancels incoming Arrow/SpectralArrow hits.
16. `BowEnchantments`: one explicit `HIGHEST` dispatcher `onArrowHit` runs `onArrowDamage` first (projectile-only overdraw `multiply` and `Sniper` headshot; cross-delivery `Pull`, generic bow potion/damage lanes, `Virus` deferral, `Tether` staging) and then `onBowDamageModifiers` (projectile-only `Unfocus` `multiply` for any living shooter, independent of player weapon resolution; cross-delivery `Longbow` `addBonus`). Both stages resolve melee and projectile hits via `WeaponHit.fromDamage` so the weapon's material does not gate them; a cancelled hit skips `onBowDamageModifiers`. `onVenomHit` (`LOWEST`) and `onLandedBowDamage` (`MONITOR`) use the same resolver; `onLand` and `onBowBlockImpact` stay projectile-impact handlers on `WeaponHit.arrow`.
17. `DefensiveArmorListener.onArrowDamage` — `Arrow Deflect`: inside the active window (`blocks(...)`), cancels only when `HitAccumulator.finalDamage(event) > 0` (otherwise nothing); outside the window, stages `pendingArrowHits`; `onDamageTick` (poison/wither cancel + `Ender Walker`).
18. **`GearSetsListeners.onDamage`** — last damage lane: attacker `damageDealt` (+ `bowDamageDealt` for plain `BOW` arrows), then victim `damageTaken`, mob branch (or the no-attacker/self branch with victim `damageTaken` only), then `HitAccumulator.clampNonNegative` (zero floor).
19. **`DamageFinalizerListener.onDamage`** — `HitAccumulator.finish(event)` (single 2dp round, single `setDamage`).

### `MONITOR` (Post-Hit Observers & Explicit Callbacks)
20. Listener-owned `MONITOR` observers: `SwordEnchantments` (`Double Strike` cooldown claim + separate next-tick half-base second hit with the victim's hurt window cleared, `Disintegrate` timed durability vulnerability), `ArmorEnchantments` (`Blood Lust`, `Aegis` record, `Ragdoll`, `onFeignHit`, `onWornDamage`, `onSupportDamage`), `AxeEnchantments` (`Demon Forged` timed durability vulnerability, `Bleed`/`Pummel`/`Cleave`, `Anti Gank` tracking; the `Blacksmith` wear and repair commit is registered explicitly after Undying, not annotated), `BowEnchantments` (`Farcast`, cross-delivery `Infernal`/`Explosive` blast fold + direct-target Hellfire ignite/`Cauterize` + `Unfocus`/`Pacify` application + `Arrow Lifesteal` staging, `onArrowDrawConsumed`, projectile-only `Eagle Eye`), `ShackleListener`, `KillAuraListener.onDamage` (attribution tracking), `DefensiveArmorListener` (`Arrow Deflect` window arming, `Creeper Armor` folded blast reduction via `BowBlastContext`).
21. Explicit `MONITOR` callbacks registered in `CustomEnchantments`, in order:
    - `feignDeath.onDamageResolved` (retries only if `HIGHEST` was "eligible, not yet lethal") → `feignDeath.clearDamage` (cancelled-hit cleanup, `ignoreCancelled=false`)
    - `armorEnchantments.onBulwarkResolved` (commits cooldown only if uncancelled and `finalDamage > 0`)
    - `armorEnchantments.onUndying` (last-chance save: retargets final damage, restores `leaveHealthHp` floor, claims cooldown)
    - `axeEnchantments.onBlacksmithRepair` (`ignoreCancelled=false` so cancelled hits clean the pending roll; after Feign Death and Undying, before the callbacks below)
    - `bow.onTetherResolved`, `bow.onVenomResolved` (poison + deferred `Virus`), `bow.onArrowLifestealResolved`, `sword.onLifestealResolved` (sword `Lifesteal`: heals `Damage-Share[level]` of `min(finalDamage, victim health)`, capped at max health, through `BlightState.reduced`; delivered on cancelled hits to drop the staged proc; nothing if cancelled or `finalDamage <= 0`; a Double Strike second hit is its own hit and rolls its own Lifesteal), `bow.onStickyShotResolved` (`ignoreCancelled=true`)

---

## 4. Parallel & Post-Hit Flows

### Armor & Tool Durability (`PlayerItemDamageEvent`)
Runs independently of `EntityDamageEvent` (vanilla fires up to 4 separate events per hit—one per armor slot—with no cross-piece total clamp):
1. **`NORMAL` — `ArmorDamageListener` (`DurabilityModifier`):** skip-chance short-circuit → PDC (`durabilitymodifier:*`) or `durability.yml` rule lookup → `DurabilityMath.scale` + `probabilisticRound`.
2. **`HIGH` — `ArmorEnchantments.onArmorWear` (`Hardened`):** rolls per-point skip against the *already-scaled* durability loss (cancels or shrinks).
3. **`HIGHEST` — `ToolEnchantments.onReforgedWear` (`Reforged`):** cancels tool wear (discards any prior scaling).

### Healing, `Blight` & `Cauterize`
Healing never modifies `HitAccumulator`. `Lifesteal`, `Vampire`, `Blood Lust`, `Enlightened`, `Arrow Lifesteal`, and `Ender Walker` all scale through `BlightState.reduced(...)`. `BlightState` keeps separate timed entries for `Blight` and Hellfire's `Cauterize`, so the two coexist and the strongest still-active reduction applies; each expires on its own window and `clear` (quit, death, world change) drops both. Blood Lust reads existing victim Bleed stacks before Axe's `MONITOR` observer applies any new stack; its tick trigger uses the stacks from the landed tick. Vanilla `EntityRegainHealthEvent` is scaled at `HIGH` by `SwordEnchantments.onRegainHealth` for both sources.

### `SyntheticHit` Re-Entry Gating
Bleed ticks (`BleedSystem`), `Block` reflections (`BlockListener`), and bow lightning (`BowEnchantments`) deal damage through `SyntheticHit.damage(...)`, which sets a thread-local `Provenance` (`COMBAT` / `BLAST`) around `victim.damage(...)`. CE combat listeners check `SyntheticHit.isBleedTick()` / `SyntheticHit.isSynthetic()` (and legacy `EventUtils.isIgnoredEvent`) and exit immediately, so synthetic hits do not re-trigger CE procs while still respecting vanilla armor and protection plugins.

### Knockback & Mob Death Rewards
- **Knockback:** `ShackleListener` (`HIGHEST` on `EntityKnockbackByEntityEvent`, plus `MONITOR` on `EntityShootBowEvent` (`onFireworkShot`) stashing the firing weapon for firework rockets) and `GearSetsListeners` (`HIGHEST`, `knockback` % reduction) run on knockback events; manual velocity pushes (`Obliterate`) query `ShackleSupport.suppressesKnockback`.
- **Mob death:** `GearSetsListeners.onMobDeath` (`LOWEST` on `EntityDeathEvent`) scales XP and drops for active mob-bonus sets.
