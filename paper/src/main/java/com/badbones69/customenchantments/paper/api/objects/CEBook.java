package com.badbones69.customenchantments.paper.api.objects;

import com.badbones69.customenchantments.paper.CrazyEnchantments;
import com.badbones69.customenchantments.paper.Methods;
import com.badbones69.customenchantments.paper.Starter;
import com.badbones69.customenchantments.paper.api.enums.keys.FileKeys;
import com.badbones69.customenchantments.paper.api.enums.pdc.DataKeys;
import com.badbones69.customenchantments.paper.api.enums.pdc.EnchantedBook;
import com.badbones69.customenchantments.paper.api.builders.ItemBuilder;
import com.badbones69.customenchantments.paper.api.utils.ColorUtils;
import com.badbones69.customenchantments.paper.api.utils.NumberUtils;
import com.badbones69.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class CEBook {

    @NotNull
    private final CrazyEnchantments plugin = JavaPlugin.getPlugin(CrazyEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private CEnchantment enchantment;
    private int amount;
    private int level;
    private boolean glowing;
    private int destroyRate;
    private int successRate;
    
    /**
     * @param enchantment Enchantment you want.
     */
    public CEBook(CEnchantment enchantment) {
        this(enchantment, 1, 1);
    }
    
    /**
     * @param enchantment Enchantment you want.
     * @param level Tier of the enchantment.
     */
    public CEBook(CEnchantment enchantment, int level) {
        this(enchantment, level, 1);
    }
    
    /**
     * @param enchantment Enchantment you want.
     * @param level Tier of the enchantment.
     * @param amount Amount of books you want.
     */
    public CEBook(CEnchantment enchantment, int level, int amount) {
        this.enchantment = enchantment;
        this.amount = amount;
        this.level = level;

        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        this.glowing = config.getBoolean("Settings.Enchantment-Book-Glowing", true);
        int successMax = config.getInt("Settings.BlackScroll.SuccessChance.Max", 100);
        int successMin = config.getInt("Settings.BlackScroll.SuccessChance.Min", 0);
        int destroyMax = config.getInt("Settings.BlackScroll.DestroyChance.Max", 100);
        int destroyMin = config.getInt("Settings.BlackScroll.DestroyChance.Min", 0);
        final Random random = new Random();
        this.destroyRate = rollRate(destroyMin, destroyMax, random);
        this.successRate = rollRate(successMin, successMax, random);
    }

    /**
     * Rolls one rate from the configured bounds with both ends inclusive, so 0 and 100 are both reachable.
     *
     * <p>Bounds are clamped to 0-100 and swapped when inverted, so a hand-edited config cannot create
     * an impossible rate. Each rate gets its own draw.</p>
     *
     * @param min The configured minimum percent.
     * @param max The configured maximum percent.
     * @param random The random source.
     * @return A percent between the bounds, both ends inclusive.
     */
    static int rollRate(final int min, final int max, final Random random) {
        final int low = Math.max(0, Math.min(100, Math.min(min, max)));
        final int high = Math.max(0, Math.min(100, Math.max(min, max)));

        return low + random.nextInt(high - low + 1);
    }
    
    /**
     * @param enchantment Enchantment you want.
     * @param level Tier of the enchantment.
     * @param category The category for the rates.
     */
    public CEBook(CEnchantment enchantment, int level, Category category) {
        this(enchantment, level, 1, category);
    }
    
    /**
     * @param enchantment Enchantment you want.
     * @param level Tier of the enchantment.
     * @param amount Amount of books you want.
     * @param category The category for the rates.
     */
    public CEBook(CEnchantment enchantment, int level, int amount, Category category) {
        this.enchantment = enchantment;
        this.amount = amount;
        this.level = level;
        this.glowing = FileKeys.CONFIG.getConfiguration().getBoolean("Settings.Enchantment-Book-Glowing", true);
        this.destroyRate = this.methods.percentPick(category.getMaxDestroyRate(), category.getMinDestroyRate());
        this.successRate = this.methods.percentPick(category.getMaxSuccessRate(), category.getMinSuccessRate());
    }
    
    /**
     * @param enchantment Enchantment you want.
     * @param level Tier of the enchantment.
     * @param amount Amount of books you want.
     * @param destroyRate The rate of the destroy rate.
     * @param successRate The rate of the success rate.
     */
    public CEBook(CEnchantment enchantment, int level, int amount, int destroyRate, int successRate) {
        this.enchantment = enchantment;
        this.amount = amount;
        this.level = level;
        this.glowing = FileKeys.CONFIG.getConfiguration().getBoolean("Settings.Enchantment-Book-Glowing", true);
        this.destroyRate = destroyRate;
        this.successRate = successRate;
    }
    
    /**
     * Get the CEEnchantment.
     * @return The CEEnchantment.
     */
    public CEnchantment getEnchantment() {
        return this.enchantment;
    }
    
    /**
     * @param enchantment Set the enchantment.
     */
    public CEBook setEnchantment(CEnchantment enchantment) {
        this.enchantment = enchantment;

        return this;
    }
    
    /**
     * If the item will be glowing or not.
     * @return True if glowing and false if not.
     */
    public boolean getGlowing() {
        return this.glowing;
    }
    
    /**
     * @param toggle Toggle on or off the glowing effect.
     */
    public CEBook setGlowing(boolean toggle) {
        this.glowing = toggle;

        return this;
    }
    
    /**
     * Get the amount of the item.
     * @return The amount that it will be as an ItemStack.
     */
    public int getAmount() {
        return this.amount;
    }
    
    /**
     * @param amount Set the amount of books.
     */
    public CEBook setAmount(int amount) {
        this.amount = amount;

        return this;
    }
    
    /**
     * Get the level of the book.
     * @return The level of the book.
     */
    public int getLevel() {
        return this.level;
    }
    
    /**
     * @param level Set the tier of the enchantment.
     */
    public CEBook setLevel(int level) {
        this.level = level;

        return this;
    }
    
    /**
     * Get the destroy rate on the book.
     * @return Destroy rate of the book or the override value if set in config.yml
     */
    public int getDestroyRate() {
        return this.starter.getCrazyManager().getCEFailureOverride() == -1 ? this.destroyRate : this.starter.getCrazyManager().getCEFailureOverride();
    }
    
    /**
     * @param destroyRate Set the destroy rate on the book.
     */
    public CEBook setDestroyRate(int destroyRate) {
        this.destroyRate = destroyRate;

        return this;
    }
    
    /**
     * Get the success rate on the book.
     * @return The success rate of the book or the override value if set in config.yml.
     */
    public int getSuccessRate() {
        return this.starter.getCrazyManager().getCESuccessOverride() == -1 ? this.successRate : this.starter.getCrazyManager().getCESuccessOverride();
    }
    
    /**
     * @param successRate Set the success rate on the book.
     */
    public CEBook setSuccessRate(int successRate) {
        this.successRate = successRate;

        return this;
    }
    
    /**
     * @return Return the book as an ItemBuilder.
     */
    public ItemBuilder getItemBuilder() {
        final String customName = this.enchantment.getCustomName();
        final String colour = ColorUtils.firstColour(customName);
        // Bold after the colour: a colour code clears formatting, so §l must come second.
        String name = (colour == null ? customName : colour + "§l" + ColorUtils.stripStringColour(customName)) + " " + NumberUtils.convertLevelString(level);
        List<String> lore = new ArrayList<>();

        final YamlConfiguration configuration = FileKeys.CONFIG.getConfiguration();

        for (String bookLine : configuration.getStringList("Settings.EnchantmentBookLore")) {
            if (bookLine.contains("%Description%") || bookLine.contains("%description%")) {
                for (String enchantmentLine : this.enchantment.getInfoDescription()) {
                    lore.add(ColorUtils.color(enchantmentLine));
                }
            } else {
                lore.add(ColorUtils.color(bookLine)
                .replace("%Destroy_Rate%", String.valueOf(this.destroyRate)).replace("%destroy_rate%", String.valueOf(this.destroyRate))
                .replace("%Success_Rate%", String.valueOf(this.successRate)).replace("%success_rate%", String.valueOf(this.successRate)));
            }
        }

        return this.enchantmentBookSettings.getNormalBook().setAmount(this.amount).setName(name).setLore(lore).setGlow(this.glowing);
    }
    
    /**
     * @return Return the book as an ItemStack.
     */
    public ItemStack buildBook() {
        return getItemBuilder().addKey(DataKeys.stored_enchantments.getNamespacedKey(), Methods.getGson().toJson(new EnchantedBook(this.enchantment.getName(), this.successRate, this.destroyRate, this.level), EnchantedBook.class)).build();
    }

    /**
     *
     * @return True if the success rate was successful.
     */
    public boolean roleSuccess() {
        return methods.randomPicker(this.getSuccessRate(), 100);
    }

    /**
     *
     * @return True if the destroy rate was successful.
     */
    public boolean roleDestroy() {
        return methods.randomPicker(this.getDestroyRate(), 100);
    }

}