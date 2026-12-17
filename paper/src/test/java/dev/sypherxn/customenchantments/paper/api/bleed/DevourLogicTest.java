package dev.sypherxn.customenchantments.paper.api.bleed;

import dev.sypherxn.customenchantments.paper.api.utils.DevourSettings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DevourLogicTest {

    @Test
    void bonusIsLevelPlusOneTimesBleedStacksPercent() {
        assertEquals(0.02, DevourSettings.bonusFraction(1, 1), 1.0e-9); // I vs 1 stack: 2%
        assertEquals(0.09, DevourSettings.bonusFraction(2, 3), 1.0e-9); // II vs 3 stacks: 9%
        assertEquals(0.15, DevourSettings.bonusFraction(4, 3), 1.0e-9); // IV vs 3 stacks: 15%
        assertEquals(0.25, DevourSettings.bonusFraction(4, 5), 1.0e-9); // IV vs 5 stacks: 25%
        assertEquals(12.5, DevourSettings.bonusDamage(10.0, 5, 4), 1.0e-9);
    }

    @Test
    void noBonusWithoutBleedStacks() {
        final BleedState state = new BleedState();

        assertEquals(0, stacks(state, 0));
        assertEquals(0.0, DevourSettings.bonusFraction(4, stacks(state, 0)), 1.0e-9);
        assertEquals(10.0, DevourSettings.bonusDamage(10.0, stacks(state, 0), 4), 1.0e-9);
    }

    @Test
    void bonusScalesWithLiveStacksAndEndsWhenBleedExpires() {
        final BleedState state = new BleedState();

        state.addStacks(1, 5, 20, 0);
        assertEquals(1, stacks(state, 19));
        assertEquals(0.05, DevourSettings.bonusFraction(4, stacks(state, 19)), 1.0e-9);

        state.addStacks(9, 5, 20, 19);
        assertEquals(5, stacks(state, 38));
        assertEquals(0.25, DevourSettings.bonusFraction(4, stacks(state, 38)), 1.0e-9);
        assertEquals(12.5, DevourSettings.bonusDamage(10.0, stacks(state, 38), 4), 1.0e-9);

        assertTrue(state.isExpired(39));
        assertEquals(0, stacks(state, 39));
        assertEquals(0.0, DevourSettings.bonusFraction(4, stacks(state, 39)), 1.0e-9);
        assertEquals(10.0, DevourSettings.bonusDamage(10.0, stacks(state, 39), 4), 1.0e-9);
    }

    /**
     * Mirrors what {@link BleedSystem#stacks} reports: an expired lease and
     * a victim without stacks both count as zero stacks.
     */
    private static int stacks(final BleedState state, final long ownerTick) {
        return state.isExpired(ownerTick) ? 0 : state.getStacks();
    }
}
