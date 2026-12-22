## Enchantments & Features
- Added fishing rod enchantments (`Bait`, `Auto Reel`, `Hook`, `Trophy`), reworked `Curse`, `Ninja`, `Hellfire`, `Double Strike`, `Lifesteal`, `Smoke Bomb`, `Boom`, `Explosive`, `Cactus`, `Blacksmith`, `Rocket Escape`, and `Ender Shift`, and added `Virus` amplifier scaling and `Stormcaller` cooldown.
- Added tier-bound Mystery Dust with 1–10% potency limits and updated `Enchantments.yml` per-enchant `Tuning` sections.
- Exposed the remaining enchantment gameplay values as config-backed tuning (`ClassicEnchantSettings`, extended `*Settings`, `Enchantments.<Name>.Tuning`) with shipped defaults preserving existing behavior.
- Added the standalone combat simulator (`:paper:simulate`), long-running probes (`:paper:probe`), and comparison tooling (`docs/combat-sim.md`).

## Internal changes 🔧
- Split `ArmorEnchantments` into state-owning package-private lane collaborators (`ArmorChestplateDefense`, `ArmorFeignDeath`, `ArmorSupportRuns`, `ArmorPlagueBursts`, `ArmorWornRuns`, `ArmorPieces`, `ArmorAllyPolicy`) behind the existing listener facade, extracted shared effect helpers (`ToolAreaSupport` geometry/veto and Folia traversal guards, `Cooldowns`, `VulnerabilityHit`/`VulnerabilityMath`, `PotionUtil.wornBoostAction`, `EntityUtils.otherPlayer`/`scheduleTerminal`), and optimized combat/aura hot paths.
- Added Folia ownership/chunk-load guards to TreeFeller, Vein Miner and Stripper traversal; isolated `CraftEntity.taskScheduler` scheduling in `EntityUtils.scheduleTerminal`.
- Pinned the Paper API build and preserved shaded service metadata.
- Hardened reload, Folia region scheduling, state persistence, cooldown safety, and `Harvester`/`Tree Feller`/`Overdraw` cleanup.
- Sword, axe, bow and armor damage bonuses now fold into one ordered per-hit calculation and are written to the damage event once, at the end of the HIGHEST listeners, instead of each handler rewriting the hit. Results are unchanged apart from a single 2-decimal rounding (was three). A Last Stand proc additionally commits the earlier lanes once before it grants Absorption/Resistance, so those lanes are not recomputed under the new effect.
- Crouch now reduces the hit's base damage by its share, like Savior, instead of scaling final damage back into base damage (which applied armor twice and could zero a hit).

## Bugs Fixed 🐛
- Fixes [#957](https://github.com/Crazy-Crew/CrazyEnchantments/issues/957)
- Fixed a few issues with support for claims.

Report bugs in this fork at https://github.com/SypherXN/WongFactionsGear/issues
