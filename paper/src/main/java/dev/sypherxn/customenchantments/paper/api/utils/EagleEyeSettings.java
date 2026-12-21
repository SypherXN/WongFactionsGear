package dev.sypherxn.customenchantments.paper.api.utils;

public record EagleEyeSettings(double bandWidthBlocks, double multiplierPerTier, long durationMillis) {

    public static final EagleEyeSettings DEFAULTS = new EagleEyeSettings(15.0, 0.5, 6_000L);

    public EagleEyeSettings {
        bandWidthBlocks = TuningConfig.BowValues.checkedNumber(bandWidthBlocks, 0.01, 1_000.0);
        multiplierPerTier = TuningConfig.BowValues.checkedNumber(multiplierPerTier, 0.0, 10.0);
        durationMillis = (long) TuningConfig.BowValues.checkedNumber(durationMillis, 100.0, 60_000.0);
    }

    public int wearPoints(final double distance) {
        if (distance < this.bandWidthBlocks) return 1;
        if (distance < 2 * this.bandWidthBlocks) return 2;
        if (distance < 3 * this.bandWidthBlocks) return 3;

        return 4;
    }

    public double multiplierFactor(final int tier) {
        return VulnerabilityMath.multiplier(tier, this.multiplierPerTier);
    }
}
