package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.ArrowLifestealSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ExplosiveSettings;
import dev.sypherxn.customenchantments.paper.api.utils.HellfireSettings;
import dev.sypherxn.customenchantments.paper.api.utils.InfernalSettings;
import dev.sypherxn.customenchantments.paper.api.utils.LongbowSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SniperSettings;
import dev.sypherxn.customenchantments.paper.api.utils.UnfocusSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VirusSettings;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.util.List;

/** Offensive bow tuning helpers; RNG/proc gates stay in the resolver. */
final class BowEffects {

    private BowEffects() {}

    static SniperSettings sniperSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Sniper").tuning();
        return new SniperSettings(t.numbers("Multipliers"), t.number("Min-Draw-Force"),
                t.number("Head-Fraction"), t.number("Force-TTL-Seconds"));
    }

    static LongbowSettings longbowSettings(final SimTuning tuning) {
        return new LongbowSettings(tuning.enchant("Longbow").tuning().number("Bonus-Per-Level-PP"));
    }

    static UnfocusSettings unfocusSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Unfocus").tuning();
        return new UnfocusSettings(t.numbers("Reduction-PP"), t.numbers("Duration-Seconds"));
    }

    static ArrowLifestealSettings arrowLifestealSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Arrow Lifesteal").tuning();
        return new ArrowLifestealSettings(t.number("Damage-Share", 0.0, 1.0));
    }

    static VirusSettings virusSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Virus").tuning();
        return new VirusSettings(t.numbers("Extension-PP"), t.number("Max-Remaining-Seconds"),
                t.numbers("Amplifier-Bonus"), t.number("Max-Amplifier"));
    }

    static InfernalSettings infernalSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Infernal").tuning();
        return new InfernalSettings(t.number("Radius"), t.number("Damage-HP"), t.numbers("Ignite-Seconds"));
    }

    static ExplosiveSettings explosiveSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Explosive").tuning();
        return new ExplosiveSettings(t.number("Radius"), t.number("Base-Damage-HP"), t.number("Damage-Per-Level-HP"),
                t.number("Cooldown-Seconds"));
    }

    static HellfireSettings hellfireSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Hellfire").tuning();
        return new HellfireSettings(t.number("Ignite-Seconds"), t.number("Heal-Reduction-PP"),
                t.number("Cauterize-Seconds"));
    }

    static double venomBurst(final int level) {
        return level <= 0 ? 0.0 : 1.25 * level;
    }

    /**
     * The force Sniper reads. A Quickdraw release is scaled to full velocity and counts as fully drawn
     * (the plugin's {@code onBowShoot} records shotForce 1.0), so it is 1.0 even though the real draw
     * was partial. Overdraw never reads this: it keeps requiring the original, real full draw.
     */
    static double sniperForce(final BowShot shot) {
        return shot.quickdraw() ? 1.0 : shot.drawForce();
    }

    /** Sniper needs an effective force at or above its minimum draw force, and a headshot. */
    static double sniperMultiplier(final SimTuning tuning, final int level, final BowShot shot) {
        if (level < 1) return 1.0;
        final var settings = sniperSettings(tuning);
        if (!settings.fullyDrawn(sniperForce(shot)) || !shot.headshot()) return 1.0;
        return settings.multiplier(level);
    }

    static double longbowMultiplier(final SimTuning tuning, final int level, final boolean targetHoldsBow) {
        if (level < 1 || !targetHoldsBow) return 1.0;
        return longbowSettings(tuning).multiplier(level);
    }

    static double infernalDamage(final SimTuning tuning) {
        return infernalSettings(tuning).damageHp();
    }

    static int infernalFireTicks(final SimTuning tuning, final int level) {
        return infernalSettings(tuning).fireTicks(level);
    }

    static double explosiveDamage(final SimTuning tuning, final int level) {
        return explosiveSettings(tuning).damageHp(level);
    }

    static int hellfireFireTicks(final SimTuning tuning) {
        return hellfireSettings(tuning).fireTicks();
    }

    static double hellfireHealReduction(final SimTuning tuning, final int level) {
        return hellfireSettings(tuning).healReduction(level);
    }

    static int hellfireCauterizeTicks(final SimTuning tuning) {
        return hellfireSettings(tuning).cauterizeTicks();
    }

    static double boomDamage(final SimTuning tuning) {
        return tuning.enchant("Boom").tuning().number("Damage-HP");
    }

    static double boomRadius(final SimTuning tuning) {
        return tuning.enchant("Boom").tuning().number("Radius");
    }

    static int virusExtendedTicks(final SimTuning tuning, final int remainingTicks, final int level) {
        return virusSettings(tuning).extendedTicks(remainingTicks, level);
    }

    static void applyVirus(final SimTuning tuning, final MeleeEffects effects, final FighterState victim,
                           final int level, final int tick) {
        final var settings = virusSettings(tuning);
        for (final Status status : List.of(Status.POISON, Status.WITHER)) {
            final int current = effects.remainingTicks(victim, status, tick);
            if (current <= 0) continue;
            final int extended = settings.extendedTicks(current, level);
            if (extended > current) effects.extendStatus(victim, status, extended, tick);
            // A sim status level is the potion amplifier plus one; a higher one ticks the same damage faster.
            final int boosted = settings.boostedAmplifier(effects.statusLevel(victim, status, tick) - 1, level) + 1;
            effects.raiseStatusLevel(victim, status, boosted, tick);
        }
    }
}
