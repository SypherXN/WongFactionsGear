package dev.sypherxn.customenchantments.paper.api;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.Set;
import java.util.function.Consumer;

final class EnchantConfigDiagnostics {
    private EnchantConfigDiagnostics() {}

    static void warn(FileConfiguration config, Set<String> names, Consumer<String> warning) {
        boolean missingRoot = config.getConfigurationSection("Enchantments") == null;
        if (missingRoot) {
            warning.accept("Enchantments is missing or is not a section in Enchantments.yml.");
        }
        for (String name : names) {
            String path = "Enchantments." + name;
            if (!config.contains(path)) {
                if (!missingRoot) warning.accept(path + " is missing; enchantment will not be registered.");
                continue;
            }
            if (config.getConfigurationSection(path) == null) {
                warning.accept(path + " is not a section; loading with available defaults.");
            }
            String enabled = path + ".Enabled";
            if (!config.contains(enabled, true) || !config.isBoolean(enabled)) {
                warning.accept(enabled + " is missing or not a boolean; using " + config.getBoolean(enabled) + ".");
            }
            String maxPower = path + ".MaxPower";
            if (!config.contains(maxPower, true) || !(config.get(maxPower) instanceof Number)) {
                warning.accept(maxPower + " is missing or not a number; using " + config.getInt(maxPower) + ".");
            }
        }
    }
}
