package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.List;

/**
 * Lifesteal: sword enchant with the existing chance system (15% + 5% per level). An accepted
 * proc on a landed hit heals the wielder for {@code damageShare(level)} of the health damage that
 * hit actually removed (after armor, protection and absorption, capped at the victim's remaining
 * health). Cancelled hits and hits that remove no health heal nothing.
 *
 * <p>FORK: 20 / 30 / 40 / 50 / 60 % at I-V. Vampire stays the flat, delayed heal.</p>
 */
public record LifestealSettings(List<Double> damageShare) {

    public static final int MAX_LEVEL = 5;

    public static final LifestealSettings DEFAULTS = new LifestealSettings(List.of(0.20, 0.30, 0.40, 0.50, 0.60));

    public LifestealSettings {
        damageShare = TuningConfig.BowValues.checkedTable(damageShare, MAX_LEVEL, 0.0, 1.0);
    }

    public double share(final int level) {
        return this.damageShare.get(Math.clamp(level, 1, MAX_LEVEL) - 1);
    }

    /** Health after the heal, before healing reductions. Pass only damage that reaches the target's health. */
    public double healedHealth(final int level, final double health, final double maxHealth, final double damageDealt) {
        if (!(damageDealt > 0.0) || !Double.isFinite(damageDealt) || !(health > 0.0)) return health;

        return Math.min(maxHealth, health + share(level) * damageDealt);
    }
}
