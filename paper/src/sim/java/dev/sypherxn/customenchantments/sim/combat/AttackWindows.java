package dev.sypherxn.customenchantments.sim.combat;

import java.util.SplittableRandom;

/**
 * Per-duel choice of which side attacks at each shared attack window. Exactly one side attacks per
 * window, picked by a fresh 50/50 draw; one side may win at most {@code maxCombo} windows in a row,
 * after which the other side is forced. Created fresh for every duel, so nothing leaks between trials.
 */
final class AttackWindows {

    private final int maxCombo;
    private boolean lastLead;
    private int streak;

    AttackWindows(final int maxCombo) {
        if (maxCombo < 1) throw new IllegalArgumentException("maxCombo must be positive");
        this.maxCombo = maxCombo;
    }

    /** Returns true when the lead fighter attacks this window, false when the follower does. */
    boolean leadAttacks(final SplittableRandom random) {
        return leadAttacks(random::nextBoolean);
    }

    /** Same selection with an explicit coin, so tests can force a side. */
    boolean leadAttacks(final java.util.function.BooleanSupplier coin) {
        boolean lead = coin.getAsBoolean();
        if (streak >= maxCombo && lead == lastLead) lead = !lead;
        streak = streak > 0 && lead == lastLead ? streak + 1 : 1;
        lastLead = lead;
        return lead;
    }

    int streak() { return streak; }
}
