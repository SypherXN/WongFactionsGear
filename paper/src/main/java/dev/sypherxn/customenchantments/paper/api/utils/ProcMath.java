package dev.sypherxn.customenchantments.paper.api.utils;

/** Pure proc check with an explicit roll; the plugin draws from [0, 99]. */
public final class ProcMath {

    public enum Rule { LEGACY, DEATHBRINGER, BLOODLUST, REKT }

    private ProcMath() {}

    public static Rule ruleFor(final String name) {
        return switch (name) {
            case "Deathbringer" -> Rule.DEATHBRINGER;
            case "Blood Lust" -> Rule.BLOODLUST;
            case "Rekt" -> Rule.REKT;
            case null, default -> Rule.LEGACY;
        };
    }

    public static boolean succeeds(final Rule rule, final int chance, final int chanceIncrease,
                                   final int level, final double multiplier, final int roll) {
        final int unscaled = chance + chanceIncrease * (level - 1);
        final int scaled = (int) (unscaled * multiplier);

        if (rule == Rule.DEATHBRINGER || rule == Rule.REKT) return exactChance(scaled, roll);
        if (rule == Rule.BLOODLUST && unscaled > 0 && scaled <= 0) return false;

        return scaled >= 100 || scaled <= 0 || roll <= scaled;
    }

    static boolean exactChance(final int chance, final int roll) {
        return roll >= 0 && roll < chance;
    }
}
