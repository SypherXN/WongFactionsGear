package dev.sypherxn.customenchantments.paper.api.managers;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.ShopOption;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.objects.Category;
import dev.sypherxn.customenchantments.paper.api.objects.LostBook;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

//todo() redo this
public class ShopManager {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private String inventoryName;
    private int inventorySize;
    private boolean enchantmentTableShop;
    private final Map<ItemBuilder, Integer> customizerItems = new HashMap<>();
    private final Map<ItemBuilder, Integer> shopItems = new HashMap<>();
    
    static boolean isValidSlot(final int slot, final int inventorySize) {
        return slot >= 0 && slot < inventorySize;
    }

    public void load() {
        this.customizerItems.clear();
        this.shopItems.clear();
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();
        this.inventoryName = ColorUtils.color(config.getString("Settings.InvName", "&4&l&nCustom Enchanter"));
        this.inventorySize = config.getInt("Settings.GUISize", 54);
        this.enchantmentTableShop = config.getBoolean("Settings.EnchantmentOptions.Right-Click-Enchantment-Table", false);

        for (String customItemString : config.getStringList("Settings.GUICustomization")) {
            int slot = 0;

            for (String option : customItemString.split(", ")) {
                if (option.contains("Slot:")) {
                    option = option.replace("Slot:", "");
                    slot = Integer.parseInt(option);
                    break;
                }
            }

            slot--;

            if (!isValidSlot(slot, this.inventorySize)) continue;

            this.customizerItems.put(ItemBuilder.convertString(customItemString), slot);
        }

        for (Category category : this.enchantmentBookSettings.getCategories()) {
            if (category.isInGUI()) {
                if (!isValidSlot(category.getSlot(), this.inventorySize)) continue;

                this.shopItems.put(category.getDisplayItem(), category.getSlot());
            }

            LostBook lostBook = category.getLostBook();

            if (lostBook.isInGUI()) {
                if (!isValidSlot(lostBook.getSlot(), this.inventorySize)) continue;

                this.shopItems.put(lostBook.getDisplayItem(), lostBook.getSlot());
            }
        }

        for (ShopOption option : ShopOption.values()) {
            if (option.isInGUI()) {
                if (!isValidSlot(option.getSlot(), this.inventorySize)) continue;

                this.shopItems.put(option.getItemBuilder(), option.getSlot());
            }
        }
    }

    public Map<ItemBuilder, Integer> getShopItems() {
        return Collections.unmodifiableMap(this.shopItems);
    }

    public Map<ItemBuilder, Integer> getCustomizerItems() {
        return Collections.unmodifiableMap(this.customizerItems);
    }

    public String getInventoryName() {
        return this.inventoryName;
    }
    
    public int getInventorySize() {
        return this.inventorySize;
    }
    
    public boolean isEnchantmentTableShop() {
        return this.enchantmentTableShop;
    }
}