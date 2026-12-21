package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.api.events.MassBlockBreakEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;

import java.util.HashSet;
import java.util.Set;

/**
 * Face-oriented area geometry shared by Detonate, Excavator, Harvester and Tiller, and the mass-break
 * veto shared by TreeFeller, Detonate, Vein Miner and Excavator. Each lane keeps its own gates,
 * click-face tracking, per-region and protection checks.
 */
final class ToolAreaSupport {

    private ToolAreaSupport() {
    }

    /**
     * The two corners of the area as offsets from the clicked block, {@code {x1, y1, z1, x2, y2, z2}}.
     * The first corner is the far end of the depth, the second stays on the clicked layer. A face outside
     * the six axial ones leaves both corners on the origin.
     */
    static int[] corners(final BlockFace face, final int depth, final int radius) {
        return switch (face) {
            case SOUTH -> new int[]{-radius, radius, -depth, radius, -radius, 0};
            case WEST -> new int[]{depth, radius, -radius, 0, -radius, radius};
            case EAST -> new int[]{-depth, radius, radius, 0, -radius, -radius};
            case NORTH -> new int[]{radius, radius, depth, -radius, -radius, 0};
            case UP -> new int[]{-radius, -depth, -radius, radius, 0, radius};
            case DOWN -> new int[]{radius, depth, radius, -radius, 0, -radius};
            default -> new int[]{0, 0, 0, 0, 0, 0};
        };
    }

    /** The blocks of the face-oriented area around {@code origin}; {@code origin} itself is not modified. */
    static HashSet<Block> blocks(final Methods methods, final Location origin, final BlockFace face,
                                 final int depth, final int radius) {
        final int[] c = corners(face, depth, radius);

        return methods.getEnchantBlocks(origin.clone().add(c[0], c[1], c[2]), origin.clone().add(c[3], c[4], c[5]));
    }

    /**
     * The block at these coordinates only when the current region owns it and its chunk is loaded;
     * {@code null} otherwise, without loading a chunk or crossing a region boundary.
     */
    static Block loadedBlock(final Block origin, final int x, final int y, final int z) {
        final Location location = new Location(origin.getWorld(), x, y, z);

        if (!Bukkit.isOwnedByCurrentRegion(location)) return null;
        if (!origin.getWorld().isChunkLoaded(x >> 4, z >> 4)) return null;

        return origin.getWorld().getBlockAt(location);
    }

    /** Whether the current region owns this block and its chunk is loaded, without reading block state. */
    static boolean ownedAndLoaded(final Block block) {
        final Location location = new Location(block.getWorld(), block.getX(), block.getY(), block.getZ());

        if (!Bukkit.isOwnedByCurrentRegion(location)) return false;
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    /** Calls the mass-break event for the block set and reports whether a listener cancelled it. */
    static boolean isVetoed(final PluginManager pluginManager, final Player player, final Set<Block> blockList) {
        final MassBlockBreakEvent event = new MassBlockBreakEvent(player, blockList);
        pluginManager.callEvent(event);

        return event.isCancelled();
    }
}
