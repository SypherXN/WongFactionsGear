package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.builders.types.MenuManager;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.objects.enchants.EnchantmentType;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SlotCrystalListener implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private static ItemStack slot_crystal;

    public void load() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        slot_crystal = new ItemBuilder()
                .setMaterial(config.getString("Settings.Slot_Crystal.Item", "RED_WOOL"))
                .setName(config.getString("Settings.Slot_Crystal.Name", "Error getting name."))
                .setItemModel(config.getString("Settings.Slot_Crystal.Model.Namespace", ""), config.getString("Settings.Slot_Crystal.Model.Key", ""))
                .setLore(config.getStringList("Settings.Slot_Crystal.Lore"))
                .setGlow(config.getBoolean("Settings.Slot_Crystal.Glowing", false)).addKey(DataKeys.slot_crystal.getNamespacedKey(), "").build();
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();
        ItemStack crystalItem = event.getCursor();
        ItemStack item = event.getCurrentItem();
        List<Material> enchantableMaterials = new ArrayList<>();

        if (item == null || item.isEmpty() || !isSlotCrystal(crystalItem) || isSlotCrystal(item)) return;

        int maxEnchants = this.starter.getCustomManager().getPlayerMaxEnchantments(player);
        int enchAmount = this.enchantmentBookSettings.getEnchantmentAmount(item, this.starter.getCustomManager().checkVanillaLimit());
        int baseEnchants = this.starter.getCustomManager().getPlayerBaseEnchantments(player);
        int limiter = this.starter.getCustomManager().getEnchantmentLimiter(item);

        event.setCancelled(true);

        if (enchAmount >= maxEnchants) {
            player.sendMessage(Messages.HIT_ENCHANTMENT_MAX.getMessage());
            return;
        }
        if ((baseEnchants - limiter) >= maxEnchants) {
            player.sendMessage(Messages.MAX_SLOTS_UNLOCKED.getMessage());
            return;
        }

        for (EnchantmentType enchantmentType : MenuManager.getEnchantmentTypes()) {
            enchantableMaterials.addAll(enchantmentType.getEnchantableMaterials());
        }
        if (!enchantableMaterials.contains(item.getType())) return;

        crystalItem.setAmount(crystalItem.getAmount() - 1);
        event.getCursor().setAmount(crystalItem.getAmount());
        event.setCurrentItem(this.starter.getCustomManager().changeEnchantmentLimiter(item, -1));

        final Map<String, String> placeholders = new HashMap<>();

        placeholders.put("%slot%", String.valueOf(-(limiter - 1)));
        placeholders.put("%maxEnchants%", String.valueOf(maxEnchants));
        placeholders.put("%enchantAmount%", String.valueOf(enchAmount));
        placeholders.put("baseEnchants", String.valueOf(baseEnchants));

        player.sendMessage(Messages.APPLIED_SLOT_CRYSTAL.getMessage(placeholders));
    }

    private boolean isSlotCrystal(ItemStack crystalItem) {
        if (crystalItem == null || crystalItem.isEmpty()) return false;

        return crystalItem.getPersistentDataContainer().has(DataKeys.slot_crystal.getNamespacedKey());
    }

    public ItemStack getSlotCrystal(final int amount) {
        final ItemStack itemStack = slot_crystal.clone();

        itemStack.setAmount(amount);

        return itemStack;
    }

    public ItemStack getSlotCrystal() {
        return getSlotCrystal(1);
    }
}