package dev.gearsets.logic;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DamageMathTest {

    private static final double EPSILON = 1.0e-9;

    @Test
    void noEffectsLeavesDamageUnchanged() {
        assertEquals(10.0, DamageMath.adjust(10.0, 0.0, 0.0), EPSILON);
    }

    @Test
    void damageDealtPercentIncreasesDamage() {
        assertEquals(125.0, DamageMath.adjust(100.0, 25.0, 0.0), EPSILON);
        assertEquals(115.0, DamageMath.adjust(100.0, 15.0, 0.0), EPSILON);
    }

    @Test
    void damageTakenPercentReducesDamage() {
        assertEquals(80.0, DamageMath.adjust(100.0, 0.0, 20.0), EPSILON);
        assertEquals(90.0, DamageMath.adjust(100.0, 0.0, 10.0), EPSILON);
    }

    @Test
    void attackerAndVictimSetsStackMultiplicatively() {
        assertEquals(99.0, DamageMath.adjust(100.0, 10.0, 10.0), EPSILON);
        assertEquals(100.0, DamageMath.adjust(100.0, 25.0, 20.0), EPSILON);
        assertEquals(9.9, DamageMath.adjust(10.0, 10.0, 10.0), EPSILON);
    }

    @Test
    void damageTakenCannotDropBelowZero() {
        assertEquals(0.0, DamageMath.adjust(100.0, 0.0, 100.0), EPSILON);
        assertEquals(0.0, DamageMath.adjust(100.0, 0.0, 150.0), EPSILON);
        assertEquals(0.0, DamageMath.takenMultiplier(250.0), EPSILON);
    }

    @Test
    void bowBonusOnlyAppliesToAnActualBowShot() {
        assertTrue(DamageMath.bowBonusApplies(Material.BOW));
        assertFalse(DamageMath.bowBonusApplies(Material.CROSSBOW));
        assertFalse(DamageMath.bowBonusApplies(Material.TRIDENT));
        assertFalse(DamageMath.bowBonusApplies(Material.AIR));
        assertFalse(DamageMath.bowBonusApplies(null));
    }

    @Test
    void rangerBowBonusAndDamageReductionCompose() {
        assertEquals(12.35, DamageMath.adjust(10.0, 30.0, 5.0), EPSILON);
    }

    @Test
    void knockbackReductionIsPercentageOfIncomingKnockback() {
        assertEquals(0.8, DamageMath.knockbackMultiplier(20.0), EPSILON);
        assertEquals(1.0, DamageMath.knockbackMultiplier(0.0), EPSILON);
        assertEquals(0.0, DamageMath.knockbackMultiplier(100.0), EPSILON);
        assertEquals(0.0, DamageMath.knockbackMultiplier(150.0), EPSILON);
    }

    @Test
    void effectiveTakenLeavesReductionUnchangedWhenIgnoreIsNonPositiveOrNaN() {
        assertEquals(20.0, DamageMath.effectiveTaken(20.0, 0.0), EPSILON);
        assertEquals(20.0, DamageMath.effectiveTaken(20.0, -25.0), EPSILON);
        assertEquals(20.0, DamageMath.effectiveTaken(20.0, Double.NaN), EPSILON);
    }

    @Test
    void effectiveTakenScalesReductionAndClampsIgnoreAtHundred() {
        assertEquals(15.0, DamageMath.effectiveTaken(20.0, 25.0), EPSILON);
        assertEquals(10.0, DamageMath.effectiveTaken(20.0, 50.0), EPSILON);
        assertEquals(0.0, DamageMath.effectiveTaken(20.0, 100.0), EPSILON);
        assertEquals(0.0, DamageMath.effectiveTaken(20.0, 150.0), EPSILON);
        assertEquals(0.0, DamageMath.effectiveTaken(0.0, 50.0), EPSILON);
    }

    @Test
    void effectiveTakenComposesWithTakenMultiplier() {
        double effective = DamageMath.effectiveTaken(20.0, 50.0);
        assertEquals(0.9, DamageMath.takenMultiplier(effective), EPSILON);
        assertEquals(90.0, DamageMath.adjust(100.0, 0.0, effective), EPSILON);
    }
}
