package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class EntityUtils {

    /** Returns a player candidate only if its UUID differs from the source's. */
    public static @Nullable Player otherPlayer(final Entity candidate, final UUID sourceId) {
        return candidate instanceof Player player && !player.getUniqueId().equals(sourceId) ? player : null;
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
