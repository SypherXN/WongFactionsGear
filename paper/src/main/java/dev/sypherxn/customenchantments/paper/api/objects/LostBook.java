package dev.sypherxn.customenchantments.paper.api.objects;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import org.bukkit.Color;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LostBook {

    private final int slot;
    private final boolean inGUI;
    private final ItemBuilder displayItem;
    private final int cost;
    private final Currency currency;
    private final boolean useFirework;
    private final List<Color> fireworkColors;
    private final boolean useSound;
    private Sound sound;

    public LostBook(int slot, boolean inGUI, ItemBuilder displayItem, int cost, Currency currency,
    boolean useFirework, List<Color> fireworkColors, boolean useSound, String sound) {
        this.slot = slot - 1;
        this.inGUI = inGUI;
        this.displayItem = displayItem;
        this.cost = cost;
        this.currency = currency;
        this.useFirework = !fireworkColors.isEmpty() && useFirework;
        this.fireworkColors = fireworkColors;

        try { // If the sound doesn't exist it will not error.
            this.sound = Sound.valueOf(sound);
        } catch (Exception e) {
            CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);
            plugin.getServer().getLogger().info(("The sound " + sound + " is not a sound found in this minecraft version."));
            this.sound = null;
        }

        this.useSound = sound != null && useSound;
    }
    
    public int getSlot() {
        return this.slot;
    }
    
    public boolean isInGUI() {
        return this.inGUI;
    }
    
    public ItemBuilder getDisplayItem() {
        return this.displayItem;
    }
    
    public int getCost() {
        return this.cost;
    }
    
    public Currency getCurrency() {
        return this.currency;
    }

    public boolean useFirework() {
        return this.useFirework;
    }
    
    public List<Color> getFireworkColors() {
        return this.fireworkColors;
    }
    
    public boolean playSound() {
        return this.useSound;
    }
    
    public Sound getSound() {
        return this.sound;
    }
    
    public ItemBuilder getLostBook(Category category) {
        return getLostBook(category, 1);
    }

    public ItemBuilder getLostBook(Category category, int amount) {
        final FileConfiguration file = FileKeys.CONFIG.getConfiguration();
        Map<String, String> placeholders = new HashMap<>();

        placeholders.put("%Category%", category.getDisplayItem().getName());

        return new ItemBuilder().setMaterial(file.getString("Settings.LostBook.Item", "BOOK"))
        .setItemModel(file.getString("Settings.LostBook.Model.Namespace", ""), file.getString("Settings.LostBook.Model.Key", ""))
        .setAmount(amount)
        .setName(file.getString("Settings.LostBook.Name", "Error getting name."))
        .setNamePlaceholders(placeholders)
        .setLore(file.getStringList("Settings.LostBook.Lore"))
        .setLorePlaceholders(placeholders)
        .addKey(DataKeys.lost_book.getNamespacedKey(), category.getName());
    }
}