package dev.sypherxn.customenchantments.sim.combat;

import dev.gearsets.logic.DamageMath;
import dev.sypherxn.customenchantments.paper.api.utils.DestructionSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnderShiftSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ImplantsSettings;
import dev.sypherxn.customenchantments.paper.api.utils.PlagueCarrierSettings;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;

import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Worn combat timers; the arena has exactly one possible hostile target and no food or spawned entities.
 *
 * <p>Movement-triggered armor effects cannot observe block-edge crossings in the static arena, so they
 * run as periodic pulses at the plugin's own cooldown cadence while the fighter is treated as moving:
 * once per second for Nursery, Protection and Hell Forged, and once per 3-second aura cooldown for the
 * five auras. Their proc chance, shared piece cooldown and range checks still apply.</p>
 */
final class WornCombatTicks {
    private static final ArmorSlot[] ARMOR_ORDER = {
            ArmorSlot.FEET, ArmorSlot.LEGS, ArmorSlot.CHEST, ArmorSlot.HEAD
    };
    private static final List<String> AURAS = List.of("Blizzard", "Acid Rain", "Sand Storm", "Radiant", "Intimidate");
    private static final int MOVE_INTERVAL_TICKS = 20;
    private static final int AURA_COOLDOWN_TICKS = 60;

    private WornCombatTicks() {}

    static void tick(final Hit hit, final MeleeEffects effects, final ToIntFunction<Hit> roll) {
        if (hit.tick() <= 0 || !hit.defender().alive() || hit.defender().setup().armor().isEmpty()) return;
        final FighterState wearer = hit.defender();
        // The mixed arena has no single separation: melee resolves at 2 blocks and the bow at bow-range.
        // Each wearer's range-gated worn effects use its own weapon's range, preserving same-weapon parity.
        final double range = wearer.setup().bow() ? hit.policy().bow().rangeBlocks() : MeleeResolver.RANGE_BLOCKS;
        MeleeEffects.curse(hit, wearer, true);
        if (hit.tick() % EnderShiftSettings.REFRESH_TICKS == 0) shift(hit, wearer, effects);
        if (hit.tick() % ImplantsSettings.POLL_TICKS == 0) implants(hit, wearer);
        if (hit.tick() % MOVE_INTERVAL_TICKS == 0) {
            protection(hit, wearer, effects);
            hellForged(hit, wearer, roll);
        }
        nursery(hit, wearer, roll);
        if (hit.attacker().alive()) {
            auras(hit, wearer, effects, range, roll);
            destruction(hit, wearer, range, roll);
            if (hit.attacker().alive()) plague(hit, wearer, range, effects);
        }
    }

    private static Hit attributed(final Hit hit, final FighterState wearer, final FighterState victim) {
        return new Hit(hit.trialSeed(), hit.tick(), hit.policy(), hit.tuning(), hit.random(), wearer, victim);
    }

    private static boolean enabled(final Hit hit, final String name) {
        return hit.tuning().enchant(name).enabled();
    }

    /** First worn piece in Bukkit's feet-to-head armor order carrying the enchant, as AuraListener sees it. */
    private static int firstWornLevel(final FighterState wearer, final String name) {
        for (final ArmorSlot slot : ARMOR_ORDER) {
            final int level = wearer.wornLevel(name, slot);
            if (level > 0) return level;
        }
        return 0;
    }

    private static void nursery(final Hit hit, final FighterState wearer, final ToIntFunction<Hit> roll) {
        if (!enabled(hit, "Nursery")) return;
        final var t = hit.tuning().enchant("Nursery").tuning();
        final int interval = t.integer("Interval-Ticks", 1, 12000);
        if (hit.tick() % interval != 0) return;
        if (!(wearer.health() > 0.0) || wearer.health() >= wearer.maxHealth()) return;
        final double heal = t.number("Heal-HP");
        for (final ArmorSlot slot : ARMOR_ORDER) {
            final int level = wearer.wornLevel("Nursery", slot);
            if (level < 1) continue;
            if (!MeleeLanes.procs(attributed(hit, wearer, hit.attacker()), "Nursery", level, roll)) continue;
            wearer.heal(heal);
            return; // shared piece cooldown: only the first successful piece heals.
        }
    }

    private static void protection(final Hit hit, final FighterState wearer, final MeleeEffects effects) {
        if (!enabled(hit, "Protection") || firstWornLevel(wearer, "Protection") < 1) return;
        // The wearer is their own closest ally; Regeneration I lasts 3 s. No enemy is an ally.
        effects.applyRegeneration(wearer, wearer, 1, 3 * 20, hit.tick());
    }

    private static void hellForged(final Hit hit, final FighterState wearer, final ToIntFunction<Hit> roll) {
        if (!enabled(hit, "Hell Forged")) return;
        for (final ArmorSlot slot : ARMOR_ORDER) {
            final int level = wearer.wornLevel("Hell Forged", slot);
            if (level < 1) continue;
            if (!MeleeLanes.procs(attributed(hit, wearer, hit.attacker()), "Hell Forged", level, roll)) continue;
            // A successful roll claims the shared cooldown even if that piece has nothing to repair.
            wearer.repairWear(slot, level);
            return;
        }
    }

    private static void auras(final Hit hit, final FighterState wearer, final MeleeEffects effects,
                              final double range, final ToIntFunction<Hit> roll) {
        if (hit.tick() % AURA_COOLDOWN_TICKS != 0) return;
        final FighterState victim = hit.attacker();
        for (final String name : AURAS) {
            if (!enabled(hit, name)) continue;
            final int level = firstWornLevel(wearer, name);
            if (level < 1) continue;
            final var t = hit.tuning().enchant(name).tuning();
            if (range > t.number("Radius")) continue;
            if (!MeleeLanes.procs(attributed(hit, wearer, victim), name, level, roll)) continue;
            final int duration = t.integer("Duration-Ticks", 1, 12000);
            final int amplifier = "Radiant".equals(name) ? 0 : t.integer("Amplifier", 0, 255);
            final boolean scales = "Blizzard".equals(name) || "Intimidate".equals(name);
            final int statusLevel = amplifier + (scales ? Math.max(0, level - 1) : 0) + 1;
            switch (name) {
                case "Blizzard" -> victim.applyStatus(Status.SLOWNESS, statusLevel, duration);
                case "Sand Storm" -> victim.applyStatus(Status.BLINDNESS, statusLevel, duration);
                case "Intimidate" -> victim.applyStatus(Status.WEAKNESS, statusLevel, duration);
                case "Acid Rain" -> effects.applyPoison(victim, wearer, statusLevel, duration, hit.tick());
                case "Radiant" -> effects.applyFire(victim, wearer, duration, hit.tick(), true);
                default -> throw new IllegalStateException("unknown aura: " + name);
            }
        }
    }

    private static void shift(final Hit hit, final FighterState wearer, final MeleeEffects effects) {
        final int level = Math.max(wearer.wornLevel("Ender Shift", ArmorSlot.HEAD), wearer.wornLevel("Ender Shift", ArmorSlot.FEET));
        if (level == 0) return;
        final var t = hit.tuning().enchant("Ender Shift").tuning();
        final var settings = new EnderShiftSettings(t.number("Trigger-PP"), t.number("Clear-PP"),
                t.numbers("Speed-Amplifier"), t.integer("Health-Boost-Amplifier", 0, 10),
                t.numbers("Regeneration-Amplifier"), t.number("Effect-Seconds"));
        final boolean owned = wearer.shiftBoost() > 0;
        if (!settings.nextActive(owned, wearer.health(), wearer.maxHealth())) {
            if (owned) wearer.shiftBoost(0);
            if (owned) wearer.effects().potions.remove(Status.REGENERATION);
            return;
        }
        if (!owned && wearer.level(Status.HEALTH_BOOST) == 0) wearer.shiftBoost(settings.healthBoostAmplifier() + 1);
        // Regeneration status level is amplifier + 1, as in the plugin's potion effect.
        effects.applyRegeneration(wearer, wearer, settings.regenerationAmplifier(level) + 1, settings.effectTicks(), hit.tick());
    }

    private static void implants(final Hit hit, final FighterState wearer) {
        final int level = wearer.wornLevel("Implants", ArmorSlot.HEAD);
        if (level == 0 || wearer.health() >= wearer.maxHealth()) return;
        final var t = hit.tuning().enchant("Implants").tuning();
        final var settings = new ImplantsSettings(t.numbers("Interval-Seconds"), t.number("Heal"), t.integer("Hunger", 0, 20));
        if (hit.tick() - wearer.effects().implantsLast < settings.intervalTicks(level)) return;
        wearer.effects().implantsLast = hit.tick();
        wearer.heal(settings.healed(wearer.health(), wearer.maxHealth()) - wearer.health());
    }

    private static void destruction(final Hit hit, final FighterState wearer, final double range, final ToIntFunction<Hit> roll) {
        final int level = wearer.wornLevel("Destruction", ArmorSlot.HEAD);
        if (level == 0) return;
        final var t = hit.tuning().enchant("Destruction").tuning();
        final long cadence = Math.max(1L, Math.round(t.number("Cadence-Seconds") * 20.0));
        if (hit.tick() % cadence != 0 || range > t.number("Radius")) return;
        final var settings = new DestructionSettings(t.number("Cadence-Seconds"), t.number("Radius"), t.number("Damage-HP"),
                t.flag("Apply-Slowness"), t.number("Slowness-Seconds"));
        final FighterState victim = hit.attacker();
        final var attributed = attributed(hit, wearer, victim);
        if (!MeleeLanes.procs(attributed, "Destruction", level, roll)) return;
        final double base = DamageMath.adjust(settings.damageHp(), wearer.gearEffects().damageDealtPp(), victim.gearEffects().damageTakenPp());
        final var result = CombatMath.mitigateMelee(attributed, base);
        victim.applyMitigated(result.absorbed(), result.healthLoss());
        if (settings.applySlowness() && result.absorbed() + result.healthLoss() > 0.0)
            victim.applyStatus(Status.SLOWNESS, 1, settings.slownessTicks());
    }

    private static void plague(final Hit hit, final FighterState wearer, final double range, final MeleeEffects effects) {
        if (wearer.wornLevel("Plague Carrier", ArmorSlot.LEGS) == 0) return;
        final var t = hit.tuning().enchant("Plague Carrier").tuning();
        final double hp = wearer.health() / wearer.maxHealth() * 100.0;
        final var state = wearer.effects();
        if (hp > t.number("Rearm-PP") || hit.tick() - state.plagueClaim >= 12_000) state.plagueSpent = false;
        if (state.plagueSpent || hp > t.number("Trigger-PP")
                || (state.plagueClaim >= 0 && hit.tick() - state.plagueClaim < Math.round(t.number("Cooldown-Seconds") * 20))) return;
        state.plagueSpent = true;
        state.plagueClaim = hit.tick();
        if (range <= t.number("Poison-Radius") && hit.attacker().level(Status.POISON) == 0) {
            // The live poison is independent of whether any creeper successfully spawned.
            effects.applyPoison(hit.attacker(), wearer, 1, (int) Math.round(t.number("Poison-Seconds") * 20), hit.tick());
        }
    }
}
