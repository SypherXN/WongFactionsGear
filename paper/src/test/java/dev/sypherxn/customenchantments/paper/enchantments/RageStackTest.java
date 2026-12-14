package dev.sypherxn.customenchantments.paper.enchantments;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rage's stack is hard-capped at the configured maximum (MaxRageLevel 4 gives
 * 4.0x). A level 6 Rage adds Rage-Increase per hit while its whole part reaches
 * the next level, then the cap holds it.
 */
class RageStackTest {

    private static final double INCREMENT = 0.1;
    private static final double MAX = 4.0;

    @Test
    void rageStackClimbsThenHoldsAtTheHardCap() {
        double multiplier = 1.0;
        int level = 1;

        final double[] expectedMultiplier = {1.6, 2.2, 2.8, 3.4, 4.0, 4.0};
        final int[] expectedLevel = {1, 2, 2, 3, 4, 4};

        for (int hit = 0; hit < expectedMultiplier.length; hit++) {
            multiplier = RageEnchantments.gainedRageMultiplier(multiplier, 6, INCREMENT, MAX);
            level = RageEnchantments.raisedRageLevel(multiplier, level);

            assertEquals(expectedMultiplier[hit], multiplier, 1.0e-9, "hit " + (hit + 1));
            assertEquals(expectedLevel[hit], level, "hit " + (hit + 1));
            assertTrue(multiplier <= MAX, "the stack never passes MaxRageLevel");
        }
    }

    @Test
    void levelRisesOnlyOnceTheWholePartReachesIt() {
        assertEquals(1, RageEnchantments.raisedRageLevel(1.99, 1), "1.99 does not reach level 2");
        assertEquals(2, RageEnchantments.raisedRageLevel(2.0, 1));
        assertEquals(1, RageEnchantments.raisedRageLevel(1.0, 1));
    }
}
