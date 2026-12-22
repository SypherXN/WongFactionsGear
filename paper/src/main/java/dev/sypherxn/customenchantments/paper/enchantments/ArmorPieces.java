package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.AngelicSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.HitOverrides;
import dev.sypherxn.customenchantments.paper.api.utils.ProcTest;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

final class ArmorPieces {

    private static final int[] EMPTY = new int[0];

    private final EnchantmentBookSettings enchantmentBookSettings;

    ArmorPieces(final EnchantmentBookSettings enchantmentBookSettings) {
        this.enchantmentBookSettings = enchantmentBookSettings;
    }

    /** Reads an active enchant's worn level without a chance roll or use event. */
    int wornLevel(final CEnchantments enchant, final ItemStack item) {
        if (item == null || item.isEmpty()) return 0;

        final CEnchantment key = enchant.getEnchantment();

        if (key == null || !key.isActivated()) return 0;

        return this.enchantmentBookSettings.getImmutableEnchantments(item).getOrDefault(key, 0);
    }

    /** A worn-level read for a hit effect that does not fire an enchant use event. */
    int wornLevel(final Player wearer, final CEnchantments enchant, final ItemStack item) {
        return HitOverrides.isSuppressed(wearer.getUniqueId(), enchant.getName()) ? 0 : wornLevel(enchant, item);
    }

    /** Highest active worn level without rolling or firing the use event. */
    int wornHighest(final Player wearer, final CEnchantments enchant, final ItemStack... gear) {
        if (HitOverrides.isSuppressed(wearer.getUniqueId(), enchant.getName())) return 0;

        int highest = 0;

        for (final ItemStack item : gear) highest = Math.max(highest, wornLevel(wearer, enchant, item));

        return highest;
    }

    /** Rolls each active piece separately, including its deny check and use event. */
    int[] pieceLevels(final Player wearer, final CEnchantments enchant, final ItemStack... gear) {
        final CEnchantment key = enchant.getEnchantment();

        if (key == null || !key.isActivated()) return EMPTY;

        int[] levels = null;
        int found = 0;

        for (final ItemStack item : gear) {
            if (item == null || item.isEmpty()) continue;

            final Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getImmutableEnchantments(item);
            final int level = enchants.getOrDefault(key, 0);

            if (level < 1 || !EnchantUtils.isEventActive(enchant, wearer, item, enchants)) continue;

            if (levels == null) levels = new int[gear.length];
            levels[found++] = level;
        }

        if (found == 0) return EMPTY;

        return found == levels.length ? levels : Arrays.copyOf(levels, found);
    }

    static int highest(final int... levels) {
        int highest = 0;

        for (final int level : levels) highest = Math.max(highest, level);

        return highest;
    }

    /**
     * Combines the odds on the worn pieces into one roll, then fires one use event
     * for the strongest piece; a cancelled event vetoes the entire attempt.
     */
    int combinedPieceAttempt(final Player wearer, final CEnchantments enchant, final ItemStack... gear) {
        final CEnchantment key = enchant.getEnchantment();

        if (key == null || !key.isActivated()) return 0;
        if (EnchantUtils.denied(wearer, enchant)) return 0;

        double[] chances = null;
        int found = 0;
        int highest = 0;
        ItemStack strongest = null;

        for (final ItemStack item : gear) {
            if (item == null || item.isEmpty()) continue;

            final Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getImmutableEnchantments(item);
            final int level = enchants.getOrDefault(key, 0);

            if (level < 1) continue;

            if (level > highest) {
                highest = level;
                strongest = item;
            }

            if (chances == null) chances = new double[gear.length];
            chances[found++] = AngelicSettings.procChancePp(key.getChance(), key.getChanceIncrease(), level);
        }

        if (highest < 1 || strongest == null) return 0;

        // A single roll decides the combined attempt, including for operators.
        // The session-only proc test skips the roll, never the checks above it.
        if (!ProcTest.isEnabled(wearer.getUniqueId())
                && ThreadLocalRandom.current().nextDouble()
                >= AngelicSettings.combinedChance(found == chances.length ? chances : Arrays.copyOf(chances, found))) return 0;

        if (!EnchantUtils.normalEnchantEvent(enchant, wearer, strongest)) return 0;

        return highest;
    }

    /** Cheap payload check before decoding worn enchants. */
    static boolean hasEnchantData(final ItemStack item) {
        return item != null && !item.isEmpty()
                && item.getPersistentDataContainer().has(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING);
    }
}
