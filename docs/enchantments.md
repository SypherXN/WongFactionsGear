# CustomEnchantments — Complete Enchantment Reference

All **174** enchantments defined in `CEnchantments.java` and `Enchantments.yml` are enabled by default (`Enabled: true`). Base/default enchant limit per item is `9` (`config.yml`).

## Global Mechanics

- **Chance formula (`ProcMath.java`):** `chance + chanceIncrease * (level - 1)`, rolled against `0..99` (`<= scaledChance` passes for legacy rolls; Deathbringer and Rekt use `< scaledChance`).
- Upgrading the plugin does not overwrite a server's installed `Enchantments.yml`. Copy the updated tuning, chance, and lore fields into that file to adopt the new defaults without losing local settings.
- **Shared damage caps (`config.yml`, `DamageModifiers`, `HitAccumulator`):**
  - `Incoming-Reduction-Cap-PP`: `80.0%` additive cap across `Valor`, `Armored`, `Heavy`, and `Tank`.
  - `Bonus-Damage-Cap-HP`: `0.0` (uncapped by default; when positive, caps total outgoing bonus HP across `Venom` + `HIGHEST` bonus lanes).
- **Heal reduction (`BlightState`):** `Blight` and Hellfire's `Cauterize` each keep a timed healing-received reduction; both scale all CE heals and `EntityRegainHealthEvent`. They coexist and the strongest active reduction applies, and both clear on quit, death and world change.
---

## Boots

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Gears** (`GEARS`) | Legendary | 3 | Equipped | Infinite `SPEED` at `level`. |
| **Wings** (`WINGS`) | Legendary | 1 | Passive / Move | Grants flight in non-blacklisted worlds; grounds wearer if a visible nearby enemy is present. |
| **Rocket Escape** (`ROCKET_ESCAPE`) | Elite | 3 | On-damaged | At `<= 30%` max HP, launches wearer up after 1 tick (`Y = [4.5, 5.0, 5.5]`), grants fall immunity, explosion particle, and heals up to 10 HP (`0.2 HP/tick` for 50 ticks, capped at current max). CD: `[30, 25, 20]s`. |
| **Springs** (`SPRINGS`) | Elite | 3 | Equipped | Infinite `JUMP_BOOST` at `level` (Jump Boost I–III; strongest worn Jump Boost wins). |
| **Anti Gravity** (`ANTIGRAVITY`) | Elite | 3 | Equipped | Infinite `JUMP_BOOST` at `level + 2` (Jump Boost III–V); negates all fall damage while worn. |
| **Ender Walker** (`ENDER_WALKER`) | Ultimate | 5 | On-damaged | Cancels `POISON` and `WITHER` damage ticks; levels IV–V heal `0.5 HP` per cancelled tick (1s shared CD). |
| **Metaphysical** (`METAPHYSICAL`) | Ultimate | 4 | Passive | Resists external `SLOWNESS` with `[30, 50, 70, 90]%` chance (ignores self/infinite CE armor effects). |
| **Wade** (`WADE`) | Elite | 3 | Equipped | Transient attributes: `+0.15/lvl` `WATER_MOVEMENT_EFFICIENCY` (cap `0.75`), `+0.05/lvl` `MOVEMENT_EFFICIENCY` (cap `0.25`). |

*(Boots can also roll **Ender Shift** — see Helmet & Boots.)*

---

## Helmet & Boots

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Ender Shift** (`ENDER_SHIFT`) | Unique | 3 | Ticking | Uses highest worn level across helmet/boots. At `<= 35%` max HP, grants `SPEED` (I/I/II), `HEALTH_BOOST I` (+4 max HP) and `REGENERATION` (I/I/II) for `5s` (refreshed); clears above `40%` max HP. |

---

## Helmets

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Glowing** (`GLOWING`) | Simple | 1 | Equipped | Infinite `NIGHT_VISION`. |
| **Aquatic** (`AQUATIC`) | Simple | 1 | Equipped | Infinite `WATER_BREATHING I`. |
| **Implants** (`IMPLANTS`) | Ultimate | 3 | Ticking | Every `[6, 5, 4]s`, restores `1.0 HP` and `1` food point if below max. |
| **Commander** (`COMMANDER`) | Unique | 5 | On-move | Grants wearer and allies within `4 + level` blocks `HASTE II` for `3s`. |
| **Destruction** (`DESTRUCTION`) | Legendary | 5 | Ticking (`10% + 5%/lvl`) | Every `3s`, rolls to deal `3.0 HP` (`SyntheticHit`) to 1 random enemy within `4` blocks (optional `SLOWNESS I` ships disabled). |
| **Drunk** (`DRUNK`) | Legendary | 3 | Equipped | Infinite `STRENGTH`, `MINING_FATIGUE`, `SLOWNESS` at `level`. |

---

## Chestplates

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Blood Lust** (`BLOODLUST`) | Legendary | 6 | On-hit / bleed (`5% + 3%/lvl`) | On your landed melee hit or a landed enemy Bleed tick within `3` blocks per axis (7×7×7), heals `0.5 HP` per active Bleed stack on the victim (no stacks, no heal; `1s` shared CD). |
| **Spirit Link** (`SPIRIT_LINK`) | Elite | 5 | On-damaged (`10% + 5%/lvl`) | Heals allies within `6` blocks (excludes wearer) for `1.0 + 0.25 * (level - 1) HP` (2s CD). |
| **Curse** (`CURSE`) | Unique | 5 | On-damaged by a living attacker (`10% + 5%/lvl`, same as Frozen), with a `6.0s` per-wearer cooldown (`Tuning.Cooldown-Seconds`, `0` turns it off) | Gives the attacker `MINING_FATIGUE` for `[3, 4, 5, 6, 7]s` at amplifier `[0, 0, 0, 1, 1]` (`Tuning.Duration-Seconds` / `Tuning.Amplifier`). Vanilla Mining Fatigue also cuts attack speed `10%` per level. A stronger (or equally strong and longer) Mining Fatigue the attacker already has is never downgraded. The wearer is never touched. The cooldown mirrors Frozen's: one per wearer shared by every worn piece (through the same `DebuffCooldown`), checked before the chance roll so a cooling-down wearer gets no proc notification, and started only by an accepted roll. A hit the attacker's stronger Mining Fatigue would make pointless (and is on the wearer's region) never rolls, so it neither notifies nor spends the cooldown. Unlike Frozen the length is tunable (Frozen derives its 6s from its 3s effect). Cleared on quit, death, world change and reload. **Upgrade note:** this replaces the old always-on low-health buff (Strength I + Slowness I + Resistance I, `II` at V, at `<= 20/25/30/35/40%` HP, gap-filling only). The old `Tuning.Trigger-PP` and `Tuning.Hysteresis-PP` keys are gone and ignored; servers that merged `Enchantments.yml` by hand should add `Duration-Seconds`, `Amplifier` and `Cooldown-Seconds` (without them the defaults apply, including the new `6s` cooldown). The chance defaults come from the `CEnchantments` enum (`10`, `+5`/lvl); a `Chance-System` block is optional and only overrides them, so an old merged Curse entry without one keeps working at `10% + 5%/lvl` (it does not stay always-on). The old effect only filled gaps, so a chestplate that also carried `Hulk` (which already supplies Strength, Slowness and Resistance) never got a Curse effect for those types; there is no Curse/Hulk interaction any more. Not simulated: Mining Fatigue only changes attack speed and digging, which the fixed-cadence duel does not model (`EnchantAudit.EXCLUDED`). |
| **Last Stand** (`LAST_STAND`) | Ultimate | 1 | On-damaged | If hit would leave wearer `<= 20%` max HP, flushes accumulator and grants `ABSORPTION II` (`5s`) + `RESISTANCE I` (`4s`). CD: `75s`. |
| **Bulwark** (`BULWARK`) | Elite | 3 | On-damaged (`NORMAL`) | Reduces final damage on next uncancelled hit by `30% + 10% * (level - 1)` (cap `75%`); `9s` CD spent at `MONITOR`. |
| **Undying** (`UNDYING`) | Legendary | 1 | On-damaged (`MONITOR`) | Retargets lethal final damage to leave `1.0 HP` (prevents Totem use). CD: `30s`. |
| **Tenacity** (`TENACITY`) | Ultimate | 3 | On-damaged (`LOW`) | Strictly below `50%` HP, reduces final damage by a flat `10% * level` (cap `35%`); no reduction at or above `50%`. |
| **Hulk** (`HULK`) | Legendary | 2 | Equipped | Infinite `STRENGTH`, `RESISTANCE`, `SLOWNESS` at `level`. |

---

## Leggings

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Lifebloom** (`LIFEBLOOM`) | Unique | 5 | On-death (`10% + 5%/lvl`) | Fully heals allies within `8` blocks on wearer's death. |
| **Plague Carrier** (`PLAGUE_CARRIER`) | Unique | 8 | Ticking | At `<= 30%` max HP, poisons unpoisoned enemies within `4` blocks (`POISON I`, `4s`) and spawns passive creepers that burst after `4s` for `4.0 HP` in `3` blocks. `60s` CD; re-arms above `50%` HP or 10m timeout. |

---

## Armor (All Pieces)

### Passive Stat / Potion / Utility
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Ninja** (`NINJA`) | Elite | 2 | Double jump | After a real grounded jump, pressing jump again mid-air dashes forward approximately `2 * level` blocks (`I` ~2, `II` ~4) along horizontal facing, as a horizontal velocity impulse (vanilla physics handles walls; open-air distance only, no teleport). Once per airtime; `7s` per-player cooldown, spent when the dash fires; strongest worn level only. Blocked by Trap/Tether sprint locks, creative/spectator, and flight/allow-flight. No `SPEED` or `HEALTH_BOOST`. |
| **Overload** (`OVERLOAD`) | Legendary | 5 | Equipped | Infinite `HEALTH_BOOST` at `level` (+2 hearts/lvl; strongest worn wins). |
| **Obsidianshield** (`OBSIDIANSHIELD`) | Elite | 1 | Equipped | Infinite `FIRE_RESISTANCE`. |
| **Cyborg** (`CYBORG`) | Elite | 1 | Equipped | Infinite `SPEED I`, `STRENGTH II`, `JUMP_BOOST I`. |
| **Clarity** (`CLARITY`) | Elite | 3 | Passive | Cancels `BLINDNESS` effects with level `<= highest(3, wornLevel)`. |
| **Hardened** (`HARDENED`) | Elite | 3 | On-armor-wear (`HIGH`) | Each remaining durability wear point has `[10, 20, 30]%` chance to be skipped. |
| **Nursery** (`NURSERY`) | Simple | 5 | On-move (`5% + 5%/lvl`) | Heals `1.0 HP` at most once per `20` ticks. |
| **Protection** (`PROTECTION`) | Ultimate | 5 | On-move | Grants wearer and allies within `4 + level` blocks `REGENERATION I` for `3s`. |

### Damage Reduction & Outgoing Multipliers
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Valor** (`VALOR`) | Ultimate | 5 | On-damaged | `-1.125% * level` incoming damage per piece while holding a sword (shares 80pp cap). |
| **Armored** (`ARMORED`) | Legendary | 4 | On-damaged | `-1.85% * level` incoming sword melee damage per piece (shares 80pp cap). |
| **Heavy** (`HEAVY`) | Unique | 5 | On-damaged | `-2.0% * level` incoming arrow damage per piece (shares 80pp cap). |
| **Tank** (`TANK`) | Ultimate | 4 | On-damaged | `-1.85% * level` incoming axe melee damage per piece (shares 80pp cap). |
| **Marksman** (`MARKSMAN`) | Ultimate | 4 | On-bow-hit | `+1.5% * level` outgoing arrow damage per piece, capped at `25%`. |
| **Deathbringer** (`DEATHBRINGER`) | Legendary | 3 | On-hit (`3% + 2%/lvl`/pc) | Each piece rolls (`0..99 < chance`); `>= 1` proc multiplies outgoing hit by `1.5×` once. |
| **Diminish** (`DIMINISH`) | Legendary | 5 | On-damaged (`15% + 5%/lvl`/pc) | Halves incoming base damage (`× 0.5`) per procced piece. |
| **Crouch** (`CROUCH`) | Ultimate | 3 | On-damaged (`10% + 5%/lvl`/pc) | While sneaking, scales incoming base damage by `max(0, 1 - (0.10 + 0.05 * level))` per procced piece. |
| **Leadership** (`LEADERSHIP`) | Ultimate | 5 | On-hit (`10% + 5%/lvl`/pc) | Adds `+0.5 HP` flat damage per friendly player within `4 + level` blocks. |
| **Aegis** (`AEGIS`) | Ultimate | 6 | On-damaged (`HIGH`) | Tracks distinct melee player attackers over `5s`; attackers past `8 - highestLevel` deal `0.5×` base damage. |
| **Creeper Armor** (`CREEPER_ARMOR`) | Unique | 3 | On-explosion (`HIGH`) | Reduces final explosion damage (and folded bow splash) by `[33, 67, 100]%` summed across pieces (cap `100%`). Level 3 blocks knockback and heals `1.0 HP` (`3s` CD). |

### Defensive Procs, Saves, Counter-Attacks & Death Effects
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Dodge** (`DODGE`) | Legendary | 3 | On-damaged (`5% + 2%/lvl`/pc) | Cancels incoming `EntityDamageByEntityEvent`. |
| **Death God** (`DEATH_GOD`) | Legendary | 3 | On-damaged (`10% + 5%/lvl`/pc) | If `health <= finalDamage`, cancels hit and restores full health. |
| **Feign Death** (`FEIGN_DEATH`) | Legendary | 4 | On-damaged (`5% + 5%/lvl`) | If direct hit would leave wearer `<= 25%` max HP, cancels hit and hides wearer for `6s` (or until `level` outgoing player hits). CD: `120s`. |
| **Arrow Deflect** (`ARROW_DEFLECT`) | Ultimate | 4 | On-arrow-hit | After an enemy arrow deals damage, blocks further enemy arrows for `750ms * highestLevel`. |
| **Enlightened** (`ENLIGHTENED`) | Legendary | 5 | On-damaged (`10% + 5%/lvl`/pc) | Heals wearer `level` HP before damage. |
| **Angelic** (`ANGELIC`) | Ultimate | 5 | On-damaged (`6% + 3%/lvl`) | Heals `0.5 HP/s` for `5s` (`2.5 HP` total); no refresh while active. |
| **Spirits** (`SPIRITS`) | Elite | 10 | On-damaged (`4% + 1%/lvl`) | Summons invulnerable Blazes (more at IV/VII/X) for `10s` that heal allies/wearer within `4` blocks for `1.0 HP` every `2s` (`30s` CD). |
| **Wither** (`WITHER`) | Elite | 5 | On-damaged (`10% + 3%/lvl`/pc) | Inflicts `WITHER III` (`2s`) on attacker. |
| **Frozen** (`FROZEN`) | Unique | 2 | On-damaged (`10% + 5%/lvl`/pc) | Inflicts `SLOWNESS` (II/III, `3s`) on attacker. `6s` cooldown shared by the wearer's pieces. |
| **Poisoned** (`POISONED`) | Unique | 4 | On-damaged (`10% + 5%/lvl`/pc) | Inflicts `POISON` (`level`, `3s`) on attacker. |
| **Smoke Bomb** (`SMOKEBOMB`) | Unique | 3 | On-damaged at `<= 40%` max HP (`5% + 5%/lvl`/pc) | Inflicts `SLOWNESS II` and `BLINDNESS I` (`3s`) on all nearby living enemies within `4` blocks (excludes wearer and allies). `6s` cooldown shared by the wearer's pieces. |
| **Voodoo** (`VOODOO`) | Unique | 3 | On-damaged (`15% + 5%/lvl`/pc) | Inflicts `WEAKNESS` (`level`, `5s`) on attacker. |
| **Molten** (`MOLTEN`) | Simple | 5 | On-damaged (`10% + 1%/lvl`/pc) | Ignites attacker for `2 * level` seconds. |
| **Cactus** (`CACTUS`) | Simple | 3 | On-damaged (`6% / 13% / 20%`/pc; thresholds `5/12/19`) | Deals `level` HP back to attacker (`3` HP at III); Protection/Resistance apply, armor points/toughness do not. |
| **Stormcaller** (`STORMCALLER`) | Elite | 5 | On-damaged (`10% + 5%/lvl`/pc), with a `5.0s` per-wearer cooldown (`Tuning.Cooldown-Seconds`, `0` disables it) | Lightning at attacker (`5.0` dmg) + `5.0` lightning dmg to entities within `2` blocks of wearer. One cooldown covers every worn piece (each piece still rolls its own chance). It is checked before the chance roll, so a cooling-down wearer gets no proc notification and consumes nothing, and it is spent only when the bolt strikes (chance roll succeeded and the region-ownership guard passed). Cleared on quit, death, world change and reload. **Upgrade note:** previously every proccing piece could strike on every hit with no limit; now it is at most one bolt per `5s` per wearer, and pieces no longer stack bolts on a single hit. The sim matches (per-fighter cooldown). |
| **Shockwave** (`SHOCKWAVE`) | Elite | 3 | On-damaged (`10% + 5%/lvl`/pc) | Flings attacker (`wearer.dir * 2`, `Y = 1.25`). |
| **Ragdoll** (`RAGDOLL`) | Unique | 4 | On-melee (`MONITOR`) | Pushes wearer away 1 tick later (horiz `[1.05, 1.35, 1.65, 1.95]`, `Y = 0.1`, `1s` CD). |
| **Self Destruct** (`SELFDESTRUCT`) | Simple | 5 | On-PvP-death | Explodes for `5.0` dmg + knockback in `3` blocks and removes item drops (in combat area). |
| **Recover** (`RECOVER`) | Simple | 1 | On-PvP-death | Grants killer `ABSORPTION III` (`8s`) and `REGENERATION II` (`5s`) (in combat area). |

### Auras (On-Move, `3.0`-Block Radius) & Ally Summons (`2m` CD, `60s` Lifespan)
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Blizzard** (`BLIZZARD`) | Simple | 1 | Aura | Inflicts `SLOWNESS` (`level`, `5s`). |
| **Acid Rain** (`ACIDRAIN`) | Unique | 3 | Aura (`5% + 5%/lvl`) | Inflicts `POISON II` (`4s`). |
| **Sand Storm** (`SANDSTORM`) | Unique | 1 | Aura (`5% + 5%/lvl`) | Inflicts `BLINDNESS I` (`10s`). |
| **Radiant** (`RADIANT`) | Simple | 3 | Aura | Ignites enemy for `5s`. |
| **Intimidate** (`INTIMIDATE`) | Simple | 2 | Aura | Inflicts `WEAKNESS` (`level`, `3s`). |
| **Tamer** (`TAMER`) | Unique | 5 | On-combat | Summons `1 * level` Wolves. |
| **Guardians** (`GUARDIANS`) | Ultimate | 3 | On-combat | Summons `level` Iron Golems. |
| **Bee Keeper** (`BEEKEEPER`) | Simple | 2 | On-combat | Summons `1 * level` Bees. |
| **Undead Ruse** (`UNDEAD_RUSE`) | Elite | 3 | On-combat | Summons `2 * level` Zombies. |
| **Infestation** (`INFESTATION`) | Simple | 2 | On-combat | Summons `3 * level` Endermites and `3 * level` Silverfish. |

> **Upgrading an existing server (Ninja):** Ninja no longer grants `SPEED` or `HEALTH_BOOST`; it is a double-jump dash now. Copy its `Tuning` block (`Blocks-Per-Level: 2.0`, `Cooldown-Seconds: 7`) and `Info.Description` from the updated example into your live `Enchantments.yml`. Because the old effects were infinite and saved on the player, clear any leftover Ninja `SPEED`/`HEALTH_BOOST` once (milk or `/effect clear`) where the player does not also get them from `Gears` or `Overload`.
>
> **Upgrading an existing server (Springs):** Springs now caps at III (`Jump Boost I–III`). Set its `MaxPower` to `3` and copy its updated `Info.Name` and `Info.Description` from the example into your live `Enchantments.yml`.
>
> **Upgrading an existing server (Smoke Bomb):** Smoke Bomb now only rolls when the wearer is at `<= 40%` max HP and, on a proc, applies Slowness II and Blindness I to every living enemy within `4` blocks instead of only the direct attacker. Copy its `Tuning` block (`Trigger-PP: 40.0`, `Radius: 4.0`) and `Info.Description` from the updated example into your live `Enchantments.yml`; the new keys' defaults still apply if omitted, and copying the block avoids per-key missing/invalid warnings.

---

## Swords

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Rage** (`RAGE`) | Legendary | 6 | On-hit | Stacks multiplier by `level * 0.1` per hit, hard-capped at `MaxRageLevel` (`4.0x`); resets after `2s` without a hit (or on taking damage if `Break-Rage-On-Damage: true`). (`Sword`) |
| **Fast Turn** (`FASTTURN`) | Legendary | 2 | On-hit (`10% + 10%/lvl`) | Multiplies hit by `1 + 1/2` (`1.5×`). |
| **Execute** (`EXECUTE`) | Elite | 7 | Direct melee | `+3.0% * level` damage to targets at `<= 30%` max HP. |
| **Assassin** (`ASSASSIN`) | Ultimate | 5 | Direct melee | `<= 2.0` blocks: `+5.0% * level` damage; `> 2.0` blocks: `0.9×` damage. |
| **Enrage** (`ENRAGE`) | Elite | 3 | Direct melee | `+10.0% * level * (1 - health/maxHealth)` damage. |
| **Greatsword** (`GREATSWORD`) | Unique | 5 | Direct melee | `+4.0% * level` damage to targets holding a bow/crossbow. |
| **Thundering Blow** (`THUNDERING_BLOW`) | Simple | 3 | Direct melee (`5% + 3%/lvl`) | Visual lightning + `1.0 * level` flat bonus HP. |
| **Double Strike** (`DOUBLE_STRIKE`) | Legendary | 3 | Direct melee (`5% + 3%/lvl`) | A landed hit queues a separate real second hit next tick for `50%` of the first hit's pre-Rage/pre-sword-bonus damage; the second hit runs on-hit procs and defenses again and cannot proc Double Strike (`1s` CD). |
| **Block** (`BLOCK`) | Ultimate | 3 | On-melee (`6% + 3%/lvl`) | While held, cancels incoming melee hit and reflects `[25, 35, 45]%` of pre-mitigation damage. |
| **Inversion** (`INVERSION`) | Ultimate | 4 | On-melee (`4% + 2%/lvl`) | While held, cancels incoming melee hit and heals `[1, 2, 2, 3] HP` (`2s` CD). |
| **Disintegrate** (`DISINTEGRATE`) | Ultimate | 4 | PvP `MONITOR` (`5% + 3%/lvl`) | Inflicts a `5s` armor vulnerability debuff with tier `clamp(floor(pre-armor damage / 4), 1, 4)` (`1.25x`-`2.0x` durability multiplier). |
| **Vampire** (`VAMPIRE`) | Unique | 3 | On-hit (`5% + 5%/lvl`) | Schedules a flat `[1, 2, 3] HP` heal after `3s` (1 pending per wielder); independent of damage dealt. |
| **Lifesteal** (`LIFESTEAL`) | Legendary | 5 | On-hit (`15% + 5%/lvl`), resolved at `MONITOR` | Heals wielder `Damage-Share` (`[20, 30, 40, 50, 60]%` at I-V) of the health damage the landed hit actually dealt (after armor, protection and absorption; a lethal hit counts only the victim's remaining health), up to max health and reduced by Blight/Cauterize. Nothing on a cancelled hit or one that removes no health. |
| **Nutrition** (`NUTRITION`) | Simple | 3 | On-hit (`15% + 5%/lvl`) | Adds `2 * level` saturation (cap `20`). |
| **Skill Swipe** (`SKILLSWIPE`) | Unique | 5 | On-hit PvP (`5% + 5%/lvl`) | Transfers up to `4 + level` XP points from victim to attacker. |
| **Obliterate** (`OBLITERATE`) | Simple | 3 | On-hit (`15% + 5%/lvl` yml) | Launches victim (`dir * 8, Y = 5.0`) unless Shackle suppresses knockback. |
| **Paralyze** (`PARALYZE`) | Elite | 3 | On-hit (`15% + 5%/lvl`) | Visual lightning + `MINING_FATIGUE III` (`3s`) + `5.0` magic dmg within `2` blocks of attacker (no Slowness). `6s` per-attacker cooldown on the whole proc. |
| **Ice Aspect** (`ICE_ASPECT`) | Ultimate | 3 | On-hit (`2% + 3%/lvl`) | `SLOWNESS` (II–IV, `3s`). Configurable per-attacker cooldown, `6s` by default. |
| **Trap** (`TRAP`) | Elite | 2 | On-hit (`10% + 5%/lvl`) | Stops a player victim sprinting and blocks re-sprint for `20 * level` ticks (`1s` at I, `2s` at II), with no Slowness. `6s` per-attacker cooldown. |
| **Poison** (`POISON`) | Elite | 3 | On-hit (`10% + 5%/lvl`) | `POISON` (II–IV, `5s`). |
| **Blind** (`BLIND`) | Elite | 2 | On-hit (`5% + 1%/lvl`) | `BLINDNESS` (`level`, `3s`). |
| **Famished** (`FAMISHED`) | Simple | 3 | On-hit (`10% + 5%/lvl`) | `HUNGER II` (`10s`). |
| **Featherweight** (`FEATHERWEIGHT`) | Unique | 3 | On-hit (`15% + 5%/lvl`) | Grants wielder `HASTE` at `level` for `5s`. |
| **Insomnia** (`INSOMNIA`) | Simple | 1 | Direct PvP (`10% + 5%/lvl`) | `SLOWNESS II`, `MINING_FATIGUE II`, `NAUSEA I` (`3s`); `6s` per-attacker cooldown on the whole proc. |
| **Blight** (`BLIGHT`) | Legendary | 3 | On-hit (`15% + 5%/lvl`) | Reduces victim's healing by `35%` (capped) for `3 + (level - 1)s`. |
| **Bounty** (`BOUNTY`) | Ultimate | 3 | On-mob-kill (`5% + 5%/lvl`) | Pays `$2–$8` Vault currency. |
| **Inquisitive** (`INQUISITIVE`) | Legendary | 5 | On-kill (`50% + 25%/lvl`) | Multiplies dropped XP by `level + 1`. |
| **Headless** (`HEADLESS`) | Simple | 5 | On-kill (`10% + 10%/lvl`) | Drops player head or eligible mob head. |
| **Charge** (`CHARGE`) | Unique | 5 | On-player-kill | Grants killer and allies within `4 + level` blocks `SPEED II` (`10s`). |
| **Revenge** (`REVENGE`) | Unique | 1 | On-ally-death | When an ally dies within `10` blocks, grants `SPEED II`, `REGENERATION I`, `HASTE II` (`5s`). |
| **Shackle** (`SHACKLE`) | Elite | 3 | On-hit (`50% + 25%/lvl`) | Cancels knockback to spawner-spawned mobs. (`Sword-with-Copper`) |
| **Kill Aura** (`KILL_AURA`) | Legendary | 5 | On-kill (`3% + 1%/lvl`) | Kills up to `level` extra mobs in a WildStacker stack if damaged within `5s`. |

> **Upgrading an existing server (Lifesteal):** Lifesteal now heals a percentage of the actual health damage dealt instead of `1 HP` per level. Copy its new `Tuning` block (`Damage-Share: [0.20, 0.30, 0.40, 0.50, 0.60]`, one fraction per level I-V, each `0`-`1`) and its `Info.Description` from the updated example into your live `Enchantments.yml`; without the key the defaults apply. Vampire keeps its flat `Heal` / `Delay-Seconds` tuning; only its `Info.Description` wording changed.

---

> **Upgrading an existing server:** Copy the `Info.Description` lists for `Trap`, `Ice Aspect`, and `Paralyze` from the updated example into your live `Enchantments.yml`. Keep your existing settings and any custom wording that still matches the mechanics.

## Axes

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Rekt** (`REKT`) | Legendary | 3 | On-hit (`10%`/`15%`/`20%`) | Multiplies hit by `2.0×`. |
| **Confusion** (`CONFUSION`) | Simple | 3 | On-hit (`10% + 5%/lvl`) | `NAUSEA I` for `9 + level` seconds. |
| **Cursed** (`CURSED`) | Elite | 3 | On-hit (`10% + 5%/lvl`) | `MINING_FATIGUE II` for `9 + level` seconds. |
| **Ravenous** (`RAVENOUS`) | Unique | 5 | On-hit (`10% + 5%/lvl`) | Restores `2 * level` food points (up to `20`). |
| **Berserk** (`BERSERK`) | Unique | 3 | On-hit (`10% + 1%/lvl`) | Grants wielder `STRENGTH` & `MINING_FATIGUE` at `level` for `5 + level` seconds. |
| **Blessed** (`BLESSED`) | Ultimate | 3 | On-hit (`10% + 5%/lvl`) | Clears `BLINDNESS`, `NAUSEA`, `HUNGER`, `POISON`, `SLOWNESS`, `MINING_FATIGUE`, `WEAKNESS`, `WITHER` from wielder (not Bleed). |
| **Bleed** (`BLEED`) | Ultimate | 6 | Direct `MONITOR` (`8% + 2%/lvl`) | Applies 1 Bleed stack (base cap `5`, `5s`; Deep Wounds raises the cap by its level up to `8` at III): `0.5 HP/stack` every `1s` (armor applies) + `5%/stack` move slow (cap `60%`). |
| **Deep Wounds** (`DEEP_WOUNDS`) | Unique | 3 | Passive | Multiplies Bleed proc chance by `[1.25, 1.50, 1.75]` and raises the max Bleed stack cap by level (`+1` / `+2` / `+3`). |
| **Devour** (`DEVOUR`) | Legendary | 4 | Direct melee | `+((level + 1) × current Bleed stacks)%` damage to bleeding targets (I = `2%` per stack, IV = `5%` per stack; IV vs 5 stacks = `+25%`; 0 stacks = no bonus). |
| **Decapitation** (`DECAPITATION`) | Simple | 5 | On-kill (`10% + 10%/lvl`) | Drops player head or eligible mob head. |
| **Battle Cry** (`BATTLECRY`) | Elite | 5 | On-hit (`10% + 5%/lvl`) | Flings non-allied entities within `3` blocks away (`strength 1.0, Y = 0.5`). |
| **Tree Feller** (`TREEFELLER`) | Simple | 5 | On-mine (`5% + 1%/lvl`) | Fells connected logs within `5` horiz blocks, up to `5 * level + 1` logs. |
| **Stripper** (`STRIPPER`) | Unique | 3 | Right-click log | Strips up to `min(16, 4 + 2 * (level - 1))` connected logs (`1` durability). |
| **Pummel** (`PUMMEL`) | Elite | 3 | `MONITOR` (`8% + 4%/lvl`) | `SLOWNESS II` for `[3, 4, 5]s` on victim + up to 31 enemies within `3` blocks. Per-attacker cooldown is twice the duration (default `[6, 8, 10]s`). |
| **Cleave** (`CLEAVE`) | Ultimate | 7 | `MONITOR` (`12% + 2%/lvl`) | Splashes `35%` of final damage (`SyntheticHit`, no chaining) to up to `4` nearest enemies within `1.0 + 0.5 * level` blocks. |
| **Arrow Break** (`ARROW_BREAK`) | Elite | 6 | On-arrow (`10% + 5%/lvl`) | While held, cancels incoming arrow hit and removes arrow. |
| **Blacksmith** (`BLACKSMITH`) | Legendary | 5 | Direct PvP (`6% + 3%/lvl`) | Keeps the hit's full damage. At `MONITOR` (after Feign Death and Undying, so only a hit that really lands) it asks `[1, 1, 1, 2, 2]` extra wear on each worn enemy armor piece, then moves the wear that actually landed (after durability scaling, Unbreaking and Hardened; never ordinary hit wear or Armor Impact) onto the wearer's damaged worn armor as repair: one point at a time, helmet to boots, at most that level's points per piece. |
| **Anti Gank** (`ANTI_GANK`) | Legendary | 4 | Direct melee | When `> (6 - level)` distinct players hit wielder in `5s`, `+10%` damage per extra attacker (cap `1.5×`). |
| **Barbarian** (`BARBARIAN`) | Ultimate | 4 | Direct melee | `+10.0% * level` damage to targets holding an axe (`+40%` at IV). |
| **Insanity** (`INSANITY`) | Legendary | 8 | Direct melee | `+5.0% * level` damage to targets holding a sword (`+40%` at VIII). |
| **Rogue** (`ROGUE`) | Ultimate | 3 | Direct melee | Hits from `>= 135°` behind victim deal `[1.10, 1.15, 1.20]×` damage (`2s` CD). |
| **Demon Forged** (`DEMONFORGED`) | Elite | 4 | Direct PvP (`10% + 5%/lvl`) | Inflicts a `4s` armor vulnerability debuff with tier `clamp(floor(pre-armor damage / 4), 1, 4)` (`1.25x`-`2.0x` durability multiplier). |

---

## Bows

Cross-delivery combat stages resolve both melee and projectile hits through `WeaponHit.fromDamage`: `Venom`, `Pull`, `Piercing`, `Snare`, `Poison Shot`, `Virus`, `Tether`, `Longbow`, `Unfocus`/`Pacify` application, `Arrow Lifesteal`, entity-hit `Infernal`/`Explosive` blasts, Hellfire's direct-target ignite and `Cauterize`, and `Boom`'s post-hit explosion. Mechanic-locked enchants are not cross-delivered: draw/shot (`Quickdraw`, `Overdraw`, `Multi Arrow`, `Straight Shot`), projectile shot-data (`Sniper`, `Eagle Eye`), projectile-impact (`Lightning`, `Sticky Shot`, `Healing`, `Teleportation`), and defensive (`Farcast`). `Unfocus`'s reduction still applies only to the target's own projectile/arrow hits, never their melee hits, and includes mob-shooter arrows.

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Boom** (`BOOM`) | Ultimate | 3 | On landed hit, melee or ranged (`20% + 10%/lvl`) | A bow enchant: normal books only apply it to bows (`Enchantment-Type: Bow`). Admin commands (`/customenchantments add Boom <level>`) can put it on a sword or axe, and it then works on landed melee hits as well as arrows from a Boom bow. After a landed hit that removes health and leaves the target alive, it rolls and causes a separate extra explosion on the next tick (`3` radius, `5.0 HP`, knockback `1.0 / 0.5 Y`, clears drops) around the impact. The explosion hits the direct target (its hurt window is cleared first) and nearby non-friendly enemies as attributed blast damage, so it never re-triggers Boom or other on-hit enchants. A lethal landed hit does not roll. It also rolls when an arrow hits a block (ground or wall, so a miss too): the same blast fires at the arrow's impact point with no direct victim. An arrow that hit an entity is not a block impact, so it never fires twice. Each other entity the blast strikes (every victim of a block-impact blast; bystanders only for a landed hit, since the direct target already took the arrow's own statuses) also gets the weapon's **status-only** bow enchants, rolled per victim with the normal chance, permission and use-event rules and applied directly (the blast stays a synthetic hit). Included: `Poison Shot`, `Venom`'s poison (not its burst), `Snare`, `Virus`, `Tether`, `Hellfire` (ignite and `Cauterize`, under its 5 procs/s cap), `Unfocus` and `Pacify` (players). Excluded: damage changes (`Piercing`, `Sniper`, `Longbow`, `Overdraw`, Venom's burst), `Arrow Lifesteal`, further blasts (`Explosive`, `Infernal`, Boom itself), movement (`Pull`, `Teleportation`, `Farcast`), and arrow-bound effects (`Eagle Eye`, `Sticky Shot`, `Lightning`, `Healing`); the shooter, allies, ignored and other-region entities are skipped. Explosive stays a separate bow enchant. |
| **Pull** (`PULL`) | Unique | 3 | On-hit, melee or projectile (`25% + 10%/lvl`) | Pulls enemy toward the attacker (`velocity 3.0`); skipped when positions overlap (zero-length direction). |
| **Venom** (`VENOM`) | Ultimate | 5 | On-hit, melee or projectile (`10% + 5%/lvl`) | Adds `1.25 * level` HP burst at `LOWEST` + `POISON` (`level`, `2s`) at `MONITOR`; deferred `Virus` runs after the poison. |
| **Healing** (`HEALING`) | Simple | 3 | On-ally-arrow-hit | Heals hit ally `1 + level` HP 1 tick later. |
| **Piercing** (`PIERCING`) | Legendary | 3 | On-hit, melee or projectile (`5% + 5%/lvl`) | Multiplies hit damage by `2×`. |
| **Snare** (`SNARE`) | Elite | 1 | On-hit, melee or projectile (`25% + 10%/lvl`) | `SLOWNESS II` (`5s`); `10s` per-attacker cooldown. |
| **Lightning** (`LIGHTNING`) | Simple | 1 | On-projectile-land (`25% + 10%/lvl`) | Visual lightning + `5.0 HP` (`SyntheticHit`) to enemies within `2` blocks (skips direct arrow victim). |
| **Multi Arrow** (`MULTIARROW`) | Legendary | 5 | On-shoot (`25% + 10%/lvl`) | Fires `1 * level` extra arrows (`0.2` spread). |
| **Sticky Shot** (`STICKY_SHOT`) | Elite | 3 | Block impact or uncancelled damaging arrow hit (`10% + 10%/lvl`) | Places a cobweb at a block impact or a 3×3 patch around the enemy hit (`5s` by default). Removes any surviving arrow next tick. Per-shooter cooldown is twice the web duration (`10s` by default). |
| **Poison Shot** (`POISON_SHOT`) | Elite | 3 | On-hit, melee or projectile (`25% + 5%/lvl`) | `POISON` (`level`, `5s`). |
| **Unfocus** (`UNFOCUS`) | Simple | 5 | On landed hit (`MONITOR`, melee or projectile) (`8% + 3%/lvl`) | Applies a debuff: the target's own projectile/arrow hits deal `[10, 20, 30, 40, 50]%` less damage for `[2, 4, 6, 8, 10]s` (their melee hits are unaffected; mob-shooter arrows are included). |
| **Arrow Lifesteal** (`ARROW_LIFESTEAL`) | Legendary | 5 | `MONITOR` (`15%` at I, `+5` percentage points per level) | Heals the attacker for `50%` of the target's actual health loss on a landed melee or projectile hit, up to the attacker's max health. |
| **Pacify** (`PACIFY`) | Unique | 4 | On landed hit (`MONITOR`, melee or projectile) (`10% + 5%/lvl`) | Freezes enemy player's Rage gain for `[1.0, 1.7, 2.3, 3.0]s`. |
| **Longbow** (`LONGBOW`) | Ultimate | 4 | On-hit, melee or projectile | Any weapon carrying Longbow deals `+5.0% * level` damage to targets holding a bow or crossbow. |
| **Eagle Eye** (`EAGLE_EYE`) | Ultimate | 5 | `MONITOR`, projectile-only (`6% + 3%/lvl`) | Requires a real arrow shot origin in the impact world: applies a `6s` armor durability vulnerability, tier `1–4` by `15`-block distance bands (`<15`, `<30`, `<45`, `>=45` blocks), multiplier `1.5×`–`3.0×`. |
| **Infernal** (`INFERNAL`) | Simple | 3 | On landed hit (`MONITOR`, melee or projectile) (`6% + 3%/lvl`) | `2`-block blast dealing `1.0 HP` and igniting for `[3, 4, 5]s`; blast damage stacks with `Explosive` only. |
| **Explosive** (`EXPLOSIVE`) | Simple | 5 | On landed hit (`MONITOR`, melee or projectile), always-on with a `3.0s` per-shooter cooldown (no proc chance) | Small `2`-block blast dealing `1.5 + 0.25 * (level - 1) HP` (`1.5`-`2.5 HP`, at most half of Boom's `5.0`), folded into the hit like before; blast damage stacks with `Infernal` only. An arrow that hits a block (ground or wall, including a miss) also fires it at the impact point for the same radius and damage (no knockback or drop clearing) and spends the same cooldown. Otherwise only an eligible landed hit that removes health spends the cooldown (shared by melee hits, arrow hits and block impacts); cancelled or zero-damage hits do not, and a cooling-down enchant sends no proc notification. The gate is damage before absorption, so a hit fully soaked by absorption still fires it and spends the cooldown (the sim matches). The cooldown is spent when the blast is accepted at `MONITOR`, so a later cancel (Undying, Feign Death) or a blast Creeper Armor reduces to zero still spends it. Boom stays the big proc-based explosion. |
| **Hellfire** (`HELLFIRE`) | Elite | 5 | On landed hit (`MONITOR`, melee or projectile; 5 procs/s cap) | Direct landed target only: ignites it for `3.0s` and applies `Cauterize`, a `5.0s` healing-received reduction of `[10, 20, 30, 40, 50]%` at levels I–V. No blast, no bystanders and no block-impact effect; stacks with `Blight` using the strongest active reduction. |
| **Sniper** (`SNIPER`) | Legendary | 5 | On-hit, projectile-only | With `>= 0.9` draw (or Quickdraw) hitting top `25%` of hitbox, multiplies damage by `[1.5, 2.0, 2.5, 3.0, 3.5]×`. |
| **Virus** (`VIRUS`) | Unique | 4 | On-hit, melee or projectile (`8% + 4%/lvl`) | Extends active timed Poison/Wither by `[25, 50, 75, 100]%` (cap `20s`), **raises each running Poison/Wither amplifier by `[1, 1, 1, 2]` steps (capped at amplifier `2`, i.e. level III; a stronger existing effect is never lowered)** and strips `REGENERATION`. A higher amplifier makes the vanilla damage tick faster (Poison every `25 >> amplifier` ticks, Wither every `40 >> amplifier`), which is how Virus now increases the damage. Repeated procs ratchet up to the cap. `Tuning.Amplifier-Bonus: [0, 0, 0, 0]` restores the old duration-only behavior. **Upgrade note:** servers that merged `Enchantments.yml` by hand should add `Amplifier-Bonus` and `Max-Amplifier` under `Virus.Tuning`; without them the defaults apply, so the damage boost is on. The sim matches (a raised status level ticks faster). |
| **Teleportation** (`TELEPORTATION`) | Unique | 5 | On-ally-arrow-hit (`8% + 4%/lvl`) | Teleports shooter to safe spot within `2` blocks of hit ally if within `30` blocks (`10s` CD). |
| **Farcast** (`FARCAST`) | Unique | 5 | On-melee (`8% + 4%/lvl`) | Defensive; while held, pushes attacker away (`vel 2.0`); `1.5×` chance at `<= 40%` HP (`3s` CD). |
| **Overdraw** (`OVERDRAW`) | Legendary | 3 | On-shoot, projectile-only | A tracked bow draw ramps over `3s` up to `+25% * level` damage (cap `75%`) and `+5% * level` speed (cap `20%`). Normally the ramp starts at `1s` and requires full draw; with available Quickdraw it starts at the threshold's draw time, including on a later full-draw release. Partial releases must proc Quickdraw. |
| **Straight Shot** (`STRAIGHT_SHOT`) | Elite | 1 | On-shoot | Disables arrow gravity and removes arrow after `10s`. |
| **Tether** (`TETHER`) | Ultimate | 2 | `MONITOR`, melee or projectile (`10% + 10%/lvl`) | Stops player sprinting & blocks re-sprint for `20 * level` ticks (`SLOWNESS II` on mobs). Per-attacker cooldown is twice the effect duration (default `[2, 4]s`). |
| **Quickdraw** (`QUICKDRAW`) | Ultimate | 3 | On-shoot | A partial release at `>= 70% - 10% * (level - 1)` draw (min `30%`) fires at full-draw velocity, counts as full draw for Sniper, and enables Overdraw's earlier ramp. A full-draw release does not roll Quickdraw but can still use its earlier Overdraw ramp. |

> **Upgrading an existing server (Hellfire):** Hellfire is now a direct-target effect only; it no longer creates a `2`-block blast or direct blast damage. Copy its `Tuning` block (`Ignite-Seconds: 3.0`, `Heal-Reduction-PP: 10`, `Cauterize-Seconds: 5`) and `Info.Description` from the updated example into your live `Enchantments.yml`, and remove the retired `Radius`, `Base-Damage-HP` and `Damage-Per-Level-HP` keys. `Infernal` and `Explosive` lore no longer lists Hellfire as a stacking blast.

> **Upgrading an existing server (Boom):** Boom is now an extra explosion after a landed melee or arrow hit instead of an impact explosion before the arrow, and it still triggers when an arrow hits a block. Its `Tuning`, chance and `Enchantment-Type: 'Bow'` are unchanged, so live configs keep `Bow`: normal books still apply Boom only to bows. A Boom that an admin command added to a sword or axe now also works on landed melee hits. Boom's blast now also applies the weapon's status-only bow enchants to the entities it strikes (see the Boom row). Merge the updated `Info.Description` into your live `Enchantments.yml` (the old lore says arrow impacts explode and the arrow still hits, and does not mention statuses).

> **Upgrading an existing server (Explosive):** Explosive is now a small, reliable blast instead of a rare big one. Copy its new `Tuning` block into your live `Enchantments.yml` (`Radius: 2.0` from `3.0`, `Base-Damage-HP: 1.5` from `3.0`, `Damage-Per-Level-HP: 0.25` from `0.5`, and the new `Cooldown-Seconds: 3.0`), delete its `Chance-System` block (the old `8% + 3%/lvl`; Explosive no longer rolls a chance, so a leftover block is ignored) and merge the updated `Info.Description`. Without the new keys the defaults apply and a missing `Cooldown-Seconds` logs a warning. It stays `Enchantment-Type: 'Bow'`, Simple, max V.

---

## Pickaxes, Shovels, Tools, Hoes & Multi-Item

### Pickaxes
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Vein Miner** (`VEINMINER`) | Legendary | 6 | On-mine | Breaks connected ores up to `level` search depth (conflicts with Detonate). |
| **Detonate** (`DETONATE`) | Ultimate | 3 | On-mine | Breaks 3×3 area `level` layers deep for `BlastBlockList` blocks (conflicts with Vein Miner). |
| **Auto Smelt** (`AUTOSMELT`) | Simple | 5 | On-mine (`25% + 25%/lvl`) | Smelts raw metal/ore drops and rolls `level` times for `+1` bonus drop each. |
| **Experience** (`EXPERIENCE`) | Simple | 3 | On-mine (`25% + 25%/lvl`) | Adds `level + 2` bonus XP to blocks that already drop XP. |
| **Fuse** (`FUSE`) | Ultimate | 1 | On-mine (with Detonate) | Always smelts eligible ore drops broken by Detonate. |
| **Obsidian Destroyer** (`OBSIDIAN_DESTROYER`) | Unique | 5 | On-damage (`10% + 5%/lvl`) | Sets `instaBreak(true)` on `OBSIDIAN`. |
| **Auto Sell** (`AUTO_SELL`) | Legendary | 1 | On-mine (`MONITOR`) | Sells `BlockDropItemEvent` drops via EconomyShopGUI + Vault; keeps unsold items. |
| **Prospector** (`PROSPECTOR`) | Ultimate | 3 | On-mine (`5% + 5%/lvl`) | Grants `1–3` bonus XP and `$1–$3` Vault currency on ore/stone/deepslate/netherrack. |

### Shovels
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Excavator** (`EXCAVATOR`) | Ultimate | 3 | On-mine | Breaks 3×3 shovel-appropriate blocks `level` layers deep. |

### Tools (Axes, Pickaxes, Shovels)
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Haste** (`HASTE`) | Simple | 3 | On-click | Grants `HASTE` at `level` (`5s`). |
| **Telepathy** (`TELEPATHY`) | Unique | 1 | On-mine (`MONITOR`) | Moves block drops directly into player inventory. |
| **Oxygenate** (`OXYGENATE`) | Simple | 1 | On-click | Grants `WATER_BREATHING VI` (`5s`). |
| **Magnet** (`MAGNET`) | Elite | 1 | Held | Pulls items & XP orbs within `5` blocks every `20` ticks (`vel 0.4`). |
| **Skilling** (`SKILLING`) | Unique | 10 | Held (main/off) | `+3.0% * level` mcMMO gathering XP (cap `30%`). |

### Hoes
| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Green Thumb** (`GREENTHUMB`) | Elite | 3 | Right-click (`10% + 10%/lvl`) | Right-clicking a young crop grows it to full maturity (with particles), costing configured durability. |
| **Harvester** (`HARVESTER`) | Simple | 1 | On-mine | Breaking a mature crop harvests nearby mature crops around it. |
| **Tiller** (`TILLER`) | Simple | 1 | Right-click soil | Tills 3×3 dirt/grass to farmland, hydrates if water within `4` blocks, triggers Planter if present. |
| **Planter** (`PLANTER`) | Simple | 1 | Right-click farmland | Plants seeds from offhand then hotbar (also supports soul sand). |

### Fishing Rods
Type `Fishing-Rod` (new `Enchantment-Types.yml` page, info-menu slot `11`, `FISHING_ROD` only). Rods are not in `Weapons`, `Weapons-and-Tools`, `Tool` or `Damaged-Items`, so `Reforged`, `Hell Forged`, `Haste` and the other shared enchants do not apply to them. Handled by `FishingEnchantments` on `PlayerFishEvent`, on the player's region thread; the rod is read from the hand the event names. Not simulated: fishing is not combat, so the four enchants are listed under `EnchantAudit.EXCLUDED`.

| Enchant (`Key`) | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- |
| **Bait** (`BAIT`) | Simple | 5 | On cast (`FISHING`), always-on | Cuts the hook's minimum and maximum wait for a bite by `[10, 20, 30, 40, 50]%` (`Tuning.Wait-Reduction-PP`, never below 1 tick). Stacks with vanilla Lure. |
| **Auto Reel** (`AUTO_REEL`) | Elite | 1 | On bite (`BITE`), always-on | `4` ticks after the bite (`Tuning.Reel-Delay-Ticks`, `1`-`40`) the hook is retrieved with `FishHook#retrieve` from the same hand. Cancelled if the player left or died, the hook is gone, in another region (Folia) or no longer bobbing, or the rod in that hand no longer carries Auto Reel. |
| **Hook** (`HOOK`) | Ultimate | 5 | On catch (`CAUGHT_FISH`, `10% + 5%/lvl`) | Adds `Tuning.Extra-Copies` (default `1`, so the stack is doubled) to the caught stack, capped at the item's max stack size and never shrinking it. Only stackable catches double: a catch whose stack is already at its max size (every unstackable item such as a rod, bow or enchanted book) skips the roll entirely, so no proc is spent or notified. Hook also skips the roll when Trophy fired on the same catch. XP is not doubled. |
| **Trophy** (`TROPHY`) | Legendary | 5 | On catch (`CAUGHT_FISH`, `3% + 2%/lvl`) | Replaces the caught stack with exactly one item drawn by weight from `Tuning.Items` / `Tuning.Weights` (default Nautilus Shell `25`, Name Tag `25`, Saddle `15`, Prismarine Crystals `15`, Diamond `15`, Heart of the Sea `5`). Trophy rolls first; when it fires, Hook is neither rolled nor notified, so a Trophy is never doubled. An invalid material name keeps the normal catch for that roll and is logged once; an invalid pair of lists falls back to the defaults. |

Upgrade note for servers that merged `Enchantments.yml` by hand: the four blocks above, the `Fishing-Rod` page in `Enchantment-Types.yml` and the `Bait` / `Auto Reel` / `Hook` / `Trophy` entries in `Tinker.yml` (`20` / `40` / `80` / `160` base, `+1` per level) are new and must be added. Without the type page the enchants cannot be applied from books; without the tuning keys the defaults above apply.

### Multi-Item
| Enchant (`Key`) | Type | Tier | Max | Trigger / Chance | Exact Behavior |
| --- | --- | --- | --- | --- | --- |
| **Reforged** (`REFORGED`) | Weapons & Tools | Elite | 10 | Held (`4% + 4%/lvl`) | Cancels `PlayerItemDamageEvent` on held weapons/tools. |
| **Training** (`TRAINING`) | Sword / Axe / Bow | Unique | 10 | Held (main/off) | `+3.0% * level` mcMMO combat XP (cap `30%`). |
| **Hell Forged** (`HELLFORGED`) | Damaged Items | Unique | 4 | On-move (`5% + 5%/lvl`) | Repairs worn armor or held items by `level` durability points. |
