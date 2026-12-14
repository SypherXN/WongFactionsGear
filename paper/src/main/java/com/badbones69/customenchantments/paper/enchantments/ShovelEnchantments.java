package com.badbones69.customenchantments.paper.enchantments;

import com.badbones69.customenchantments.paper.CrazyEnchantments;
import com.badbones69.customenchantments.paper.Methods;
import com.badbones69.customenchantments.paper.Starter;
import com.badbones69.customenchantments.paper.api.CrazyManager;
import com.badbones69.customenchantments.paper.api.enums.CEnchantments;
import com.badbones69.customenchantments.paper.api.events.MassBlockBreakEvent;
import com.badbones69.customenchantments.paper.api.objects.CEnchantment;
import com.badbones69.customenchantments.paper.api.utils.EnchantUtils;
import com.badbones69.customenchantments.paper.api.utils.EventUtils;
import com.badbones69.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Excavator: an always-on shovel equivalent of Detonate. It remembers the face
 * the player clicked, then on the break clears a 3x3 area with one layer per
 * level, using only shovel-appropriate blocks. Every break goes through
 * {@link Methods#playerBreakBlock} so protection, claims and the region guards
 * still apply.
 */
public class ShovelEnchantments implements Listener {

    @NotNull
    private final CrazyEnchantments plugin = JavaPlugin.getPlugin(CrazyEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final CrazyManager crazyManager = this.starter.getCrazyManager();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // Keyed by UUID so a click that never becomes a break cannot pin a Player.
    private final Map<UUID, HashMap<Block, BlockFace>> blocks = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.LEFT_CLICK_BLOCK) return;

        final Block block = event.getClickedBlock();

        if (block == null || !Bukkit.isOwnedByCurrentRegion(block.getLocation())
                || block.isEmpty() || !isShovelBlock(block.getType())) return;

        final HashMap<Block, BlockFace> clicked = new HashMap<>();
        clicked.put(block, event.getBlockFace());

        this.blocks.put(event.getPlayer().getUniqueId(), clicked);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onExcavatorBreak(BlockBreakEvent event) {
        if (!event.isDropItems() || EventUtils.isIgnoredEvent(event)) return;

        final Player player = event.getPlayer();
        final Block initialBlock = event.getBlock();

        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(initialBlock.getLocation())) return;

        final Map<Block, BlockFace> clicked = this.blocks.get(player.getUniqueId());
        final BlockFace face = clicked == null ? null : clicked.get(initialBlock);

        if (face == null) return;

        final ItemStack item = this.methods.getItemInHand(player);
        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);
        final CEnchantment excavator = CEnchantments.EXCAVATOR.getEnchantment();

        if (excavator == null) return;

        final Integer storedLevel = enchantments.get(excavator);

        if (storedLevel == null || !EnchantUtils.isMassBlockBreakActive(player, CEnchantments.EXCAVATOR, enchantments)) return;

        final int level = this.enchantmentBookSettings.useUnsafeEnchantments()
                ? storedLevel : Math.min(storedLevel, excavator.getMaxLevel());

        final HashSet<Block> blockList = getBlocks(initialBlock.getLocation(), face, level - 1);
        this.blocks.remove(player.getUniqueId());

        blockList.removeIf(block -> !Bukkit.isOwnedByCurrentRegion(block.getLocation()));

        if (massBlockBreakCheck(player, blockList)) return;

        event.setCancelled(true);

        for (final Block block : blockList) {
            if (!Bukkit.isOwnedByCurrentRegion(block.getLocation())) continue;
            if (block.isEmpty() || !isShovelBlock(block.getType())) continue;
            if (this.methods.playerBreakBlock(player, block, item, this.crazyManager.isDropBlocksBlast())) continue;

            this.methods.removeDurability(item, player, enchantments);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.blocks.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        this.blocks.remove(event.getPlayer().getUniqueId());
    }

    private boolean massBlockBreakCheck(final Player player, final HashSet<Block> blockList) {
        final MassBlockBreakEvent event = new MassBlockBreakEvent(player, blockList);
        this.plugin.getServer().getPluginManager().callEvent(event);

        return event.isCancelled();
    }

    private HashSet<Block> getBlocks(final Location loc, final BlockFace blockFace, final Integer depth) {
        final Location loc2 = loc.clone();

        switch (blockFace) {
            case SOUTH -> {
                loc.add(-1, 1, -depth);
                loc2.add(1, -1, 0);
            }

            case WEST -> {
                loc.add(depth, 1, -1);
                loc2.add(0, -1, 1);
            }

            case EAST -> {
                loc.add(-depth, 1, 1);
                loc2.add(0, -1, -1);
            }

            case NORTH -> {
                loc.add(1, 1, depth);
                loc2.add(-1, -1, 0);
            }

            case UP -> {
                loc.add(-1, -depth, -1);
                loc2.add(1, 0, 1);
            }

            case DOWN -> {
                loc.add(1, depth, 1);
                loc2.add(-1, 0, -1);
            }

            default -> {}
        }

        return this.methods.getEnchantBlocks(loc, loc2);
    }

    private boolean isShovelBlock(final Material material) {
        return switch (material) {
            case DIRT, GRASS_BLOCK, COARSE_DIRT, ROOTED_DIRT, PODZOL, MYCELIUM, DIRT_PATH, FARMLAND,
                 SAND, RED_SAND, GRAVEL, CLAY, SOUL_SAND, SOUL_SOIL, SNOW, SNOW_BLOCK, MUD, MOSS_BLOCK,
                 SUSPICIOUS_SAND, SUSPICIOUS_GRAVEL -> true;
            default -> false;
        };
    }
}
