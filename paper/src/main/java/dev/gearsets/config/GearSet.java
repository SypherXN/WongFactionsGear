package dev.gearsets.config;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.Map;

/**
 * Immutable parsed view of one entry under {@code sets} in sets.yml.
 */
public record GearSet(
        String id,
        String name,
        Map<EquipmentSlot, Piece> pieces,
        Effects effects,
        Display display) {

    public GearSet {
        pieces = Map.copyOf(pieces);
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
