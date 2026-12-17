package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

/** Deterministic bow draw, flight and Multi Arrow geometry. */
public final class BowBallistics {

    /** Arrow speed at velocity factor 1.0, in blocks per tick (vanilla full draw is about 3). */
    public static final double BASE_ARROW_SPEED_BLOCKS_PER_TICK = 3.0;
    /** Effective reach at a full-velocity shot; range scales with velocity squared. */
    public static final double FULL_VELOCITY_MAX_RANGE_BLOCKS = 40.0;
    public static final double PLAYER_HITBOX_WIDTH_BLOCKS = 0.6;
    private static final double TICKS_PER_SECOND = 20.0;

    private BowBallistics() {}

    public record OverdrawMultipliers(double damage, double speed) {
        public static final OverdrawMultipliers ONE = new OverdrawMultipliers(1.0, 1.0);
    }

    /** Vanilla pull curve {@code (t*t + 2t) / 3}, with {@code t} the share of the full-draw time. */
    public static double drawForce(final int drawnTicks, final int fullDrawTicks) {
        if (drawnTicks <= 0 || fullDrawTicks <= 0) return 0.0;
        final double t = Math.min(1.0, drawnTicks / (double) fullDrawTicks);
        return Math.min(1.0, (t * t + 2.0 * t) / 3.0);
    }

    /** The draw lasts one release cycle; this cycle is the bow cadence seam. */
    public static double drawForce(final BowPolicy policy) {
        return drawForce(policy.attackIntervalTicks(), policy.fullDrawTicks());
    }

    public static double heldSeconds(final BowPolicy policy) {
        return policy.attackIntervalTicks() / TICKS_PER_SECOND;
    }

    public static ForkEnchantSettings.Quickdraw quickdraw(final SimTuning tuning) {
        final var t = tuning.enchant("Quickdraw").tuning();
        return new ForkEnchantSettings.Quickdraw(
                t.number("Base-Threshold-PP"), t.number("Decrease-Per-Level-PP"), t.number("Min-Threshold-PP"));
    }

    public static boolean quickdrawActive(final SimTuning tuning, final Setup.Weapon weapon, final double drawForce) {
        final int level = weapon.enchants().getOrDefault("Quickdraw", 0);
        return level > 0 && tuning.enchant("Quickdraw").enabled() && quickdraw(tuning).activates(level, (float) drawForce);
    }

    /** Quickdraw raises the arrow's velocity to a full draw; the recorded draw force stays partial. */
    public static double velocityForce(final double drawForce, final boolean quickdraw) {
        return quickdraw ? 1.0 : drawForce;
    }

    public static ForkEnchantSettings.Overdraw overdraw(final SimTuning tuning) {
        final var t = tuning.enchant("Overdraw").tuning();
        return new ForkEnchantSettings.Overdraw(
                t.number("Full-Draw-Seconds"), t.number("Ramp-Seconds"),
                t.number("Damage-Bonus-Per-Level-PP"), t.number("Speed-Bonus-Per-Level-PP"),
                t.number("Max-Damage-Bonus-PP"), t.number("Max-Speed-Bonus-PP"));
    }

    /** Quickdraw counts as fully drawn for Overdraw from its threshold time. */
    public static OverdrawMultipliers overdrawMultipliers(final SimTuning tuning, final Setup.Weapon weapon,
                                                          final double drawForce, final double heldSeconds) {
        final int level = weapon.enchants().getOrDefault("Overdraw", 0);
        if (level < 1 || !tuning.enchant("Overdraw").enabled() || !Double.isFinite(heldSeconds)) {
            return OverdrawMultipliers.ONE;
        }
        final var settings = overdraw(tuning);
        final int quickdrawLevel = tuning.enchant("Quickdraw").enabled()
                ? weapon.enchants().getOrDefault("Quickdraw", 0) : 0;
        final var quickdraw = quickdraw(tuning);
        final boolean qualifies = drawForce >= 0.999
                || (quickdrawLevel > 0 && quickdraw.reaches(quickdrawLevel, (float) drawForce));
        if (!qualifies) return OverdrawMultipliers.ONE;
        final double rampStart = settings.rampStartSeconds(quickdraw, quickdrawLevel, drawForce);
        if (heldSeconds <= rampStart) return OverdrawMultipliers.ONE;
        return new OverdrawMultipliers(settings.damageMultiplier(level, heldSeconds, rampStart),
                settings.speedMultiplier(level, heldSeconds, rampStart));
    }

    /** Deterministic flight delay in ticks; at least one tick for any positive distance. */
    public static int flightTicks(final double distance, final double velocityForce, final double speedMultiplier) {
        final double factor = velocityForce * speedMultiplier;
        if (!(distance > 0.0) || !Double.isFinite(distance) || !(factor > 0.0) || !Double.isFinite(factor)) return 0;
        return Math.max(1, (int) Math.ceil(distance / (BASE_ARROW_SPEED_BLOCKS_PER_TICK * factor)));
    }

    /** An arrow reaches only as far as its velocity carries it. */
    public static double maxRange(final double velocityForce, final double speedMultiplier) {
        final double factor = velocityForce * speedMultiplier;
        return factor > 0.0 && Double.isFinite(factor) ? FULL_VELOCITY_MAX_RANGE_BLOCKS * factor * factor : 0.0;
    }

    public static boolean canReach(final double distance, final double velocityForce, final double speedMultiplier) {
        return Double.isFinite(distance) && distance >= 0.0 && distance <= maxRange(velocityForce, speedMultiplier);
    }

    /** Unenchanted arrow scales with velocity (vanilla), then Power. No crit, no Strength. */
    public static double arrowBaseDamage(final double velocityForce, final int power) {
        final double force = Math.clamp(velocityForce, 0.0, 1.0);
        return VanillaDamage.arrow(WeaponType.BOW.damage() * force, power);
    }

    /**
     * Geometric spread model. The live plugin adds a uniform [-spread, spread] velocity offset
     * (blocks per tick) on the world X and Z axes and none on Y. For a straight-on shot the
     * lateral component is one such offset, so after {@code T = distance / speed} ticks the
     * extra arrow sits uniformly within [-spread*T, spread*T] of the line of fire. It hits the
     * 0.6-block wide target when that offset is within half the width, i.e. with probability
     * {@code halfWidth / (spread*T)} clamped to [0, 1]. The vertical offset is always zero.
     */
    public static double extraArrowHitProbability(final double spread, final double distance,
                                                   final double velocityForce, final double speedMultiplier) {
        final double speed = BASE_ARROW_SPEED_BLOCKS_PER_TICK * velocityForce * speedMultiplier;
        if (!(spread > 0.0)) return 1.0;
        if (!(distance > 0.0)) return 1.0;
        if (!(speed > 0.0)) return 0.0;
        final double deviation = spread * (distance / speed);
        if (!(deviation > 0.0)) return 1.0;
        return Math.clamp((PLAYER_HITBOX_WIDTH_BLOCKS / 2.0) / deviation, 0.0, 1.0);
    }

    public static double spread(final SimTuning tuning) {
        return tuning.enchant("Multi Arrow").tuning().number("Spread");
    }

    public static int extraArrowsPerLevel(final SimTuning tuning) {
        return (int) Math.round(tuning.enchant("Multi Arrow").tuning().number("Extra-Arrows-Per-Level"));
    }

    public static double sniperHeadFraction(final SimTuning tuning) {
        return tuning.enchant("Sniper").tuning().number("Head-Fraction");
    }

    public static double aimHeightFraction(final AimMode aim, final double uniformRoll) {
        return switch (aim) {
            case HEAD -> 1.0;
            case BODY -> 0.5;
            case UNIFORM -> Math.clamp(uniformRoll, 0.0, 1.0);
        };
    }

    public static boolean headshot(final AimMode aim, final double fraction, final double headFraction) {
        if (aim == AimMode.HEAD) return true;
        if (aim == AimMode.BODY) return false;
        return fraction >= 1.0 - headFraction;
    }
}
