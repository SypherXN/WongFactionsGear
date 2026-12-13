package dev.gearsets.logic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PotionPulseTest {

    private static final int PULSE = 120;

    @Test
    void appliesWhenAbsentOrWeaker() {
        assertTrue(PotionPulse.shouldRefresh(false, 0, null, null, PULSE));
        assertTrue(PotionPulse.shouldRefresh(false, 1, 0, PULSE, PULSE));
    }

    @Test
    void neverOverwritesStrongerOrEqualExternalEffect() {
        assertFalse(PotionPulse.shouldRefresh(false, 0, 1, PULSE, PULSE));
        assertFalse(PotionPulse.shouldRefresh(false, 1, 1, PULSE, PULSE));
        assertFalse(PotionPulse.shouldRefresh(true, 1, 1, PULSE + 1, PULSE));
    }

    @Test
    void refreshesOwnPulseInsideItsWindow() {
        assertTrue(PotionPulse.shouldRefresh(true, 1, 1, 60, PULSE));
        assertTrue(PotionPulse.shouldRefresh(true, 1, 1, PULSE, PULSE));
    }

    @Test
    void ownedEffectOutsideWindowIsTreatedAsExternal() {
        assertFalse(PotionPulse.shouldRefresh(true, 1, 1, PULSE * 10, PULSE));
    }

    @Test
    void infiniteEqualEffectIsNeverOverwritten() {
        assertFalse(PotionPulse.shouldRefresh(true, 1, 1, -1, PULSE));
    }
}
