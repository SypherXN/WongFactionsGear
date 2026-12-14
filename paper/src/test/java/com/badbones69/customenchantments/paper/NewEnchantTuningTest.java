package com.badbones69.customenchantments.paper;

import com.badbones69.customenchantments.paper.api.utils.ForkEnchantSettings;
import com.badbones69.customenchantments.paper.api.utils.TuningConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pure tuning maths behind Blight and Last Stand. The defaults are the
 * shipped Enchantments.yml values, which TuningConfigTest already proves match
 * the file.
 */
class NewEnchantTuningTest {

    private static final double EPS = 1.0e-9;

    @Test
    void blightScalesReductionAndWindowByLevel() {
        final ForkEnchantSettings.Blight blight = TuningConfig.fork().blight();

        assertEquals(0.25, blight.reduction(1), EPS);
        assertEquals(0.50, blight.reduction(3), EPS);
        assertEquals(60, blight.durationTicks(1));
        assertEquals(100, blight.durationTicks(3));
    }

    @Test
    void lastStandTriggersAtOrBelowTheCutOnly() {
        final ForkEnchantSettings.LastStand lastStand = TuningConfig.fork().lastStand();

        assertTrue(lastStand.triggers(4.0, 20.0));
        assertTrue(lastStand.triggers(1.0, 20.0));
        assertFalse(lastStand.triggers(4.5, 20.0));
        assertFalse(lastStand.triggers(0.0, 0.0));
        assertEquals(75000L, lastStand.cooldownMillis());
    }
}
