package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.FishingSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Fishing Rod enchants. Every handler reads the rod from the hand the event
 * names, and every action runs on the player's own region thread (the fishing
 * event is already on it).
 *
 * <ul>
 *   <li><b>Bait</b> ({@code FISHING}): scales the hook's wait times down.</li>
 *   <li><b>Auto Reel</b> ({@code BITE}): reels the rod in a few ticks later.</li>
 *   <li><b>Hook</b> and <b>Trophy</b> ({@code CAUGHT_FISH}): Trophy rolls first and swaps the
 *       stack for a special item; only when it does not fire does Hook roll, and only on a stackable
 *       catch, so a Trophy is never doubled and Hook never spends a proc it cannot use.</li>
 * </ul>
 */
public class FishingEnchantments implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    /** Trophy table names that are not items, reported once instead of on every catch. */
    private final Set<String> reportedTrophies = ConcurrentHashMap.newKeySet();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFish(final PlayerFishEvent event) {
        if (EventUtils.isIgnoredEvent(event)) return;

        final Player player = event.getPlayer();

        if (!Bukkit.isOwnedByCurrentRegion(player)) return;

        switch (event.getState()) {
            case FISHING -> onCast(event, player);
            case BITE -> onBite(event, player);
            case CAUGHT_FISH -> onCatch(event, player);
            default -> { }
        }
    }

    /** Bait: shorter waits for the fish to come. */
    private void onCast(final PlayerFishEvent event, final Player player) {
        final ItemStack rod = rod(player, event.getHand());
        final Map<CEnchantment, Integer> enchants = enchantsOf(rod);

        if (enchants.isEmpty() || !EnchantUtils.isEventActive(CEnchantments.BAIT, player, rod, enchants)) return;

        final int level = enchants.get(CEnchantments.BAIT.getEnchantment());
        final FishingSettings settings = TuningConfig.fishing();
        final FishHook hook = event.getHook();

        // Minimum first: both only ever shrink, so the minimum never passes the maximum.
        hook.setMinWaitTime(settings.baitWait(hook.getMinWaitTime(), level));
        hook.setMaxWaitTime(settings.baitWait(hook.getMaxWaitTime(), level));
    }

    /** Auto Reel: pulls the line in shortly after a bite, if the same rod is still in hand. */
    private void onBite(final PlayerFishEvent event, final Player player) {
        final EquipmentSlot slot = event.getHand();
        final ItemStack rod = rod(player, slot);
        final Map<CEnchantment, Integer> enchants = enchantsOf(rod);

        if (enchants.isEmpty() || !EnchantUtils.isEventActive(CEnchantments.AUTO_REEL, player, rod, enchants)) return;

        final FishHook hook = event.getHook();
        final long delay = TuningConfig.fishing().reelDelayTicks();

        try {
            player.getScheduler().runDelayed(this.plugin, task -> reel(player, hook, slot), null, delay);
        } catch (final Throwable ignored) {
            // The player left or the plugin is shutting down: there is nothing to reel.
        }
    }

    private void reel(final Player player, final FishHook hook, final EquipmentSlot slot) {
        if (!player.isOnline() || player.isDead()) return;

        // This task runs on the player's region; the hook may have drifted into another one.
        if (!Bukkit.isOwnedByCurrentRegion(hook) || !hook.isValid()) return;
        if (hook.getState() != FishHook.HookState.BOBBING) return;

        // The rod must still be a rod with Auto Reel; swapping away before the reel cancels it.
        if (!enchantsOf(rod(player, slot)).containsKey(CEnchantments.AUTO_REEL.getEnchantment())) return;

        hook.retrieve(slot);
    }

    /** Trophy, else Hook, on the stack the player just caught. */
    private void onCatch(final PlayerFishEvent event, final Player player) {
        if (!(event.getCaught() instanceof Item caught)) return;

        final ItemStack rod = rod(player, event.getHand());
        final Map<CEnchantment, Integer> enchants = enchantsOf(rod);

        if (enchants.isEmpty()) return;

        final FishingSettings settings = TuningConfig.fishing();

        // Trophy first: when it fires the catch is replaced, so Hook is neither rolled nor notified.
        if (EnchantUtils.isEventActive(CEnchantments.TROPHY, player, rod, enchants)) {
            final Material trophy = pickTrophy(settings);

            if (trophy != null) {
                caught.setItemStack(new ItemStack(trophy, 1));

                return;
            }
        }

        final ItemStack stack = caught.getItemStack();

        // Only a stackable catch can double; an unstackable or already full stack must not spend the proc.
        if (stack.getMaxStackSize() <= stack.getAmount()) return;

        if (EnchantUtils.isEventActive(CEnchantments.HOOK, player, rod, enchants)) {
            stack.setAmount(settings.hookAmount(stack.getAmount(), stack.getMaxStackSize()));
            caught.setItemStack(stack);
        }
    }

    private Material pickTrophy(final FishingSettings settings) {
        final int index = settings.trophyIndex(ThreadLocalRandom.current().nextDouble());
        final String name = settings.trophyItems().get(index);
        final Material material = Material.matchMaterial(name);

        if (material != null && material.isItem() && !material.isAir()) return material;

        if (this.reportedTrophies.add(name)) {
            this.plugin.getLogger().warning("Trophy item '" + name + "' is not a valid item; that roll keeps the normal catch.");
        }

        return null;
    }

    private ItemStack rod(final Player player, final EquipmentSlot slot) {
        final ItemStack item = slot == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();

        return item.getType() == Material.FISHING_ROD ? item : null;
    }

    private Map<CEnchantment, Integer> enchantsOf(final ItemStack rod) {
        return rod == null ? Map.of() : this.enchantmentBookSettings.getEnchantments(rod);
    }
}
