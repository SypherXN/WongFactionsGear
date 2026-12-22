package dev.durabilitymodifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * One entry of the {@code rules} list in durability.yml. A rule matches when every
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
        this.loreContains = loreContains == null ? null : loreContains.toLowerCase(Locale.ROOT);
        this.nameContains = nameContains == null ? null : nameContains.toLowerCase(Locale.ROOT);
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

    public boolean matchesMaterial(Material type) {
        return this.material == null || this.material == type;
    }

    public boolean needsName() {
        return this.nameContains != null;
    }

    public boolean needsLore() {
        return this.loreContains != null;
    }

    public static String extractPlainNameLower(ItemMeta meta) {
        if (meta == null) {
            return null;
        }
        Component name = null;
        if (meta.hasCustomName()) {
            name = meta.customName();
        }
        return name == null ? null : PLAIN.serialize(name).toLowerCase(Locale.ROOT);
    }

    public static List<String> extractPlainLoreLower(ItemMeta meta) {
        if (meta == null || !meta.hasLore()) {
            return null;
        }
        var lore = meta.lore();
        if (lore == null || lore.isEmpty()) {
            return null;
        }
        List<String> lines = new ArrayList<>(lore.size());
        for (Component line : lore) {
            lines.add(PLAIN.serialize(line).toLowerCase(Locale.ROOT));
        }
        return lines;
    }

    public boolean matches(Material type, ItemMeta meta) {
        String plainNameLower = this.nameContains != null ? extractPlainNameLower(meta) : null;
        List<String> plainLoreLower = this.loreContains != null ? extractPlainLoreLower(meta) : null;
        return matches(type, meta, plainNameLower, plainLoreLower);
    }

    public boolean matches(Material type, ItemMeta meta, String plainNameLower, List<String> plainLoreLower) {
        if (this.material != null && this.material != type) {
            return false;
        }
        if (this.customModelData != null) {
            if (meta == null || !hasCustomModelData(meta) || getCustomModelData(meta) != this.customModelData) {
                return false;
            }
        }
        if (this.nameContains != null) {
            if (plainNameLower == null || !plainNameLower.contains(this.nameContains)) {
                return false;
            }
        }
        if (this.loreContains != null) {
            if (plainLoreLower == null) {
                return false;
            }
            boolean found = false;
            for (String line : plainLoreLower) {
                if (line.contains(this.loreContains)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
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
