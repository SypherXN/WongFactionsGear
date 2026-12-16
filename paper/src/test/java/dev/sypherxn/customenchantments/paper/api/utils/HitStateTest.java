package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HitStateTest {

    @Test
    void foldsLanesAndKeepsBothLimitsOfTheSharedBudget() {
        final HitState hit = new HitState(13.0, 5.0, 10.0, 3.0);
        hit.addFlat(1.0);
        assertEquals(1.0, hit.addBonus(10.0)); // ceiling, not the remaining 2 HP
        hit.captureDoubleStrikeBase();
        hit.multiply(0.2232);
        hit.captureDoubleStrikeBase();
        assertEquals(1.0, hit.addBonus(10.0)); // remaining budget, not the lower running damage
        assertEquals(0.0, hit.addBonus(10.0));
        assertEquals(15.0, hit.doubleStrikeBase());
        assertEquals(4.348, hit.current(), 1e-9);
        assertEquals(4.35, hit.rounded(13.0));
        assertEquals(hit.current(), hit.rounded(hit.current()));
    }

    @Test
    void uncappedFoldKeepsLaneOrderAndIgnoresInvalidAdds() {
        final HitState hit = new HitState(10.0, 0.0);
        hit.multiply(2.0);
        hit.addFlat(5.0);
        assertEquals(10.0, hit.addBonus(10.0));
        hit.multiply(2.0);
        hit.addFlat(Double.POSITIVE_INFINITY);
        hit.addFlat(Double.NaN);
        assertEquals(0.0, hit.addBonus(Double.NEGATIVE_INFINITY));
        assertEquals(0.0, hit.addBonus(Double.NaN));
        assertEquals(70.0, hit.current());
        assertEquals(70.0, hit.doubleStrikeBase());
        hit.multiply(-1.0);
        hit.clampNonNegative();
        assertEquals(0.0, hit.current());
    }
}
