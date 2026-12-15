package dev.sypherxn.customenchantments.paper.api;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer.TinkererManager;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;

public class MigrateManager {

    private static final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private static final CustomPlatform platform = plugin.getPlatform();

    private static final FusionPaper fusion = platform.getFusion();;

    public static void convert() {
        double tinkerVersion = 1.1;

        File firstFile = new File(plugin.getDataFolder() + "/Tinker.yml");

        File secondFile = new File(plugin.getDataFolder() + "/Tinker-v1.yml");

        final FileConfiguration TINKER = FileKeys.TINKER.getConfiguration();

        if (TINKER.getDouble("Settings.Tinker-Version") >= tinkerVersion) {
            plugin.getLogger().info("Tinker.yml is up to date.");
            return;
        } else {
            plugin.getLogger().warning("Updating Tinker.yml version.");

            TINKER.set("Settings.Tinker-Version", tinkerVersion);
            FileKeys.TINKER.save();
        }

        if (firstFile.renameTo(secondFile)) {
            plugin.getLogger().warning("Renamed " + firstFile.getName() + " to Tinker-v1.yml");

            FileKeys.TINKER.save();
        }

        YamlConfiguration secondConfiguration = YamlConfiguration.loadConfiguration(secondFile);

        final ConfigurationSection settings = secondConfiguration.getConfigurationSection("Settings");

        if (settings == null) {
            fusion.log(Level.WARNING, "The black-smith section cannot be found in config.yml, It's possible the file is badly formatted!");
        } else {
            // Settings
            for (String setting : settings.getKeys(false)) {
                TINKER.set("Settings." + setting, secondConfiguration.get("Settings." + setting));
            }
        }

        final ConfigurationSection enchantments = secondConfiguration.getConfigurationSection("Tinker.Vanilla-Enchantments");

        if (enchantments == null) {
            fusion.log(Level.WARNING, "The black-smith section cannot be found in config.yml, It's possible the file is badly formatted!");
        } else {
            // Vanilla Enchantments
            for (String enchantment : enchantments.getKeys(false)) {
                int amount = secondConfiguration.getInt("Tinker.Vanilla-Enchantments." + enchantment);

                TINKER.set("Tinker.Vanilla-Enchantments." + enchantment, amount + ", " + 1);
            }
        }

        final ConfigurationSection custom = secondConfiguration.getConfigurationSection(
                TinkererManager.customEnchantmentsPath(secondConfiguration));

        if (custom == null) {
            fusion.log(Level.WARNING, "The black-smith section cannot be found in config.yml, It's possible the file is badly formatted!");
        } else {
            for (String enchantment : custom.getKeys(false)) {
                final ConfigurationSection type = custom.getConfigurationSection(enchantment);

                if (type == null) {
                    fusion.log(Level.WARNING, "The enchantment {} could not be found in the tinker.yml", enchantment);

                    continue;
                }

                for (String itemBook : type.getKeys(false)) {
                    int value = type.getInt(itemBook);

                    TINKER.set(TinkererManager.CUSTOM_ENCHANTMENTS_PATH + "." + enchantment + "." + itemBook, value + ", " + 1);
                }
            }
        }

        FileKeys.TINKER.save();

        plugin.getLogger().warning("Tinker.yml file has been updated.");
    }
}
