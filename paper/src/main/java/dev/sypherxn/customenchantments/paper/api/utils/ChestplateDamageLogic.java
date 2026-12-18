package dev.sypherxn.customenchantments.paper.api.utils;

/**
 * The pure decision chain for the chestplate saves, in the documented order:
 * Tenacity, Bulwark, Last Stand, Undying. The listener fires the use events
 * around each step; this record-only helper pins the arithmetic and the order
 * so the YAML numbers and the Totem interaction can be tested without a server.
 */
public final class ChestplateDamageLogic {

    private ChestplateDamageLogic() {}

    /**
     * @param damage      final damage after the chain
     * @param bulwark     whether Bulwark absorbed this hit
     * @param lastStand   whether Last Stand would trigger on the damage the chain left
     * @param undying     whether Undying saved the wearer from a lethal hit
     */
    public record Outcome(double damage, boolean bulwark, boolean lastStand, boolean undying) {

        /** Damage is lethal when it is at least the health left before the hit. */
        public boolean lethal(final double health) {
            return health - this.damage <= 0.0;
        }

        /**
         * Vanilla consumes a Totem of Undying only when the hit is still lethal
         * after every save. A successful Undying save therefore keeps the totem.
         */
        public boolean consumesTotem(final double health) {
            return lethal(health);
        }
    }

    /** A cooldown is ready when it has never run or the whole window has elapsed. */
    public static boolean ready(final Long last, final long now, final long cooldownMillis) {
        return last == null || now - last >= Math.max(0L, cooldownMillis);
    }

    /**
     * Runs the four decisions in order. Values are clamped defensively so an
     * out-of-range tuning record can never turn a reduction into a heal.
     */
    public static Outcome resolve(
            final double health,
            final double maxHealth,
            final double damage,
            final int tenacityLevel,
            final int bulwarkLevel,
            final int lastStandLevel,
            final int undyingLevel,
            final boolean bulwarkReady,
            final boolean lastStandReady,
            final boolean undyingReady,
            final ForkEnchantSettings.Tenacity tenacity,
            final ForkEnchantSettings.Bulwark bulwark,
            final ForkEnchantSettings.LastStand lastStand,
            final ForkEnchantSettings.Undying undying
    ) {
        double current = Math.max(0.0, damage);

        // 1. Tenacity: a flat cut below the configured health threshold.
        if (tenacityLevel > 0 && current > 0.0) {
            current *= 1.0 - clampFraction(tenacity.reduction(tenacityLevel, health, maxHealth));
        }

        // 2. Bulwark: the first hit after its cooldown is partly absorbed.
        boolean bulwarkTriggered = false;

        if (bulwarkLevel > 0 && bulwarkReady && current > 0.0) {
            final double absorb = clampFraction(bulwark.absorb(bulwarkLevel));

            if (absorb > 0.0) {
                current *= 1.0 - absorb;
                bulwarkTriggered = true;
            }
        }

        // 3. Last Stand: it reacts to the damage the earlier steps left.
        final boolean lastStandTriggered = lastStandLevel > 0 && lastStandReady
                && lastStand.triggers(health - current, maxHealth);

        // 4. Undying: only a hit that is still lethal after everything above.
        boolean undyingTriggered = false;

        if (undyingLevel > 0 && undyingReady && undying.saves(health, current)) {
            current = undying.damageAfterSave(health);
            undyingTriggered = true;
        }

        return new Outcome(Math.max(0.0, current), bulwarkTriggered, lastStandTriggered, undyingTriggered);
    }

    private static double clampFraction(final double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
