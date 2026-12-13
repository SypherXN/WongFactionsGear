package dev.durabilitymodifier;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * One entry of the {@code rules} list in config.yml. A rule matches when every
 * field it specifies matches; unspecified fields are ignored.
 */
public final class Rule {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final Material material;
    private final String loreContains;
    private final String nameContains;
    private final Integer customModelData;
    private final double multiplier;
    private final Integer maxLoss;

    public Rule(Material material, String loreContains, String nameContains,
                Integer customModelData, double multiplier, Integer maxLoss) {
        this.material = material;
        this.loreContains = loreContains == null ? null : loreContains.toLowerCase();
        this.nameContains = nameContains == null ? null : nameContains.toLowerCase();
        this.customModelData = customModelData;
        this.multiplier = multiplier;
        this.maxLoss = maxLoss;
    }

    public double multiplier() {
        return this.multiplier;
    }

    public Integer maxLoss() {
        return this.maxLoss;
    }

    public boolean matches(Material type, ItemMeta meta) {
        if (this.material != null && this.material != type) {
            return false;
        }
        if (this.nameContains != null) {
            if (meta == null || !meta.hasCustomName()) {
                return false;
            }
            Component name = meta.customName();
            if (name == null || !PLAIN.serialize(name).toLowerCase().contains(this.nameContains)) {
                return false;
            }
        }
        if (this.loreContains != null) {
            if (meta == null || !meta.hasLore()) {
                return false;
            }
            var lore = meta.lore();
            if (lore == null || lore.stream().noneMatch(line -> PLAIN.serialize(line).toLowerCase().contains(this.loreContains))) {
                return false;
            }
        }
        if (this.customModelData != null) {
            if (meta == null || !hasCustomModelData(meta) || getCustomModelData(meta) != this.customModelData) {
                return false;
            }
        }
        return true;
    }

    // The integer custom model data API is deprecated but still the documented
    // integer form in 26.2; the component API is overkill for a single match value.
    @SuppressWarnings("deprecation")
    private static boolean hasCustomModelData(ItemMeta meta) {
        return meta.hasCustomModelData();
    }

    @SuppressWarnings("deprecation")
    private static int getCustomModelData(ItemMeta meta) {
        return meta.getCustomModelData();
    }
}
