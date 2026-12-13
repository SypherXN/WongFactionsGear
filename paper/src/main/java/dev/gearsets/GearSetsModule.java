package dev.gearsets;

import dev.gearsets.command.GearSetsCommand;
import dev.gearsets.config.GearSet;
import dev.gearsets.config.SetConfig;
import dev.gearsets.listener.GearSetsListeners;
import dev.gearsets.service.GearSetsService;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class GearSetsModule {

    private static final int TICK_PERIOD = 10;

    private final JavaPlugin plugin;
    private final Set<String> auraWarnings = new HashSet<>();

    private SetConfig config;
    private GearSetsService service;
    private BukkitTask ticker;

    public GearSetsModule(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().severe("Could not create plugin data folder; sets.yml cannot be written.");
        }

        config = new SetConfig(plugin);
        config.reload();
        service = new GearSetsService(plugin, config);

        plugin.getServer().getPluginManager().registerEvents(new GearSetsListeners(plugin, service), plugin);
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("gearsets", "Manage GearSets", List.of("gs"),
                        new GearSetsCommand(this, service)));

        ticker = plugin.getServer().getScheduler().runTaskTimer(plugin,
                () -> service.tick(TICK_PERIOD, this::spawnAura), TICK_PERIOD, TICK_PERIOD);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                service.update(player);
            }
        });
    }

    public void disable() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        if (service != null) {
            service.shutdown();
        }
    }

    /** Re-reads sets.yml and re-evaluates online players. */
    public boolean reloadGearSets() {
        return service.reload();
    }

    public SetConfig getConfig() {
        return config;
    }

    public GearSetsService getService() {
        return service;
    }

    private void spawnAura(Player player, GearSet set) {
        GearSet.Display display = set.display();
        try {
            Location location = player.getLocation().add(0.0, 0.15, 0.0);
            if (display.particle() == Particle.DUST) {
                player.getWorld().spawnParticle(Particle.DUST, location, display.particleCount(),
                        0.3, 0.05, 0.3, 0.0,
                        new Particle.DustOptions(Color.fromRGB(set.display().color().value()), 0.9f));
            } else {
                player.getWorld().spawnParticle(display.particle(), location, display.particleCount(),
                        0.3, 0.05, 0.3, 0.0);
            }
        } catch (RuntimeException ex) {
            String key = set.id() + "/" + display.particle();
            if (auraWarnings.add(key)) {
                plugin.getLogger().warning("Could not spawn particle " + display.particle()
                        + " for set '" + set.id() + "': " + ex.getMessage());
            }
        }
    }
}
