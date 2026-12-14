package dev.sypherxn.customenchantments.paper.api.objects;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record EnchantedArrow(AbstractArrow arrow, ItemStack bow, Map<CEnchantment, Integer> enchantments) {

    /** A snapshot owns its item and enchant map so later caller changes cannot mutate it. */
    public EnchantedArrow {
        bow = bow == null ? null : bow.clone();
        enchantments = enchantments == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(enchantments));
    }

    public Entity getShooter() {
        return (Entity) this.arrow.getShooter();
    }

    public int getLevel(CEnchantments enchantment) {
        return this.enchantments.get(enchantment.getEnchantment());
    }

    public boolean hasEnchantment(CEnchantment enchantment) {
        return this.enchantments.containsKey(enchantment);
    }

    public boolean hasEnchantment(CEnchantments enchantment) {
        return hasEnchantment(enchantment.getEnchantment());
    }

    public Map<CEnchantment, Integer> getEnchantments() {
        return this.enchantments;
    }

    public AbstractArrow getArrow() {
        return this.arrow;
    }
}
