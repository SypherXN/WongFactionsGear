package dev.sypherxn.customenchantments.paper.controllers.settings;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public class ProtectionCrystalSettings {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    private String protectionString;
    private ItemBuilder crystal;

    public void loadProtectionCrystal() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        this.protectionString = config.getString("Settings.ProtectionCrystal.Protected", "&6Ancient Protection");

        this.crystal = new ItemBuilder()
                .setMaterial(config.getString("Settings.ProtectionCrystal.Item", "EMERALD"))
                .setItemModel(config.getString("Settings.ProtectionCrystal.Model.Namespace", ""), config.getString("Settings.ProtectionCrystal.Model.Key", ""))
                .setName(config.getString("Settings.ProtectionCrystal.Name", "Error getting name."))
                .setLore(config.getStringList("Settings.ProtectionCrystal.Lore"))
                .setGlow(config.getBoolean("Settings.ProtectionCrystal.Glowing", false));
    }

    public final ItemStack getCrystal() {
        return getCrystal(1);
    }

    public final ItemStack getCrystal(final int amount) {
        final ItemStack item = new ItemBuilder(this.crystal).setAmount(amount).build();

        item.editPersistentDataContainer(container -> container.set(DataKeys.protection_crystal.getNamespacedKey(), PersistentDataType.BOOLEAN, true));

        return item;
    }

    /**
     * Stores the player's protected drops in the player's persistent data container, so
     * they survive quit, restart and crash with the player's saved data. An empty list
     * clears any previously pending drops.
     * @param player - The player object.
     * @param items - The items in the player's inventory.
     */
    public void addPlayer(Player player, List<ItemStack> items) {
        final NamespacedKey key = DataKeys.pending_protected_items.getNamespacedKey();

        if (items == null || items.isEmpty()) {
            player.getPersistentDataContainer().remove(key);

            return;
        }

        final byte[] data = ItemStack.serializeItemsAsBytes(new ArrayList<>(items));

        player.getPersistentDataContainer().set(key, PersistentDataType.BYTE_ARRAY, data);
    }

    /**
     * Reads the player's pending protected items without consuming them. Corrupt data
     * is logged and left stored for recovery rather than deleted.
     */
    public List<ItemStack> readPendingItems(Player player) {
        final NamespacedKey key = DataKeys.pending_protected_items.getNamespacedKey();
        final byte[] data = player.getPersistentDataContainer().get(key, PersistentDataType.BYTE_ARRAY);

        if (data == null) return List.of();

        try {
            return List.of(ItemStack.deserializeItemsFromBytes(data));
        } catch (RuntimeException exception) {
            this.plugin.getLogger().warning("Could not read protected items for " + player.getName()
                    + ": " + exception.getMessage() + "; leaving them stored");
            return List.of();
        }
    }

    /** Clears the persisted pending drops after they have been delivered. */
    public void clearPendingItems(Player player) {
        player.getPersistentDataContainer().remove(DataKeys.pending_protected_items.getNamespacedKey());
    }

    /**
     * Check if the player has permissions & if the option is enabled.
     * @param player - The player to check.
     */
    public boolean isProtectionSuccessful(Player player) {
        if (player.hasPermission("customenchantments.bypass.protectioncrystal")) return true;

        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        if (config.getBoolean("Settings.ProtectionCrystal.Chance.Toggle", false)) return this.methods.randomPicker(config.getInt("Settings.ProtectionCrystal.Chance.Success-Chance", 100), 100);

        return true;
    }

    public static boolean isProtected(PersistentDataContainerView data) {
        return data.has(DataKeys.protected_item.getNamespacedKey());
    }

    /**
     * Check if the item is a protection crystal.
     * @param item - The item to check.
     * @return True if the item is a protection crystal.
     */
    public boolean isProtectionCrystal(ItemStack item) {
        return item.getPersistentDataContainer().has(DataKeys.protection_crystal.getNamespacedKey());
    }

    /**
     * Remove protection from the item.
     * @param item - The item to remove protection from.
     * @return The new item.
     */
    public final ItemStack removeProtection(final ItemStack item) {
        final PersistentDataContainerView view = item.getPersistentDataContainer();

        if (view.has(DataKeys.protected_item.getNamespacedKey())) {
            item.editPersistentDataContainer(container -> {
                container.remove(DataKeys.protected_item.getNamespacedKey());
            });
        }

        final List<Component> lore = item.lore();

        if (lore != null) {
            lore.removeIf(loreComponent -> ColorUtils.toPlainText(loreComponent).contains(ColorUtils.stripStringColour(this.protectionString)));

            item.setData(DataComponentTypes.LORE, ItemLore.lore().addLines(lore).build());
        }

        return item;
    }

    /**
     * Add protection to an item.
     * @param item - The item to add protection to.
     * @return The new item.
     */
    public final ItemStack addProtection(final ItemStack item) {
        final List<Component> itemLore = item.lore();

        List<Component> lore = itemLore != null ? itemLore : new ArrayList<>();

        item.editPersistentDataContainer(container -> {
            container.set(DataKeys.protected_item.getNamespacedKey(), PersistentDataType.BOOLEAN, true);
        });

        lore.add(ColorUtils.legacyTranslateColourCodes(this.protectionString));

        item.setData(DataComponentTypes.LORE, ItemLore.lore().addLines(lore).build());

        return item;
    }
}