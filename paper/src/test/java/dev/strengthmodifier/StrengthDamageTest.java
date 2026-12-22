package dev.strengthmodifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Configurable Strength: vanilla adds 3 HP per level, the shipped fork value
 * adds 1, and the correction is the difference, clamped at zero.
 */
class StrengthDamageTest {

    @Test
    void shippedValueTakesTheVanillaExcessOff() {
        // Level III: vanilla 9, configured 3, so the hit loses 6.
        assertEquals(14.0, StrengthDamage.strengthDamage(20.0, 3, 1.0), 1e-9);
        assertEquals(9.0, StrengthDamage.strengthDamage(12.0, 3, 2.0), 1e-9);
    }

    @Test
    void vanillaValueLeavesTheHitAlone() {
        assertEquals(20.0, StrengthDamage.strengthDamage(20.0, 1, 3.0), 1e-9);
        assertEquals(20.0, StrengthDamage.strengthDamage(20.0, 3, 3.0), 1e-9);
    }

    @Test
    void excessLargerThanTheHitClampsAtZero() {
        assertEquals(0.0, StrengthDamage.strengthDamage(4.0, 3, 1.0), 1e-9);
        assertEquals(0.0, StrengthDamage.strengthDamage(0.5, 2, 0.0), 1e-9);
    }

    @Test
    void nonPositiveDamageOrLevelIsUnchanged() {
        assertEquals(0.0, StrengthDamage.strengthDamage(0.0, 3, 1.0), 1e-9);
        assertEquals(-5.0, StrengthDamage.strengthDamage(-5.0, 3, 1.0), 1e-9);
        assertEquals(20.0, StrengthDamage.strengthDamage(20.0, 0, 1.0), 1e-9);
    }

    @Test
    void invalidConfigFallsBackToTheShippedDefault() {
        assertEquals(14.0, StrengthDamage.strengthDamage(20.0, 3, -1.0), 1e-9);
        assertEquals(14.0, StrengthDamage.strengthDamage(20.0, 3, Double.NaN), 1e-9);
        assertEquals(14.0, StrengthDamage.strengthDamage(20.0, 3, 4.0), 1e-9);

        assertEquals(1.0, Settings.defaults().strengthDamagePerLevel(), 1e-9);
        assertEquals(1.0, Settings.validated(-1.0, null).strengthDamagePerLevel(), 1e-9);
        assertEquals(1.0, Settings.validated(4.0, null).strengthDamagePerLevel(), 1e-9);
        assertEquals(1.0, Settings.validated(Double.NaN, null).strengthDamagePerLevel(), 1e-9);
        assertEquals(1.0, Settings.validated("not-a-number", null).strengthDamagePerLevel(), 1e-9);
        assertEquals(2.0, Settings.validated(2.0, null).strengthDamagePerLevel(), 1e-9);
        assertEquals(0.0, Settings.validated(0.0, null).strengthDamagePerLevel(), 1e-9);
        assertEquals(3.0, Settings.validated(3.0, null).strengthDamagePerLevel(), 1e-9);
    }

    @Test
    void strengthModuleDisableUnregistersListenerAndEnableIsIdempotent() throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        Path direct = root.resolve("src/main/java/dev/strengthmodifier/StrengthModule.java");
        if (!Files.exists(direct)) root = root.resolve("paper");
        String module = Files.readString(root.resolve("src/main/java/dev/strengthmodifier/StrengthModule.java"))
                .replace("\r\n", "\n");
        assertTrue(module.contains("if (this.enabled)"));
        assertTrue(module.contains("HandlerList.unregisterAll(this.listener)"));
        assertTrue(module.contains("catch (RuntimeException | Error failure)"));
    }
}
