package dev.strengthmodifier;

import java.util.function.Consumer;

/** Immutable snapshot of strength.yml, replaced wholesale on reload. */
public record Settings(double strengthDamagePerLevel) {

    public static final double DEFAULT_STRENGTH_DAMAGE_PER_LEVEL = 1.0;
    public static final double MIN_STRENGTH_DAMAGE_PER_LEVEL = 0.0;
    public static final double MAX_STRENGTH_DAMAGE_PER_LEVEL = 3.0;

    public static Settings defaults() {
        return new Settings(DEFAULT_STRENGTH_DAMAGE_PER_LEVEL);
    }

    public static Settings validated(final Object raw, final Consumer<String> warn) {
        if (raw == null) {
            return defaults();
        }

        final double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else {
            try {
                value = Double.parseDouble(raw.toString().trim());
            } catch (NumberFormatException ex) {
                return invalid(raw, warn);
            }
        }

        if (!Double.isFinite(value)
                || value < MIN_STRENGTH_DAMAGE_PER_LEVEL
                || value > MAX_STRENGTH_DAMAGE_PER_LEVEL) {
            return invalid(raw, warn);
        }

        return new Settings(value);
    }

    private static Settings invalid(final Object raw, final Consumer<String> warn) {
        if (warn != null) {
            warn.accept("Invalid strength-damage-per-level value '" + raw + "'; using "
                    + DEFAULT_STRENGTH_DAMAGE_PER_LEVEL + ".");
        }
        return defaults();
    }
}
