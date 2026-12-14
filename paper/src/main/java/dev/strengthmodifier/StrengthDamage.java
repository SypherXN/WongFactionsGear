package dev.strengthmodifier;

/**
 * Pure Strength trim math, deliberately free of any Bukkit types so it can be
 * unit tested without a server.
 */
public final class StrengthDamage {

    private StrengthDamage() {
    }

    /**
     * The server jar applies Strength as a multiplier (1 + 0.65 * level) before
     * the plugin sees damage. Vanilla-equivalent Strength adds 3 HP per level,
     * so this removes the excess over {@code perLevel}, clamped at zero. A
     * {@code perLevel} outside {@code [0, 3]} falls back to the shipped 1.
     */
    public static double strengthDamage(final double damage, final int level, final double perLevel) {
        if (!(damage > 0.0) || level <= 0) return damage;

        final double configured = perLevel >= 0.0 && perLevel <= 3.0
                ? perLevel
                : Settings.DEFAULT_STRENGTH_DAMAGE_PER_LEVEL;

        return Math.max(0.0, damage - (3.0 - configured) * level);
    }
}
