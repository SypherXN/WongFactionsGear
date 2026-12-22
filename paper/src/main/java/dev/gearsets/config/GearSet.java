package dev.gearsets.config;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable parsed view of one entry under {@code sets} in sets.yml.
 *
 * <p>{@code weapons} holds the optional set weapons in declaration order (empty when the set
 * declares none).
 */
public record GearSet(
        String id,
        String name,
        Map<EquipmentSlot, Piece> pieces,
        Effects effects,
        Display display,
        Map<String, Weapon> weapons) {

    public GearSet {
        pieces = Map.copyOf(pieces);
        weapons = weapons == null || weapons.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(weapons));
    }

    /** Backwards-compatible constructor for a set without weapons. */
    public GearSet(String id, String name, Map<EquipmentSlot, Piece> pieces, Effects effects,
            Display display) {
        this(id, name, pieces, effects, display, Map.of());
    }

    /**
     * Normalises an enchantment name for storage and lookup: trimmed, lower-cased, with runs of
     * whitespace and underscores collapsed to a single underscore ("Life Steal" and "life_steal"
     * both become "life_steal"). Pure string logic; never touches the enchantment registry.
     */
    public static String normalizeEnchantKey(String name) {
        return name.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s_]+", "_");
    }

    /** A weapon belonging to a set, matched by its item material and carrying its own effects. */
    public record Weapon(String id, Material material, String name, WeaponEffects effects) {
    }

    /**
     * Effects of a set weapon. Percent fields use the same units as {@link Effects};
     * {@code enchantments} maps normalised enchantment keys to levels and
     * {@code suppressVictimEnchants} holds normalised keys; both preserve declaration order.
     */
    public record WeaponEffects(
            double damageDealt,
            double mobDamageDealt,
            double damageTaken,
            List<SetPotion> potions,
            Map<String, Integer> enchantments,
            Set<String> suppressVictimEnchants,
            double ignoreReduction) {

        public WeaponEffects {
            potions = List.copyOf(potions);
            enchantments = Collections.unmodifiableMap(new LinkedHashMap<>(enchantments));
            suppressVictimEnchants = Collections.unmodifiableSet(new LinkedHashSet<>(suppressVictimEnchants));
        }
    }

    public record Piece(EquipmentSlot slot, Material material, String name) {
    }

    public record Effects(
            double damageDealt,
            double damageTaken,
            double knockback,
            double mobDamageDealt,
            double mobXpMultiplier,
            double mobDropsMultiplier,
            double bowDamageDealt,
            List<SetPotion> potions) {

        public Effects {
            potions = List.copyOf(potions);
        }
    }

    /** A configured potion type and amplifier; the service supplies the short pulse duration. */
    public record SetPotion(PotionEffectType type, int amplifier) {
    }

    public record Display(
            TextColor color,
            boolean particlesEnabled,
            Particle particle,
            int particleCount,
            int particleIntervalTicks,
            boolean leatherTint,
            boolean itemNameColor) {
    }
}
