package dev.sypherxn.customenchantments.paper.api.utils;

/**
 * Devour's fixed formula: bonus damage is {@code (level + 1) * current Bleed stacks} percent,
 * so each level gives that many percent per stack (I = 2%, IV = 5%).
 * A target with no Bleed stacks takes no bonus. There is no per-level tuning.
 */
public final class DevourSettings {

    private DevourSettings() {}

    /** Relative bonus as a fraction of the hit, e.g. IV vs 5 Bleed stacks -> 0.25. */
    public static double bonusFraction(final int level, final int bleedStacks) {
        if (level <= 0 || bleedStacks <= 0) return 0.0;

        return (level + 1) * bleedStacks / 100.0;
    }

    /** The hit's damage after the bonus. A target with no Bleed stacks takes the hit unchanged. */
    public static double bonusDamage(final double damage, final int bleedStacks, final int level) {
        return damage * (1.0 + bonusFraction(level, bleedStacks));
    }
}
