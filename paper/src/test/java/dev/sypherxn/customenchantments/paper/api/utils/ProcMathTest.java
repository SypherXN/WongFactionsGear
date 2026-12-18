package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static dev.sypherxn.customenchantments.paper.api.utils.ProcMath.Rule.BLOODLUST;
import static dev.sypherxn.customenchantments.paper.api.utils.ProcMath.Rule.DEATHBRINGER;
import static dev.sypherxn.customenchantments.paper.api.utils.ProcMath.Rule.LEGACY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcMathTest {

    @Test
    void rektHasExactlyTenFifteenAndTwentyWinningRolls() {
        assertEquals(10, successes(ProcMath.ruleFor("Rekt"), 10, 5, 1, 1.0));
        assertEquals(15, successes(ProcMath.ruleFor("Rekt"), 10, 5, 2, 1.0));
        assertEquals(20, successes(ProcMath.ruleFor("Rekt"), 10, 5, 3, 1.0));
        assertEquals(LEGACY, ProcMath.ruleFor(null));
    }

    @Test
    void preservesTheThreeThresholdRulesAcrossAllRolls() {
        // (3 + 2 * (3 - 1)) * 0.5 truncates to 3.
        assertEquals(3, successes(DEATHBRINGER, 3, 2, 3, 0.5));
        assertEquals(4, successes(LEGACY, 3, 2, 3, 0.5));
        assertEquals(4, successes(BLOODLUST, 3, 2, 3, 0.5));
        assertEquals(0, successes(DEATHBRINGER, 3, 2, 3, 0.1));
        assertEquals(100, successes(LEGACY, 3, 2, 3, 0.1));
        assertEquals(0, successes(BLOODLUST, 3, 2, 3, 0.1));
        assertEquals(100, successes(BLOODLUST, 0, 0, 1, 0.1));
        assertEquals(100, successes(DEATHBRINGER, 100, 0, 1, 1.0));
    }

    @Test
    void preservesExplicitRollEndpointsAndUnclampedLevels() {
        assertTrue(ProcMath.succeeds(LEGACY, 1, 0, 1, 1.0, 0));
        assertFalse(ProcMath.succeeds(LEGACY, 99, 0, 1, 1.0, 100));
        assertTrue(ProcMath.succeeds(LEGACY, 100, 0, 1, 1.0, 100));
        assertTrue(ProcMath.succeeds(LEGACY, 101, 0, 1, 1.0, 100));
        assertFalse(ProcMath.succeeds(DEATHBRINGER, 100, 0, 1, 1.0, 100));
        assertTrue(ProcMath.succeeds(DEATHBRINGER, 3, 2, 0, 1.0, 0));
        assertFalse(ProcMath.succeeds(DEATHBRINGER, 3, 2, 0, 1.0, 1));
        assertFalse(ProcMath.succeeds(DEATHBRINGER, 3, 2, -1, 1.0, 0));
        assertTrue(ProcMath.succeeds(LEGACY, 3, 2, -1, 1.0, 100));
    }

    private static long successes(final ProcMath.Rule rule, final int chance, final int increase,
                                  final int level, final double multiplier) {
        return IntStream.range(0, 100)
                .filter(roll -> ProcMath.succeeds(rule, chance, increase, level, multiplier, roll))
                .count();
    }
}
