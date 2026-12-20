package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.events.MassBlockBreakEvent;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.AutoSellLogic;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.ToolEnchantLogic;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

public class PickaxeEnchantments implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // Keyed by UUID so a click that never becomes a break cannot pin a Player.
    private final Map<UUID, HashMap<Block, BlockFace>> blocks = new ConcurrentHashMap<>();
    private final ToolEnchantLogic.DigAttempts<UUID, Block> obsidianAttempts = new ToolEnchantLogic.DigAttempts<>();
    private final ThreadLocal<ToolEnchantLogic.FuseBinding<BlockDropItemEvent, Block>> blastSmelting = new ThreadLocal<>();
    /** The block the player actually mined, set only while Detonate breaks its blocks on this thread. */
    private final ThreadLocal<Block> blastOrigin = new ThreadLocal<>();

    /** Set only when a shop plugin is present; null leaves every drop to the code below. */
    private volatile AutoSellLogic.DropSeller<BlockDropItemEvent> autoSeller;

    public void setAutoSeller(AutoSellLogic.DropSeller<BlockDropItemEvent> autoSeller) {
        this.autoSeller = autoSeller;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onObsidianDamage(BlockDamageEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        final Player player = event.getPlayer();
        final Block block = event.getBlock();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(block.getLocation())) return;

        if (block.getType() != Material.OBSIDIAN || event.getInstaBreak()) return;

        final ItemStack item = event.getItemInHand();
        final CEnchantment enchantment = CEnchantments.OBSIDIAN_DESTROYER.getEnchantment();
        if (enchantment == null) return;

        // No longer steps aside for Blast (Detonate): obsidian is in the Detonate block list, so a pick carrying
        // both enchants never rolled Obsidian Destroyer and mined at vanilla speed. Insta-break only makes the
        // native BlockBreakEvent fire now; Blast then takes that event as usual and protection can still veto it.
        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

        if (!enchantments.containsKey(enchantment) || !this.obsidianAttempts.start(player.getUniqueId(), block)) return;

        if (EnchantUtils.isEventActive(CEnchantments.OBSIDIAN_DESTROYER, player, item, enchantments)) {
            // Paper runs the normal, cancellable BlockBreakEvent before actually breaking the block.
            event.setInstaBreak(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onObsidianFinish(BlockBreakEvent event) {
        this.obsidianAttempts.finish(event.getPlayer().getUniqueId(), event.getBlock());
    }

    @EventHandler
    public void onObsidianWorldChange(PlayerChangedWorldEvent event) {
        this.obsidianAttempts.clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onObsidianTeleport(PlayerTeleportEvent event) {
        this.obsidianAttempts.clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onObsidianQuit(PlayerQuitEvent event) {
        this.obsidianAttempts.clear(event.getPlayer().getUniqueId());
        this.blocks.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockClick(PlayerInteractEvent event) {
        Player player = event.getPlayer();

        if (event.getAction() != Action.LEFT_CLICK_BLOCK) return;

        Block block = event.getClickedBlock();

        if (block == null || !Bukkit.isOwnedByCurrentRegion(block.getLocation())
                || block.isEmpty() || !this.customManager.getBlastBlockList().contains(block.getType())) return;

        HashMap<Block, BlockFace> blockFace = new HashMap<>();
        blockFace.put(block, event.getBlockFace());
        this.blocks.put(player.getUniqueId(), blockFace);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlastBreak(BlockBreakEvent event) {
        if (!event.isDropItems() || EventUtils.isIgnoredEvent(event)) return;

        Player player = event.getPlayer();
        Block initialBlock = event.getBlock();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(initialBlock.getLocation())) return;
        final Map<Block, BlockFace> clicked = this.blocks.get(player.getUniqueId());
        final BlockFace face = clicked == null ? null : clicked.get(initialBlock);
        if (face == null) return;
        ItemStack currentItem = this.methods.getItemInHand(player);
        Map<CEnchantment, Integer> enchantments = enchantmentBookSettings.getEnchantments(currentItem);
        final CEnchantment blast = CEnchantments.DETONATE.getEnchantment();
        if (blast == null) return;
        final Integer storedLevel = enchantments.get(blast);
        if (storedLevel == null || !EnchantUtils.isMassBlockBreakActive(player, CEnchantments.DETONATE, enchantments)) return;
        final int level = enchantmentBookSettings.useUnsafeEnchantments() ? storedLevel : Math.min(storedLevel, blast.getMaxLevel());

        // TODO(reload-durability-settings): load both Blast and VeinMiner Full-Durability flags in the shared reload hook.
        boolean damage = FileKeys.CONFIG.getConfiguration().getBoolean("Settings.EnchantmentOptions.Blast-Full-Durability", true);
        final var detonate = TuningConfig.classic().detonate();
        Set<Block> blockList = getBlocks(initialBlock.getLocation(), face, (level - 1) * detonate.extraDepthPerLevel(),
                detonate.areaRadius());
        this.blocks.remove(player.getUniqueId());

        blockList.removeIf(block -> !Bukkit.isOwnedByCurrentRegion(block.getLocation()));
        if (massBlockBreakCheck(player, blockList)) return;
        final boolean fuse = !SyntheticHit.isBleedTick()
                && enchantments.getOrDefault(CEnchantments.FUSE.getEnchantment(), 0) > 0
                && EnchantUtils.isEventActive(CEnchantments.FUSE, player, currentItem, enchantments);
        event.setCancelled(true);

        // Auto Smelt may only touch the block the player mined; every other block Detonate breaks is left alone.
        final Block previousOrigin = this.blastOrigin.get();
        this.blastOrigin.set(initialBlock);

        try {
            for (Block block : blockList) {
                if (!Bukkit.isOwnedByCurrentRegion(block.getLocation())) continue;
                // The break clears the material, so the roll has to read it first.
                final Material type = block.getType();
                if (block.isEmpty() || !customManager.getBlastBlockList().contains(type)) continue;
                if (breakBlastBlock(player, block, currentItem, blockList, fuse)) continue;
                // One Prospector roll per block Detonate really broke; a vetoed break returned above.
                rollProspector(player, type, currentItem, enchantments, xp -> dropProspectorXp(block, xp));
                if (damage) this.methods.removeDurability(currentItem, player, enchantments);
            }
        } finally {
            if (previousOrigin == null) this.blastOrigin.remove();
            else this.blastOrigin.set(previousOrigin);
        }
        if (!damage) this.methods.removeDurability(currentItem, player, enchantments);
    }

    private boolean breakBlastBlock(Player player, Block block, ItemStack tool, Set<Block> blastBlocks, boolean fuse) {
        final ToolEnchantLogic.FuseBinding<BlockDropItemEvent, Block> previous = this.blastSmelting.get();
        if (fuse) this.blastSmelting.set(new ToolEnchantLogic.FuseBinding<>(blastBlocks));
        else this.blastSmelting.remove();

        try {
            final ToolEnchantLogic.FuseBinding<BlockDropItemEvent, Block> binding = this.blastSmelting.get();

            // The hook receives the exact event this break creates, so a nested drop event for the same block and
            // player cannot be mistaken for the Blast one.
            return this.methods.playerBreakBlock(player, block, tool, this.customManager.isDropBlocksBlast(), binding == null ? null : binding::bind);
        } finally {
            if (previous == null) this.blastSmelting.remove();
            else this.blastSmelting.set(previous);
        }
    }


    @EventHandler(priority =  EventPriority.LOW, ignoreCancelled = true)
    public void onVeinMinerBreak(BlockBreakEvent event) {
        if (!isOreBlock(event.getBlock().getType())
                || !event.isDropItems()
                || EventUtils.isIgnoredEvent(event))
            return;

        Player player = event.getPlayer();
        Block currentBlock = event.getBlock();
        ItemStack currentItem = methods.getItemInHand(player);
        Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(currentItem);
        if (!EnchantUtils.isMassBlockBreakActive(player, CEnchantments.VEINMINER, enchantments)) return;

        boolean damage = FileKeys.CONFIG.getConfiguration().getBoolean("Settings.EnchantmentOptions.VeinMiner-Full-Durability", true);
        final var settings = TuningConfig.fork().veinMiner();
        HashSet<Block> blockList = getOreBlocks(currentBlock.getLocation(),
                settings.searchDepthPerLevel() * enchantments.get(CEnchantments.VEINMINER.getEnchantment()), settings.maxBlocks());
        blockList.add(currentBlock);

        if (massBlockBreakCheck(player, blockList)) return;

        event.setCancelled(true);

        for (Block block : blockList) {
            if (block.isEmpty()) continue;
            if (this.methods.playerBreakBlock(player, block, currentItem, this.customManager.isDropBlocksVeinMiner())) continue;
            if (damage) this.methods.removeDurability(currentItem, player, enchantments);
        }

        if (!damage) this.methods.removeDurability(currentItem, player, enchantments);
    }

    private boolean massBlockBreakCheck(Player player, Set<Block> blockList) {
        MassBlockBreakEvent event = new MassBlockBreakEvent(player, blockList);
        this.plugin.getServer().getPluginManager().callEvent(event);

        return event.isCancelled();
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onDropAlter(BlockDropItemEvent event) {
        transformDrops(event);
    }

    // Runs after drop vetoes and before the later-registered Telepathy handler.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAutoSell(BlockDropItemEvent event) {
        final AutoSellLogic.DropSeller<BlockDropItemEvent> seller = this.autoSeller;
        if (seller != null && !event.isCancelled()) seller.sell(event);
    }

    private void transformDrops(BlockDropItemEvent event) {
        if (!isOreBlock(event.getBlockState().getType())) return;

        Player player = event.getPlayer();
        final ToolEnchantLogic.FuseBinding<BlockDropItemEvent, Block> blast = this.blastSmelting.get();
        if (blast != null && blast.matches(event, event.getBlock())) {
            if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
            for (Item entity : event.getItems()) {
                if (!Bukkit.isOwnedByCurrentRegion(entity)) continue;
                final ItemStack drop = entity.getItemStack();
                if (isOre(drop.getType())) entity.setItemStack(getOreDrop(drop, drop.getAmount()));
            }
            return; // Fuse uses the mapping, not Auto Smelt's proc or bonus-amount rolls.
        }

        // Inside a Detonate break, Auto Smelt (roll, bonus ore, smelting) applies only to the mined block.
        final Block origin = this.blastOrigin.get();
        if (origin != null && !origin.equals(event.getBlock())) return;

        ItemStack item = this.methods.getItemInHand(player);
        Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getEnchantments(item);

        List<Item> oldDrops = event.getItems();

        if (EnchantUtils.isEventActive(CEnchantments.AUTOSMELT, player, item, enchants)) {
            int level = enchants.get(CEnchantments.AUTOSMELT.getEnchantment());

            for (int j = 0; j < oldDrops.size(); j++) {
                Item entityItem  = oldDrops.get(j);
                ItemStack drop = entityItem.getItemStack();
                int amountToAdd = 0;

                if (!isOre(drop.getType())) continue;

                for (int i = 0; i < level; i++) {
                    if (CEnchantments.AUTOSMELT.chanceSuccessful(level)) ++amountToAdd;
                }

                drop = getOreDrop(drop, drop.getAmount() + amountToAdd);

                entityItem.setItemStack(drop);
                event.getItems().set(j, entityItem);
            }

            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExperience(BlockBreakEvent event) {
        Player player = event.getPlayer();

        if (event.getExpToDrop() <= 0) return; // If block doesn't drop xp on break, return.

        ItemStack item = this.methods.getItemInHand(player);
        Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getEnchantments(item);

        if (!EnchantUtils.isEventActive(CEnchantments.EXPERIENCE, player, item, enchants)) return;

        event.setExpToDrop(event.getExpToDrop() + (TuningConfig.classic().experience().xpPerLevel()
                * enchants.get(CEnchantments.EXPERIENCE.getEnchantment()) + TuningConfig.classic().experience().baseXp()));
    }

    /**
     * Prospector: a chance on an ore or stone break to add bonus XP and pay a Vault
     * reward. The manual break rolls here; Detonate cancels this event and breaks its
     * blocks itself, so it rolls once per block it broke through {@link #rollProspector}.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProspector(BlockBreakEvent event) {
        final Player player = event.getPlayer();
        final Block block = event.getBlock();

        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(block.getLocation())) return;
        final Material type = block.getType();
        if (!isProspectorBlock(type)) return;

        final ItemStack item = this.methods.getItemInHand(player);
        final Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getEnchantments(item);

        rollProspector(player, type, item, enchants, xp -> event.setExpToDrop(event.getExpToDrop() + xp));
    }

    /**
     * One Prospector activation for one block: the same chance roll and the same payout
     * for a manual break and a block Detonate broke. The XP is handed back to the caller
     * so a cancelled Detonate break never pays and the callers keep their own XP path.
     */
    private void rollProspector(final Player player, final Material type, final ItemStack item,
                                final Map<CEnchantment, Integer> enchants, final IntConsumer xpPayout) {
        if (SyntheticHit.isBleedTick() || !isProspectorBlock(type)) return;

        if (!EnchantUtils.isEventActive(CEnchantments.PROSPECTOR, player, item, enchants)) return;

        final var settings = TuningConfig.fork().prospector();
        final int xp = settings.xpMin() + ThreadLocalRandom.current().nextInt(Math.max(0, settings.xpMax() - settings.xpMin()) + 1);
        final int money = settings.moneyMin() + ThreadLocalRandom.current().nextInt(Math.max(0, settings.moneyMax() - settings.moneyMin()) + 1);

        if (xp > 0) xpPayout.accept(xp);

        if (money > 0) this.starter.getCurrencyAPI().tryGiveCurrency(player, Currency.VAULT, money);
    }

    private void dropProspectorXp(final Block block, final int xp) {
        block.getWorld().spawn(block.getLocation(), ExperienceOrb.class).setExperience(xp);
    }

    private boolean isProspectorBlock(final Material material) {
        return isOreBlock(material)
                || material == Material.STONE
                || material == Material.DEEPSLATE
                || material == Material.NETHERRACK;
    }

    private HashSet<Block> getOreBlocks(Location loc, int amount, int maxBlocks) {
        HashSet<Block> blocks = new HashSet<>(Set.of(loc.getBlock()));
        HashSet<Block> newestBlocks = new HashSet<>(Set.of(loc.getBlock()));

        int depth = 0;

        // An empty frontier means the vein stopped growing; the remaining depths can never add a block.
        while (depth < amount && (maxBlocks == 0 || blocks.size() < maxBlocks) && !newestBlocks.isEmpty()) {
            HashSet<Block> tempBlocks = new HashSet<>();

            for (Block block1 : newestBlocks) {
                for (Block block : getSurroundingBlocks(block1)) {
                    if (!blocks.contains(block) && isOreBlock(block.getType())) tempBlocks.add(block);
                    if (maxBlocks != 0 && blocks.size() + tempBlocks.size() == maxBlocks) {
                        blocks.addAll(tempBlocks);
                        return blocks;
                    }
                }
            }

            blocks.addAll(tempBlocks);
            newestBlocks = tempBlocks;

            ++depth;
        }

        return blocks;
    } 
    
    private HashSet<Block> getSurroundingBlocks(Block block) {
        // Same six neighbours, added in the same order, without cloning a Location per neighbour.
        HashSet<Block> locations = new HashSet<>();

        locations.add(block.getRelative(BlockFace.UP));
        locations.add(block.getRelative(BlockFace.DOWN));
        locations.add(block.getRelative(BlockFace.EAST));
        locations.add(block.getRelative(BlockFace.WEST));
        locations.add(block.getRelative(BlockFace.SOUTH));
        locations.add(block.getRelative(BlockFace.NORTH));

        return locations;
    }

    private HashSet<Block> getBlocks(Location loc, BlockFace blockFace, Integer depth, int radius) {
        Location loc2 = loc.clone();

        switch (blockFace) {
            case SOUTH -> {
                loc.add(-radius, radius, -depth);
                loc2.add(radius, -radius, 0);
            }

            case WEST -> {
                loc.add(depth, radius, -radius);
                loc2.add(0, -radius, radius);
            }

            case EAST -> {
                loc.add(-depth, radius, radius);
                loc2.add(0, -radius, -radius);
            }

            case NORTH -> {
                loc.add(radius, radius, depth);
                loc2.add(-radius, -radius, 0);
            }

            case UP -> {
                loc.add(-radius, -depth, -radius);
                loc2.add(radius, 0, radius);
            }

            case DOWN -> {
                loc.add(radius, depth, radius);
                loc2.add(-radius, 0, -radius);
            }

            default -> {}
        }

        return this.methods.getEnchantBlocks(loc, loc2);
    }

    private boolean isOre(Material material) {
        return switch (material) {
            case COAL,
                 RAW_COPPER,
                 DIAMOND,
                 EMERALD,
                 RAW_GOLD,
                 RAW_IRON,
                 LAPIS_LAZULI,
                 REDSTONE,
                 GOLD_NUGGET,
                 QUARTZ -> true;
            default -> false;
        };
    }

    private boolean isOreBlock(Material material) {
        return switch (material) {
            case COAL_ORE, DEEPSLATE_COAL_ORE,
                 COPPER_ORE, DEEPSLATE_COPPER_ORE,
                 DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE,
                 EMERALD_ORE, DEEPSLATE_EMERALD_ORE,
                 GOLD_ORE, DEEPSLATE_GOLD_ORE,
                 IRON_ORE, DEEPSLATE_IRON_ORE,
                 LAPIS_ORE, DEEPSLATE_LAPIS_ORE,
                 REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE,
                 NETHER_GOLD_ORE,
                 NETHER_QUARTZ_ORE -> true;
            default -> false;
        };
    }

    private ItemStack getOreDrop(ItemStack item, int amount) {
        Material material = item.getType();
        ItemStack returnItem;

        Material smeltedMaterial = switch (material) {
            case COAL -> Material.COAL;
            case RAW_COPPER -> Material.COPPER_INGOT;
            case DIAMOND -> Material.DIAMOND;
            case EMERALD -> Material.EMERALD;
            case RAW_GOLD -> Material.GOLD_INGOT;
            case RAW_IRON -> Material.IRON_INGOT;
            case LAPIS_LAZULI -> Material.LAPIS_LAZULI;
            case REDSTONE -> Material.REDSTONE;
            case GOLD_NUGGET -> Material.GOLD_NUGGET;
            case QUARTZ -> Material.QUARTZ;
            default -> Material.AIR;
        };

        returnItem = (material == smeltedMaterial) ? item : new ItemStack(smeltedMaterial);

        returnItem.setAmount(amount);
        return returnItem;
    }
}
