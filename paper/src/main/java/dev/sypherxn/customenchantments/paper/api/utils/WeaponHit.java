package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.EnchantedArrow;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.Function;

/** Weapon and stored enchants for a combat stage, independent of book application rules. */
public record WeaponHit(Player attacker, ItemStack weapon, Delivery delivery, Map<CEnchantment, Integer> enchantments) {

    public enum Delivery { MELEE, ARROW, TRIDENT }

    /** Direct damager only, not a projectile's shooter or a mob's owner. */
    public static @Nullable Player meleeAttacker(final @Nullable Entity damager) {
        return damager instanceof Player player ? player : null;
    }

    /** Call only on the attacker's owning region. Stage-specific eligibility stays with the caller. */
    public static @Nullable WeaponHit melee(final @Nullable Entity damager, final EnchantmentBookSettings books) {
        return melee(damager, books::getEnchantments);
    }

    static @Nullable WeaponHit melee(final @Nullable Entity damager, final Function<ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        final Player attacker = meleeAttacker(damager);
        if (attacker == null) return null;

        final ItemStack weapon = attacker.getInventory().getItemInMainHand();
        if (weapon == null || weapon.isEmpty()) return null;

        return new WeaponHit(attacker, weapon, Delivery.MELEE, readEnchants.apply(weapon));
    }

    /**
     * Call only on the shooter's owning region. Resolves the projectile shooter,
     * its recorded weapon (falling back to the shot snapshot for an arrow without
     * one) and its stored enchant levels without any item-type check. Missing
     * shooter, weapon or enchants never invoke the reader.
     */
    public static @Nullable WeaponHit arrow(final @Nullable AbstractArrow arrow, final EnchantmentBookSettings books,
                                            final BowUtils bowUtils) {
        return arrow(arrow, bowUtils::getEnchantedArrow, books::getEnchantments);
    }

    static @Nullable WeaponHit arrow(final @Nullable AbstractArrow arrow,
                                     final Function<AbstractArrow, EnchantedArrow> snapshots,
                                     final Function<ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        if (arrow == null) return null;

        if (!(arrow.getShooter() instanceof Player attacker)) return null;

        final ItemStack weapon = arrowWeapon(arrow, snapshots);
        if (weapon == null) return null;

        final Delivery delivery = arrow instanceof Trident ? Delivery.TRIDENT : Delivery.ARROW;
        return new WeaponHit(attacker, weapon, delivery, readEnchants.apply(weapon));
    }

    private static @Nullable ItemStack arrowWeapon(final AbstractArrow arrow,
                                                   final Function<AbstractArrow, EnchantedArrow> snapshots) {
        final ItemStack recorded = arrow.getWeapon();
        if (recorded != null && !recorded.isEmpty()) return recorded;

        if (arrow instanceof Trident trident) {
            final ItemStack stack = trident.getItemStack();
            if (stack != null && !stack.isEmpty()) return stack;
        }

        final EnchantedArrow snapshot = snapshots.apply(arrow);
        final ItemStack bow = snapshot == null ? null : snapshot.bow();
        return bow == null || bow.isEmpty() ? null : bow;
    }
}
