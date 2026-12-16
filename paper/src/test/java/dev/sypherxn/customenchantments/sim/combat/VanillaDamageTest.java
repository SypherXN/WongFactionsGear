package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VanillaDamageTest {

    private static final double EPSILON = 1e-9;

    @Test
    void strengthUsesSakuraThenTheActualPluginTrim() {
        for (int level = 1; level <= 3; level++) {
            for (final double perLevel : new double[]{0.0, 1.0, 3.0}) {
                final double sakuraDamage = 8.0 * (1.0 + 0.65 * level) * 1.5 + 3.0;
                assertEquals(StrengthDamage.strengthDamage(sakuraDamage, level, perLevel),
                        VanillaDamage.melee(8.0, 5, true, level, perLevel));
            }
        }
        assertEquals(8.0 * (1.0 + 0.65 * 2) - 4.0, VanillaDamage.melee(8.0, 0, false, 2, 1.0));
        assertEquals(0.0, VanillaDamage.melee(1.0, 0, false, 2, 1.0));
        assertEquals(15.0, VanillaDamage.melee(8.0, 5, true, 0, 0.0));
        assertEquals(8.0, VanillaDamage.melee(8.0, -1, false, -1, 0.0));
        assertEquals(6.0, VanillaDamage.arrow(6.0, 0));
        assertEquals(9.0, VanillaDamage.arrow(6.0, 1));
        assertEquals(15.0, VanillaDamage.arrow(6.0, 5));
    }

    @Test
    void armorAndProtectionCapsAndToughnessFollowTheVanillaCurve() {
        assertEquals(0.5748, VanillaDamage.mitigate(14.37, 24, 16, 20, 0, false, 0, 0).healthLoss(), EPSILON);
        assertEquals(2.0, VanillaMitigation.apply(10, 30, 0, 0, 0, 0).healthLoss(), EPSILON);
        assertEquals(84.0, VanillaMitigation.apply(100, 20, 0, 0, 0, 0).healthLoss(), EPSILON);
        assertEquals(15.2, VanillaMitigation.apply(20, 16, 0, 0, 0, 0).healthLoss(), EPSILON);
        assertEquals(11.2, VanillaMitigation.apply(20, 16, 8, 0, 0, 0).healthLoss(), EPSILON);
        assertEquals(8.4, VanillaDamage.mitigate(10, 0, 0, 4, 6, false, 0, 0).healthLoss(), EPSILON);
        assertEquals(3.6, VanillaDamage.mitigate(10, 0, 0, 4, 6, true, 0, 0).healthLoss(), EPSILON);
        assertEquals(2.0, VanillaDamage.mitigate(10, 0, 0, 4, 100, true, 0, 0).healthLoss(), EPSILON);
    }

    @Test
    void resistanceReducesTheHitBeforeItSpendsAbsorption() {
        final var hit = VanillaMitigation.apply(10, 0, 0, 0, 2, 1.25);
        assertEquals(1.25, hit.absorbed());
        assertEquals(4.75, hit.healthLoss());
        assertEquals(new VanillaMitigation.Result(6.0, 0.0), VanillaMitigation.apply(10, 0, 0, 0, 2, 10));
        assertEquals(new VanillaMitigation.Result(0.0, 0.0), VanillaMitigation.apply(10, 0, 0, 0, 7, 10));
    }

    @Test
    void invalidDamageAndDefenseDoNotProduceNonFiniteHpLoss() {
        for (final double invalid : new double[]{0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(0.0, VanillaDamage.melee(invalid, 5, true, 2, 1.0));
            assertEquals(0.0, VanillaDamage.arrow(invalid, 5));
            assertEquals(new VanillaMitigation.Result(0.0, 0.0), VanillaMitigation.apply(invalid, 1, 0, 1, 1, 1));
            assertEquals(10.0, VanillaMitigation.apply(10, invalid, invalid, invalid, -1, invalid).healthLoss());
        }
    }
}
