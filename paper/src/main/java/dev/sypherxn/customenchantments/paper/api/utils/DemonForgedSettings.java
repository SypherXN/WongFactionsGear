package dev.sypherxn.customenchantments.paper.api.utils;

/**
 * DemonForged: axe enchant with the existing chance system (10% + 5% per level).
 * A proc inflicts a timed DurabilityModifier vulnerability debuff on a player
 * victim with tier {@code clamp(floor(preArmorDamage / damagePerPoint), 1, capPerPiece)},
 * scaling their armor durability multiplier up to 2.0x by default and raising
 * their max-loss-per-hit cap.
 */
public record DemonForgedSettings(double damagePerPoint, int capPerPiece, double multiplierPerTier, long durationMillis) {

    public static final int MAX_LEVEL = 4;

    public static final double MAX_DAMAGE_PER_POINT = 100.0;

    public static final int MAX_CAP_PER_PIECE = 20;

    public static final double MAX_MULTIPLIER_PER_TIER = 10.0;

    public static final long MIN_DURATION_MILLIS = 100L;

    public static final long MAX_DURATION_MILLIS = 60_000L;

    public static final DemonForgedSettings DEFAULTS = new DemonForgedSettings(4.0, 4, 0.25, 4_000L);

    public DemonForgedSettings {
        damagePerPoint = TuningConfig.BowValues.checkedNumber(damagePerPoint, 0.01, MAX_DAMAGE_PER_POINT);
        capPerPiece = (int) TuningConfig.BowValues.checkedNumber(capPerPiece, 1.0, MAX_CAP_PER_PIECE);
        multiplierPerTier = TuningConfig.BowValues.checkedNumber(multiplierPerTier, 0.0, MAX_MULTIPLIER_PER_TIER);
        durationMillis = (long) TuningConfig.BowValues.checkedNumber(durationMillis, MIN_DURATION_MILLIS, MAX_DURATION_MILLIS);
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

    public double durationSeconds() {
        return this.durationMillis / 1000.0;
    }
}
