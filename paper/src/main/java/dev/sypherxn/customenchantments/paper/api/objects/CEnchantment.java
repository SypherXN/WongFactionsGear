package dev.sypherxn.customenchantments.paper.api.objects;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.events.RegisteredCEnchantmentEvent;
import dev.sypherxn.customenchantments.paper.api.events.UnregisterCEnchantmentEvent;
import dev.sypherxn.customenchantments.paper.api.objects.enchants.EnchantmentType;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.api.utils.ProcMath;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Sound;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public class CEnchantment {

    /**
     * Advances after every name or activation change on any enchant, registered or not.
     * Cached item-to-enchant resolutions are tagged with the value read before they were
     * built, so a setter that has returned invalidates them for every later lookup. Each
     * setter writes its field first and advances this second.
     */
    private static final AtomicLong RESOLUTION_EPOCH = new AtomicLong();

    /** @return The current resolution epoch; see {@link #setName} and {@link #setActivated}. */
    public static long resolutionEpoch() {
        return RESOLUTION_EPOCH.get();
    }

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private String name;
    private String customName;
    private boolean activated;
    private int maxLevel;
    private String infoName;
    private int chance;
    private int chanceIncrease;
    private List<String> infoDescription;
    private final List<Category> categories;
    private EnchantmentType enchantmentType;
    private final CEnchantment instance;
    private Sound sound;
    private List<String> conflicts;

    public CEnchantment(String name) {
        this.instance = this;
        this.name = name;
        this.customName = name;
        this.activated = true;
        this.maxLevel = 3;
        this.infoName = ColorUtils.color("&7" + name);
        this.chance = 0;
        this.chanceIncrease = 0;
        this.infoDescription = new ArrayList<>();
        this.categories = new ArrayList<>();
        this.enchantmentType = null;
        this.sound = Sound.ENTITY_PLAYER_LEVELUP;
        this.conflicts = new ArrayList<>();
    }

    public List<String> getConflicts() {
        return this.conflicts;
    }

    public CEnchantment setConflicts(List<String> conflicts) {
        this.conflicts = conflicts;
        return this;
    }

    /**
     * Check if this enchantment conflicts with another enchantment.
     *
     * @param other The enchantment to check against
     * @return True if there is a conflict.
     */
    public boolean conflictsWith(CEnchantment other) {
        return conflicts.contains(other.name);
    }

    @NotNull
    public Sound getSound() {
        return this.sound;
    }

    public CEnchantment setSound(String soundString) {
        if (soundString == null || soundString.isBlank()) {
            this.sound = Sound.ENTITY_PLAYER_LEVELUP;

            return this;
        }

        try {
            this.sound = Sound.valueOf(soundString);
        } catch (IllegalArgumentException e) {
            this.sound = Sound.ENTITY_PLAYER_LEVELUP;
        }

        return this;
    }

    public String getName() {
        return this.name;
    }

    public CEnchantment setName(String name) {
        this.name = name;
        RESOLUTION_EPOCH.incrementAndGet();

        return this;
    }

    public String getCustomName() {
        return this.customName;
    }

    public CEnchantment setCustomName(String customName) {
        this.customName = customName;

        return this;
    }

    /**
     * Recolours the display name to the enchant's tier colour, so the book name
     * and the gear lore line match the category. The colour is taken from the
     * category's own GUI name in config.yml, so a renamed or custom tier follows
     * automatically.
     *
     * @return This enchantment.
     */
    public CEnchantment applyRarityColour() {
        final String colour = this.categories.isEmpty() ? null : this.categories.get(0).getColour();

        if (colour == null) return this;

        setInfoName(colour + "§l" + ColorUtils.stripStringColour(this.infoName));

        return setCustomName(colour + ColorUtils.stripStringColour(this.customName));
    }

    public boolean isActivated() {
        return this.activated;
    }

    public CEnchantment setActivated(boolean activated) {
        this.activated = activated;
        RESOLUTION_EPOCH.incrementAndGet();

        return this;
    }

    public int getMaxLevel() {
        return this.maxLevel;
    }

    public CEnchantment setMaxLevel(int maxLevel) {
        this.maxLevel = maxLevel;

        return this;
    }

    public String getInfoName() {
        return this.infoName;
    }

    public CEnchantment setInfoName(String infoName) {
        this.infoName = ColorUtils.color(infoName);

        return this;
    }

    public int getChance() {
        return this.chance;
    }

    public CEnchantment setChance(int chance) {
        this.chance = chance;

        return this;
    }

    public int getChanceIncrease() {
        return this.chanceIncrease;
    }

    public CEnchantment setChanceIncrease(int chanceIncrease) {
        this.chanceIncrease = chanceIncrease;

        return this;
    }

    public boolean hasChanceSystem() {
        return this.chance > 0;
    }

    public boolean chanceSuccessful(int enchantmentLevel) {
        return this.chanceSuccessful(enchantmentLevel, 1.0);
    }

    public boolean chanceSuccessful(int enchantmentLevel, double multiplier) {
        final int roll = this.methods.getRandomNumber(0, 100);
        final ProcMath.Rule rule = ProcMath.ruleFor(this.name);

        return ProcMath.succeeds(rule, this.chance, this.chanceIncrease, enchantmentLevel, multiplier, roll);
    }

    public List<String> getInfoDescription() {
        return this.infoDescription;
    }

    public CEnchantment setInfoDescription(List<String> infoDescription) {
        List<String> info = new ArrayList<>();

        infoDescription.forEach(lore -> info.add(ColorUtils.color(lore)));

        this.infoDescription = info;

        return this;
    }

    public CEnchantment addCategory(Category category) {
        if (category != null) this.categories.add(category);

        return this;
    }

    public List<Category> getCategories() {
        return this.categories;
    }

    /**
     * Pins this enchant's tier to one category, replacing the Categories read
     * from Enchantments.yml. Used by the optional Rarity override.
     *
     * @param category The category the enchant now counts as; null is ignored.
     * @return This enchantment.
     */
    public CEnchantment setRarity(Category category) {
        if (category == null) return this;

        this.categories.clear();
        this.categories.add(category);

        return this;
    }

    public CEnchantment setCategories(List<String> categories) {

        for (String categoryString : categories) {
            Category category = this.enchantmentBookSettings.getCategory(categoryString);

            if (category != null) this.categories.add(category);
        }

        return this;
    }

    public EnchantmentType getEnchantmentType() {
        return this.enchantmentType;
    }

    /**
     * Checks if this cEnchantment may be applied to the given {@link
     * ItemStack}.
     *
     * @param item Item to test
     * @return True if the cEnchantment may be applied, otherwise False
     */
    public boolean canEnchantItem(@NotNull ItemStack item) {
        return this.enchantmentType != null && this.enchantmentType.canEnchantItem(item);
    }

    public CEnchantment setEnchantmentType(EnchantmentType enchantmentType) {
        this.enchantmentType = enchantmentType;

        return this;
    }

    public void registerEnchantment() {
        RegisteredCEnchantmentEvent event = new RegisteredCEnchantmentEvent(this.instance);
        this.plugin.getServer().getPluginManager().callEvent(event);
        this.customManager.registerEnchantment(this.instance);

        if (this.enchantmentType != null) this.enchantmentType.addEnchantment(this.instance);

        this.categories.forEach(category -> category.addEnchantment(this.instance));
    }

    public void unregisterEnchantment() {
        UnregisterCEnchantmentEvent event = new UnregisterCEnchantmentEvent(this.instance);
        this.plugin.getServer().getPluginManager().callEvent(event);
        this.customManager.unregisterEnchantment(this.instance);

        if (this.enchantmentType != null) this.enchantmentType.removeEnchantment(this.instance);

        this.categories.forEach(category -> category.addEnchantment(this.instance));
    }
}
