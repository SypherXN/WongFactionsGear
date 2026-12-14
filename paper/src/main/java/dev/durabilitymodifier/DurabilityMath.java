package dev.durabilitymodifier;

/**
 * Pure compute-order math, deliberately free of any Bukkit types so it can be
 * unit tested without a server.
 */
public final class DurabilityMath {

    private DurabilityMath() {
    }

    /**
     * Applies the configured compute order:
     * <ol>
     *     <li>start from the event's damage</li>
     *     <li>per-hit cap (negative disables it; zero prevents wear)</li>
     *     <li>global multiplier</li>
     *     <li>item multiplier (PDC and config rules already multiplied together)</li>
     *     <li>floor</li>
     *     <li>the cap again, as a hard ceiling, so multipliers above 1 cannot exceed it</li>
     * </ol>
     * Rounding happens separately in {@link #probabilisticRound(double, double)}.
     */
    public static double scale(double incoming, int cap, double globalMultiplier, double itemMultiplier, double floor) {
        if (incoming <= 0) {
            return 0;
        }
        double result = incoming;
        if (cap >= 0) {
            result = Math.min(result, cap);
        }
        result *= Math.max(0, globalMultiplier);
        result *= Math.max(0, itemMultiplier);
        result = Math.max(result, Math.max(0, floor));
        if (cap >= 0) {
            // Re-apply the cap as a hard ceiling: a multiplier above 1 must not
            // be able to exceed max-loss-per-hit.
            result = Math.min(result, cap);
        }
        return result;
    }

    /**
     * Applies a vulnerability cap bonus. A non-positive cap ({@code <= 0}) is
     * never raised, preserving disabled caps ({@code < 0}) and no-wear
     * rules/tags ({@code == 0}).
     */
    public static int applyCapBonus(int cap, int capBonus) {
        if (cap <= 0 || capBonus <= 0) {
            return cap;
        }
        return (int) Math.min(Integer.MAX_VALUE, (long) cap + capBonus);
    }

    static int smallestCap(int current, Integer candidate) {
        if (candidate == null || candidate < 0) {
            return current < 0 ? -1 : current;
        }
        return current < 0 ? candidate : Math.min(current, candidate);
    }

    /**
     * Probabilistic rounding: 0.25 becomes 1 with a 25% chance and 0 otherwise.
     *
     * @param value the scaled damage
     * @param roll  a random value in {@code [0, 1)}
     */
    public static int probabilisticRound(double value, double roll) {
        if (value <= 0) {
            return 0;
        }
        double whole = Math.floor(value);
        double fraction = value - whole;
        // Cast after rounding so oversized results saturate instead of wrapping.
        return (int) (whole + (roll < fraction ? 1 : 0));
    }
}
