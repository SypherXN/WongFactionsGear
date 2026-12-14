package dev.strengthmodifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * One-time seed of strength.yml from the legacy CE config key
 * {@code CosmicEnchants.DamageModifiers.Strength-Damage-Per-Level}.
 */
public final class StrengthMigration {

    public static final String LEGACY_KEY = "CosmicEnchants.DamageModifiers.Strength-Damage-Per-Level";
    public static final String KEY = "strength-damage-per-level";

    private static final String HEADER = """
            # StrengthModifier configuration (migrated from config.yml)
            #
            # Damage per Strength level, in HP. Vanilla adds 3.0 HP per level;
            # 1.0 means Strength I/II/III add +1/+2/+3 HP instead of +3/+6/+9.
            # Values outside 0.0..3.0 (or non-numeric values) fall back to the shipped default 1.0.
            """;

    private StrengthMigration() {
    }

    public static void run(final Path strengthFile, final Path configFile,
                           final Consumer<String> info, final Consumer<String> warn) {
        if (!Files.isRegularFile(configFile)) {
            return;
        }

        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(configFile.toFile());
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException ex) {
            if (warn != null) {
                warn.accept("Failed to read legacy " + LEGACY_KEY + " from config.yml: " + ex.getMessage());
            }
            return;
        }
        if (!config.contains(LEGACY_KEY)) {
            return;
        }

        if (Files.exists(strengthFile)) {
            if (warn != null) {
                warn.accept("Legacy " + LEGACY_KEY + " in config.yml is ignored; strength.yml takes precedence.");
            }
            return;
        }

        Settings settings = Settings.validated(config.get(LEGACY_KEY), warn);
        try {
            Path parent = strengthFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(strengthFile,
                    HEADER + KEY + ": " + settings.strengthDamagePerLevel() + System.lineSeparator());
            if (info != null) {
                info.accept("Migrated " + LEGACY_KEY + " -> strength.yml (" + KEY + "="
                        + settings.strengthDamagePerLevel() + ").");
            }
        } catch (IOException ex) {
            if (warn != null) {
                warn.accept("Failed to write strength.yml from " + LEGACY_KEY + ": " + ex.getMessage());
            }
        }
    }
}
