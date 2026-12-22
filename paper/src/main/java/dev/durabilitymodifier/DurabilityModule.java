package dev.durabilitymodifier;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

/** Armor durability scaling, wired into the host plugin as a module. */
public final class DurabilityModule {

    public record ReloadResult(boolean success, int loadedRules, int skippedRules, String errorMessage) {
    }

    private final JavaPlugin plugin;
    private final Set<UUID> debugPlayers = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, Vulnerability> vulnerabilities = new ConcurrentHashMap<>();
    private volatile Settings settings = Settings.defaults();
    private volatile boolean enabled;
    private ArmorDamageListener listener;

    public DurabilityModule(JavaPlugin plugin) {
        this.plugin = plugin;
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
            File durabilityFile = durabilityFile();
            if (!durabilityFile.exists()) {
                this.plugin.saveResource("durability.yml", false);
            }

            ReloadResult result = reloadSettings();
            if (!result.success()) {
                getLogger().warning("Falling back to default settings because durability.yml failed to load.");
                this.settings = Settings.defaults();
            }

            ArmorDamageListener newListener = new ArmorDamageListener(this);
            this.listener = newListener;
            this.enabled = true;
            this.plugin.getServer().getPluginManager().registerEvents(newListener, this.plugin);
            DurabilityCommand command = new DurabilityCommand(this);
            var pluginCommand = this.plugin.getCommand("durabilitymodifier");
            if (pluginCommand != null) {
                pluginCommand.setExecutor(command);
                pluginCommand.setTabCompleter(command);
            } else {
                getLogger().warning("Command 'durabilitymodifier' is not registered in plugin.yml; skipping command wiring.");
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
        this.debugPlayers.clear();
        this.vulnerabilities.clear();
    }

    public void applyVulnerability(UUID playerId, double multiplierFactor, int capBonus, long durationMillis) {
        applyVulnerability(playerId, multiplierFactor, capBonus, durationMillis, System.currentTimeMillis());
    }

    void applyVulnerability(UUID playerId, double multiplierFactor, int capBonus, long durationMillis, long now) {
        if (playerId == null || durationMillis <= 0 || !Double.isFinite(multiplierFactor)
                || (multiplierFactor <= 1.0 && capBonus <= 0)) {
            return;
        }
        long expiresAt = now > Long.MAX_VALUE - durationMillis ? Long.MAX_VALUE : now + durationMillis;
        Vulnerability incoming = new Vulnerability(multiplierFactor, capBonus, expiresAt);
        this.vulnerabilities.compute(playerId, (id, existing) -> existing == null ? incoming : existing.merge(incoming, now));
    }

    public Vulnerability activeVulnerability(UUID playerId) {
        return activeVulnerability(playerId, System.currentTimeMillis());
    }

    Vulnerability activeVulnerability(UUID playerId, long now) {
        if (playerId == null) {
            return null;
        }
        return this.vulnerabilities.computeIfPresent(playerId, (id, existing) -> existing.isActive(now) ? existing : null);
    }

    public void clearVulnerability(UUID playerId) {
        if (playerId != null) {
            this.vulnerabilities.remove(playerId);
        }
    }

    public Settings settings() {
        return this.settings;
    }

    public ReloadResult reloadSettings() {
        File durabilityFile = durabilityFile();
        if (!durabilityFile.isFile()) {
            String message = "durability.yml is missing at " + durabilityFile;
            getLogger().warning(message + "; keeping previous settings.");
            return new ReloadResult(false, 0, 0, message);
        }
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(durabilityFile);
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException ex) {
            getLogger().warning("Failed to load durability.yml: " + ex.getMessage());
            return new ReloadResult(false, 0, 0, ex.getMessage());
        }

        Consumer<String> warn = getLogger()::warning;
        List<Rule> rules = new ArrayList<>();
        int skippedRules = 0;
        if (config.get("rules") != null) {
            List<?> rawList = config.getList("rules");
            if (rawList == null) {
                warn.accept("Invalid 'rules' section (expected a list); ignoring rules.");
                skippedRules++;
            } else {
                for (int i = 0; i < rawList.size(); i++) {
                    Object entry = rawList.get(i);
                    if (!(entry instanceof Map<?, ?> map)) {
                        warn.accept("Skipping rules[" + i + "] (expected a map).");
                        skippedRules++;
                        continue;
                    }
                    Rule rule = parseRule(map, i, warn);
                    if (rule != null) {
                        rules.add(rule);
                    } else {
                        skippedRules++;
                    }
                }
            }
        }
        this.settings = new Settings(
                ConfigParsers.parseFiniteInt(config.get("max-loss-per-hit"), -1, "max-loss-per-hit", warn),
                clamp(ConfigParsers.parseFiniteDouble(config.get("multiplier"), Settings.defaults().multiplier(), "multiplier", warn)),
                Math.max(0.0, ConfigParsers.parseFiniteDouble(config.get("floor"), 1.0, "floor", warn)),
                ConfigParsers.parseSkipChance(config.get("skip-chance"), 0.0, "skip-chance", warn),
                config.getBoolean("skip-elytra", true),
                List.copyOf(rules)
        );
        return new ReloadResult(true, rules.size(), skippedRules, null);
    }

    private File durabilityFile() {
        return new File(this.plugin.getDataFolder(), "durability.yml");
    }

    private Rule parseRule(Map<?, ?> raw, int index, Consumer<String> warn) {
        String prefix = "rules[" + index + "]";
        Double multiplier = ConfigParsers.parseRequiredFiniteDouble(raw.get("multiplier"), prefix + ".multiplier", warn);
        if (multiplier == null) {
            return null;
        }

        Material material = null;
        Object materialValue = raw.get("material");
        if (materialValue != null) {
            if (materialValue instanceof String matName && !matName.isBlank()) {
                material = Material.matchMaterial(matName);
            }
            if (material == null) {
                warn.accept("Skipping " + prefix + ": unknown or invalid material '" + materialValue + "'.");
                return null;
            }
        }

        String lore = null;
        Object loreValue = raw.get("lore-contains");
        if (loreValue != null) {
            lore = ConfigParsers.parseNonBlankString(loreValue, prefix + ".lore-contains", warn);
            if (lore == null) {
                return null;
            }
        }

        String name = null;
        Object nameValue = raw.get("name-contains");
        if (nameValue != null) {
            name = ConfigParsers.parseNonBlankString(nameValue, prefix + ".name-contains", warn);
            if (name == null) {
                return null;
            }
        }

        Integer modelData = null;
        Object modelDataValue = raw.get("custom-model-data");
        if (modelDataValue != null) {
            modelData = ConfigParsers.parseRequiredFiniteInt(modelDataValue, prefix + ".custom-model-data", warn);
            if (modelData == null) {
                return null;
            }
        }

        Integer maxLoss = ConfigParsers.parseOptionalFiniteInt(raw.get("max-loss"), prefix + ".max-loss", warn);

        if (material == null && lore == null && name == null && modelData == null) {
            warn.accept("Skipping " + prefix + " without any match condition (material, lore-contains, name-contains, custom-model-data).");
            return null;
        }
        return new Rule(material, lore, name, modelData, clamp(multiplier), maxLoss);
    }

    private static double clamp(double value) {
        return Math.max(0, value);
    }

    public boolean isDebugging(UUID id) {
        return this.debugPlayers.contains(id);
    }

    public boolean toggleDebug(UUID id) {
        if (!this.debugPlayers.remove(id)) {
            this.debugPlayers.add(id);
            return true;
        }
        return false;
    }

    public Logger getLogger() {
        return this.plugin.getLogger();
    }
}
