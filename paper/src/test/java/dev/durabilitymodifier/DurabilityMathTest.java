package dev.durabilitymodifier;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DurabilityMathTest {

    private static final double DELTA = 1e-9;

    @Test
    void capIsAppliedBeforeTheMultipliers() {
        // 100 damage capped to 2 first, then halved -> 1.0.
        // Multiplying first would give 50 and then cap to 2, which is a different plugin.
        assertEquals(1.0, DurabilityMath.scale(100, 2, 0.5, 1.0, 0), DELTA);
    }

    @Test
    void multipliersStackMultiplicatively() {
        assertEquals(0.25, DurabilityMath.scale(1, 1, 0.5, 0.5, 0), DELTA);
    }

    @Test
    void zeroCapPreventsWearAndNegativeCapDisablesIt() {
        assertEquals(0, DurabilityMath.scale(5, 0, 0.5, 1.0, 3), DELTA);
        assertEquals(2.5, DurabilityMath.scale(5, -1, 0.5, 1.0, 0), DELTA);
        assertEquals(2.5, DurabilityMath.scale(5, -2, 0.5, 1.0, 0), DELTA);
    }

    @Test
    void smallestEnabledCapWinsAcrossSources() {
        int cap = DurabilityMath.smallestCap(-1, 5); // global
        cap = DurabilityMath.smallestCap(cap, 3); // PDC
        cap = DurabilityMath.smallestCap(cap, -1); // disabled rule
        cap = DurabilityMath.smallestCap(cap, 4); // matching rule
        assertEquals(3, cap);
        cap = DurabilityMath.smallestCap(cap, 0); // another matching rule
        assertEquals(0, cap);
        assertEquals(0, DurabilityMath.probabilisticRound(DurabilityMath.scale(8, cap, 1, 1, 2), 0));
        assertEquals(2, DurabilityMath.smallestCap(2, 5));
        assertEquals(2, DurabilityMath.smallestCap(-1, 2));
        assertEquals(-1, DurabilityMath.smallestCap(-2, null));
        assertEquals(-1, DurabilityMath.smallestCap(-1, -2));
    }

    @Test
    void floorIsAppliedAfterTheMultipliers() {
        assertEquals(0.25, DurabilityMath.scale(1, 1, 0.0, 1.0, 0.25), DELTA);
        // A floor must not raise a larger result.
        assertEquals(1.0, DurabilityMath.scale(1, 1, 1.0, 1.0, 0.25), DELTA);
    }

    @Test
    void capIsAHardCeilingAfterTheMultipliers() {
        // multiplier above 1 must not push the result past the cap
        assertEquals(1.0, DurabilityMath.scale(1, 1, 2.0, 1.0, 0), DELTA);
        assertEquals(1.0, DurabilityMath.scale(4, 1, 0.5, 4.0, 0), DELTA);
        // a floor above the cap is also overruled by the cap
        assertEquals(1.0, DurabilityMath.scale(1, 1, 1.0, 1.0, 5.0), DELTA);
    }

    @Test
    void negativeAndZeroDamageScaleToZero() {
        assertEquals(0, DurabilityMath.scale(0, 1, 0.5, 1.0, 1.0), DELTA);
        assertEquals(0, DurabilityMath.scale(-5, 1, 0.5, 1.0, 0), DELTA);
    }

    @Test
    void probabilisticRoundingUsesTheFractionAsAChance() {
        assertEquals(1, DurabilityMath.probabilisticRound(0.25, 0.24));
        assertEquals(0, DurabilityMath.probabilisticRound(0.25, 0.25));
        assertEquals(0, DurabilityMath.probabilisticRound(0.25, 0.99));
    }

    @Test
    void wholeAndZeroValuesRoundSafely() {
        assertEquals(3, DurabilityMath.probabilisticRound(3.0, 0.99));
        assertEquals(0, DurabilityMath.probabilisticRound(0, 0.0));
        assertEquals(0, DurabilityMath.probabilisticRound(-1, 0.0));
        assertEquals(Integer.MAX_VALUE, DurabilityMath.probabilisticRound(Integer.MAX_VALUE + 0.5, 0.0));
    }

    @Test
    void defaultConfigHasNoCapAndScalesAnEightDamageHitTo1Point2() {
        Settings defaults = Settings.defaults();
        double scaled = DurabilityMath.scale(8, defaults.maxLossPerHit(), defaults.multiplier(), 1.0, defaults.floor());
        assertEquals(1.2, scaled, DELTA);
        assertEquals(2, DurabilityMath.probabilisticRound(scaled, 0.0));
        assertEquals(1, DurabilityMath.probabilisticRound(scaled, 0.99));
        assertEquals(1.0, DurabilityMath.scale(4, defaults.maxLossPerHit(), defaults.multiplier(), 1.0, defaults.floor()), DELTA);
    }

    @Test
    void applyCapBonusRaisesPositiveCapAndSaturates() {
        assertEquals(2, DurabilityMath.applyCapBonus(1, 1));
        assertEquals(5, DurabilityMath.applyCapBonus(1, 4));
        assertEquals(3, DurabilityMath.applyCapBonus(3, 0));
        assertEquals(3, DurabilityMath.applyCapBonus(3, -2));
        assertEquals(Integer.MAX_VALUE, DurabilityMath.applyCapBonus(Integer.MAX_VALUE - 2, 10));
    }

    @Test
    void applyCapBonusNeverBypassesZeroOrNegativeCap() {
        assertEquals(0, DurabilityMath.applyCapBonus(0, 4));
        assertEquals(-1, DurabilityMath.applyCapBonus(-1, 4));
        assertEquals(-5, DurabilityMath.applyCapBonus(-5, 4));
    }

    @Test
    void scaleWithVulnerabilityIncreasesEffectiveDamageAndCapUnlessCapIsZero() {
        int cap = DurabilityMath.applyCapBonus(1, 1);
        double effectiveGlobal = 0.5 * 2.0;
        assertEquals(2.0, DurabilityMath.scale(8, cap, effectiveGlobal, 1.0, 0), DELTA);

        // max-loss: 0 must remain indestructible even under vulnerability
        int zeroCap = DurabilityMath.applyCapBonus(0, 4);
        assertEquals(0.0, DurabilityMath.scale(8, zeroCap, effectiveGlobal, 1.0, 0), DELTA);
    }
}
