package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.function.Consumer;

/**
 * Validated Disintegrate tuning. A proc inflicts a timed DurabilityModifier
 * vulnerability debuff on a player victim with tier
 * {@code max(1, floor(preArmorDamage / damagePerPoint))}, capped at
 * {@code capPerPiece}. Pure data and math, no Bukkit types.
 */
public record DisintegrateSettings(double damagePerPoint, int capPerPiece, double multiplierPerTier, long durationMillis) {

    public static final DisintegrateSettings DEFAULTS = new DisintegrateSettings(4.0, 4, 0.25, 5_000L);

    public DisintegrateSettings {
        if (!(damagePerPoint > 0.0 && damagePerPoint <= 100.0)) {
            throw new IllegalArgumentException("Invalid CosmicEnchants.Disintegrate.Damage-Per-Point value '" + damagePerPoint + "'");
        }

        if (capPerPiece < 1 || capPerPiece > 20) {
            throw new IllegalArgumentException("Invalid CosmicEnchants.Disintegrate.Cap-Per-Piece value '" + capPerPiece + "'");
        }

        if (!(multiplierPerTier >= 0.0 && multiplierPerTier <= 10.0)) {
            throw new IllegalArgumentException("Invalid CosmicEnchants.Disintegrate.Multiplier-Per-Tier value '" + multiplierPerTier + "'");
        }

        if (durationMillis < 100L || durationMillis > 60_000L) {
            throw new IllegalArgumentException("Invalid CosmicEnchants.Disintegrate.Duration-Seconds value '" + (durationMillis / 1000.0) + "'");
        }
    }

    /**
     * Vulnerability tier for a hit of {@code preArmorDamage}.
     * A non-positive or non-finite hit inflicts no debuff.
     */
    public int points(final double preArmorDamage) {
        if (!(preArmorDamage > 0.0) || !Double.isFinite(preArmorDamage)) return 0;

        return Math.min(this.capPerPiece, Math.max(1, (int) Math.floor(preArmorDamage / this.damagePerPoint)));
    }

    public double multiplierFactor(final int tier) {
        return tier > 0 ? 1.0 + tier * this.multiplierPerTier : 1.0;
    }

    public static DisintegrateSettings validated(
            final double damagePerPoint,
            final int capPerPiece,
            final double multiplierPerTier,
            final double durationSeconds,
            final Consumer<String> warn
    ) {
        final DisintegrateSettings fallback = DEFAULTS;

        double points = damagePerPoint;

        if (!(damagePerPoint > 0.0 && damagePerPoint <= 100.0)) {
            warnFallback("Damage-Per-Point", String.valueOf(damagePerPoint), String.valueOf(fallback.damagePerPoint()), warn);
            points = fallback.damagePerPoint();
        }

        int cap = capPerPiece;

        if (cap < 1 || cap > 20) {
            warnFallback("Cap-Per-Piece", String.valueOf(capPerPiece), String.valueOf(fallback.capPerPiece()), warn);
            cap = fallback.capPerPiece();
        }

        double mult = multiplierPerTier;

        if (!(multiplierPerTier >= 0.0 && multiplierPerTier <= 10.0)) {
            warnFallback("Multiplier-Per-Tier", String.valueOf(multiplierPerTier), String.valueOf(fallback.multiplierPerTier()), warn);
            mult = fallback.multiplierPerTier();
        }

        double seconds = durationSeconds;

        if (!(durationSeconds >= 0.1 && durationSeconds <= 60.0)) {
            final double fallbackSeconds = fallback.durationMillis() / 1000.0;
            warnFallback("Duration-Seconds", String.valueOf(durationSeconds), String.valueOf(fallbackSeconds), warn);
            seconds = fallbackSeconds;
        }

        return new DisintegrateSettings(points, cap, mult, Math.round(seconds * 1000.0));
    }

    private static void warnFallback(final String key, final String value, final String fallback, final Consumer<String> warn) {
        if (warn != null) {
            warn.accept("Invalid CosmicEnchants.Disintegrate." + key + " value '" + value + "'; using " + fallback + ".");
        }
    }
}
