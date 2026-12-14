package dev.strengthmodifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StrengthMigrationTest {

    @Test
    void seedsStrengthYmlFromLegacyConfigKey(@TempDir Path dir) throws IOException {
        Path strength = dir.resolve("strength.yml");
        Path config = dir.resolve("config.yml");
        Files.writeString(config, """
                CosmicEnchants:
                  DamageModifiers:
                    Incoming-Reduction-Cap-PP: 80.0
                    Strength-Damage-Per-Level: 2.0
                """);
        List<String> info = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        StrengthMigration.run(strength, config, info::add, warnings::add);

        assertTrue(Files.isRegularFile(strength));
        assertEquals(2.0, load(strength).getDouble("strength-damage-per-level"), 1e-9);
        assertEquals(1, info.size());
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void freshInstallWithoutLegacyKeyLeavesStrengthYmlAbsent(@TempDir Path dir) throws IOException {
        Path strength = dir.resolve("strength.yml");
        Path config = dir.resolve("config.yml");
        Files.writeString(config, """
                CosmicEnchants:
                  DamageModifiers:
                    Incoming-Reduction-Cap-PP: 80.0
                """);
        List<String> warnings = new ArrayList<>();

        StrengthMigration.run(strength, config, null, warnings::add);

        assertFalse(Files.exists(strength));
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void existingStrengthYmlWinsAndWarnsAboutIgnoredLegacyKey(@TempDir Path dir) throws IOException {
        Path strength = dir.resolve("strength.yml");
        Path config = dir.resolve("config.yml");
        Files.writeString(strength, "strength-damage-per-level: 1.5\n");
        Files.writeString(config, """
                CosmicEnchants:
                  DamageModifiers:
                    Strength-Damage-Per-Level: 3.0
                """);
        List<String> warnings = new ArrayList<>();

        StrengthMigration.run(strength, config, null, warnings::add);

        assertEquals(1.5, load(strength).getDouble("strength-damage-per-level"), 1e-9);
        assertEquals(1, warnings.size());
        assertTrue(warnings.getFirst().contains(StrengthMigration.LEGACY_KEY), warnings.getFirst());
        assertTrue(warnings.getFirst().contains("ignored"), warnings.getFirst());
    }

    @Test
    void invalidLegacyValueSeedsFallbackDefaultWithWarning(@TempDir Path dir) throws IOException {
        Path strength = dir.resolve("strength.yml");
        Path config = dir.resolve("config.yml");
        Files.writeString(config, """
                CosmicEnchants:
                  DamageModifiers:
                    Strength-Damage-Per-Level: 4.0
                """);
        List<String> warnings = new ArrayList<>();

        StrengthMigration.run(strength, config, null, warnings::add);

        assertTrue(Files.isRegularFile(strength));
        assertEquals(1.0, load(strength).getDouble("strength-damage-per-level"), 1e-9);
        assertEquals(1, warnings.size());
        assertTrue(warnings.getFirst().contains("strength-damage-per-level"), warnings.getFirst());
    }

    private static YamlConfiguration load(Path file) {
        return YamlConfiguration.loadConfiguration(file.toFile());
    }
}
