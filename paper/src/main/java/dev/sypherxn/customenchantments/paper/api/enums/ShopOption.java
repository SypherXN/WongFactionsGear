package dev.sypherxn.customenchantments.paper.api.enums;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Level;

public enum ShopOption {
    
    GKITZ("GKitz", "GKitz", "Name", "Lore", false),
    BLACKSMITH("BlackSmith", "BlackSmith", "Name", "Lore", false),
    TINKER("Tinker", "Tinker", "Name", "Lore", false),
    INFO("Info", "Info", "Name", "Lore", false),
    
    PROTECTION_CRYSTAL("ProtectionCrystal", "ProtectionCrystal", "GUIName", "GUILore", true),
    SUCCESS_DUST("SuccessDust", "Dust.SuccessDust", "GUIName", "GUILore", true),
    DESTROY_DUST("DestroyDust", "Dust.DestroyDust", "GUIName", "GUILore", true),
    SCRAMBLER("Scrambler", "Scrambler", "GUIName", "GUILore", true),
    
    BLACK_SCROLL("BlackScroll", "BlackScroll", "GUIName", "Lore", true),
    WHITE_SCROLL("WhiteScroll", "WhiteScroll", "GUIName", "Lore", true),
    TRANSMOG_SCROLL("TransmogScroll", "TransmogScroll", "GUIName", "Lore", true),
    SLOT_CRYSTAL("Slot_Crystal", "Slot_Crystal", "GUIName", "GUILore", true);
    
    private static volatile Map<ShopOption, Option> shopOptions = Map.of();
    private final String optionPath;
    private final String path;
    private final String namePath;
    private final String lorePath;
    private Option option;
    private final boolean buyable;
    
    ShopOption(String optionPath, String path, String namePath, String lorePath, boolean buyable) {
        this.optionPath = optionPath;
        this.path = path;
        this.namePath = namePath;
        this.lorePath = lorePath;
        this.buyable = buyable;
    }

    @NotNull
    private final static CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);
    
    public static void loadShopOptions() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();
        final Map<ShopOption, Option> previous = shopOptions;
        final Map<ShopOption, Option> next = new EnumMap<>(ShopOption.class);

        for (ShopOption shopOption : values()) {
            String itemPath = "Settings." + shopOption.getPath() + ".";
            String costPath = "Settings.Costs." + shopOption.getOptionPath() + ".";

            try {
                next.put(shopOption, new Option(new ItemBuilder()
                .setName(config.getString(itemPath + shopOption.getNamePath(), "Error getting name."))
                .setLore(config.getStringList(itemPath + shopOption.getLorePath()))
                .setMaterial(config.getString(itemPath + "Item", "CHEST"))
                .setItemModel(config.getString(itemPath + "Model.Namespace", ""), config.getString(itemPath + "Model.Key", ""))
                .setPlayerName(config.getString(itemPath + "Player", ""))
                .setGlow(config.getBoolean(itemPath + "Glowing", false)),
                config.getInt(itemPath + "Slot", 1) - 1,
                config.getBoolean(itemPath + "InGUI", true),
                config.getInt(costPath + "Cost", 100),
                Currency.getCurrency(config.getString(costPath + "Currency", "Vault"))));
            } catch (Exception exception) {
                plugin.getLogger().log(Level.SEVERE, "The option " + shopOption.getOptionPath() + " has failed to load.", exception);

                final Option old = previous.get(shopOption);
                next.put(shopOption, old != null ? old : fallbackOption());
            }
        }

        shopOptions = Map.copyOf(next);
    }

    private static Option fallbackOption() {
        return new Option(new ItemBuilder().setMaterial("CHEST").setName("Error getting name."),
                0, false, 0, Currency.VAULT);
    }

    private Option option() {
        final Option option = shopOptions.get(this);
        return option != null ? option : fallbackOption();
    }
    
    public ItemStack getItem() {
        return getItemBuilder().build();
    }
    
    public ItemBuilder getItemBuilder() {
        return option().itemBuilder();
    }
    
    public int getSlot() {
        return option().slot();
    }
    
    public boolean isInGUI() {
        return option().inGUI();
    }
    
    public int getCost() {
        return option().cost();
    }
    
    public Currency getCurrency() {
        return option().currency();
    }
    
    private String getOptionPath() {
        return this.optionPath;
    }
    
    private String getPath() {
        return this.path;
    }
    
    private String getNamePath() {
        return this.namePath;
    }
    
    private String getLorePath() {
        return this.lorePath;
    }
    
    public boolean isBuyable() {
        return this.buyable;
    }

    private record Option(ItemBuilder itemBuilder, int slot, boolean inGUI, int cost, Currency currency) {}
}