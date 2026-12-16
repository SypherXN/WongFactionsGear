package dev.sypherxn.customenchantments.paper.api.utils;

/** Pure vanilla armor, enchantment, Resistance and absorption math for an ordinary hit. */
public final class VanillaMitigation {

    private VanillaMitigation() {}

    /** Absorption spent and remaining damage in HP (before clamping to the target's health). */
    public record Result(double absorbed, double healthLoss) {}

    /** Invalid damage gives no hit; negative or non-finite defense stats count as absent. */
    public static Result apply(final double damage, final double armor, final double toughness,
                               final double epf, final int resistanceLevel, final double absorption) {
        final double points = nonNegative(armor);
        final double divisor = 2.0 + nonNegative(toughness) / 4.0;
        final double raw = nonNegative(damage);
        final double effectiveArmor = Math.min(20.0, Math.max(points / 5.0, points - raw / divisor));
        final double afterArmor = raw * (1.0 - effectiveArmor / 25.0);
        final double afterResistance = afterArmor * (1.0 - Math.clamp(resistanceLevel, 0, 5) / 5.0);
        final double afterProtection = afterResistance * (1.0 - Math.min(20.0, nonNegative(epf)) / 25.0);
        final double absorbed = Math.min(afterProtection, nonNegative(absorption));
        return new Result(absorbed, afterProtection - absorbed);
    }

    private static double nonNegative(final double value) {
        return value > 0.0 && Double.isFinite(value) ? value : 0.0;
    }
}
