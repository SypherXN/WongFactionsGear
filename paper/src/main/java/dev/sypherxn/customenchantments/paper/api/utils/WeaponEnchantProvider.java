package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Supplies extra "virtual" enchants for a weapon while a particular player holds or fires it,
 * without ever writing them to the item. Registered on
 * {@code EnchantmentBookSettings#setWeaponEnchantProvider}; no provider means no behavior change.
 *
 * <p>Names are matched against the registry case-insensitively, with underscores read as spaces
 * (so {@code ice_aspect} finds {@code Ice Aspect}); unknown or inactive names are ignored. When
 * the item also stores the same enchant, the higher level wins.
 *
 * <p>Implementations are called on the combat hot path from the holder's owning region and must
 * be cheap, side-effect free and safe to call from that thread.
 */
@FunctionalInterface
public interface WeaponEnchantProvider {

    /**
     * @param holder The player wielding the weapon.
     * @param weapon The weapon item; never null or empty.
     * @return Extra enchant names to levels; null or empty when the weapon has none for this player.
     */
    Map<String, Integer> bonusEnchants(Player holder, ItemStack weapon);

    /**
     * Merges virtual enchants into an item's resolved enchants without touching either input.
     * Each name resolves against one fixed registry generation (exact/case-folded, then with
     * underscores read as spaces); unknown, inactive or non-positive entries are skipped, and the
     * higher of the real and virtual level wins.
     *
     * @param real The item's resolved enchants, typically the shared cached map. Never modified.
     * @param bonus The provider's names to levels; null or empty returns {@code real}.
     * @return {@code real} itself when nothing changes, otherwise a new unmodifiable map.
     */
    static <E> Map<E, Integer> merge(final Map<E, Integer> real, final Map<String, Integer> bonus,
                                     final RegistrySnapshot.Generation<E> generation, final Predicate<E> active) {
        if (bonus == null || bonus.isEmpty()) return real;

        Map<E, Integer> merged = null;

        for (final Map.Entry<String, Integer> entry : bonus.entrySet()) {
            final String name = entry.getKey();
            final Integer level = entry.getValue();

            if (name == null || name.isBlank() || level == null || level < 1) continue;

            E enchant = generation.byName(name);
            if (enchant == null) enchant = generation.byName(name.replace('_', ' '));
            if (enchant == null || !active.test(enchant)) continue;

            final int current = (merged != null ? merged : real).getOrDefault(enchant, 0);
            if (level <= current) continue;

            if (merged == null) merged = new HashMap<>(real);
            merged.put(enchant, level);
        }

        return merged == null ? real : Collections.unmodifiableMap(merged);
    }
}
