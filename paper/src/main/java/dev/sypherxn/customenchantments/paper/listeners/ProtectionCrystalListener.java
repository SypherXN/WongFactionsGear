package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.controllers.settings.ProtectionCrystalSettings;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ProtectionCrystalListener implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final ProtectionCrystalSettings protectionCrystalSettings = this.starter.getProtectionCrystalSettings();

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();

        ItemStack crystalItem = event.getCursor();

        ItemStack item = event.getCurrentItem() != null ? event.getCurrentItem() : new ItemStack(Material.AIR);
        
        if (item.getType() == Material.AIR || crystalItem.getType() == Material.AIR) return;

        if (!this.protectionCrystalSettings.isProtectionCrystal(crystalItem)) return;

        if (this.protectionCrystalSettings.isProtectionCrystal(item)) return;

        if (ProtectionCrystalSettings.isProtected(item.getPersistentDataContainer())) return;

        if (item.getAmount() > 1 || crystalItem.getAmount() > 1) {
            player.sendMessage(Messages.NEED_TO_UNSTACK_ITEM.getMessage());
            return;
        }

        event.setCancelled(true);

        player.setItemOnCursor(this.methods.removeItem(crystalItem));

        event.setCurrentItem(this.protectionCrystalSettings.addProtection(item));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory()) return;

        Player player = event.getEntity();
        List<ItemStack> savedItems = new ArrayList<>();

        for (ItemStack item : event.getDrops()) {
            if (ProtectionCrystalSettings.isProtected(item.getPersistentDataContainer()) && this.protectionCrystalSettings.isProtectionSuccessful(player)) savedItems.add(item);
        }

        // Persist before removing from the drops, so a serialization failure leaves a normal drop.
        this.protectionCrystalSettings.addPlayer(player, savedItems);

        savedItems.forEach(item -> event.getDrops().remove(item));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        final Player player = event.getPlayer();

        runOnPlayer(player, () -> {
            // A player still dead on join keeps the persisted items for PlayerRespawnEvent.
            if (!player.isOnline() || player.isDead() || player.getHealth() <= 0.0) return;

            restorePendingItems(player, player.getLocation());
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        final Player player = event.getPlayer();
        final Location respawnLocation = event.getRespawnLocation().clone();

        runOnPlayerLater(player, () -> {
            if (player.isOnline() && !player.isDead() && player.getHealth() > 0.0) {
                restorePendingItems(player, respawnLocation);
            }
        });
    }

    private void restorePendingItems(final Player player, final Location dropLocation) {
        final List<ItemStack> pending = new ArrayList<>(this.protectionCrystalSettings.readPendingItems(player));

        if (pending.isEmpty()) return;

        // If the config does not have the option then it will lose the protection by default.
        final boolean loseProtection = FileKeys.CONFIG.getConfiguration()
                .getBoolean("Settings.ProtectionCrystal.Lose-Protection-On-Death", true);

        while (!pending.isEmpty()) {
            final ItemStack item = pending.get(0).clone();
            final ItemStack restored = loseProtection ? this.protectionCrystalSettings.removeProtection(item) : item;
            final Map<Integer, ItemStack> leftover;

            try {
                leftover = player.getInventory().addItem(restored);
            } catch (RuntimeException exception) {
                this.protectionCrystalSettings.addPlayer(player, pending);
                this.plugin.getLogger().warning("Could not restore protected items for " + player.getName()
                        + ": " + exception.getMessage() + "; leaving them pending");
                return;
            }

            final List<ItemStack> failedDrops = new ArrayList<>();

            for (ItemStack drop : leftover.values()) {
                try {
                    dropLocation.getWorld().dropItemNaturally(dropLocation, drop);
                } catch (RuntimeException exception) {
                    failedDrops.add(drop);
                }
            }

            if (!failedDrops.isEmpty()) {
                pending.remove(0);
                pending.addAll(0, failedDrops);
                this.protectionCrystalSettings.addPlayer(player, pending);
                this.plugin.getLogger().warning("Could not drop leftover protected items for " + player.getName()
                        + "; leaving them pending");
                return;
            }

            pending.remove(0);
            this.protectionCrystalSettings.addPlayer(player, pending);
        }
    }

    private void runOnPlayer(final Player player, final Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            action.run();

            return;
        }

        try {
            player.getScheduler().run(this.plugin, task -> action.run(), null);
        } catch (IllegalPluginAccessException ignored) {
            // The player is leaving or the plugin is shutting down.
        }
    }

    private void runOnPlayerLater(final Player player, final Runnable action) {
        try {
            player.getScheduler().runDelayed(this.plugin, task -> action.run(), null, 1L);
        } catch (IllegalPluginAccessException ignored) {
            // The player is leaving or the plugin is shutting down.
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrystalClick(PlayerInteractEvent event) {
        if (this.protectionCrystalSettings.isProtectionCrystal(this.methods.getItemInHand(event.getPlayer()))) event.setCancelled(true);
    }
}