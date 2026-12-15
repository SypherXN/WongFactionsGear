package dev.sypherxn.customenchantments.paper.listeners.server;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class WorldSwitchListener implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final CustomManager customManager = this.plugin.getStarter().getCustomManager();

    @EventHandler(ignoreCancelled = true)
    public void onWorldSwitch(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();

        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        boolean refreshEnabled = config.getBoolean("Settings.Refresh-Potion-Effects-On-World-Change", false);

        if (refreshEnabled) this.customManager.updatePlayerEffects(player);
    }
}