package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.utils.ProcNotify;
import dev.sypherxn.customenchantments.paper.api.utils.ProcTest;
import dev.sypherxn.customenchantments.paper.controllers.BossBarController;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class MiscListener implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final CustomManager customManager = this.plugin.getStarter().getCustomManager();

    @NotNull
    private final BossBarController bossBarController = this.plugin.getBossBarController();

    @EventHandler(ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        this.customManager.loadCEPlayer(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerQuit(PlayerQuitEvent event) {
        this.bossBarController.removeBossBar(event.getPlayer());
        this.customManager.unloadCEPlayer(event.getPlayer());
        ProcTest.clear(event.getPlayer().getUniqueId());
        ProcNotify.clear(event.getPlayer().getUniqueId());
    }
}