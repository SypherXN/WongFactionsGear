package dev.durabilitymodifier;

import java.util.function.Consumer;

/** Pure parsing helpers for numeric config values with finite-number validation. */
public final class ConfigParsers {

    private ConfigParsers() {
    }

    public static double parseFiniteDouble(Object raw, double defaultValue, String keyPath, Consumer<String> onInvalid) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Number n) {
            double value = n.doubleValue();
            if (Double.isFinite(value)) {
                return value;
            }
        }
        if (onInvalid != null) {
            onInvalid.accept("Invalid numeric value for '" + keyPath + "' (" + raw + "); using default " + defaultValue + ".");
        }
        return defaultValue;
    }

    public static Double parseRequiredFiniteDouble(Object raw, String keyPath, Consumer<String> onInvalid) {
        if (raw instanceof Number n) {
            double value = n.doubleValue();
            if (Double.isFinite(value)) {
                return value;
            }
        }
        if (onInvalid != null) {
            onInvalid.accept("Invalid or missing numeric value for '" + keyPath + "' (" + raw + "); skipping rule.");
        }
        return null;
    }

    private static Integer toExactInt(Object raw) {
        if (!(raw instanceof Number n)) {
            return null;
        }
        double value = n.doubleValue();
        if (Double.isFinite(value)
                && value == Math.rint(value)
                && value >= Integer.MIN_VALUE
                && value <= Integer.MAX_VALUE) {
            return (int) value;
        }
        return null;
    }

    public static int parseFiniteInt(Object raw, int defaultValue, String keyPath, Consumer<String> onInvalid) {
        if (raw == null) {
            return defaultValue;
        }
        Integer parsed = toExactInt(raw);
        if (parsed != null) {
            return parsed;
        }
        if (onInvalid != null) {
            onInvalid.accept("Invalid integer value for '" + keyPath + "' (" + raw + "); using default " + defaultValue + ".");
        }
        return defaultValue;
    }

    public static Integer parseOptionalFiniteInt(Object raw, String keyPath, Consumer<String> onInvalid) {
        if (raw == null) {
            return null;
        }
        Integer parsed = toExactInt(raw);
        if (parsed != null) {
            return parsed;
        }
        if (onInvalid != null) {
            onInvalid.accept("Invalid integer value for '" + keyPath + "' (" + raw + "); ignoring.");
        }
        return null;
    }

    public static Integer parseRequiredFiniteInt(Object raw, String keyPath, Consumer<String> onInvalid) {
        Integer parsed = toExactInt(raw);
        if (parsed != null) {
            return parsed;
        }
        if (onInvalid != null) {
            onInvalid.accept("Invalid integer value for '" + keyPath + "' (" + raw + "); skipping rule.");
        }
        return null;
    }

    public static String parseNonBlankString(Object raw, String keyPath, Consumer<String> onInvalid) {
        if (raw instanceof String s && !s.isBlank()) {
            return s;
        }
        if (onInvalid != null) {
            onInvalid.accept("Invalid string value for '" + keyPath + "' (" + raw + "); skipping rule.");
        }
        return null;
    }

    public static double parseSkipChance(Object raw, double defaultValue, String keyPath, Consumer<String> onInvalid) {
        double value = parseFiniteDouble(raw, defaultValue, keyPath, onInvalid);
        return Math.min(1.0, Math.max(0.0, value));
    }
}
