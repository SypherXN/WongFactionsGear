package dev.strengthmodifier;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Post-server-jar Strength trim, wired into the host plugin as a module. */
public final class StrengthModule {

    public record ReloadResult(boolean success, double strengthDamagePerLevel, String errorMessage) {
    }

    private final JavaPlugin plugin;
    private final Predicate<EntityDamageByEntityEvent> skipPredicate;
    private volatile Settings settings = Settings.defaults();
    private volatile boolean enabled;
    private StrengthDamageListener listener;

    public StrengthModule(JavaPlugin plugin, Predicate<EntityDamageByEntityEvent> skipPredicate) {
        this.plugin = plugin;
        this.skipPredicate = skipPredicate;
    }

    public void enable() {
        if (this.enabled) {
            return;
        }
        try {
            File dataFolder = this.plugin.getDataFolder();
            if (!dataFolder.exists() && !dataFolder.mkdirs()) {
                getLogger().warning("Could not create data folder " + dataFolder);
            }
            File strengthFile = strengthFile();
            StrengthMigration.run(strengthFile.toPath(), new File(dataFolder, "config.yml").toPath(),
                    getLogger()::info, getLogger()::warning);
            if (!strengthFile.exists()) {
                this.plugin.saveResource("strength.yml", false);
            }

            ReloadResult result = reloadSettings();
            if (!result.success()) {
                getLogger().warning("Falling back to default settings because strength.yml failed to load.");
                this.settings = Settings.defaults();
            }

            StrengthDamageListener newListener = new StrengthDamageListener(this);
            this.listener = newListener;
            this.enabled = true;
            this.plugin.getServer().getPluginManager().registerEvents(newListener, this.plugin);
            StrengthCommand command = new StrengthCommand(this);
            var pluginCommand = this.plugin.getCommand("strengthmodifier");
            if (pluginCommand != null) {
                pluginCommand.setExecutor(command);
                pluginCommand.setTabCompleter(command);
            } else {
                getLogger().warning("Command 'strengthmodifier' is not registered in plugin.yml; skipping command wiring.");
            }
        } catch (RuntimeException | Error failure) {
            disable();
            throw failure;
        }
    }

    public void disable() {
        this.enabled = false;
        if (this.listener != null) {
            HandlerList.unregisterAll(this.listener);
            this.listener = null;
        }
        this.settings = Settings.defaults();
    }

    public boolean shouldSkip(EntityDamageByEntityEvent event) {
        return this.skipPredicate != null && this.skipPredicate.test(event);
    }

    public Settings settings() {
        return this.settings;
    }

    public ReloadResult reloadSettings() {
        File strengthFile = strengthFile();
        if (!strengthFile.isFile()) {
            String message = "strength.yml is missing at " + strengthFile;
            getLogger().warning(message + "; keeping previous settings.");
            return new ReloadResult(false, this.settings.strengthDamagePerLevel(), message);
        }
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(strengthFile);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException ex) {
            getLogger().warning("Failed to load strength.yml: " + ex.getMessage());
            return new ReloadResult(false, this.settings.strengthDamagePerLevel(), ex.getMessage());
        }

        Consumer<String> warn = getLogger()::warning;
        this.settings = Settings.validated(config.get("strength-damage-per-level"), warn);
        return new ReloadResult(true, this.settings.strengthDamagePerLevel(), null);
    }

    private File strengthFile() {
        return new File(this.plugin.getDataFolder(), "strength.yml");
    }

    public Logger getLogger() {
        return this.plugin.getLogger();
    }
}
