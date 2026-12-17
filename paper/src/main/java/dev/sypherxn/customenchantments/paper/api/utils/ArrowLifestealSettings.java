package dev.sypherxn.customenchantments.paper.api.utils;

public record ArrowLifestealSettings(double damageShare) {

    public static final ArrowLifestealSettings DEFAULTS = new ArrowLifestealSettings(0.50);

    public ArrowLifestealSettings {
        TuningConfig.BowValues.checkedNumber(damageShare, 0.0, 1.0);
    }

    /** Health after the heal, before healing reductions. Pass only damage that reaches the target's health. */
    public double healedHealth(final double health, final double maxHealth, final double damageDealt) {
        if (!(damageDealt > 0.0) || !Double.isFinite(damageDealt)) return health;

        return Math.min(maxHealth, health + this.damageShare * damageDealt);
    }
}
