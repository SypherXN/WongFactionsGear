package dev.gearsets.item;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import dev.gearsets.config.GearSet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds set pieces: display name, set-coloured bonus lore, membership/slot persistent-data tags,
 * optional leather tint, and issue-time combat stats. Leather materials are kept so the tint keeps
 * working, and the leather base is replaced rather than topped up by writing the piece's attribute
 * modifiers as an explicit set equal to the netherite-plus baseline below.
 */
public final class ItemFactory {

    private static final int[] ROMAN_VALUES = {100, 90, 50, 40, 10, 9, 5, 4, 1};
    private static final String[] ROMAN_SYMBOLS = {"C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};

    private ItemFactory() {
    }

    public static ItemStack create(
            GearSet set, GearSet.Piece piece, NamespacedKey setKey, NamespacedKey pieceKey) {
        ItemStack item = new ItemStack(piece.material());
        item.editMeta(meta -> {
            TextColor nameColor = set.display().itemNameColor()
                    ? set.display().color()
                    : NamedTextColor.WHITE;
            meta.itemName(Component.text(piece.name(), nameColor).decorate(TextDecoration.BOLD));
            List<Component> lore = lore(set);
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
            meta.getPersistentDataContainer().set(setKey, PersistentDataType.STRING, set.id());
            meta.getPersistentDataContainer().set(pieceKey, PersistentDataType.STRING, pieceTag(piece.slot()));
            applyStats(meta, piece.slot());
            if (set.display().leatherTint() && meta instanceof LeatherArmorMeta leather) {
                leather.setColor(Color.fromRGB(set.display().color().value()));
            }
        });
        return item;
    }

    /**
     * Writes the piece's combat stats as one explicit attribute set. The leather item carries vanilla
     * base modifiers that must not be added on top, so the whole set is replaced with exactly the
     * netherite-plus values; the same applies to durability, which would otherwise stay leather's.
     */
    private static void applyStats(ItemMeta meta, EquipmentSlot slot) {
        ArmorStats stats = statsFor(slot);
        Multimap<Attribute, AttributeModifier> modifiers = ArrayListMultimap.create();
        modifiers.put(Attribute.ARMOR, modifier(modifierKey("armor", slot), stats.armor(), slot));
        modifiers.put(Attribute.ARMOR_TOUGHNESS,
                modifier(modifierKey("armor_toughness", slot), stats.toughness(), slot));
        modifiers.put(Attribute.KNOCKBACK_RESISTANCE,
                modifier(modifierKey("knockback_resistance", slot), stats.knockbackResistance(), slot));
        meta.setAttributeModifiers(modifiers);
        if (meta instanceof Damageable damageable) {
            damageable.setMaxDamage(stats.maxDurability());
        }
    }

    /** Per-slot key path, e.g. {@code armor_head}, so a full set never shares a modifier key. */
    static String modifierKey(String stat, EquipmentSlot slot) {
        return stat + "_" + switch (slot) {
            case HEAD -> "head";
            case CHEST -> "chest";
            case LEGS -> "legs";
            case FEET -> "feet";
            default -> throw new IllegalArgumentException("not an armour slot: " + slot);
        };
    }

    private static AttributeModifier modifier(String key, double amount, EquipmentSlot slot) {
        EquipmentSlotGroup group = switch (slot) {
            case HEAD -> EquipmentSlotGroup.HEAD;
            case CHEST -> EquipmentSlotGroup.CHEST;
            case LEGS -> EquipmentSlotGroup.LEGS;
            case FEET -> EquipmentSlotGroup.FEET;
            default -> throw new IllegalArgumentException("not an armour slot: " + slot);
        };
        return new AttributeModifier(new NamespacedKey("gearsets", key), amount,
                AttributeModifier.Operation.ADD_NUMBER, group);
    }

    /**
     * Per-slot stats, at or slightly above vanilla netherite (armor 3/8/6/3, toughness 3, knockback
     * resistance 0.1, durability 407/592/555/481) on every piece. Kept as a plain table so the values
     * can be checked without a Bukkit server.
     */
    static ArmorStats statsFor(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> new ArmorStats(4, 4.0, 0.15, 480);
            case CHEST -> new ArmorStats(9, 4.0, 0.15, 680);
            case LEGS -> new ArmorStats(7, 4.0, 0.15, 640);
            case FEET -> new ArmorStats(4, 4.0, 0.15, 560);
            default -> throw new IllegalArgumentException("not an armour slot: " + slot);
        };
    }

    record ArmorStats(int armor, double toughness, double knockbackResistance, int maxDurability) {
    }

    /**
     * Builds the hover text from the set's configured effects at issue time. Neutral effects are
     * omitted; an effect-free set gets no lore rather than promising a bonus it does not have.
     * Also used by {@code /gearsets info} so the menu and the tooltip stay in sync.
     */
    public static List<Component> lore(GearSet set) {
        GearSet.Effects effects = set.effects();
        List<String> lines = new ArrayList<>();
        if (effects.damageDealt() > 0.0) {
            lines.add("+" + number(effects.damageDealt()) + "% damage to players");
        }
        if (effects.damageTaken() > 0.0) {
            lines.add("-" + number(effects.damageTaken()) + "% damage from entity hits");
        }
        if (effects.knockback() > 0.0) {
            lines.add("-" + number(effects.knockback()) + "% knockback taken");
        }
        if (effects.mobDamageDealt() > 0.0) {
            lines.add("+" + number(effects.mobDamageDealt()) + "% damage to mobs");
        }
        if (effects.bowDamageDealt() > 0.0) {
            lines.add("+" + number(effects.bowDamageDealt())
                    + "% damage with bow arrows (not crossbows)");
        }
        if (effects.mobXpMultiplier() != 1.0) {
            lines.add(number(effects.mobXpMultiplier()) + "× mob XP");
        }
        if (effects.mobDropsMultiplier() > 1.0) {
            lines.add(number(effects.mobDropsMultiplier()) + "× common mob loot");
        }
        for (GearSet.SetPotion potion : effects.potions()) {
            lines.add(potionText(potion.type().getKey().getKey(), potion.amplifier()));
        }
        if (lines.isEmpty()) {
            return List.of();
        }

        TextColor color = set.display().color();
        List<Component> lore = new ArrayList<>(lines.size() + 2);
        lore.add(plain(set.name() + " Set Bonus", color).decorate(TextDecoration.BOLD));
        lore.add(plain("Wear all 4 pieces to activate:", NamedTextColor.GRAY));
        for (String line : lines) {
            lore.add(plain(line, color));
        }
        return lore;
    }

    /**
     * Builds a set weapon: coloured bold name, membership/weapon persistent-data tags and bonus
     * lore. Vanilla weapon attributes and durability are left untouched.
     */
    public static ItemStack createWeapon(
            GearSet set, GearSet.Weapon weapon, NamespacedKey setKey, NamespacedKey weaponKey) {
        ItemStack item = new ItemStack(weapon.material());
        item.editMeta(meta -> {
            TextColor nameColor = set.display().itemNameColor()
                    ? set.display().color()
                    : NamedTextColor.WHITE;
            meta.itemName(Component.text(weapon.name(), nameColor).decorate(TextDecoration.BOLD));
            List<Component> lore = weaponLore(set, weapon);
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }
            meta.getPersistentDataContainer().set(setKey, PersistentDataType.STRING, set.id());
            meta.getPersistentDataContainer().set(weaponKey, PersistentDataType.STRING, weapon.id());
        });
        return item;
    }

    /**
     * Builds a set weapon's hover text from its configured effects at issue time. Neutral
     * effects are omitted; an effect-free weapon gets no lore.
     */
    public static List<Component> weaponLore(GearSet set, GearSet.Weapon weapon) {
        GearSet.WeaponEffects effects = weapon.effects();
        List<String> lines = new ArrayList<>();
        if (effects.damageDealt() > 0.0) {
            lines.add("+" + number(effects.damageDealt()) + "% damage to players");
        }
        if (effects.mobDamageDealt() > 0.0) {
            lines.add("+" + number(effects.mobDamageDealt()) + "% damage to mobs");
        }
        if (effects.damageTaken() > 0.0) {
            lines.add("-" + number(effects.damageTaken()) + "% damage from entity hits");
        }
        for (GearSet.SetPotion potion : effects.potions()) {
            lines.add(potionText(potion.type().getKey().getKey(), potion.amplifier()));
        }
        for (Map.Entry<String, Integer> enchant : effects.enchantments().entrySet()) {
            Integer level = enchant.getValue();
            if (level != null && level > 0) {
                lines.add(enchantText(enchant.getKey(), level));
            }
        }
        for (String suppressed : effects.suppressVictimEnchants()) {
            if (suppressed != null && !suppressed.isBlank()) {
                lines.add("Suppresses " + nameWords(suppressed));
            }
        }
        if (effects.ignoreReduction() > 0.0) {
            lines.add("Ignores " + number(effects.ignoreReduction()) + "% damage reduction");
        }
        if (lines.isEmpty()) {
            return List.of();
        }

        TextColor color = set.display().color();
        List<Component> lore = new ArrayList<>(lines.size() + 2);
        lore.add(plain(set.name() + " Weapon Bonus", color).decorate(TextDecoration.BOLD));
        lore.add(plain("Requires full " + set.name() + " armor set:", NamedTextColor.GRAY));
        for (String line : lines) {
            lore.add(plain(line, color));
        }
        return lore;
    }

    /** "jump_boost" with amplifier 3 reads as "Jump Boost IV"; the config level is amplifier + 1. */
    static String potionText(String typeKey, int amplifier) {
        return nameWords(typeKey) + " " + roman(amplifier + 1);
    }

    /** "life_steal" at level 3 reads as "Life Steal III"; weapon levels are already 1-based. */
    static String enchantText(String key, int level) {
        return nameWords(key) + " " + roman(level);
    }

    private static String nameWords(String key) {
        StringBuilder name = new StringBuilder();
        for (String word : key.split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            if (name.length() > 0) {
                name.append(' ');
            }
            name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return name.toString();
    }

    private static Component plain(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /**
     * Whole percentages stay whole; fractional ones keep every digit the config supplied. Doubles
     * past the safe long range fall back to {@link Double#toString} so no cast saturates and no
     * value is expanded into a screenful of digits.
     */
    private static String number(double value) {
        if (value == Math.rint(value) && Math.abs(value) <= 9.0e18) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    private static String roman(int value) {
        int remaining = Math.max(1, value);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < ROMAN_VALUES.length && remaining > 0; i++) {
            while (remaining >= ROMAN_VALUES[i]) {
                out.append(ROMAN_SYMBOLS[i]);
                remaining -= ROMAN_VALUES[i];
            }
        }
        return out.toString();
    }

    public static String pieceTag(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> "head";
            case CHEST -> "chest";
            case LEGS -> "legs";
            case FEET -> "feet";
            default -> throw new IllegalArgumentException("not an armour slot: " + slot);
        };
    }
}
