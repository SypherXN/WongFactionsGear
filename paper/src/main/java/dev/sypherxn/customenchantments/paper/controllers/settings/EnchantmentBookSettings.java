package dev.sypherxn.customenchantments.paper.controllers.settings;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.Enchant;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.EnchantedBook;
import dev.sypherxn.customenchantments.paper.api.objects.CEBook;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.Category;
import dev.sypherxn.customenchantments.paper.api.objects.LostBook;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.LoreLines;
import dev.sypherxn.customenchantments.paper.api.utils.NumberUtils;
import dev.sypherxn.customenchantments.paper.api.utils.RegistrySnapshot;
import dev.sypherxn.customenchantments.paper.api.utils.ResolvedEnchantCache;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.api.utils.WeaponEnchantProvider;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class EnchantmentBookSettings {

    /**
     * The poison enchant's current name, and the label its lore carried before
     * the display rename. The old label is also the headshot enchant's name
     * today, so it is only ever read as poison where the poison level says so.
     */
    private static final String POISON_SHOT = "Poison Shot";

    private static final String SNIPER = "Sniper";

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final FusionPaper fusion = this.platform.getFusion();

    private ItemBuilder enchantmentBook;

    private record Registry(RegistrySnapshot<CEnchantment> enchantments, List<Category> categories) {}

    private volatile Registry registry = new Registry(new RegistrySnapshot<>(CEnchantment::getName), List.of());

    // Optional virtual weapon enchants; null means the holder-aware overloads equal the item-only ones.
    private volatile WeaponEnchantProvider weaponEnchantProvider;

    // ponytail: bounded map clear at 2048 entries; swap to LRU/Caffeine only if unique item-enchant strings churn heavily.
    private static final int MAX_PARSED_ENCHANT_CACHE = 2048;
    private final ConcurrentHashMap<String, Map<String, Integer>> parsedEnchantCache = new ConcurrentHashMap<>();

    // Registry- and activation-resolved maps keyed by the exact stored string; see ResolvedEnchantCache.
    private final ResolvedEnchantCache<CEnchantment> resolvedEnchantCache = new ResolvedEnchantCache<>(
            CEnchantment::resolutionEpoch, this::parseStored, CEnchantment::getName, CEnchantment::isActivated,
            // Only the stock class's name and activation are tracked by the epoch; a registered
            // subclass may override either from external state, so its generation resolves live.
            enchant -> enchant.getClass() == CEnchantment.class, MAX_PARSED_ENCHANT_CACHE);

    /**
     *
     * @return True if unsafe enchantments are enabled.
     */
    public boolean useUnsafeEnchantments() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        return config.getBoolean("Settings.EnchantmentOptions.UnSafe-Enchantments", true);
    }

    /**
     * This method converts an ItemStack into a CEBook.
     * @param book The ItemStack you are converting.
     * @return If the book is a CEBook it will return the CEBook object and if not it will return null.
     */
    @Nullable
    public CEBook getCEBook(final ItemStack book) {
        if (book == null) return null;

        final PersistentDataContainerView view = book.getPersistentDataContainer();

        if (!view.has(DataKeys.stored_enchantments.getNamespacedKey())) return null;

        final EnchantedBook data = EnchantedBook.fromJson(view.get(DataKeys.stored_enchantments.getNamespacedKey(), PersistentDataType.STRING));

        if (data == null || data.getName() == null) return null;

        final CEnchantment enchantment = getRegisteredEnchantment(data.getName());

        // A stored name that no longer resolves (e.g. a removed enchant) is not a
        // book any more; never hand callers a CEBook with a null enchantment.
        if (enchantment == null) return null;

        return new CEBook(enchantment, data.getLevel(), book.getAmount()).setSuccessRate(data.getSuccessChance()).setDestroyRate(data.getDestroyChance());
    }

    /**
     * Get a new book that has been scrambled.
     * @param book The old book.
     * @return A new scrambled book.
     */
    @Nullable
    public ItemStack getNewScrambledBook(final ItemStack book) {
        if (book == null) return null;

        final PersistentDataContainerView view = book.getPersistentDataContainer();

        final EnchantedBook data = EnchantedBook.fromJson(view.get(DataKeys.stored_enchantments.getNamespacedKey(), PersistentDataType.STRING));

        if (data == null || data.getName() == null) return null;

        final CEnchantment enchantment = getRegisteredEnchantment(data.getName());

        if (enchantment == null) return null;

        return new CEBook(enchantment, data.getLevel(), EnchantUtils.getHighestEnchantmentCategory(enchantment)).buildBook();
    }

    /**
     * Check if an itemstack is an enchantment book.
     * @param book The item you are checking.
     * @return True if it is and false if not.
     */
    public boolean isEnchantmentBook(final ItemStack book) {
        if (book == null) return false;

        final PersistentDataContainerView view = book.getPersistentDataContainer();

        if (!view.has(DataKeys.stored_enchantments.getNamespacedKey())) return false;

        final String dataString = view.get(DataKeys.stored_enchantments.getNamespacedKey(), PersistentDataType.STRING);
        final EnchantedBook data = EnchantedBook.fromJson(dataString);

        return data != null && data.getName() != null && getRegisteredEnchantment(data.getName()) != null;
    }

    /**
     *
     * @return The current immutable registry snapshot.
     */
    @NotNull
    public List<CEnchantment> getRegisteredEnchantments() {
        return this.registry.enchantments().entries();
    }

    public CEnchantment getRegisteredEnchantment(final String name) {
        return this.registry.enchantments().byName(name);
    }

    public synchronized void publishRegistry(final List<CEnchantment> enchantments, final List<Category> categories) {
        final var next = new RegistrySnapshot<>(CEnchantment::getName);
        next.publish(enchantments);
        this.registry = new Registry(next, List.copyOf(categories));
    }

    public synchronized void registerEnchantment(final CEnchantment enchantment) {
        this.registry.enchantments().add(enchantment);
    }

    public synchronized void unregisterEnchantment(final CEnchantment enchantment) {
        this.registry.enchantments().remove(enchantment);
    }

    /**
     *
     * @return itemBuilder for an enchanted book.
     */
    public ItemBuilder getNormalBook() {
        return new ItemBuilder(this.enchantmentBook);
    }

    /**
     * @return the itemstack of the enchantment book.
     */
    @NotNull
    public ItemStack getEnchantmentBookItem() {
        return new ItemBuilder(this.enchantmentBook).build();
    }

    /**
     *
     * @param enchantmentBook The book data to use for the itemBuilder.
     */
    public void setEnchantmentBook(@NotNull ItemBuilder enchantmentBook) {
        this.enchantmentBook = enchantmentBook;
    }

    /**
     * Reads stored enchantment names and levels from the item's PDC without consulting the
     * registry or activation flags. Returns an immutable map, or an empty map when absent.
     */
    @NotNull
    public Map<String, Integer> getStoredEnchantments(@Nullable final ItemStack item) {
        final String data = storedData(item);

        return data == null ? Collections.emptyMap() : parseStored(data);
    }

    @Nullable
    private static String storedData(@Nullable final ItemStack item) {
        if (item == null || item.isEmpty()) return null;

        final String data = item.getPersistentDataContainer().get(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING);

        return data == null || data.isEmpty() ? null : data;
    }

    @NotNull
    private Map<String, Integer> parseStored(final String data) {
        Map<String, Integer> parsed = this.parsedEnchantCache.get(data);

        if (parsed == null) {
            final Enchant enchants = Enchant.fromJson(data);

            if (enchants == null || enchants.isEmpty()) {
                parsed = Map.of();
            } else {
                final Map<String, Integer> clean = new HashMap<>(enchants.getFullEnchantments().size());
                enchants.getFullEnchantments().forEach((name, level) -> {
                    if (name != null && level != null) clean.put(name, level);
                });
                parsed = Map.copyOf(clean);
            }

            if (this.parsedEnchantCache.size() >= MAX_PARSED_ENCHANT_CACHE) {
                this.parsedEnchantCache.clear();
            }

            this.parsedEnchantCache.put(data, parsed);
        }

        return parsed;
    }

    /**
     * Note: If the enchantment is not active it will not be added to the Map.
     * @param item Item you want to get the enchantments from.
     * @return A Map of all enchantments and their levels on the item.
     */
    @NotNull
    public Map<CEnchantment, Integer> getEnchantments(@Nullable final ItemStack item) {
        final Map<CEnchantment, Integer> resolved = getImmutableEnchantments(item);

        // Collections.emptyMap() is what an item with nothing stored always returned; every
        // other result was a fresh mutable map the caller owns, so keep handing out a copy.
        return resolved == Collections.<CEnchantment, Integer>emptyMap() ? resolved : new HashMap<>(resolved);
    }

    /**
     * Same enchants as {@link #getEnchantments}, but the one cached map every caller shares:
     * unmodifiable, never copied, and answering {@code get(null)} / {@code containsKey(null)}
     * with absent. It is a snapshot, not a live view: it reflects the registry, activation
     * flags and names as of this call, so a hit that must stay consistent should keep the map
     * it resolved rather than call again. Use this on per-hit hot paths; use
     * {@link #getEnchantments} when the caller needs a map it can change.
     *
     * <p>A publish, register/unregister, activation change or rename that has returned is seen
     * by every later call on any thread; a call overlapping one may see either side.
     *
     * @param item Item to read; null or empty yields an empty map.
     * @return Immutable map of active enchantments and their levels.
     */
    @NotNull
    public Map<CEnchantment, Integer> getImmutableEnchantments(@Nullable final ItemStack item) {
        final String data = storedData(item);

        if (data == null) return Collections.emptyMap();

        return this.resolvedEnchantCache.get(data, this.registry.enchantments());
    }

    /**
     * Registers (or with null clears) the source of virtual weapon enchants read by the
     * holder-aware overloads. With none registered those overloads behave exactly like the
     * item-only ones.
     */
    public void setWeaponEnchantProvider(@Nullable final WeaponEnchantProvider provider) {
        this.weaponEnchantProvider = provider;
    }

    /**
     * Holder-aware {@link #getEnchantments(ItemStack)}: the item's stored enchants plus any virtual
     * ones the registered provider grants this holder for this item. Always a map the caller owns,
     * except the empty singleton an enchant-free item always returned.
     */
    @NotNull
    public Map<CEnchantment, Integer> getEnchantments(@Nullable final Player holder, @Nullable final ItemStack item) {
        final Map<CEnchantment, Integer> resolved = getImmutableEnchantments(holder, item);

        return resolved == Collections.<CEnchantment, Integer>emptyMap() ? resolved : new HashMap<>(resolved);
    }

    /**
     * Holder-aware {@link #getImmutableEnchantments(ItemStack)}. Virtual enchants are merged into a
     * fresh per-call map (higher level wins) and never written to the item-keyed caches; when the
     * holder, provider or provider answer is absent this is the item-only shared map, untouched.
     */
    @NotNull
    public Map<CEnchantment, Integer> getImmutableEnchantments(@Nullable final Player holder, @Nullable final ItemStack item) {
        final Map<CEnchantment, Integer> real = getImmutableEnchantments(item);

        final WeaponEnchantProvider provider = this.weaponEnchantProvider;

        if (holder == null || provider == null || item == null || item.isEmpty()) return real;

        final Map<String, Integer> bonus = provider.bonusEnchants(holder, item);

        if (bonus == null || bonus.isEmpty()) return real;

        return WeaponEnchantProvider.merge(real, bonus, this.registry.enchantments().generation(), CEnchantment::isActivated);
    }

    public List<CEnchantment> getEnchantmentsOnItem(final ItemStack item) {
        return new ArrayList<>(getEnchantments(item).keySet());
    }

    /**
     *
     * @param item to check.
     * @return Amount of enchantments on the item.
     */
    public int getEnchantmentAmount(@NotNull ItemStack item, boolean includeVanillaEnchantments) {
        int amount = getEnchantments(item).size();

        if (includeVanillaEnchantments && item.hasData(DataComponentTypes.ENCHANTMENTS)) {
            amount += item.getEnchantments().size();
        }

        return amount;
    }

    /**
     * Get all the categories that can be used.
     * @return List of all the categories.
     */
    @NotNull
    public List<Category> getCategories() {
        return this.registry.categories();
    }

    /**
     * @return The vocabulary one load reads both files with.
     */
    public TuningConfig.Rarities rarities() {
        return new TuningConfig.Rarities(
                FileKeys.ENCHANTMENTS.getConfiguration().get(TuningConfig.RARITY_FORMAT),
                message -> this.fusion.log(Level.WARNING, message));
    }

    /**
     * @param rarities The vocabulary of this load, shared with the enchant
     *                 loader so the two can never disagree or warn twice.
     * @return The categories config.yml declares.
     */
    public List<Category> buildCategories(final TuningConfig.Rarities rarities) {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        final ConfigurationSection section = config.getConfigurationSection("Categories");

        if (section == null) {
            this.fusion.log(Level.WARNING, "The categories section cannot be found in config.yml, It's possible the file is badly formatted!");

            return List.of();
        }

        final List<Category> categories = new ArrayList<>();
        for (String category : section.getKeys(false)) {
            String path = "Categories." + category;

            final String identity = rarities.category(category, path);

            // A name this Rarity-Format does not know was warned about; keeping
            // it would publish a tier no loader could resolve.
            if (identity == null) continue;

            LostBook lostBook = new LostBook(
                    config.getInt(path + ".LostBook.Slot", -1),
                    config.getBoolean(path + ".LostBook.InGUI", false),
                    new ItemBuilder()
                            .setMaterial(config.getString(path + ".LostBook.Item", "BOOK"))
                            .setItemModel(config.getString(path + ".LostBook.Model.Namespace", ""), config.getString(path + ".LostBook.Model.Key", ""))
                            .setPlayerName(config.getString(path + ".LostBook.Player", ""))
                            .setName(config.getString(path + ".LostBook.Name", "Error getting name."))
                            .setLore(config.getStringList(path + ".LostBook.Lore"))
                            .setGlow(config.getBoolean(path + ".LostBook.Glowing", true)),
                    config.getInt(path + ".LostBook.Cost"),
                    Currency.getCurrency(config.getString(path + ".LostBook.Currency")),
                    config.getBoolean(path + ".LostBook.FireworkToggle", false),
                    getColors(config.getString(path + ".LostBook.FireworkColors", "Red, White, Blue")),
                    config.getBoolean(path + ".LostBook.Sound-Toggle", false),
                    config.getString(path + ".LostBook.Sound", "BLOCK_ANVIL_PLACE"));

            categories.add(new Category(
                    category,
                    identity,
                    config.getInt(path + ".Slot"),
                    config.getBoolean(path + ".InGUI", true),
                    new ItemBuilder()
                            .setMaterial(config.getString(path + ".Item", ColorUtils.getRandomPaneColor().getName()))
                            .setItemModel(config.getString(path + ".Model.Namespace", ""), config.getString(path + ".Model.Key", ""))
                            .setPlayerName(config.getString(path + ".Player", ""))
                            .setName(config.getString(path + ".Name", "Error getting name."))
                            .setLore(config.getStringList(path + ".Lore"))
                            .setGlow(config.getBoolean(path + ".Glowing", false)),
                    config.getInt(path + ".Cost"),
                    Currency.getCurrency(config.getString(path + ".Currency")),
                    config.getInt(path + ".Rarity"),
                    lostBook,
                    config.getInt(path + ".EnchOptions.SuccessPercent.Max"),
                    config.getInt(path + ".EnchOptions.SuccessPercent.Min"),
                    config.getInt(path + ".EnchOptions.DestroyPercent.Max"),
                    config.getInt(path + ".EnchOptions.DestroyPercent.Min"),
                    config.getBoolean(path + ".EnchOptions.MaxLvlToggle"),
                    config.getInt(path + ".EnchOptions.LvlRange.Max"),
                    config.getInt(path + ".EnchOptions.LvlRange.Min")));
        }
        return categories;
    }

    /**
     * @param name The name of the category you want, in either the file's
     *             spelling or the canonical rarity name.
     * @return The category object.
     */
    @Nullable
    public Category getCategory(String name) {
        for (Category category : getCategories()) {
            if (category.getName().equalsIgnoreCase(name)) return category;
        }

        // The file's own spelling wins, so a persisted category name such as a
        // lost book's "Legendary" still means the tier it was written for.
        for (Category category : getCategories()) {
            if (category.getIdentity().equalsIgnoreCase(name)) return category;
        }

        return null;
    }

    private List<Color> getColors(String string) {
        List<Color> colors = new ArrayList<>();
        ColorUtils.color(colors, string);

        return colors;
    }

    /**
     * @param item Item you are getting the level from.
     * @param enchant The enchantment you want the level from.
     * @return The level the enchantment has.
     */
    public int getLevel(@NotNull final ItemStack item, @NotNull final CEnchantment enchant) {
        final String data = item.getPersistentDataContainer().get(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING);

        final Enchant stored = data == null ? null : Enchant.fromJson(data);
        final Integer storedLevel = stored == null ? null : stored.getLevel(enchant.getName());

        // Absent enchant (or an unreadable payload) is level 0; never unbox a null.
        int level = storedLevel == null ? 0 : storedLevel;

        if (!useUnsafeEnchantments() && level > enchant.getMaxLevel()) level = enchant.getMaxLevel();

        return level;
    }

    /**
     * G9: the poison enchant used to display as "Sniper" and now shows as
     * "Poison Shot". Items written before the display rename still carry the
     * old label, so removal matches both spellings for that enchant only. This
     * is a single rename exception, not a general alias system.
     */
    public static boolean matchesLore(final Component line, final CEnchantment enchant, final Enchant stored) {
        return matchesLore(ColorUtils.toPlainText(line), enchant.getName(), ColorUtils.stripStringColour(enchant.getCustomName()), stored);
    }

    /**
     * The colour-free body of {@link #matchesLore(Component, CEnchantment, Enchant)},
     * so the rename rules can be pinned without a CEnchantment.
     *
     * @param plain The line's text with colour codes removed.
     * @param enchantName The enchant's registry name.
     * @param strippedCustomName The enchant's display name with colour codes removed.
     * @param stored The item's stored enchantments, already migrated.
     * @return True when the line belongs to the enchant.
     */
    static boolean matchesLore(final String plain, final String enchantName, final String strippedCustomName, final Enchant stored) {
        // The headshot's display name is also the poison enchant's label before
        // the display rename, so both enchants' lines read "Sniper <level>". When
        // the item stores poison and not the headshot, such a line is the poison
        // line and the headshot must not claim it.
        if (SNIPER.equals(enchantName) && stored.hasEnchantment(POISON_SHOT) && !stored.hasEnchantment(SNIPER)) return false;

        if (LoreLines.isEnchantLine(plain, strippedCustomName)) return true;

        return POISON_SHOT.equals(enchantName) && isLegacyPoisonLine(plain, stored.getLevel(POISON_SHOT));
    }

    private static boolean isLegacyPoisonLine(final String plain, final Integer storedLevel) {
        return storedLevel != null && plain.equals(SNIPER + " " + NumberUtils.convertLevelString(storedLevel));
    }

    private boolean rewriteLegacyPoisonLore(final List<Component> lore, final Enchant stored) {
        final Integer level = stored.getLevel(POISON_SHOT);
        if (level == null) return false;

        // "Sniper <level>" is the headshot enchant's own line today. When that
        // enchant is on the item the line is its, so rewriting it would trade
        // the headshot's line for a duplicate poison one.
        if (stored.hasEnchantment(SNIPER)) return false;

        final CEnchantment poison = getRegisteredEnchantment(POISON_SHOT);
        if (poison == null) return false;

        boolean changed = false;
        for (int i = 0; i < lore.size(); i++) {
            if (!isLegacyPoisonLine(ColorUtils.toPlainText(lore.get(i)), level)) continue;
            lore.set(i, ColorUtils.legacyTranslateColourCodes(poison.getCustomName() + " " + NumberUtils.convertLevelString(level)));
            changed = true;
        }
        return changed;
    }

    /**
     * @param itemStack Item you want to remove the enchantment from.
     * @param enchant Enchantment you want removed.
     * @return Item without the enchantment.
     */
    public @NotNull ItemStack removeEnchantment(@NotNull final ItemStack itemStack, @NotNull final CEnchantment enchant) {
        removeEnchantments(itemStack, List.of(enchant));
        return itemStack;
    }

    public void removeEnchantments(@NotNull ItemStack itemStack, @NotNull List<CEnchantment> enchants) {
        final PersistentDataContainerView view = itemStack.getPersistentDataContainer();

        final boolean hadKey = view.has(DataKeys.enchantments.getNamespacedKey());

        // An empty, invalid or "null" payload parses to null; treat it as nothing stored.
        final Enchant parsed = hadKey ? Enchant.fromJson(view.get(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING)) : null;
        final Enchant data = parsed != null ? parsed : new Enchant(new HashMap<>());

        final List<Component> lore = itemStack.lore();
        boolean loreChanged = false;
        for (final CEnchantment enchant : enchants) {
            if (lore != null) loreChanged |= LoreLines.removeFirst(lore, line -> matchesLore(line, enchant, data));
            data.removeEnchantment(enchant.getName());
        }
        if (lore != null && (rewriteLegacyPoisonLore(lore, data) || loreChanged)) {
            itemStack.setData(DataComponentTypes.LORE, ItemLore.lore().addLines(lore).build());
        }

        if (data.isEmpty()) {
            // Never write an empty payload: it would stamp an item that never had the key
            // and stop it stacking. Only drop the key when it was there.
            if (hadKey) {
                itemStack.editPersistentDataContainer(container -> {
                    container.remove(DataKeys.enchantments.getNamespacedKey());
                });
            }
        } else {
            itemStack.editPersistentDataContainer(container -> {
                container.set(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING, Methods.getGson().toJson(data));
            });
        }
    }
}
