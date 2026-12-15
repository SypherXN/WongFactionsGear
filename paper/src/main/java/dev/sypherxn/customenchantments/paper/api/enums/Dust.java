package dev.sypherxn.customenchantments.paper.api.enums;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DustData;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer.TinkererManager;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

public enum Dust {
    
    SUCCESS_DUST("Success-Dust", "SuccessDust", Arrays.asList("s", "success")),
    DESTROY_DUST("Destroy-Dust", "DestroyDust", Arrays.asList("d", "destroy")),
    MYSTERY_DUST("Mystery-Dust", "MysteryDust", Arrays.asList("m", "mystery")),
    FAILED_DUST("Failed-Dust", "FailedDust", Arrays.asList("f", "failed"));
    
    private static final HashMap<Dust, ItemBuilder> itemBuilderDust = new HashMap<>();
    private final String name;
    private final String configName;
    private final List<String> knownNames;
    private final int max;
    private final int min;

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Methods methods = this.plugin.getStarter().getMethods();
    
    Dust(String name, String configName, List<String> knowNames) {
        this.name = name;
        this.knownNames = knowNames;
        this.configName = configName;
        
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();
        
        final int configuredMax = config.getInt("Settings.Dust." + configName + ".PercentRange.Max", TinkererManager.MAX_TIERED_DUST_PERCENT);
        final int configuredMin = config.getInt("Settings.Dust." + configName + ".PercentRange.Min", configuredMax);

        this.max = TinkererManager.clampDustRangeMax(configuredMin, configuredMax);
        this.min = TinkererManager.clampDustRangeMin(configuredMin, configuredMax);
    }
    
    public static void loadDust() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        itemBuilderDust.clear();

        for (Dust dust : values()) {
            String path = "Settings.Dust." + dust.getConfigName() + ".";
            Dust.itemBuilderDust.put(dust, new ItemBuilder()
            .setName(config.getString(path + "Name", "Error getting name."))
            .setLore(config.getStringList(path + "Lore"))
            .setItemModel(config.getString(path + "Model.Namespace", ""), config.getString(path + "Model.Key", ""))
            .setMaterial(config.getString(path + "Item", "GLOWSTONE_DUST")));
        }
    }
    
    public static Dust getFromName(String nameString) {
        for (Dust dust : Dust.values()) {
            if (dust.getKnownNames().contains(nameString.toLowerCase()) ||
            dust.getConfigName().contains(nameString)) return dust;
        }

        return null;
    }
    
    public String getName() {
        return this.name;
    }
    
    public List<String> getKnownNames() {
        return this.knownNames;
    }
    
    public String getConfigName() {
        return this.configName;
    }
    
    public ItemStack getDust() {
        return getDust(1);
    }
    
    public ItemStack getDust(int amount) {
        return getDust(rollPercent(this.min, this.max), amount);
    }

    private int rollPercent(final int min, final int max) {
        final int low = Math.min(min, max);
        final int high = Math.max(min, max);

        return this.methods.percentPick(high + 1, low);
    }

    public ItemStack getDust(final int percent, final int amount) {
        return getDust(percent, amount, false);
    }

    /**
     * @param percent      The highest potency this dust may roll.
     * @param amount       Stack size.
     * @param rollFromZero True for tinkered book rewards, whose potency range
     *                     includes 0; false keeps the legacy 1..percent roll.
     */
    public ItemStack getDust(final int percent, final int amount, final boolean rollFromZero) {
        return getDust(percent, amount, rollFromZero, null, null);
    }

    public ItemStack getDust(final int percent, final int amount, final boolean rollFromZero, final String tier, final Integer rollMinimum) {
        final TinkererManager.DustIssuance issuance = TinkererManager.issueDust(
                getConfigName(), this.min, this.max, percent, rollFromZero, tier, rollMinimum);
        final String tierLabel = TinkererManager.colorDustTier(tier);
        final ItemStack item = new ItemBuilder(itemBuilderDust.get(this))
                .addNamePlaceholder("%tier%", tierLabel)
                .addLorePlaceholder("%Percent%", issuance.lorePercent())
                .addLorePlaceholder("%tier%", tierLabel)
                .setAmount(amount)
                .build();

        if (Objects.equals(getName(), FAILED_DUST.getName())) return item;

        item.editPersistentDataContainer(container -> container.set(DataKeys.dust.getNamespacedKey(), PersistentDataType.STRING, Methods.getGson().toJson(issuance.data())));

        return item;
    }
}