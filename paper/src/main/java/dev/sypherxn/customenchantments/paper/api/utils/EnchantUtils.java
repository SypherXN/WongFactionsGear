package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.events.EnchantmentUseEvent;
import dev.sypherxn.customenchantments.paper.api.objects.CEPlayer;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.Category;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Optional;

public class EnchantUtils {

    @NotNull
    private final static CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final static CustomManager customManager = plugin.getStarter().getCustomManager();

    /**
     * Get the highest category rarity the enchantment is in.
     * @param enchantment The enchantment you are checking.
     * @return The highest category based on the rarities.
     */
    public static Category getHighestEnchantmentCategory(CEnchantment enchantment) {
        Category topCategory = null;
        int rarity = 0;

        for (Category category : enchantment.getCategories()) {
            if (category.getRarity() >= rarity) {
                rarity = category.getRarity();
                topCategory = category;
            }
        }

        return topCategory;
    }

    public static boolean isEventActive(CEnchantments enchant, Entity damager, ItemStack item, Map<CEnchantment, Integer> enchants) {
        return isEventActive(enchant, damager, item, enchants, 1.0);
    }

    /**
     * Whether {@code enchant} is present on the item and usable by the player,
     * without rolling chance or firing the use event or proc notification.
     */
    public static boolean isAvailable(CEnchantments enchant, Player player, Map<CEnchantment, Integer> enchants) {
        final CEnchantment key = enchant.getEnchantment();
        final Integer level = key == null ? null : enchants.get(key);

        return level != null && level > 0 && enchant.isActivated()
                && !HitOverrides.isSuppressed(player.getUniqueId(), enchant.getName())
                && (player.isOp() || !player.hasPermission(enchant.getDenyPermission()));
    }

    public static boolean isEventActive(CEnchantments enchant, Entity damager, ItemStack item, Map<CEnchantment, Integer> enchants, double multiplier) {
        if (!isActive((Player) damager, enchant, enchants, multiplier) || !normalEnchantEvent(enchant, damager, item)) return false;

        // Past the chance roll and the cancellable use event: this activation really happens.
        if (damager instanceof Player player) {
            final Integer level = enchants.get(enchant.getEnchantment());

            ProcNotify.send(player, enchant, level == null ? 0 : level);
        }

        return true;
    }

    public static boolean isMassBlockBreakActive(Player player, CEnchantments enchant, Map<CEnchantment, Integer> enchants) {
        return isActive(player, enchant, enchants, 1.0);
    }


    private static boolean isActive(Player player, CEnchantments enchant, Map<CEnchantment, Integer> enchants) {
        return isActive(player, enchant, enchants, 1.0);
    }

    /**
     * Whether {@code enchant} is suppressed this hit or the player has its deny
     * permission. Operators bypass the permission check, not hit suppression.
     */
    public static boolean denied(Player player, CEnchantments enchant) {
        return HitOverrides.isSuppressed(player.getUniqueId(), enchant.getName())
                || (!player.isOp() && player.hasPermission(enchant.getDenyPermission()));
    }

    /**
     * Main Event used to validate that all enchants can work.
     * Global method that should be used before every enchantment is activated.
     *
     * @param player the player
     * @param enchant the enchant to use
     * @param enchants the map of enchants
     * @param multiplier the multipler of the enchant.
     * @return True if the enchant is active and can be used if the event is passed.
     */
    private static boolean isActive(Player player, CEnchantments enchant, Map<CEnchantment, Integer> enchants, double multiplier) {
        //if (CustomEnchantments.getPlugin().getStarter().getCustomManager().getCEPlayer(player.getUniqueId()).onEnchantCooldown(enchant)) return false;
        return enchants.containsKey(enchant.getEnchantment())
                && !HitOverrides.isSuppressed(player.getUniqueId(), enchant.getName())
                && (player.isOp() || !player.hasPermission(enchant.getDenyPermission()))
                && (!enchant.hasChanceSystem() || ProcTest.isEnabled(player.getUniqueId())
                        || enchant.chanceSuccessful(enchants.get(enchant.getEnchantment()), multiplier));
        // TODO Potentially add in entity support.
    }

    public static boolean normalEnchantEvent(CEnchantments enchant, Entity damager, ItemStack item) {
        EnchantmentUseEvent useEvent = new EnchantmentUseEvent((Player) damager, enchant.getEnchantment(), item);

        plugin.getServer().getPluginManager().callEvent(useEvent);

        return !useEvent.isCancelled();
    }

    public static boolean isAuraActive(Player player, CEnchantments enchant, Map<CEnchantment, Integer> enchants) {
        final Optional<CEPlayer> cePlayer = customManager.getCEPlayer(player.getUniqueId());

        if (cePlayer.isPresent() && cePlayer.get().onEnchantCooldown(enchant, 20*3)) {
            return false;
        }

        return isActive(player, enchant, enchants);
    }

    public static boolean isArmorEventActive(Player player, CEnchantments enchant, ItemStack item) {
        if (HitOverrides.isSuppressed(player.getUniqueId(), enchant.getName())) return false;
        if (player.isOp()) return true;

        if (player.hasPermission(enchant.getDenyPermission())) return false;

        return normalEnchantEvent(enchant, player, item);
    }

    public static boolean isMoveEventActive(CEnchantments enchant, Player player, Map<CEnchantment, Integer> enchants) {
        return isMoveEventActive(enchant, player, enchants, 20);
    }

    public static boolean isMoveEventActive(CEnchantments enchant, Player player, Map<CEnchantment, Integer> enchants, int intervalTicks) {
        if (!isActive(player, enchant, enchants)) return false;

        final Optional<CEPlayer> cePlayer = customManager.getCEPlayer(player.getUniqueId());

        return cePlayer.filter(value -> !value.onEnchantCooldown(enchant, intervalTicks)).isPresent();
    }
}
