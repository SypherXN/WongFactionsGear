package com.badbones69.customenchantments.paper.enchantments;

import com.badbones69.customenchantments.paper.CrazyEnchantments;
import com.badbones69.customenchantments.paper.Methods;
import com.badbones69.customenchantments.paper.Starter;
import com.badbones69.customenchantments.paper.api.enums.CEnchantments;
import com.badbones69.customenchantments.paper.api.objects.CEnchantment;
import com.badbones69.customenchantments.paper.api.utils.EnchantUtils;
import com.badbones69.customenchantments.paper.api.utils.EventUtils;
import com.badbones69.customenchantments.paper.api.utils.SyntheticHit;
import com.badbones69.customenchantments.paper.api.utils.ToolEnchantLogic;
import com.badbones69.customenchantments.paper.api.utils.TuningConfig;
import com.badbones69.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ToolEnchantments implements Listener {

    @NotNull
    private final CrazyEnchantments plugin = JavaPlugin.getPlugin(CrazyEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    // Settings.
    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // Magnet: one fixed-rate task per holder, so nothing scans players or the world unasked.
    private final ConcurrentHashMap<UUID, ScheduledTask> magnetTasks = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onReforgedWear(PlayerItemDamageEvent event) {
        if (event.getDamage() <= 0 || EventUtils.isIgnoredEvent(event)) return;
        if (preventsWear(event.getPlayer(), event.getItem(), this.enchantmentBookSettings)) event.setCancelled(true);
    }

    public static boolean preventsWear(Player player, ItemStack item, EnchantmentBookSettings books) {
        return preventsWear(player, item, books, null);
    }

    public static boolean preventsWear(Player player, ItemStack item, EnchantmentBookSettings books,
                                       @Nullable Map<CEnchantment, Integer> enchantments) {
        final boolean owned = Bukkit.isOwnedByCurrentRegion(player);
        final boolean empty = item.isEmpty();

        boolean unbreakable = false;
        boolean applicable = false;
        boolean liveHand = false;

        if (owned && !empty) {
            unbreakable = item.hasData(DataComponentTypes.UNBREAKABLE);

            final CEnchantment reforged = CEnchantments.REFORGED.getEnchantment();
            applicable = EnchantMaterialRules.isWeaponOrTool(item.getType()) && reforged != null && reforged.canEnchantItem(item);

            // Either hand. Paper returns different Bukkit mirrors for the same live stack, so compare the
            // underlying stack by identity: value equality would also match an identical stack that is not held.
            liveHand = ToolEnchantLogic.isHeldStack(CraftItemStack.unwrap(item),
                    CraftItemStack.unwrap(player.getInventory().getItemInMainHand()),
                    CraftItemStack.unwrap(player.getInventory().getItemInOffHand()));
        }

        if (!ToolEnchantLogic.reforgedMayRoll(SyntheticHit.isBleedTick(), owned, empty, unbreakable, applicable, liveHand)) return false;

        return EnchantUtils.isEventActive(CEnchantments.REFORGED, player, item,
                enchantments == null ? books.getEnchantments(item) : enchantments);
    }

    @EventHandler()
    public void onPlayerClick(PlayerInteractEvent event) {
        // Check what hand is being used as the event fires for each hand.
        if (Objects.equals(event.getHand(), EquipmentSlot.HAND)) updateEffects(event.getPlayer());
    }

    // Registered after PickaxeEnchantments, so Auto Sell has already removed the sold drops.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTelepathy(BlockDropItemEvent event) {
        if (event.getItems().isEmpty()) return;

        Player player = event.getPlayer();
        ItemStack tool = this.methods.getItemInHand(player);

        if (!EnchantMaterialRules.isTool(tool.getType())) return;
        if (!isToolEnchantActive(CEnchantments.TELEPATHY, player, tool, this.enchantmentBookSettings.getEnchantments(tool))) return;

        event.setCancelled(true);

        this.methods.addItemToInventory(player, event.getItems());
    }

    private void updateEffects(Player player) {
        ItemStack item = this.methods.getItemInHand(player);
        if (!EnchantMaterialRules.isTool(item.getType())) return;
        Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

        int potionTime = 5 * 20;

        if (isToolEnchantActive(CEnchantments.HASTE, player, item, enchantments)) {
            int power = enchantments.get(CEnchantments.HASTE.getEnchantment());
            player.removePotionEffect(PotionEffectType.HASTE);
            player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, potionTime, power - 1));
        }

        if (isToolEnchantActive(CEnchantments.OXYGENATE, player, item, enchantments)) {
            player.removePotionEffect(PotionEffectType.WATER_BREATHING);
            player.addPotionEffect(new PotionEffect(PotionEffectType.WATER_BREATHING, potionTime, 5));
        }
    }

    private static boolean isToolEnchantActive(CEnchantments enchant, Player player, ItemStack item, Map<CEnchantment, Integer> enchantments) {
        final CEnchantment key = enchant.getEnchantment();
        return key != null && key.canEnchantItem(item) && EnchantUtils.isEventActive(enchant, player, item, enchantments);
    }

    @EventHandler
    public void onMagnetJoin(final PlayerJoinEvent event) {
        ensureMagnet(event.getPlayer());
    }

    @EventHandler
    public void onMagnetHeld(final PlayerItemHeldEvent event) {
        final Player player = event.getPlayer();

        // The held item may still be the previous slot when this fires; check on the next tick.
        try {
            player.getScheduler().runDelayed(this.plugin, task -> ensureMagnet(player), null, 1L);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    @EventHandler
    public void onMagnetQuit(final PlayerQuitEvent event) {
        stopMagnet(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onMagnetWorldChange(final PlayerChangedWorldEvent event) {
        stopMagnet(event.getPlayer().getUniqueId());
        ensureMagnet(event.getPlayer());
    }

    private void ensureMagnet(final Player player) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) {
            try {
                player.getScheduler().run(this.plugin, task -> ensureMagnet(player), null);
            } catch (final IllegalPluginAccessException ignored) {
                // The player is already leaving or the scheduler is shutting down.
            }

            return;
        }

        if (this.magnetTasks.containsKey(player.getUniqueId()) || !hasMagnet(player)) return;

        final int interval = Math.max(1, TuningConfig.fork().magnet().intervalTicks());

        try {
            final ScheduledTask task = player.getScheduler().runAtFixedRate(this.plugin, scheduled -> tickMagnet(player),
                    () -> this.magnetTasks.remove(player.getUniqueId()), 1L, interval);

            if (task == null) this.magnetTasks.remove(player.getUniqueId());
            else this.magnetTasks.put(player.getUniqueId(), task);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    private void tickMagnet(final Player player) {
        if (!player.isOnline() || player.isDead() || !player.isValid() || !hasMagnet(player)) {
            stopMagnet(player.getUniqueId());

            return;
        }

        final var settings = TuningConfig.fork().magnet();
        final double radius = settings.radius();

        for (final Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof Item) && !(entity instanceof ExperienceOrb)) continue;

            final Vector direction = player.getLocation().toVector().subtract(entity.getLocation().toVector());

            if (direction.lengthSquared() < 1.0E-4) continue;

            final Vector pull = direction.normalize().multiply(settings.pullStrength());

            entity.getScheduler().run(this.plugin, task -> {
                if (entity.isValid()) entity.setVelocity(pull);
            }, null);
        }
    }

    private boolean hasMagnet(final Player player) {
        if (EnchantUtils.denied(player, CEnchantments.MAGNET)) return false;

        final CEnchantment magnet = CEnchantments.MAGNET.getEnchantment();
        final ItemStack item = this.methods.getItemInHand(player);

        return EnchantMaterialRules.isTool(item.getType()) && magnet != null && magnet.canEnchantItem(item)
                && this.enchantmentBookSettings.getEnchantments(item).containsKey(magnet);
    }

    private void stopMagnet(final UUID id) {
        final ScheduledTask task = this.magnetTasks.remove(id);

        if (task != null) task.cancel();
    }
}
