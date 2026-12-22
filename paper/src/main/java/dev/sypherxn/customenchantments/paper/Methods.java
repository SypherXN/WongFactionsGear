package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.builders.types.MenuManager;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.enchants.EnchantmentType;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.NumberUtils;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.enchantments.ToolEnchantments;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import com.google.gson.Gson;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.block.CraftBlock;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

public class Methods {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);
    
    private final Server server = this.plugin.getServer();

    private final PluginManager pluginManager = this.server.getPluginManager();

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final SupportUtils support = this.platform.getSupport();

    public EnchantmentType getFromName(String name) {
        for (EnchantmentType enchantmentType : MenuManager.getEnchantmentTypes()) {
            if (enchantmentType.getName().equalsIgnoreCase(name)) return enchantmentType;
        }

        return null;
    }

    public int getRandomNumber(String range) {
        int number = 1;
        String[] split = range.split("-");

        if (NumberUtils.isInt(split[0]) && NumberUtils.isInt(split[1])) {
            int max = Integer.parseInt(split[1]) + 1;
            int min = Integer.parseInt(split[0]);

            number = getRandomNumber(min, max);

        }

        return number;
    }

    public int getRandomNumber(int min, int max) {
        return min + ThreadLocalRandom.current().nextInt(max - min);
    }

    public boolean hasPermission(CommandSender sender, String perm, boolean toggle) {
        if (sender instanceof Player player) {
            return hasPermission(player, perm, toggle);
        } else {
            return true;
        }
    }

    public boolean hasPermission(Player player, String perm, boolean toggle) {
        if (player.hasPermission("customenchantments." + perm) || player.hasPermission("customenchantments.admin")) {
            return true;
        } else {
            if (toggle) player.sendMessage(Messages.NO_PERMISSION.getMessage());

            return false;
        }
    }

    @NotNull
    public ItemStack getItemInHand(@NotNull Player player) {
        return player.getInventory().getItemInMainHand();
    }

    public void setItemInHand(@NotNull Player player, @Nullable ItemStack item) {
        player.getInventory().setItemInMainHand(item);
    }

    @Nullable
    public Player getPlayer(String name) {
        return this.plugin.getServer().getPlayer(name);
    }

    public boolean isPlayerOnline(String playerName, CommandSender sender) {
        for (Player player : this.plugin.getServer().getOnlinePlayers()) {
            if (player.getName().equalsIgnoreCase(playerName)) return true;
        }

        sender.sendMessage(Messages.NOT_ONLINE.getMessage());
        return false;
    }

    public void removeItem(@NotNull ItemStack item, @NotNull Player player) {
        removeItem(item, player, 1);
    }

    public void removeItem(@NotNull ItemStack item, @NotNull Player player, int amount) {
        try {
            boolean found = false;

            if (player.getInventory().contains(item)) {
                if (item.getAmount() <= amount) {
                    player.getInventory().removeItem(item);
                    found = true;
                } else {
                    found = true;
                    item.setAmount(item.getAmount() - amount);
                }
            }

            if (!found) {
                ItemStack offHand = player.getEquipment().getItemInOffHand();

                if (offHand.isSimilar(item)) {
                    if ((amount - offHand.getAmount()) >= 0) {
                        player.getEquipment().setItemInOffHand(new ItemStack(Material.AIR, 1));
                    } else {
                        offHand.setAmount(offHand.getAmount() - amount);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    @Nullable
    public ItemStack removeItem(@NotNull ItemStack item) {
        return removeItem(item, 1);
    }

    @Nullable
    public ItemStack removeItem(@NotNull ItemStack item, int amount) {
        ItemStack itemStack = item.clone();

        if (item.getAmount() <= amount) {
            itemStack = null;
        } else {
            itemStack.setAmount(item.getAmount() - amount);
        }

        return itemStack;
    }

    @NotNull
    public ItemStack addLore(@NotNull ItemStack item, String loreString) {
        List<net.kyori.adventure.text.Component> lore = item.lore();
        
        if (lore == null) lore = new ArrayList<>();

        lore.add(ColorUtils.legacyTranslateColourCodes(loreString));

        item.lore(lore);

        return item;
    }

    public boolean hasArgument(@NotNull String arg, @NotNull List<String> message) {
        for (String line : message) {
            line = ColorUtils.color(line).toLowerCase();

            if (line.contains(arg.toLowerCase())) return true;
        }

        return false;
    }

    public boolean randomPicker(int min, int max) {
        if (max <= min || max <= 0) return true;

        int chance = 1 + ThreadLocalRandom.current().nextInt(max);
        return chance <= min;
    }

    public Integer percentPick(int max, int min) {
        if (max == min) {
            return max;
        } else {
            return min + ThreadLocalRandom.current().nextInt(max - min);
        }
    }

    /**
     *
     * @param player The {@link Player} who's inventory should be checked.
     * @return Returns if the player's inventory is full while letting them know.
     */
    public boolean isInventoryFull(@NotNull Player player) {
        if (player.getInventory().firstEmpty() != -1) return false;
        player.sendMessage(Messages.INVENTORY_FULL.getMessage());
        return true;
    }

    /**
     *
     * @param player The {@link Player} to give items to.
     * @param item The {@link ItemStack} to give to the player.
     */
    public void addItemToInventory(@NotNull Player player, @NotNull ItemStack item) {
        player.getInventory().addItem(item).values().forEach(x -> player.getWorld().dropItem(player.getLocation(), x));
    }
    public void addItemToInventory(@NotNull Player player, @NotNull List<Item> itemList) {
        itemList.forEach(x -> addItemToInventory(player, x.getItemStack()));
    }

    @NotNull
    public List<LivingEntity> getNearbyLivingEntities(double radius, @NotNull Entity entity) {
        List<Entity> out = entity.getNearbyEntities(radius, radius, radius);
        List<LivingEntity> entities = new ArrayList<>();

        for (Entity en : out) {
            if (en instanceof LivingEntity) entities.add((LivingEntity) en);
        }

        return entities;
    }

    @NotNull
    public List<Entity> getNearbyEntities(double radius, @NotNull Entity entity) {
        return entity.getNearbyEntities(radius, radius, radius);
    }

    public void fireWork(@NotNull Location loc, @NotNull List<Color> colors) {
        fireWork(loc, new ArrayList<>(colors));
    }

    public void fireWork(@NotNull Location loc, @NotNull ArrayList<Color> colors) {
        Firework firework = loc.getWorld().spawn(loc, Firework.class);
        FireworkMeta fireworkMeta = firework.getFireworkMeta();
        fireworkMeta.addEffects(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                .withColor(colors)
                .trail(false)
                .flicker(false)
                .build());

        fireworkMeta.setPower(0);
        firework.setFireworkMeta(fireworkMeta);

        this.plugin.getFireworkDamageListener().addFirework(firework);

        new FoliaScheduler(this.plugin, loc) {
            @Override
            public void run() {
                firework.detonate();
            }
        }.runDelayed(2);
    }

    public Enchantment getEnchantment(@NotNull String enchantmentName) {
        try {
            // HashMap<String, String> enchantments = getEnchantments();
            enchantmentName = enchantmentName.replaceAll("-|_| ", "");

            for (Enchantment enchantment : Enchantment.values()) {
                // MC 1.13+ has the correct names.
                if (enchantment.getKey().getKey().replaceAll("-|_| ", "").equalsIgnoreCase(enchantmentName)) return enchantment;
            }
        } catch (Exception ignore) {}

        return null;
    }

    public int getMaxDurability(@NotNull ItemStack item) {
        int durability = item.getType().getMaxDurability();

        if (item.hasData(DataComponentTypes.MAX_DAMAGE)) {
            @Nullable final Integer damage = item.getData(DataComponentTypes.MAX_DAMAGE);

            if (damage != null) {
                durability = damage;
            }
        }

        return durability;
    }

    public int getDurability(@NotNull ItemStack item) {
        int durability = 0;

        if (item.hasData(DataComponentTypes.DAMAGE)) {
            @Nullable final Integer damage = item.getData(DataComponentTypes.DAMAGE);

            if (damage != null) {
                durability = damage;
            }
        }

        return durability;
    }

    public void setDurability(@NotNull ItemStack item, int newDamage) {
        newDamage = Math.max(newDamage, 0);

        item.setData(DataComponentTypes.DAMAGE, newDamage);
    }

    /**
     * Applies vanilla durability wear (including Unbreaking and PlayerItemDamageEvent).
     * Call on the player's region and use the returned stack, which may be empty.
     */
    public static ItemStack wearArmor(@NotNull final Player player, @NotNull final ItemStack item, final int amount) {
        if (amount <= 0 || !Bukkit.isOwnedByCurrentRegion(player) || item.isEmpty()) return item;

        return player.damageItemStack(item, amount);
    }

    public void removeDurability(@NotNull ItemStack item, @NotNull Player player) {
        removeDurability(item, player, null);
    }

    /** Reuses the held item's parsed enchants for one mass break, but rolls Reforged on each point of wear. */
    public void removeDurability(@NotNull ItemStack item, @NotNull Player player, @Nullable Map<CEnchantment, Integer> enchantments) {
        final int maxDurability = getMaxDurability(item);
        final int durability = getDurability(item);

        if (maxDurability == 0 || item.hasData(DataComponentTypes.UNBREAKABLE)) return;
        if (ToolEnchantments.preventsWear(player, item, this.plugin.getStarter().getEnchantmentBookSettings(), enchantments)) return;

        if (item.hasData(DataComponentTypes.ENCHANTMENTS)) {
            final boolean hasUnbreaking = item.getEnchantments().containsKey(Enchantment.UNBREAKING);

            if (hasUnbreaking) {
                final int level = item.getEnchantmentLevel(Enchantment.UNBREAKING);

                if (randomPicker(1, 1 + level)) {
                    if (durability + 1 >= maxDurability) {
                        item.setAmount(0);
                    } else {
                        setDurability(item, durability + 1);
                    }
                }

                return;
            }
        }

        if (durability + 1 >= maxDurability) {
            item.setAmount(0);
        } else {
            setDurability(item, durability + 1);
        }
    }

    public void explode(@NotNull final Player player) {
        final Location location = player.getLocation();
        final Vector vector = location.toVector();

        spawnExplodeParticles(player.getWorld(), location);

        final UUID uuid = player.getUniqueId();
        final var blast = TuningConfig.classic().selfDestruct();

        for (final Entity entity : getNearbyEntities(blast.radius(), player)) {
            if (!isBlastCandidate(entity)) continue;

            if (entity.getType() == EntityType.ITEM) {
                entity.remove();

                continue;
            }

            if (!(entity instanceof LivingEntity livingEntity) || livingEntity instanceof ArmorStand) continue;
            if (livingEntity.isDead() || !livingEntity.isValid()) continue;

            if (this.support.isFriendly(player, livingEntity)) continue;

            final UUID entityUUID = entity.getUniqueId();

            if (uuid.equals(entityUUID)) continue;

            SyntheticHit.damageBlast(player, livingEntity, blast.damageHp());

            if (!Bukkit.isOwnedByCurrentRegion(livingEntity) || livingEntity.isDead()) continue;

            Vector push = livingEntity.getLocation().toVector().subtract(vector);
            if (push.lengthSquared() < 1.0E-4) push = new Vector(0, 0, 0);
            else push.normalize();

            livingEntity.setVelocity(push.multiply(blast.knockbackStrength()).setY(blast.knockbackUpward()));
        }
    }

    private static final Gson gson = new Gson();

    public static Gson getGson() {
        return gson;
    }

    private void spawnExplodeParticles(@NotNull World world, @NotNull Location location) {
        world.spawnParticle(Particle.FLAME, location, 200);
        world.spawnParticle(Particle.CLOUD, location, 30, .4F, .5F, .4F);
        world.spawnParticle(Particle.EXPLOSION, location, 2);

        world.playSound(location, Sound.ENTITY_GENERIC_EXPLODE, 1, 1);
    }

    /**
     * Boom's extra explosion, run after a melee or ranged hit has landed (a next-tick task on
     * the hit victim's scheduler). It is a separate blast, never part of the hit's damage: the
     * direct victim's hurt window is cleared first so the hit that just landed cannot swallow it,
     * and every target takes {@link SyntheticHit#damageBlast attributed blast damage}, which no
     * CE handler treats as a hit, so Boom cannot proc itself or any other on-hit enchant.
     * Bystanders are filtered by friendly, combat and region rules, and loose items are cleared.
     *
     * @param center blast centre: the arrow's impact point, or the victim's body for a melee hit
     * @param onBlastVictim optional status-only follow-up run for each struck victim except the direct one
     */
    public void explodeAfterHit(@NotNull Player shooter, @Nullable LivingEntity directVictim, @NotNull Location center,
                                @Nullable Consumer<LivingEntity> onBlastVictim) {
        final var settings = TuningConfig.fork().boom();
        final World world = center.getWorld();

        if (world == null || !world.equals(shooter.getWorld()) || !shooter.isOnline()) return;
        if (!this.support.isCombatEnabled(center)) return;

        final Vector origin = center.toVector();

        spawnExplodeParticles(world, center);

        for (final Entity entity : world.getNearbyEntities(center, settings.radius(), settings.radius(), settings.radius())) {
            if (!isBlastCandidate(entity)) continue;

            if (entity.getType() == EntityType.ITEM) {
                entity.remove();

                continue;
            }

            if (!(entity instanceof LivingEntity livingEntity) || livingEntity instanceof ArmorStand) continue;
            if (livingEntity.isDead() || !livingEntity.isValid()) continue;
            if (livingEntity.getUniqueId().equals(shooter.getUniqueId())) continue;
            if (this.support.isFriendly(shooter, livingEntity)) continue;

            // The hit that triggered Boom just opened this victim's hurt window; the blast is its own hit.
            if (directVictim != null && livingEntity.getUniqueId().equals(directVictim.getUniqueId())) livingEntity.setNoDamageTicks(0);

            SyntheticHit.damageBlast(shooter, livingEntity, settings.damageHp());

            if (!Bukkit.isOwnedByCurrentRegion(livingEntity) || livingEntity.isDead()) continue;

            // Status-only bow enchants for blast victims. The direct victim of a landed hit already
            // took the arrow's own statuses, so only bystanders (and every victim of a block impact) get them.
            if (onBlastVictim != null && (directVictim == null
                    || !livingEntity.getUniqueId().equals(directVictim.getUniqueId()))) {
                onBlastVictim.accept(livingEntity);

                if (!Bukkit.isOwnedByCurrentRegion(livingEntity) || livingEntity.isDead()) continue;
            }

            Vector push = livingEntity.getLocation().toVector().subtract(origin);

            // A centre on top of the victim has no direction: push away from the attacker instead.
            if (push.lengthSquared() < 1.0E-4) push = livingEntity.getLocation().toVector().subtract(shooter.getLocation().toVector());
            if (push.lengthSquared() < 1.0E-4) push = new Vector(0, 0, 0);
            else push.normalize();

            livingEntity.setVelocity(push.multiply(settings.knockbackStrength()).setY(settings.knockbackUpward()));
        }
    }

    private boolean isBlastCandidate(final Entity entity) {
        // Blasts can reach neighbouring regions, but may not mutate entities there.
        return this.support.isCombatEnabled(entity.getLocation()) && Bukkit.isOwnedByCurrentRegion(entity);
    }

    @NotNull
    public HashSet<Block> getEnchantBlocks(@NotNull Location loc, @NotNull Location loc2) {
        HashSet<Block> blockList = new HashSet<>();
        int topBlockX = (Math.max(loc.getBlockX(), loc2.getBlockX()));
        int bottomBlockX = (Math.min(loc.getBlockX(), loc2.getBlockX()));
        int topBlockY = (Math.max(loc.getBlockY(), loc2.getBlockY()));
        int bottomBlockY = (Math.min(loc.getBlockY(), loc2.getBlockY()));
        int topBlockZ = (Math.max(loc.getBlockZ(), loc2.getBlockZ()));
        int bottomBlockZ = (Math.min(loc.getBlockZ(), loc2.getBlockZ()));

        for (int x = bottomBlockX; x <= topBlockX; x++) {
            for (int z = bottomBlockZ; z <= topBlockZ; z++) {
                for (int y = bottomBlockY; y <= topBlockY; y++) {
                    if (loc.getWorld() != null) blockList.add(loc.getWorld().getBlockAt(x, y, z));
                }
            }
        }

        return blockList;
    }

    public void entityEvent(@NotNull Player damager, @NotNull LivingEntity entity, @NotNull EntityDamageEvent damageByEntityEvent) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) return;

        final UUID damagerId = damager.getUniqueId();

        EventUtils.addIgnoredEvent(damageByEntityEvent);
        EventUtils.addIgnoredUUID(damagerId);

        // A throw here (another plugin, or a cross-region entity under Folia) must never leave
        // the attacker marked: an ignored UUID silently disables every one of their enchants.
        try {
            this.pluginManager.callEvent(damageByEntityEvent);

            if (damageByEntityEvent.isCancelled()) return;
            if (!Bukkit.isOwnedByCurrentRegion(entity)) return;

            final Location location = entity.getLocation();

            if (this.support.isCombatEnabled(location) && !this.support.isFriendly(damager, entity)) {
                entity.damage(damageByEntityEvent.getDamage(), damageByEntityEvent.getDamageSource());
            }
        } finally {
            EventUtils.removeIgnoredEvent(damageByEntityEvent);
            EventUtils.removeIgnoredUUID(damagerId);
        }
    }

    public Entity lightning(@NotNull LivingEntity entity) {
        Location loc = entity.getLocation();

        Entity lightning = null;

        if (loc.getWorld() != null) lightning = loc.getWorld().strikeLightning(loc);

        int lightningSoundRange = FileKeys.CONFIG.getConfiguration().getInt("Settings.EnchantmentOptions.Lightning-Sound-Range", 160);

        try {
            loc.getWorld().playSound(loc, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, (float) lightningSoundRange / 16f, 1);
        } catch (Exception ignore) {}

        return lightning;
    }

    public void switchCurrency(@NotNull Player player, @NotNull Currency option, @NotNull String one, @NotNull String two, @NotNull String cost) {
        HashMap<String, String> placeholders = new HashMap<>();

        placeholders.put(one, cost);
        placeholders.put(two, cost);

        switch (option) {
            case VAULT -> player.sendMessage(Messages.NEED_MORE_MONEY.getMessage(placeholders));
            case XP_LEVEL -> player.sendMessage(Messages.NEED_MORE_XP_LEVELS.getMessage(placeholders));
            case XP_TOTAL -> player.sendMessage(Messages.NEED_MORE_TOTAL_XP.getMessage(placeholders));
        }
    }

    /**
     *
     * @param event The event to check.
     * @return True if the event is cancelled.
     */
    public boolean isEventCancelled(@NotNull Event event) {
        return !event.callEvent();
    }

    /**
     * Checks if the player is in creative mode and lets them know that they should not be.
     * @param player The {@link Player} whom to check.
     * @return True if the player is in creative mode.
     */
    public boolean inCreativeMode(@NotNull Player player) {
        if (player.getGameMode() != GameMode.CREATIVE) return false;

        player.sendMessage(Messages.PLAYER_IS_IN_CREATIVE_MODE.getMessage());
        return true;
    }

    /**
     * Plays item break sound and effect.
     * @param player The {@link Player} who's item broke.
     */
    public void playItemBreak(@NotNull Player player, @NotNull ItemStack item) {
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1, 1);
        player.getWorld().spawnParticle(Particle.ITEM, player.getEyeLocation(), 10, 0.3, 0.5, 0.3, 0, item);
    }

    /**
     * Imitates all the events called when a player breaks a block.
     * Only calls #BlockDropItemEvent if the event isn't cancelled,
     * and there are drops.
     * @param player The player that will "break" the block.
     * @param block The block that was broken.
     * @param tool ItemStack used to break the block.
     * @return If the event was cancelled.
     */
    public boolean playerBreakBlock(@NotNull Player player, @NotNull Block block, @NotNull ItemStack tool, boolean hasDrops) {
        return playerBreakBlock(player, block, tool, hasDrops, null);
    }

    /**
     * Same as {@link #playerBreakBlock(Player, Block, ItemStack, boolean)}, with an optional hook that receives the
     * exact {@link BlockDropItemEvent} this call creates, synchronously on the breaking thread, after construction
     * and before dispatch. It exists so a caller can recognise its own drop event by identity; it is not a way to
     * alter the break. A null hook leaves every break, drop and XP path unchanged.
     */
    public boolean playerBreakBlock(@NotNull Player player, @NotNull Block block, @NotNull ItemStack tool, boolean hasDrops, @Nullable Consumer<BlockDropItemEvent> dropEventHook) {
        // My favorite chain of methods I created. Feel free to ask if there are problems. -TDL
        // A break only ever happens on the block's own region; anywhere else doing the
        // work would throw instead of leaving the block alone.
        if (!Bukkit.isOwnedByCurrentRegion(block.getLocation())) return true;

        BlockBreakEvent blockBreak = new BlockBreakEvent(block, player);
        Collection<ItemStack> dropItems = !tool.isEmpty() ? block.getDrops(tool, player) : block.getDrops();
        if (dropItems.isEmpty()) blockBreak.setDropItems(false);
        blockBreak.setExpToDrop(getXPThroughNMS(block, tool));

        EventUtils.addIgnoredEvent(blockBreak);

        try {
            this.plugin.getServer().getPluginManager().callEvent(blockBreak);
        } finally {
            // A listener that throws must not leave the event in the ignored set.
            EventUtils.removeIgnoredEvent(blockBreak);
        }

        if (blockBreak.isCancelled()) return true;

        if (blockBreak.isDropItems() && hasDrops) blockDropItems(player, block, dropItems, dropEventHook);
        dropXP(block, blockBreak.getExpToDrop()); //This will always try to drop xp when the event is not cancelled, as apposed to relying on isDropItems().

        block.setType(Material.AIR);
        return false;
    }


    /**
     * Used to drop XP.
     * @param block The block that is dropping xp.
     * @param expToDrop The amount of xp it should drop.
     */
    private void dropXP(@NotNull Block block, int expToDrop) {
        if (expToDrop < 1) return;

        ExperienceOrb exp = block.getWorld().spawn(block.getLocation(), ExperienceOrb.class);
        exp.setExperience(expToDrop);
    }

    /**
     * Imitates the blockDropItemEvent usage.
     * @param player The player that broke the block.
     * @param block The block that was broken.
     * @param items The items that will be dropped from the broken block.
     */
    private void blockDropItems(@NotNull Player player, @NotNull Block block, @NotNull Collection<ItemStack> items, @Nullable Consumer<BlockDropItemEvent> dropEventHook) {
        List<Item> dropItems = new ArrayList<>();

        items.forEach(item -> dropItems.add(block.getWorld().dropItemNaturally(block.getLocation(), item)));

        BlockDropItemEvent event = new BlockDropItemEvent(block, block.getState(), player, dropItems);

        if (dropEventHook != null) dropEventHook.accept(event);

        this.plugin.getServer().getPluginManager().callEvent(event);

        // If cancelled, removes the blocks as they should have never been there.
        // This mimics the method that the base server uses.
        if (event.isCancelled()) dropItems.forEach(Entity::remove);

    }

    /**
     *
     * @param block The {@link Block} to get xp of when broken.
     * @param item The {@link ItemStack} used to break the block.
     * @return The amount of xp the block would drop when broken by that item.
     */
    private int getXPThroughNMS(@NotNull Block block, @NotNull ItemStack item) { // When it breaks, you can not blame me as I was left unsupervised. -TDL
        // A Paper update that moves these internals must degrade to no XP, not take
        // every mass break down with it.
        try {
            CraftBlock cb = (CraftBlock) block;

            net.minecraft.world.level.block.state.BlockState iWorldblockdata = cb.getBlockState();
            net.minecraft.world.level.block.Block worldBlock = iWorldblockdata.getBlock();
            net.minecraft.world.item.ItemStack nmsItem = CraftItemStack.asNMSCopy(item);
            return worldBlock.getExpDrop(iWorldblockdata, cb.getLevel().getMinecraftWorld(), cb.getPosition(), nmsItem, true);
        } catch (final LinkageError | RuntimeException exception) {
            return 0;
        }
    }
}
