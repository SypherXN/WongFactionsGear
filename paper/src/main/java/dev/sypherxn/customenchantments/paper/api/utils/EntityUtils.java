package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.Consumer;

public class EntityUtils {

    /** Returns a player candidate only if its UUID differs from the source's. */
    public static @Nullable Player otherPlayer(final Entity candidate, final UUID sourceId) {
        return candidate instanceof Player player && !player.getUniqueId().equals(sourceId) ? player : null;
    }

    /**
     * Queues a terminal owner-thread hop through the native entity scheduler, which
     * unlike the public scheduler still accepts work from a disabled plugin.
     *
     * @return {@code false} when the entity was already retired and nothing was queued
     */
    public static boolean scheduleTerminal(final Entity entity, final Consumer<Entity> task,
                                           final @Nullable Runnable retired) {
        return ((CraftEntity) entity).taskScheduler.schedule(
                scheduled -> task.accept(scheduled.getBukkitEntity()),
                retired == null ? null : ignored -> retired.run(), 1L);
    }

    public static Material getHeadMaterial(Entity entity) {
        return switch (entity.getType()) {
            case ZOMBIE -> Material.ZOMBIE_HEAD;
            case SKELETON -> Material.SKELETON_SKULL;
            case CREEPER -> Material.CREEPER_HEAD;
            // Piglins only drop their heads when killed by a charged creeper
            case PIGLIN -> Material.PIGLIN_HEAD;
            case WITHER_SKELETON -> Material.WITHER_SKELETON_SKULL;
            case ENDER_DRAGON -> Material.DRAGON_HEAD;
            case PLAYER -> Material.PLAYER_HEAD;
            default -> null;
        };
    }
}
