package dev.sypherxn.customenchantments.paper.api;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnchantConfigTest {
    @Test
    void warnsForMissingAndMalformedValuesWithEffectiveDefaults() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new java.io.StringReader(
                "Enchantments:\n  Present:\n    Enabled: false\n    MaxPower: 0\n  Partial:\n    Name: test\n  Bad:\n    Enabled: nope\n    MaxPower: nope\n"));
        YamlConfiguration defaults = YamlConfiguration.loadConfiguration(new java.io.StringReader(
                "Enchantments:\n  Partial:\n    Enabled: true\n    MaxPower: 7\n  Bad:\n    Enabled: true\n    MaxPower: 4\n"));
        config.setDefaults(defaults);
        List<String> warnings = new ArrayList<>();
        EnchantConfigDiagnostics.warn(config, Set.of("Present", "Partial", "Bad", "Absent"), warnings::add);
        assertEquals(5, warnings.size());
        assertTrue(warnings.stream().anyMatch(s -> s.contains("Enchantments.Absent") && s.contains("not be registered")));
        assertTrue(warnings.stream().anyMatch(s -> s.contains("Enchantments.Partial.Enabled") && s.contains("using true")));
        assertTrue(warnings.stream().anyMatch(s -> s.contains("Enchantments.Partial.MaxPower") && s.contains("using 7")));
        assertTrue(warnings.stream().anyMatch(s -> s.contains("Enchantments.Bad.Enabled") && s.contains("using true")));
        assertTrue(warnings.stream().anyMatch(s -> s.contains("Enchantments.Bad.MaxPower") && s.contains("using 4")));
    }

    @Test
    void cleanConfigAndMissingRoot() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new java.io.StringReader(
                "Enchantments:\n  Present:\n    Enabled: false\n    MaxPower: 0\n"));
        List<String> warnings = new ArrayList<>();
        EnchantConfigDiagnostics.warn(config, Set.of("Present"), warnings::add);
        assertTrue(warnings.isEmpty());
        EnchantConfigDiagnostics.warn(new YamlConfiguration(), Set.of("One", "Two"), warnings::add);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("Enchantments"));
    }
}
