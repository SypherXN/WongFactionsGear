package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.DoubleStrikeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType.Kind;

import java.util.Map;
import java.util.function.ToIntFunction;

/** Stateful melee procs, worn passives and non-recursive retaliation. */
final class MeleeStateEffects {

    private static final int TICKS_PER_SECOND = 20;
    private static final long MILLIS_PER_TICK = 50L;
    private static final int PARALYZE_EFFECT_TICKS = 3 * TICKS_PER_SECOND;
    private static final long PARALYZE_COOLDOWN_MILLIS = PARALYZE_EFFECT_TICKS * 100L;
    private static final int BERSERK_BASE_SECONDS = 5;
    private static final double CACTUS_HP_PER_LEVEL = 1.0;
    private static final double STORMCALLER_HP = 5.0;
    private static final double PARALYZE_HP = 5.0;
    private static final int THORNS_CHANCE_PP_PER_LEVEL = 15;

    private final MeleeResolver.Hooks hooks;
    private final ToIntFunction<Hit> roll;

    MeleeStateEffects(final MeleeResolver.Hooks hooks, final ToIntFunction<Hit> roll) {
        this.hooks = hooks;
        this.roll = roll;
    }

    /** Worn effects use the strongest copy, never summed across pieces. */
    static void applyWornPassives(final FighterState fighter) {
        int strength = 0;
        int resistance = 0;
        int slowness = 0;
        int healthBoost = 0;
        int fireResistance = 0;
        for (final ArmorPiece piece : fighter.setup().armor().values()) {
            final Map<String, Integer> levels = piece.enchants();
            // CustomManager maps Obsidianshield to an infinite Fire Resistance; one piece is enough, copies do not add.
            if (levels.getOrDefault("Obsidianshield", 0) > 0) fireResistance = 1;
            // CustomManager maps Overload to Health Boost at offset -1: level L is Health Boost L (+4 HP each).
            // Ninja's double-jump dash has no worn stat contribution and no duel effect.
            healthBoost = Math.max(healthBoost, levels.getOrDefault("Overload", 0));
            final int hulk = levels.getOrDefault("Hulk", 0);
            final int drunk = levels.getOrDefault("Drunk", 0);
            final int cyborg = levels.getOrDefault("Cyborg", 0);
            if (hulk > 0) {
                strength = Math.max(strength, hulk);
                resistance = Math.max(resistance, hulk);
                slowness = Math.max(slowness, hulk);
            }
            if (drunk > 0) {
                strength = Math.max(strength, drunk);
                slowness = Math.max(slowness, drunk);
            }
            // CustomManager offset 0: Cyborg I is Strength amplifier 1 (status level 2).
            if (cyborg > 0) strength = Math.max(strength, cyborg + 1);
        }
        fighter.addPassive(Status.STRENGTH, strength);
        fighter.addPassive(Status.RESISTANCE, resistance);
        fighter.addPassive(Status.SLOWNESS, slowness);
        fighter.addPassive(Status.HEALTH_BOOST, healthBoost);
        fighter.addPassive(Status.FIRE_RESISTANCE, fireResistance);
    }

    private boolean procs(final Hit hit, final String name, final int level) {
        return MeleeLanes.procs(hit, name, level, roll);
    }

    private static boolean ready(final long claimTick, final int tick, final long cooldownMillis) {
        return claimTick == Long.MIN_VALUE
                || tick * MILLIS_PER_TICK >= claimTick * MILLIS_PER_TICK + cooldownMillis;
    }

    private static long cooldownMillis(final double seconds) {
        return new DoubleStrikeSettings(seconds).cooldownMillis();
    }

    private static Hit attributed(final Hit hit, final FighterState source, final FighterState victim) {
        return new Hit(hit.trialSeed(), hit.tick(), hit.policy(), hit.tuning(), hit.random(), source, victim);
    }

    void berserk(final Hit hit) {
        final int level = hit.attacker().setup().weapon().enchants().getOrDefault("Berserk", 0);
        if (procs(hit, "Berserk", level)) {
            hit.attacker().applyStatus(Status.STRENGTH, level, (BERSERK_BASE_SECONDS + level) * TICKS_PER_SECOND);
        }
    }

    void paralyze(final Hit hit) {
        if (hit.attacker().setup().weapon().type().kind() != Kind.SWORD) return;
        final int level = hit.attacker().setup().weapon().enchants().getOrDefault("Paralyze", 0);
        if (level < 1) return;
        final var state = hit.attacker().effects();
        if (!ready(state.paralyzeClaimTick, hit.tick(), PARALYZE_COOLDOWN_MILLIS)) return;
        if (!procs(hit, "Paralyze", level)) return;
        state.paralyzeClaimTick = hit.tick();

        // Paralyze keeps its lightning and 5 HP burst; Mining Fatigue does not change the fixed cadence, and it no longer applies Slowness.
        // In the straight-on 1v1 the primary victim is the only other nearby living entity.
        deal(attributed(hit, hit.attacker(), hit.defender()), "Paralyze", PARALYZE_HP, false);
    }

    double procDoubleStrike(final Hit hit, final double capturedBase, final boolean secondHit) {
        if (secondHit) return 0.0;
        final int level = hit.attacker().setup().weapon().enchants().getOrDefault("Double Strike", 0);
        if (level < 1 || !(capturedBase > 0.0) || !Double.isFinite(capturedBase)) return 0.0;
        final double cooldown = hit.tuning().enchant("Double Strike").tuning().number("Cooldown-Seconds");
        if (!ready(hit.attacker().effects().doubleStrikeClaimTick, hit.tick(), cooldownMillis(cooldown))) return 0.0;
        return procs(hit, "Double Strike", level) ? capturedBase : 0.0;
    }

    /**
     * Claims the attacker's cooldown at the first hit's MONITOR and returns the
     * separate second hit's seeded server-stage base, or 0 when it does not fire.
     */
    double claimDoubleStrike(final Hit hit, final double pending, final MeleeSaves.Outcome outcome) {
        if (!(pending > 0.0) || outcome.cancelled() || !(outcome.damage().healthLoss() > 0.0)) return 0.0;
        if (!hit.attacker().alive() || !hit.defender().alive()) return 0.0;
        final double cooldown = hit.tuning().enchant("Double Strike").tuning().number("Cooldown-Seconds");
        final var state = hit.attacker().effects();
        if (!ready(state.doubleStrikeClaimTick, hit.tick(), cooldownMillis(cooldown))) return 0.0;
        state.doubleStrikeClaimTick = hit.tick();
        return pending * DoubleStrikeSettings.SECOND_HIT_FRACTION;
    }

    void retaliate(final Hit hit, final Map<String, Integer> levels) {
        if (!hit.attacker().alive()) return;
        final int cactus = levels.getOrDefault("Cactus", 0);
        if (procs(hit, "Cactus", cactus)) {
            deal(attributed(hit, hit.defender(), hit.attacker()), "Cactus", cactus * CACTUS_HP_PER_LEVEL, false);
        }
        final int stormcaller = levels.getOrDefault("Stormcaller", 0);
        // One per-wearer cooldown, checked before the chance roll and spent only when the bolt strikes.
        final var stormState = hit.defender().effects();
        final long stormCooldown = cooldownMillis(
                hit.tuning().enchant("Stormcaller").tuning().number("Cooldown-Seconds"));
        if (stormcaller > 0 && hit.attacker().alive()
                && ready(stormState.stormcallerClaimTick, hit.tick(), stormCooldown)
                && procs(hit, "Stormcaller", stormcaller)) {
            stormState.stormcallerClaimTick = hit.tick();
            deal(attributed(hit, hit.defender(), hit.attacker()), "Stormcaller", STORMCALLER_HP, false);
        }
    }

    void thorns(final Hit hit, final MeleeSaves.Outcome outcome) {
        if (outcome.cancelled() || !(outcome.damage().healthLoss() > 0.0) || !hit.attacker().alive()) return;
        final var armor = hit.defender().setup().armor();
        for (int i = ArmorSlot.values().length - 1; i >= 0; i--) {
            final ArmorPiece piece = armor.get(ArmorSlot.values()[i]);
            if (piece == null || piece.thorns() < 1) continue;
            final int chancePp = piece.thorns() * THORNS_CHANCE_PP_PER_LEVEL;
            if (roll.applyAsInt(hit) >= chancePp) continue;
            final double damage = 1 + Math.floorMod(roll.applyAsInt(hit), 4);
            deal(attributed(hit, hit.defender(), hit.attacker()), "Thorns", damage, true);
            if (!hit.attacker().alive()) return;
        }
    }

    private void deal(final Hit hit, final String effect, final double base, final boolean armorApplies) {
        final FighterState victim = hit.defender();
        if (!victim.alive() || !(base > 0.0) || !Double.isFinite(base)) return;
        final double beforeHp = victim.health();
        final double beforeAbsorption = victim.absorption();
        final double armor = armorApplies ? victim.setup().armorPoints() : 0.0;
        final double toughness = armorApplies ? victim.setup().toughness() : 0.0;
        final Result result = VanillaDamage.mitigate(base, armor, toughness, victim.setup().protection(), 0,
                false, victim.level(Status.RESISTANCE), beforeAbsorption);
        victim.applyMitigated(result.absorbed(), result.healthLoss());
        hooks.retaliation(hit, effect,
                new Result(beforeAbsorption - victim.absorption(), beforeHp - victim.health()));
    }
}
