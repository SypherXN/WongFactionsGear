package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sword Lifesteal: a share of the health damage a landed hit actually dealt. Vampire stays flat. */
class LifestealLogicTest {

    private static final double EPS = 1e-9;
    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void defaultsAreTwentyToSixtyPercent() {
        assertEquals(List.of(0.20, 0.30, 0.40, 0.50, 0.60), LifestealSettings.DEFAULTS.damageShare());
    }

    @Test
    void healsTheLevelShareOfDamageDealt() {
        final var settings = LifestealSettings.DEFAULTS;
        final double[] shares = {0.20, 0.30, 0.40, 0.50, 0.60};
        for (int level = 1; level <= 5; level++) {
            assertEquals(5.0 + shares[level - 1] * 10.0, settings.healedHealth(level, 5.0, 20.0, 10.0), EPS);
        }
    }

    @Test
    void neverExceedsMaxHealth() {
        assertEquals(20.0, LifestealLogicTest.settings().healedHealth(5, 19.0, 20.0, 10.0), EPS);
        assertEquals(20.0, LifestealSettings.DEFAULTS.healedHealth(1, 20.0, 20.0, 10.0), EPS);
    }

    @Test
    void zeroNegativeAndNonFiniteDamageHealNothing() {
        for (final double damage : new double[]{0.0, -3.0, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(12.0, LifestealSettings.DEFAULTS.healedHealth(5, 12.0, 20.0, damage), EPS);
        }
    }

    @Test
    void deadWielderGetsNothing() {
        assertEquals(0.0, LifestealSettings.DEFAULTS.healedHealth(5, 0.0, 20.0, 10.0), EPS);
    }

    @Test
    void levelsOutsideTheTableClampAndBadTablesAreRejected() {
        assertEquals(0.60, LifestealSettings.DEFAULTS.share(9), EPS);
        assertEquals(0.20, LifestealSettings.DEFAULTS.share(0), EPS);
        assertThrows(IllegalArgumentException.class, () -> new LifestealSettings(List.of(0.2, 0.3)));
        assertThrows(IllegalArgumentException.class,
                () -> new LifestealSettings(List.of(0.2, 0.3, 0.4, 0.5, 1.5)));
    }

    @Test
    void vampireStaysAFlatDelayedHeal() {
        assertEquals(List.of(1.0, 2.0, 3.0), VampireSettings.DEFAULTS.healHp());
        assertEquals(60L, VampireSettings.DEFAULTS.delayTicks());
    }

    @Test
    void yamlShipsTheSameTuningChanceAndMaxLevel() throws IOException {
        final Map<?, ?> all = new Yaml().load(read("src/main/resources/Enchantments.yml"));
        final Map<?, ?> lifesteal = (Map<?, ?>) ((Map<?, ?>) all.get("Enchantments")).get("Lifesteal");
        assertEquals(Map.of("Damage-Share", LifestealSettings.DEFAULTS.damageShare()), lifesteal.get("Tuning"));
        assertEquals(5, lifesteal.get("MaxPower"));
        assertEquals(Map.of("Base", 15, "Increase", 5), lifesteal.get("Chance-System"));
        assertEquals("Lifesteal", TuningConfig.sectionKeys().get("Lifesteal"));
    }

    @Test
    void paperHealsAtMonitorFromFinalDamageAfterFeignAndUndying() throws IOException {
        final String plugin = read(JAVA + "CustomEnchantments.java");
        final String sword = read(JAVA + "enchantments/SwordEnchantments.java");

        final int undying = plugin.indexOf("this.armorEnchantments.onUndying(hit)");
        final int lifesteal = plugin.indexOf("sword.onLifestealResolved(hit)");
        assertTrue(undying >= 0 && lifesteal > undying, "Lifesteal resolves after Undying");
        assertTrue(plugin.contains("sword.onLifestealResolved(hit);\n        }, this, false);"),
                "delivered on cancelled hits so the pending proc is consumed");

        assertTrue(sword.contains("this.pendingLifesteal.put(event"), "HIGHEST only stages the proc");
        assertTrue(!sword.contains("Optional.ofNullable(damager.getAttribute(Attribute.MAX_HEALTH))"),
                "no immediate heal remains at HIGHEST");
        final String resolved = sword.substring(sword.indexOf("public void onLifestealResolved("));
        assertTrue(resolved.contains("event.getFinalDamage()"));
        assertTrue(resolved.contains("Math.min(finalDamage, victim.getHealth())"));
        assertTrue(resolved.contains("TuningConfig.lifesteal().healedHealth("));
        assertTrue(resolved.contains("BlightState.reduced(attacker"));
    }

    private static LifestealSettings settings() {
        return LifestealSettings.DEFAULTS;
    }

    private static String read(final String path) throws IOException {
        final Path direct = Path.of(path);
        return Files.readString(Files.exists(direct) ? direct : Path.of("paper").resolve(path)).replace("\r\n", "\n");
    }
}
