package dev.gearsets;

import dev.gearsets.command.GearSetsCommand;
import dev.gearsets.config.GearSet;
import dev.gearsets.config.SetConfig;
import dev.gearsets.listener.GearSetsListeners;
import dev.gearsets.service.GearSetsService;
import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class GearSetsModule {

    private static final int TICK_PERIOD = 10;

    private final JavaPlugin plugin;
    private final Set<String> auraWarnings = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, ScheduledTask> tickers = new ConcurrentHashMap<>();

    private volatile boolean enabled;
    private SetConfig config;
    private GearSetsService service;
    private GearSetsListeners listeners;

    public GearSetsModule(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void enable() {
        if (this.enabled) return;

        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().severe("Could not create plugin data folder; sets.yml cannot be written.");
        }

        try {
            final SetConfig newConfig = new SetConfig(plugin);
            newConfig.reload();

            final GearSetsService newService = new GearSetsService(plugin, newConfig);
            final GearSetsListeners newListeners = new GearSetsListeners(this, newService);

            this.config = newConfig;
            this.service = newService;
            this.listeners = newListeners;
            this.enabled = true;

            for (final Player player : List.copyOf(plugin.getServer().getOnlinePlayers())) {
                trackPlayer(player);
            }

            plugin.getServer().getPluginManager().registerEvents(newListeners, plugin);

            final EnchantmentBookSettings books = bookSettings();
            if (books != null) {
                books.setWeaponEnchantProvider((holder, item) -> {
                    if (!this.enabled) return Map.of();
                    final GearSetsService current = this.service;
                    if (current == null || holder == null || !Bukkit.isOwnedByCurrentRegion(holder)) {
                        return Map.of();
                    }
                    final GearSet.Weapon weapon = current.weaponFor(holder, item);
                    return weapon == null ? Map.of() : weapon.effects().enchantments();
                });
            }

            // Registered last so a failure here rolls back the listener, tickers and service.
            plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                    event.registrar().register("gearsets", "Manage GearSets", List.of("gs"),
                            new GearSetsCommand(this, newService, plugin)));
        } catch (final RuntimeException | Error failure) {
            disable();
            throw failure;
        }
    }

    public void disable() {
        this.enabled = false;

        final EnchantmentBookSettings books = bookSettings();
        if (books != null) {
            books.setWeaponEnchantProvider(null);
        }

        if (this.listeners != null) {
            HandlerList.unregisterAll(this.listeners);
            this.listeners = null;
        }

        for (final ScheduledTask task : this.tickers.values()) {
            task.cancel();
        }

        this.tickers.clear();

        if (this.service != null) {
            this.service.shutdown();
            this.service = null;
        }
    }

    /**
     * Starts the player's ticker if needed and schedules a set refresh on the next tick.
     * Both run on the player's own region thread (Folia-safe).
     */
    public void trackPlayer(final Player player) {
        if (!this.enabled || this.service == null) return;

        ensureTicker(player);
        scheduleRefresh(player);
    }

    /**
     * Re-binds the player's ticker after respawn: the old entity-bound task may have
     * retired even though its UUID is still in the map, so cancel and replace it first.
     */
    public void respawnPlayer(final Player player) {
        if (!this.enabled || this.service == null) return;

        final ScheduledTask previous = this.tickers.remove(player.getUniqueId());

        if (previous != null) previous.cancel();

        ensureTicker(player);
        scheduleRefresh(player);
    }

    private void scheduleRefresh(final Player player) {
        try {
            player.getScheduler().run(this.plugin, task -> {
                if (this.enabled && this.service != null && player.isOnline()) {
                    this.service.update(player);
                }
            }, null);
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
        }
    }

    /** Stops the player's ticker and clears their cached set state, e.g. on quit. */
    public void untrackPlayer(final Player player) {
        final ScheduledTask task = this.tickers.remove(player.getUniqueId());

        if (task != null) task.cancel();
        if (this.service != null) this.service.clear(player);
    }

    private void ensureTicker(final Player player) {
        final UUID playerId = player.getUniqueId();

        if (!this.enabled || this.tickers.containsKey(playerId)) return;

        final ScheduledTask[] handle = {null};
        final ScheduledTask task;

        try {
            task = player.getScheduler().runAtFixedRate(this.plugin, scheduled -> {
                if (!this.enabled || this.tickers.get(playerId) != scheduled) return;

                final GearSetsService current = this.service;
                if (current != null) current.tick(player, TICK_PERIOD, this::spawnAura);
            }, () -> {
                final ScheduledTask current = handle[0];
                if (current != null) this.tickers.remove(playerId, current);
            }, TICK_PERIOD, TICK_PERIOD);
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
            return;
        }

        if (task == null) return;

        handle[0] = task;

        final ScheduledTask previous = this.tickers.putIfAbsent(playerId, task);
        if (previous != null) task.cancel();
    }

    /** Re-reads sets.yml and re-evaluates online players on their own schedulers. */
    public boolean reloadGearSets() {
        if (!this.enabled || this.service == null) return false;

        return this.service.reload();
    }

    public SetConfig getConfig() {
        return config;
    }

    public GearSetsService getService() {
        return service;
    }

    private EnchantmentBookSettings bookSettings() {
        if (this.plugin instanceof CustomEnchantments ce && ce.getStarter() != null) {
            return ce.getStarter().getEnchantmentBookSettings();
        }
        return null;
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
