package dev.gearsets.logic;

import org.bukkit.Material;

/**
 * Percentage maths for set combat effects. Pure so the rounding and clamping rules are testable.
 */
public final class DamageMath {

    private DamageMath() {
    }

    public static double dealtMultiplier(double percent) {
        return 1.0 + percent / 100.0;
    }

    public static double takenMultiplier(double percent) {
        return Math.max(0.0, 1.0 - percent / 100.0);
    }

    /** Scales a victim's incoming damage-reduction percentage down by an attacker's ignore-reduction percentage. */
    public static double effectiveTaken(double takenPercent, double ignoreReductionPercent) {
        if (ignoreReductionPercent <= 0.0 || Double.isNaN(ignoreReductionPercent)) {
            return takenPercent;
        }
        return takenPercent * Math.max(0.0, 1.0 - Math.min(ignoreReductionPercent, 100.0) / 100.0);
    }

    public static double adjust(double baseDamage, double damageDealtPercent, double damageTakenPercent) {
        return Math.max(0.0, baseDamage * dealtMultiplier(damageDealtPercent) * takenMultiplier(damageTakenPercent));
    }

    public static double knockbackMultiplier(double percent) {
        return Math.max(0.0, 1.0 - percent / 100.0);
    }

    /**
     * The bow bonus applies only to arrows whose recorded firing weapon is a plain bow. Crossbows,
     * tridents, dispenser shots and arrows with no recorded weapon are excluded.
     */
    public static boolean bowBonusApplies(Material weapon) {
        return weapon == Material.BOW;
    }
}
