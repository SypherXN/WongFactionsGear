package com.badbones69.customenchantments.paper.api.utils;

import com.badbones69.customenchantments.paper.api.enums.CEnchantments;
import com.badbones69.customenchantments.paper.api.objects.CEnchantment;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * The spawner-mob marker and the one Shackle knockback rule.
 *
 * <p>Plan #45 keys Shackle on the spawner tag rather than the live spawn reason:
 * the reason is only valid while the mob is being spawned, and a mob moved,
 * reloaded or re-created by another plugin reports a different one. The tag is
 * written by the spawner lane through {@link #tagSpawnerMob(Entity)}; a mob that
 * predates the tag still matches through the vanilla reason fallback.</p>
 *
 * <p>The rule is published here because two paths knock a mob back: the vanilla
 * {@code EntityKnockbackByEntityEvent} and code that sets a velocity by hand
 * (Obliterate), which never fires that event. Both ask
 * {@link #suppressesKnockback} so they cannot disagree.</p>
 */
public final class ShackleSupport {

    private static final NamespacedKey SPAWNER_KEY = new NamespacedKey("customenchantments", "spawner_mob");

    private ShackleSupport() {}

    /**
     * Marks a mob as spawner-spawned. Safe to call repeatedly.
     */
    public static void tagSpawnerMob(@NotNull final Entity entity) {
        entity.getPersistentDataContainer().set(SPAWNER_KEY, PersistentDataType.BYTE, (byte) 1);
    }

    /**
     * True when the mob carries the spawner tag, or, for mobs that predate it,
     * when vanilla still reports a spawner spawn.
     */
    public static boolean isSpawnerMob(@NotNull final Entity entity) {
        if (entity.getPersistentDataContainer().has(SPAWNER_KEY, PersistentDataType.BYTE)) return true;

        return entity.getEntitySpawnReason() == SpawnReason.SPAWNER;
    }

    /**
     * Whether Shackle cancels this knockback: the victim is a spawner mob and the
     * wielder's weapon carries an active Shackle for this hit.
     */
    public static boolean suppressesKnockback(
            @NotNull final LivingEntity victim,
            @NotNull final Player wielder,
            @NotNull final ItemStack weapon,
            @NotNull final Map<CEnchantment, Integer> enchantments
    ) {
        final CEnchantment shackle = CEnchantments.SHACKLE.getEnchantment();
        return isSword(weapon.getType())
                && shackle != null && shackle.canEnchantItem(weapon)
                && isSpawnerMob(victim) && EnchantUtils.isEventActive(CEnchantments.SHACKLE, wielder, weapon, enchantments);
    }

    static boolean isSword(final Material material) {
        return material.name().endsWith("_SWORD");
    }
}
