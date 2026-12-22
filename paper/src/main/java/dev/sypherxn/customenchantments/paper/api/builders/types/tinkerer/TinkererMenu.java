package dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.builders.InventoryBuilder;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.economy.CurrencyAPI;
import dev.sypherxn.customenchantments.paper.api.enums.Dust;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.objects.CEBook;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class TinkererMenu extends InventoryBuilder {

    public TinkererMenu(Player player, int size, String title) {
        super(player, size, title);
    }

    @Override
    public InventoryBuilder build() {
        final FileConfiguration configuration = FileKeys.TINKER.getConfiguration();

        final ItemStack button = new ItemBuilder().setMaterial(configuration.getString("Settings.TradeButton-Type", "RED_STAINED_GLASS_PANE"))
                .setName(configuration.getString("Settings.TradeButton", "&eClick to accept the trade"))
                .setLore(configuration.getStringList("Settings.TradeButton-Lore"))
                .setItemModel(configuration.getString("Settings.TradeButton-Model.Namespace", ""), configuration.getString("Settings.TradeButton-Model.Key", ""))
                .addKey(DataKeys.trade_button.getNamespacedKey(), "").build();

        getInventory().setItem(0, button);
        getInventory().setItem(8, button);

        ItemStack divider = new ItemBuilder().setMaterial(Material.WHITE_STAINED_GLASS_PANE).setName(" ").build();

        List.of(4, 13, 22, 31, 40, 49).forEach(slot -> getInventory().setItem(slot, divider));

        return this;
    }

    public static class TinkererListener implements Listener {

        @NotNull
        private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

        private final CurrencyAPI api = this.plugin.getStarter().getCurrencyAPI();

        @EventHandler
        public void onExperienceUse(PlayerInteractEvent event) {
            if (!(event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)) return;

            Player player = event.getPlayer();

            final FileConfiguration configuration = FileKeys.TINKER.getConfiguration();

            if (TinkererManager.useExperience(player, event, true, configuration)) return;

            TinkererManager.useExperience(player, event, false, configuration);
        }

        // Hands an item back, dropping whatever does not fit.
        private static void giveBack(final Player player, final ItemStack item) {
            player.getInventory().addItem(item).values().forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
        }

        @NotNull
        private final EnchantmentBookSettings enchantmentBookSettings = this.plugin.getStarter().getEnchantmentBookSettings();

        @EventHandler(ignoreCancelled = true)
        public void onInventoryClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder() instanceof TinkererMenu holder)) return;

            Player player = holder.getPlayer();

            event.setCancelled(true);

            ItemStack current = event.getCurrentItem();

            if (current == null || current.isEmpty()) return;

            Inventory inventory = holder.getInventory();
            Inventory topInventory = player.getOpenInventory().getTopInventory();

            final FileConfiguration configuration = FileKeys.TINKER.getConfiguration();
            final Map<Integer, Integer> slots = TinkererManager.getSlots();

            // Recycling things.
            if (current.getPersistentDataContainer().has(DataKeys.trade_button.getNamespacedKey())) {
                int total = 0;
                boolean toggle = false;

                final List<ItemStack> paidItems = new ArrayList<>();
                final Currency currency = Currency.getCurrency(configuration.getString("Settings.Currency", "Vault"));

                for (Map.Entry<Integer, Integer> slot : slots.entrySet()) {
                    ItemStack reward = inventory.getItem(slot.getValue());

                    if (reward != null) {
                        final ItemStack source = inventory.getItem(slot.getKey());

                        // Vault pays equipment in currency. A book's reward is the dust itself, so
                        // hand it back instead of letting the previewed dust vanish with the book.
                        if (currency == Currency.VAULT && source != null && !this.enchantmentBookSettings.isEnchantmentBook(source)) {
                            total += TinkererManager.getTotalXP(source, configuration);
                            paidItems.add(source);
                        } else {
                            giveBack(player, reward);
                        }

                        toggle = true;
                    }

                    inventory.setItem(slot.getKey(), null);
                    inventory.setItem(slot.getValue(), null);
                }

                player.closeInventory();

                // A failed payout (no Vault, rejected deposit) must not eat the items.
                if (total != 0 && !this.api.tryGiveCurrency(player, currency, total)) {
                    paidItems.forEach(item -> giveBack(player, item));

                    player.sendMessage(ColorUtils.getPrefix("&cThe payout failed, so your items were returned."));

                    return;
                }

                if (toggle) player.sendMessage(Messages.TINKER_SOLD_MESSAGE.getMessage());

                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_YES, 1, 1);

                return;
            }

            if (current.getType().toString().endsWith("STAINED_GLASS_PANE")) return;

            // Adding/taking items.
            if (this.enchantmentBookSettings.isEnchantmentBook(current)) { // Adding a book.
                CEBook book = this.enchantmentBookSettings.getCEBook(current);

                if (book == null) return;

                if (event.getClickedInventory() == topInventory) { // Clicking in the tinkers.
                    event.setCurrentItem(null);
                    giveBack(player, current);
                    inventory.setItem(slots.get(event.getRawSlot()), null);
                } else { // Clicking in their inventory.
                    if (!hasRoomFor(player, current, topInventory)) return;

                    final ItemStack dust = Dust.MYSTERY_DUST.getDust(
                            TinkererManager.MAX_TIERED_DUST_PERCENT,
                            1,
                            true,
                            TinkererManager.getBookTier(book),
                            TinkererManager.MIN_TIERED_DUST_PERCENT);

                    // Only take the book once its reward exists, so a bad value cannot eat it.
                    event.setCurrentItem(null);
                    inventory.setItem(slots.get(inventory.firstEmpty()), dust);
                    inventory.setItem(inventory.firstEmpty(), current);
                }

                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1, 1);

                return;
            }

            int totalXP = TinkererManager.getTotalXP(current, configuration);

            if (totalXP > 0) {
                // Adding an item.
                if (event.getClickedInventory() == topInventory) { // Clicking in the tinkers.
                    if (slots.containsKey(event.getRawSlot())) {
                        event.setCurrentItem(null);
                        giveBack(player, current);
                        inventory.setItem(slots.get(event.getRawSlot()), null);
                    }
                } else {
                    // Clicking in their inventory.
                    if (!hasRoomFor(player, current, topInventory)) return;

                    final ItemStack bottle = TinkererManager.getXPBottle(String.valueOf(totalXP), configuration);

                    // Only take the item once its reward exists.
                    event.setCurrentItem(null);
                    inventory.setItem(slots.get(inventory.firstEmpty()), bottle);
                    inventory.setItem(inventory.firstEmpty(), current);
                }

                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1, 1);
            }
        }

        private boolean hasRoomFor(Player player, ItemStack current, Inventory topInventory) {
            if (topInventory.firstEmpty() == -1) {
                player.sendMessage(Messages.TINKER_INVENTORY_FULL.getMessage());

                return false;
            }

            if (current.getAmount() > 1) {
                player.sendMessage(Messages.NEED_TO_UNSTACK_ITEM.getMessage());

                return false;
            }

            return true;
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onInvClose(final InventoryCloseEvent event) {
            if (!(event.getInventory().getHolder() instanceof TinkererMenu holder)) return;

            Player player = holder.getPlayer();

            new FoliaScheduler(this.plugin, null, player) {
                @Override
                public void run() {
                    final Inventory inventory = holder.getInventory();

                    for (final int slot : TinkererManager.getSlots().keySet()) {
                        final ItemStack item = inventory.getItem(slot);

                        if (item == null || item.isEmpty()) continue;

                        if (player.isDead()) {
                            player.getWorld().dropItem(player.getLocation(), item);
                        } else {
                            player.getInventory().addItem(item).values().forEach(item2 -> player.getWorld().dropItem(player.getLocation(), item2));
                        }
                    }

                    holder.getInventory().clear();
                }
            }.execute();
        }
    }
}