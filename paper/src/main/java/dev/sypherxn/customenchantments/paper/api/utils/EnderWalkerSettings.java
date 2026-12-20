package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.function.Consumer;

public record EnderWalkerSettings(double heal, double cooldownSeconds, int minHealLevel) {

    public static final int MAX_HEAL_LEVEL = 5;

    public static final EnderWalkerSettings DEFAULTS = new EnderWalkerSettings(0.5, 1.0, 4);

    public EnderWalkerSettings {
        if (minHealLevel < 1 || minHealLevel > MAX_HEAL_LEVEL) {
            throw new IllegalArgumentException(
                    "Invalid CosmicEnchants.EnderWalker.Min-Heal-Level value '" + minHealLevel + "'");
        }
    }

    /** Keeps the two-value signature: healing starts at level IV. */
    public EnderWalkerSettings(final double heal, final double cooldownSeconds) {
        this(heal, cooldownSeconds, 4);
    }

    public double healAmount(
            final int level, final Long lastHealNanos, final long nowNanos, final double health, final double maxHealth
    ) {
        if (level < this.minHealLevel || level > MAX_HEAL_LEVEL || health <= 0.0 || health >= maxHealth) return 0.0;
        if (lastHealNanos != null && nowNanos - lastHealNanos < Math.round(this.cooldownSeconds * 1_000_000_000.0)) {
            return 0.0;
        }

        return Math.min(this.heal, maxHealth - health);
    }

    public static EnderWalkerSettings validated(final double heal, final double cooldownSeconds, final Consumer<String> warn) {
        return validated(heal, cooldownSeconds, DEFAULTS.minHealLevel(), warn);
    }

    public static EnderWalkerSettings validated(
            final double heal, final double cooldownSeconds, final int minHealLevel, final Consumer<String> warn
    ) {
        return new EnderWalkerSettings(
                number("Heal", heal, DEFAULTS.heal(), 0.0, 20.0, warn),
                number("Cooldown-Seconds", cooldownSeconds, DEFAULTS.cooldownSeconds(), 0.001, 60.0, warn),
                (int) number("Min-Heal-Level", minHealLevel, DEFAULTS.minHealLevel(), 1.0, MAX_HEAL_LEVEL, warn)
        );
    }

    private static double number(
            final String key, final double value, final double fallback, final double min, final double max,
            final Consumer<String> warn
    ) {
        if (value >= min && value <= max) return value;

        if (warn != null) {
            warn.accept("Invalid CosmicEnchants.EnderWalker." + key + " value '" + value + "'; using " + fallback + ".");
        }

        return fallback;
    }
}
