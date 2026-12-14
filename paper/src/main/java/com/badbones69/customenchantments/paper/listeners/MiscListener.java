package com.badbones69.customenchantments.paper.listeners;

import com.badbones69.customenchantments.paper.CrazyEnchantments;
import com.badbones69.customenchantments.paper.api.CrazyManager;
import com.badbones69.customenchantments.paper.api.utils.ProcNotify;
import com.badbones69.customenchantments.paper.api.utils.ProcTest;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class MiscListener implements Listener {

    @NotNull
    private final CrazyManager crazyManager = JavaPlugin.getPlugin(CrazyEnchantments.class).getStarter().getCrazyManager();

    @EventHandler(ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        this.crazyManager.loadCEPlayer(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerQuit(PlayerQuitEvent event) {
        this.crazyManager.unloadCEPlayer(event.getPlayer());
        ProcTest.clear(event.getPlayer().getUniqueId());
        ProcNotify.clear(event.getPlayer().getUniqueId());
    }
}