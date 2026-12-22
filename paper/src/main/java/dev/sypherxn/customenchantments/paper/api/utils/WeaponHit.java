package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.EnchantedArrow;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Weapon and stored enchants for a combat stage, independent of book application rules.
 * Factory methods return unmodifiable enchant maps, shared when the registry permits caching.
 * The record constructor stores the supplied map as-is.
 */
public record WeaponHit(Player attacker, ItemStack weapon, Delivery delivery, Map<CEnchantment, Integer> enchantments) {

    public enum Delivery { MELEE, ARROW, TRIDENT }

    /** A resolved hit guarantees local ownership of victim, direct damager and attacker. */
    public static @Nullable WeaponHit fromDamage(final EntityDamageByEntityEvent event,
                                                 final EnchantmentBookSettings books, final BowUtils bowUtils) {
        return fromDamageFor(event.getCause(), event.getEntity(), event.getDamager(), Bukkit::isOwnedByCurrentRegion,
                bowUtils::getEnchantedArrow, books::getImmutableEnchantments);
    }

    static @Nullable WeaponHit fromDamage(final DamageCause cause, final Entity victim, final Entity damager,
                                          final Predicate<Entity> owned,
                                          final Function<AbstractArrow, EnchantedArrow> snapshots,
                                          final Function<ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        return fromDamageFor(cause, victim, damager, owned, snapshots, (holder, weapon) -> readEnchants.apply(weapon));
    }

    /** The holder-aware core: the reader receives the resolved attacker alongside the weapon. */
    private static @Nullable WeaponHit fromDamageFor(final DamageCause cause, final Entity victim, final Entity damager,
                                                     final Predicate<Entity> owned,
                                                     final Function<AbstractArrow, EnchantedArrow> snapshots,
                                                     final BiFunction<Player, ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        if (!owned.test(victim) || !owned.test(damager)) return null;

        return switch (cause) {
            case ENTITY_ATTACK, ENTITY_SWEEP_ATTACK -> meleeFor(damager, readEnchants);
            case PROJECTILE -> damager instanceof AbstractArrow arrow
                    ? arrowFor(arrow, owned, snapshots, readEnchants) : null;
            default -> null;
        };
    }

    /** Direct damager only, not a projectile's shooter or a mob's owner. */
    public static @Nullable Player meleeAttacker(final @Nullable Entity damager) {
        return damager instanceof Player player ? player : null;
    }

    /** Call only on the attacker's owning region. Stage-specific eligibility stays with the caller. */
    public static @Nullable WeaponHit melee(final @Nullable Entity damager, final EnchantmentBookSettings books) {
        return meleeFor(damager, books::getImmutableEnchantments);
    }

    static @Nullable WeaponHit melee(final @Nullable Entity damager, final Function<ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        return meleeFor(damager, (holder, weapon) -> readEnchants.apply(weapon));
    }

    private static @Nullable WeaponHit meleeFor(final @Nullable Entity damager,
                                                final BiFunction<Player, ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        final Player attacker = meleeAttacker(damager);
        if (attacker == null) return null;

        final ItemStack weapon = attacker.getInventory().getItemInMainHand();
        if (weapon == null || weapon.isEmpty()) return null;

        return new WeaponHit(attacker, weapon, Delivery.MELEE, readEnchants.apply(attacker, weapon));
    }

    /**
     * Call only on the shooter's owning region. Resolves the projectile shooter,
     * its recorded weapon (falling back to the shot snapshot for an arrow without
     * one) and its stored enchant levels without any item-type check. Missing
     * shooter, weapon or enchants never invoke the reader.
     */
    public static @Nullable WeaponHit arrow(final @Nullable AbstractArrow arrow, final EnchantmentBookSettings books,
                                            final BowUtils bowUtils) {
        return arrowFor(arrow, ignored -> true, bowUtils::getEnchantedArrow, books::getImmutableEnchantments);
    }

    static @Nullable WeaponHit arrow(final @Nullable AbstractArrow arrow,
                                     final Function<AbstractArrow, EnchantedArrow> snapshots,
                                     final Function<ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        return arrowFor(arrow, ignored -> true, snapshots, (holder, weapon) -> readEnchants.apply(weapon));
    }

    private static @Nullable WeaponHit arrowFor(final @Nullable AbstractArrow arrow, final Predicate<Entity> owned,
                                                final Function<AbstractArrow, EnchantedArrow> snapshots,
                                                final BiFunction<Player, ItemStack, Map<CEnchantment, Integer>> readEnchants) {
        if (arrow == null || !(arrow.getShooter() instanceof Player attacker) || !owned.test(attacker)) return null;

        final ItemStack weapon = arrowWeapon(arrow, snapshots);
        if (weapon == null) return null;

        final Delivery delivery = arrow instanceof Trident ? Delivery.TRIDENT : Delivery.ARROW;
        return new WeaponHit(attacker, weapon, delivery, readEnchants.apply(attacker, weapon));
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
