package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.utils.ProcNotify;
import dev.sypherxn.customenchantments.paper.api.utils.ProcTest;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class MiscListener implements Listener {

    @NotNull
    private final CustomManager customManager = JavaPlugin.getPlugin(CustomEnchantments.class).getStarter().getCustomManager();

    @EventHandler(ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        this.customManager.loadCEPlayer(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerQuit(PlayerQuitEvent event) {
        this.customManager.unloadCEPlayer(event.getPlayer());
        ProcTest.clear(event.getPlayer().getUniqueId());
        ProcNotify.clear(event.getPlayer().getUniqueId());
    }
}