package dev.durabilitymodifier;

import java.util.List;

/** Immutable snapshot of durability.yml, replaced wholesale on reload. */
public record Settings(
        int maxLossPerHit,
        double multiplier,
        double floor,
        double skipChance,
        boolean skipElytra,
        boolean skipShields,
        List<Rule> rules
) {
    public static Settings defaults() {
        return new Settings(-1, 0.15, 1.0, 0.0, true, true, List.of());
    }
}
