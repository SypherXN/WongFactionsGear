package dev.sypherxn.customenchantments.paper.enchantments;

import dev.durabilitymodifier.DurabilityModule;
import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.events.MassBlockBreakEvent;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.bleed.BleedSystem;
import dev.sypherxn.customenchantments.paper.api.utils.AntiGankSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BarbarianSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BlacksmithSettings;
import dev.sypherxn.customenchantments.paper.api.utils.CleaveSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.DebuffCooldown;
import dev.sypherxn.customenchantments.paper.api.utils.DeepWoundsSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DemonForgedSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DevourSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EntityUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.InsanitySettings;
import dev.sypherxn.customenchantments.paper.api.utils.PummelSettings;
import dev.sypherxn.customenchantments.paper.api.utils.RogueSettings;
import dev.sypherxn.customenchantments.paper.api.utils.StripperLogic;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.api.utils.WeaponHit;
import dev.sypherxn.customenchantments.paper.api.utils.BowUtils;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.HashSet;
import java.util.Queue;
import java.util.LinkedList;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public class AxeEnchantments implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final SupportUtils support = this.platform.getSupport();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private final BowUtils bowUtils = this.starter.getBowUtils();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    private volatile CombatState combatState = new CombatState(this.plugin);

    private static final class CombatState {
        // Each inner map is accessed only on its wielder's owning region.
        private final Map<UUID, Map<UUID, Long>> recentAttackers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<UUID, Long> rogueCooldowns = new ConcurrentHashMap<>();
        private final DebuffCooldown<CEnchantments> debuffCooldown;
        // Weak keys: an event whose MONITOR pass never runs cannot pin these entries.
        private final Map<EntityDamageEvent, HitItem> pendingHits = Collections.synchronizedMap(new WeakHashMap<>());
        private final Map<EntityDamageEvent, PendingRepair> pendingBlacksmith = Collections.synchronizedMap(new WeakHashMap<>());

        private CombatState(final CustomEnchantments plugin) {
            this.debuffCooldown = new DebuffCooldown<>(() -> ArmorEnchantments.debuffEpoch(plugin));
        }
    }

    private record HitItem(WeaponHit hit, boolean canBleed) {}
    private record PendingRepair(Player attacker, int level) {}

    public void clearCombatState() {
        // In-flight hits can finish against their old state without repopulating the new maps.
        this.combatState = new CombatState(this.plugin);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onTreeFeller(BlockBreakEvent event) {
        if (!event.isDropItems() || EventUtils.isIgnoredEvent(event)) return;

        Player player = event.getPlayer();
        final Block origin = event.getBlock();
        if (!Tag.LOGS.isTagged(origin.getType())) return;

        ItemStack currentItem = methods.getItemInHand(player);

        Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(currentItem);
        if (!EnchantUtils.isEventActive(CEnchantments.TREEFELLER, player, currentItem, enchantments)) return;

        final var settings = TuningConfig.fork().treeFeller();
        Set<Block> blockList = getTree(origin, settings.logLimitPerLevel()
                * enchantments.get(CEnchantments.TREEFELLER.getEnchantment()), settings.horizontalRadius());
        boolean damage = FileKeys.CONFIG.getConfiguration().getBoolean("Settings.EnchantmentOptions.TreeFeller-Full-Durability", true);

        if (!new MassBlockBreakEvent(player, blockList).callEvent()) return;

        for (Block block : blockList) {
            if (block == event.getBlock()) continue;
            if (this.methods.playerBreakBlock(player, block, currentItem, true)) continue;
            if (damage) this.methods.removeDurability(currentItem, player);
        }

        if (!damage) this.methods.removeDurability(currentItem, player);

    }

    /**
     * Stripper: right-clicking a log strips the connected same-type logs up to
     * the level's limit. Each block goes through a synthetic, ignored
     * {@link BlockBreakEvent} and the native {@link EntityChangeBlockEvent} so
     * protection plugins can still refuse it, just as Excavator's breaks do.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStripper(final PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        if (event.useItemInHand() == Event.Result.DENY || event.useInteractedBlock() == Event.Result.DENY) return;

        final Block clicked = event.getClickedBlock();

        if (clicked == null) return;

        final Player player = event.getPlayer();

        // Read ownership before any block state: Folia gives no safe cross-region read.
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(clicked.getLocation())) return;
        if (!Tag.LOGS.isTagged(clicked.getType())) return;

        final ItemStack item = this.methods.getItemInHand(player);
        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

        if (!EnchantUtils.isMassBlockBreakActive(player, CEnchantments.STRIPPER, enchantments)) return;

        final Integer stored = enchantments.get(CEnchantments.STRIPPER.getEnchantment());

        if (stored == null || stored < 1) return;

        final Material stripped = strippedMaterial(clicked.getType());

        if (stripped == null) return;

        final var settings = TuningConfig.fork().stripper();
        final List<StripTarget> targets = new ArrayList<>();

        for (final StripperLogic.Pos pos : StripperLogic.connected(
                new StripperLogic.Pos(clicked.getX(), clicked.getY(), clicked.getZ()),
                settings.limit(stored),
                candidate -> {
                    final Block block = loadedBlock(clicked, candidate);

                    return block != null && block.getType() == clicked.getType();
                })) {
            final Block block = loadedBlock(clicked, pos);

            if (block == null || block.getType() != clicked.getType()) continue;

            final BlockData data = strippedData(block, stripped);

            if (!mayStrip(player, block)) continue;
            if (!mayChangeBlock(player, block, data)) continue;

            targets.add(new StripTarget(block, data));
        }

        if (targets.isEmpty()) return;

        event.setCancelled(true);

        for (final StripTarget target : targets) target.block().setBlockData(target.data(), false);

        player.getWorld().playSound(clicked.getLocation(), Sound.ITEM_AXE_STRIP, 1.0f, 1.0f);

        final int cost = settings.durabilityCost();

        for (int i = 0; i < cost && !item.isEmpty(); i++) this.methods.removeDurability(item, player, enchantments);
    }

    private record StripTarget(Block block, BlockData data) {}

    /** A block only when the current region owns it and its chunk is loaded. */
    private Block loadedBlock(final Block origin, final StripperLogic.Pos pos) {
        final Location location = new Location(origin.getWorld(), pos.x(), pos.y(), pos.z());

        if (!Bukkit.isOwnedByCurrentRegion(location)) return null;
        if (!origin.getWorld().isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) return null;

        return origin.getWorld().getBlockAt(location);
    }

    private boolean mayStrip(final Player player, final Block block) {
        final BlockBreakEvent protection = new BlockBreakEvent(block, player);

        protection.setDropItems(false);
        protection.setExpToDrop(0);
        EventUtils.addIgnoredEvent(protection);

        try {
            this.plugin.getServer().getPluginManager().callEvent(protection);
        } finally {
            EventUtils.removeIgnoredEvent(protection);
        }

        return !protection.isCancelled();
    }

    /**
     * Paper treats a native axe strip as a cancellable {@link EntityChangeBlockEvent}.
     * Our manual strip fires the same event per target so protection plugins keep
     * their veto.
     */
    private boolean mayChangeBlock(final Player player, final Block block, final BlockData data) {
        final EntityChangeBlockEvent change = new EntityChangeBlockEvent(player, block, data);

        this.plugin.getServer().getPluginManager().callEvent(change);

        return !change.isCancelled();
    }

    /** Copy the log's axis onto the stripped block data instead of resetting it. */
    private static BlockData strippedData(final Block block, final Material stripped) {
        final BlockData data = stripped.createBlockData();
        final BlockData original = block.getBlockData();

        if (original instanceof Orientable source && data instanceof Orientable target) target.setAxis(source.getAxis());

        return data;
    }

    private static Material strippedMaterial(final Material material) {
        return Material.matchMaterial("STRIPPED_" + material.name());
    }

    private Set<Block> getTree(Block startBlock, int maxBlocks, int radius) {
        Set<Block> checkedBlocks = new HashSet<>(), tree = new HashSet<>();
        Queue<Block> queue = new LinkedList<>();
        queue.add(startBlock);
        checkedBlocks.add(startBlock);
        int startX = startBlock.getX(), startZ = startBlock.getZ();

        while (!queue.isEmpty()) {
            Block currentBlock = queue.poll();

            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    for (int y = -1; y <= 1; y++) {
                        if (tree.size() > maxBlocks) break;
                        if (x == 0 && y == 0 && z == 0) continue; // Skip initial block.

                        Block neighbor = currentBlock.getRelative(x, y, z);
                        if (neighbor.isEmpty() || checkedBlocks.contains(neighbor)) continue;
                        if (notInRange(startX, neighbor.getX(), radius) || notInRange(startZ, neighbor.getZ(), radius)) continue;

                        String neighborType = neighbor.getType().toString();

                        if ((neighborType.endsWith("LOG") || neighborType.endsWith("LEAVES"))) {
                            if (neighborType.endsWith("LOG")) tree.add(neighbor);
                            checkedBlocks.add(neighbor);
                            queue.add(neighbor);
                        }
                    }
                }
            }
        }
        return tree;
    }

    private boolean notInRange(int startPos, int pos2, int range) {
        return pos2 > (startPos + range) || pos2 < (startPos - range);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        if (!(event.getEntity() instanceof LivingEntity entity)) return;
        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null || hit.enchantments().isEmpty()) return;
        final Player damager = hit.attacker();
        if (EventUtils.isIgnoredUUID(damager.getUniqueId()) || EventUtils.isIgnoredUUID(event.getDamager().getUniqueId())) return;

        final CombatState state = this.combatState;
        if (damager.getUniqueId().equals(entity.getUniqueId())) return;
        if (this.support.isFriendly(damager, entity)) return;

        if (entity.isDead()) return;

        final CEnchantment bleed = CEnchantments.BLEED.getEnchantment();
        final boolean canBleed = bleed != null;

        final ItemStack item = hit.weapon();
        final Map<CEnchantment, Integer> enchantments = hit.enchantments();

        if (EnchantUtils.isEventActive(CEnchantments.BERSERK, damager, item, enchantments)) {
            final int berserkLevel = enchantments.get(CEnchantments.BERSERK.getEnchantment());
            final var berserk = TuningConfig.classic().berserk();
            // Strength and Mining Fatigue share one amplifier per level (I-III).
            final int berserkTicks = (berserk.baseDurationSeconds() + berserk.durationPerLevelSeconds() * berserkLevel) * 20;
            final int berserkAmplifier = Math.max(0, Math.min(255, berserk.baseAmplifier() + berserkLevel - 1));
            damager.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, berserkTicks, berserkAmplifier));
            damager.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, berserkTicks, berserkAmplifier));
        }

        if (EnchantUtils.isEventActive(CEnchantments.BLESSED, damager, item, enchantments)) removeBadPotions(damager);

        final var ravenous = TuningConfig.classic().ravenous();
        if (EnchantUtils.isEventActive(CEnchantments.RAVENOUS, damager, item, enchantments) && damager.getFoodLevel() < ravenous.maxFood()) {
            // Restore real hunger from the current food level; saturation never sets the bar.
            final int food = ravenous.foodPerLevel() * enchantments.get(CEnchantments.RAVENOUS.getEnchantment());

            damager.setFoodLevel(Math.min(ravenous.maxFood(), damager.getFoodLevel() + food));
        }

        if (EnchantUtils.isEventActive(CEnchantments.REKT, damager, item, enchantments)) HitAccumulator.multiply(event, TuningConfig.fork().rektMultiplier());

        if (EnchantUtils.isEventActive(CEnchantments.CURSED, damager, item, enchantments)) {
            final var settings = TuningConfig.fork().cursed();
            entity.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE,
                    settings.durationTicks(enchantments.get(CEnchantments.CURSED.getEnchantment())), settings.amplifier()));
        }

        if (EnchantUtils.isEventActive(CEnchantments.CONFUSION, damager, item, enchantments)) {
            final var settings = TuningConfig.fork().confusion();
            entity.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA,
                    settings.durationTicks(enchantments.get(CEnchantments.CONFUSION.getEnchantment())), settings.amplifier()));
        }

        if (EnchantUtils.isEventActive(CEnchantments.BATTLECRY, damager, item, enchantments) && Bukkit.isOwnedByCurrentRegion(damager)) {
            final var settings = TuningConfig.fork().battleCry();
            final double radius = settings.radius();
            final Location origin = damager.getLocation();
            final Vector originVector = origin.toVector();

            for (final Entity nearbyEntity : damager.getNearbyEntities(radius, radius, radius)) {
                // Live friendship providers need both entities on this region.
                if (!Bukkit.isOwnedByCurrentRegion(nearbyEntity) || this.support.isFriendly(damager, nearbyEntity)) continue;

                // Push away from the caster. Subtracting a normalised world position
                // produced enormous velocities, which froze the victim mid-air.
                final Vector direction = nearbyEntity.getLocation().toVector().subtract(originVector);
                if (direction.lengthSquared() < 1.0E-4) continue;

                final Vector velocity = direction.normalize().multiply(settings.strength()).setY(settings.verticalOffset());
                nearbyEntity.getScheduler().run(this.plugin, task -> {
                    if (!nearbyEntity.isValid() || !nearbyEntity.getWorld().equals(origin.getWorld())) return;

                    nearbyEntity.setVelocity(velocity);
                }, null);
            }
        }

        final int devourLevel = levelOf(enchantments, CEnchantments.DEVOUR);
        final int devourStacks = devourLevel > 0 ? BleedSystem.stacks(entity) : 0;
        final boolean devour = devourLevel > 0 && devourStacks > 0
                && EnchantUtils.isEventActive(CEnchantments.DEVOUR, damager, item, enchantments);

        applyAxeBonuses(event, damager, entity, item, enchantments, state);

        if (devour) {
            HitAccumulator.addBonus(event, HitAccumulator.current(event)
                    * DevourSettings.bonusFraction(devourLevel, devourStacks));
        }

        if ((canBleed && enchantments.containsKey(bleed)) || levelOf(enchantments, CEnchantments.PUMMEL) > 0
                || levelOf(enchantments, CEnchantments.CLEAVE) > 0) {
            state.pendingHits.put(event, new HitItem(hit, canBleed));
        }
    }

    private static int levelOf(final Map<CEnchantment, Integer> enchantments, final CEnchantments enchant) {
        final CEnchantment key = enchant.getEnchantment();

        return key == null ? 0 : enchantments.getOrDefault(key, 0);
    }

    /**
     * Blacksmith, Anti Gank, Barbarian, Insanity and Rogue on a weapon hit.
     * The weapon-matchup bonuses use the shared budget. Blacksmith only rolls here and does
     * not touch damage; its armor wear and repair wait for {@link #onBlacksmithRepair}.
     */
    private void applyAxeBonuses(
            final EntityDamageByEntityEvent event,
            final Player damager,
            final LivingEntity victim,
            final ItemStack item,
            final Map<CEnchantment, Integer> enchantments,
            final CombatState state
    ) {
        final int blacksmithLevel = levelOf(enchantments, CEnchantments.BLACKSMITH);
        final int antiGankLevel = levelOf(enchantments, CEnchantments.ANTI_GANK);
        final int barbarianLevel = levelOf(enchantments, CEnchantments.BARBARIAN);
        final int insanityLevel = levelOf(enchantments, CEnchantments.INSANITY);
        final int rogueLevel = levelOf(enchantments, CEnchantments.ROGUE);

        if (blacksmithLevel < 1 && antiGankLevel < 1 && barbarianLevel < 1 && insanityLevel < 1 && rogueLevel < 1) return;

        double multiplier = 1.0;
        double matchup = 1.0;

        if (blacksmithLevel > 0 && victim instanceof Player && EnchantUtils.isEventActive(CEnchantments.BLACKSMITH, damager, item, enchantments)) {
            // The hit keeps its damage; the wear and repair wait for the committed result.
            state.pendingBlacksmith.put(event, new PendingRepair(damager, blacksmithLevel));
        }

        if (antiGankLevel > 0) {
            final Map<UUID, Long> hits = state.recentAttackers.get(damager.getUniqueId());

            if (hits != null) {
                final AntiGankSettings antiGank = TuningConfig.antiGank();
                final double bonus = antiGank.multiplier(antiGankLevel, antiGank.count(hits, System.nanoTime()));

                if (bonus > 1.0 && EnchantUtils.isEventActive(CEnchantments.ANTI_GANK, damager, item, enchantments)) {
                    multiplier = DamageModifiers.multiply(multiplier, bonus);
                }
            }
        }

        if (barbarianLevel > 0 || insanityLevel > 0) {
            final EntityEquipment equipment = victim.getEquipment();
            final String held = equipment == null ? "" : equipment.getItemInMainHand().getType().name();

            if (barbarianLevel > 0 && BarbarianSettings.isAxe(held)
                    && EnchantUtils.isEventActive(CEnchantments.BARBARIAN, damager, item, enchantments)) {
                matchup = TuningConfig.barbarian().multiplier(barbarianLevel, true);
            }

            if (insanityLevel > 0 && InsanitySettings.isSword(held)
                    && EnchantUtils.isEventActive(CEnchantments.INSANITY, damager, item, enchantments)) {
                matchup = TuningConfig.insanity().multiplier(insanityLevel, true);
            }
        }

        if (rogueLevel > 0 && damager.getWorld().equals(victim.getWorld())) {
            final RogueSettings rogue = TuningConfig.rogue();
            final UUID attackerId = damager.getUniqueId();
            final long now = System.nanoTime() / 1_000_000L;

            if (!rogue.onCooldown(state.rogueCooldowns, attackerId, now)) {
                final Location from = victim.getLocation();
                final Location at = damager.getLocation();
                final Vector facing = from.getDirection();

                // Horizontal plane only: the Y components are dropped before the angle is taken.
                if (rogue.isBehind(facing.getX(), facing.getZ(), at.getX() - from.getX(), at.getZ() - from.getZ())
                        && EnchantUtils.isEventActive(CEnchantments.ROGUE, damager, item, enchantments)
                        && rogue.claim(state.rogueCooldowns, attackerId, now)) {
                    multiplier = DamageModifiers.multiply(multiplier, rogue.multiplier(rogueLevel));
                }
            }
        }

        if (multiplier != 1.0) HitAccumulator.multiply(event, multiplier);

        if (matchup > 1.0) {
            HitAccumulator.addBonus(event, HitAccumulator.current(event) * (matchup - 1.0));
        }
    }

    /**
     * Demon Forged: on a landed weapon hit against a player, applies a timed
     * DurabilityModifier vulnerability debuff whose tier scales with pre-armor
     * damage (mirroring Disintegrate). Runs at MONITOR so the tier is based on
     * the pre-armor damage of a hit that really landed.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDemonForged(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null) return;
        final CEnchantment demonForged = CEnchantments.DEMONFORGED.getEnchantment();
        final Map<CEnchantment, Integer> enchantments = hit.enchantments();
        if (demonForged == null || !enchantments.containsKey(demonForged)) return;
        final Player damager = hit.attacker();
        if (EventUtils.isIgnoredUUID(damager.getUniqueId()) || EventUtils.isIgnoredUUID(event.getDamager().getUniqueId())) return;
        if (damager.getUniqueId().equals(victim.getUniqueId())) return;
        final double finalDamage = event.getFinalDamage();
        if (!(finalDamage > 0.0) || !Double.isFinite(finalDamage)) return;
        if (victim.isDead()) return;
        if (this.support.isFriendly(damager, victim)) return;

        final ItemStack item = hit.weapon();
        if (!EnchantUtils.isEventActive(CEnchantments.DEMONFORGED, damager, item, enchantments)) return;

        final DemonForgedSettings df = TuningConfig.demonForged();
        final int tier = df.points(event.getDamage());
        final DurabilityModule durability = this.plugin.getDurabilityModule();

        if (tier > 0 && durability != null) {
            durability.applyVulnerability(victim.getUniqueId(), df.multiplierFactor(tier), tier, df.durationMillis());
        }
    }

    /**
     * Blacksmith's commit, once per rolled hit. It is NOT annotated: CustomEnchantments registers it
     * explicitly at MONITOR after Feign Death's retry and Undying, so the final damage it checks is
     * the one the victim really takes. The registration delivers cancelled events too, so the pending
     * roll is always removed; a cancelled or zero-damage hit does nothing.
     *
     * <p>The hit's damage is never changed. Each of the victim's worn armor pieces takes the requested
     * extra wear through {@link Methods#wearArmor} (durability scaling, Unbreaking and Hardened all
     * apply), and only the wear that really landed is moved to the attacker's own armor as repair.
     * Ordinary hit wear and mcMMO Armor Impact happen elsewhere and never count.</p>
     */
    public void onBlacksmithRepair(final EntityDamageByEntityEvent event) {
        final PendingRepair repair = this.combatState.pendingBlacksmith.remove(event);

        if (repair == null || event.isCancelled()) return;

        final double finalDamage = event.getFinalDamage();

        if (!(finalDamage > 0.0) || !Double.isFinite(finalDamage)) return;
        if (!(event.getEntity() instanceof Player victim) || victim.isDead()) return;

        final Player damager = repair.attacker();

        if (damager.getUniqueId().equals(victim.getUniqueId()) || !damager.isOnline()) return;
        // Both players' gear is read and written here, so both must belong to this region.
        if (!Bukkit.isOwnedByCurrentRegion(damager) || !Bukkit.isOwnedByCurrentRegion(victim)) return;

        final int requested = TuningConfig.blacksmith().repairPoints(repair.level());

        if (requested <= 0) return;

        // The enemy wear stands even when the attacker has nothing left to repair.
        repairArmor(damager, wearEnemyArmor(victim, requested), requested);
    }

    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static int maxDurabilityOf(final ItemStack piece, final Damageable meta) {
        return meta.hasMaxDamage() ? meta.getMaxDamage() : piece.getType().getMaxDurability();
    }

    /**
     * Wears every damageable armor piece the victim has on by {@code requested} points and returns the
     * total that really landed. A broken piece is removed from its slot; a changed stack is written back.
     * Pieces are worked on a copy, so the slot still holds the pre-wear stack while the wear listeners run.
     */
    private static int wearEnemyArmor(final Player victim, final int requested) {
        final EntityEquipment equipment = victim.getEquipment();
        int landed = 0;

        for (final EquipmentSlot slot : ARMOR_SLOTS) {
            final ItemStack worn = equipment.getItem(slot);

            if (worn.isEmpty() || !(worn.getItemMeta() instanceof Damageable meta)) continue;

            final int maxDurability = maxDurabilityOf(worn, meta);

            if (maxDurability <= 0) continue;

            final int before = meta.getDamage();
            final ItemStack result = Methods.wearArmor(victim, worn.clone(), requested);
            final boolean broken = result == null || result.isEmpty();
            final int after = !broken && result.getItemMeta() instanceof Damageable resultMeta ? resultMeta.getDamage() : before;

            if (broken) equipment.setItem(slot, ItemStack.empty(), true);
            else if (!result.equals(worn)) equipment.setItem(slot, result, true);

            landed += BlacksmithSettings.appliedWear(before, maxDurability, broken, after, requested);
        }

        return landed;
    }

    /**
     * Spends the stolen wear pool on the player's own worn armor: round-robin over the damaged pieces in
     * helmet-to-boots order, at most {@code perPiece} on each and never past a piece's damage. Held items
     * are never touched and nothing is generated; pool left over once every piece is full is dropped.
     */
    private static void repairArmor(final Player player, final int pool, final int perPiece) {
        if (pool <= 0 || perPiece <= 0) return;

        final EntityEquipment equipment = player.getEquipment();
        final int[] maxDurability = new int[ARMOR_SLOTS.length];
        final int[] damageTaken = new int[ARMOR_SLOTS.length];

        for (int i = 0; i < ARMOR_SLOTS.length; i++) {
            final ItemStack piece = equipment.getItem(ARMOR_SLOTS[i]);

            if (piece.isEmpty() || !(piece.getItemMeta() instanceof Damageable meta)) continue;

            maxDurability[i] = maxDurabilityOf(piece, meta);
            damageTaken[i] = meta.getDamage();
        }

        final int[] repair = BlacksmithSettings.distributeRepair(pool, perPiece, maxDurability, damageTaken);

        for (int i = 0; i < ARMOR_SLOTS.length; i++) {
            if (repair[i] <= 0) continue;

            final ItemStack piece = equipment.getItem(ARMOR_SLOTS[i]).clone();

            if (!(piece.getItemMeta() instanceof Damageable meta)) continue;

            meta.setDamage(BlacksmithSettings.repairedDamage(damageTaken[i], repair[i]));
            piece.setItemMeta(meta);

            equipment.setItem(ARMOR_SLOTS[i], piece, true);
        }
    }

    /**
     * Pummel and Cleave, once the hit really landed (MONITOR, so the splash is based on the
     * final damage and a cancelled hit does nothing). Both are chance-based and each rolls
     * once per hit. Cleave's splash goes through {@link SyntheticHit#damage}: every CE damage
     * handler ignores a hit while that marker is set, so splash damage can never roll Cleave
     * again or trigger any other enchant (depth 1), and it respects armor and protections.
     * Folia: only entities this region owns are read or touched; a remote one is skipped.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPummelCleave(final EntityDamageByEntityEvent event) {
        final CombatState state = this.combatState;
        final HitItem hitItem = state.pendingHits.remove(event);
        if (hitItem == null || event.isCancelled()) return;
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        final Player damager = hitItem.hit().attacker();

        // No live entity reads before ownership is known.
        if (!Bukkit.isOwnedByCurrentRegion(damager) || !Bukkit.isOwnedByCurrentRegion(victim)) return;
        if (damager.getUniqueId().equals(victim.getUniqueId())) return;
        final double finalDamage = event.getFinalDamage();
        if (!(finalDamage > 0.0) || !Double.isFinite(finalDamage)) return;
        if (this.support.isFriendly(damager, victim)) return;

        final ItemStack item = hitItem.hit().weapon();
        final Map<CEnchantment, Integer> enchantments = hitItem.hit().enchantments();
        if (hitItem.canBleed() && !victim.isDead()) onBleedDamage(damager, victim, item, enchantments);
        if (!Bukkit.isOwnedByCurrentRegion(damager) || !Bukkit.isOwnedByCurrentRegion(victim)) return;
        if (EventUtils.isIgnoredUUID(damager.getUniqueId())) return;

        final int pummelLevel = levelOf(enchantments, CEnchantments.PUMMEL);
        final int cleaveLevel = levelOf(enchantments, CEnchantments.CLEAVE);

        if (pummelLevel < 1 && cleaveLevel < 1) return;

        final PummelSettings pummelSettings = TuningConfig.pummel();
        final int pummelTicks = pummelSettings.durationTicks(pummelLevel);
        final boolean pummel = pummelLevel > 0
                && state.debuffCooldown.tryProc(damager.getUniqueId(), CEnchantments.PUMMEL, pummelTicks,
                        () -> EnchantUtils.isEventActive(CEnchantments.PUMMEL, damager, item, enchantments)
                                && !event.isCancelled() && Bukkit.isOwnedByCurrentRegion(damager)
                                && Bukkit.isOwnedByCurrentRegion(victim));
        final boolean cleave = cleaveLevel > 0 && EnchantUtils.isEventActive(CEnchantments.CLEAVE, damager, item, enchantments);

        if ((!pummel && !cleave) || !Bukkit.isOwnedByCurrentRegion(damager) || !Bukkit.isOwnedByCurrentRegion(victim)) return;

        final CleaveSettings cleaveSettings = TuningConfig.cleave();

        final double pummelRadius = pummel ? pummelSettings.radius() : 0.0;
        final double cleaveRadius = cleave ? cleaveSettings.radius(cleaveLevel) : 0.0;
        final double search = Math.max(pummelRadius, cleaveRadius);

        final Location center = victim.getLocation();
        final double searchSquared = search * search;
        final double pummelSquared = pummelRadius * pummelRadius;
        final double cleaveSquared = cleaveRadius * cleaveRadius;
        final int pummelLimit = pummelSettings.maxTargets() - 1; // reserve the primary victim
        final PriorityQueue<NearbyTarget> pummelTargets = new PriorityQueue<>(Comparator.reverseOrder());
        final List<NearbyTarget> cleaveTargets = new ArrayList<>();

        for (final Entity candidate : victim.getNearbyEntities(search, search, search)) {
            if (!(candidate instanceof LivingEntity living) || candidate instanceof ArmorStand) continue;

            // By UUID, never by reference: the wielder and the primary victim must be skipped even if a wrapper hands out another instance.
            if (living.getUniqueId().equals(damager.getUniqueId()) || living.getUniqueId().equals(victim.getUniqueId())) continue;
            if (!Bukkit.isOwnedByCurrentRegion(living) || living.isDead() || !living.isValid()) continue;

            final Location location = living.getLocation();
            if (!location.getWorld().equals(center.getWorld())) continue;

            final double distanceSquared = location.distanceSquared(center);
            if (distanceSquared > searchSquared || this.support.isFriendly(damager, living)
                    || !this.support.isCombatEnabled(location)) continue;

            final NearbyTarget target = new NearbyTarget(living, distanceSquared, living.getUniqueId());
            if (pummel && distanceSquared <= pummelSquared) {
                if (pummelTargets.size() < pummelLimit) {
                    pummelTargets.add(target);
                } else if (target.compareTo(pummelTargets.element()) < 0) {
                    pummelTargets.remove();
                    pummelTargets.add(target);
                }
            }
            if (cleave && distanceSquared <= cleaveSquared) cleaveTargets.add(target);
        }

        if (pummel) {
            final PotionEffect slow = new PotionEffect(PotionEffectType.SLOWNESS, pummelTicks, pummelSettings.amplifier());

            // The primary victim is always included.
            if (victim.isValid()) victim.addPotionEffect(slow);

            for (final NearbyTarget target : pummelTargets) {
                if (Bukkit.isOwnedByCurrentRegion(target.entity())) target.entity().addPotionEffect(slow);
            }
        }

        if (cleave) {
            final double splash = cleaveSettings.splashDamage(event.getFinalDamage());

            if (splash <= 0.0) return;

            // Heapify once and only rank as far as the landed-hit cap requires.
            final PriorityQueue<NearbyTarget> nearest = new PriorityQueue<>(cleaveTargets);
            int hit = 0;

            while (hit < cleaveSettings.maxTargets() && !nearest.isEmpty()) {
                final LivingEntity living = nearest.remove().entity();
                if (!Bukkit.isOwnedByCurrentRegion(living) || !Bukkit.isOwnedByCurrentRegion(damager)) continue;

                // Never the primary victim: it is filtered out of the nearby list by UUID above.
                if (SyntheticHit.damage(damager, living, splash)) hit++;
            }
        }
    }

    private record NearbyTarget(LivingEntity entity, double distanceSquared, UUID id) implements Comparable<NearbyTarget> {
        @Override
        public int compareTo(final NearbyTarget other) {
            final int distance = Double.compare(this.distanceSquared, other.distanceSquared);
            return distance == 0 ? this.id.compareTo(other.id) : distance;
        }
    }

    /**
     * Arrow Break: while the axe is in the victim's main hand, a chance to cancel an incoming
     * arrow's damage and remove the arrow. Registered before Arrow Deflect's handler, so it
     * sees the hit first; a hit that is already cancelled (Arrow Deflect's window, another
     * plugin) or an arrow that is already gone is never consumed a second time.
     * Folia: skipped unless this region owns both the victim and the arrow.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArrowBreak(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (event.isCancelled() || event.getCause() != EntityDamageEvent.DamageCause.PROJECTILE) return;

        final Entity arrow = event.getDamager();

        if (!(arrow instanceof Arrow) && !(arrow instanceof SpectralArrow)) return;
        if (!(event.getEntity() instanceof Player victim)) return;

        if (!Bukkit.isOwnedByCurrentRegion(victim) || !Bukkit.isOwnedByCurrentRegion(arrow)) return;
        if (arrow.isDead() || !arrow.isValid()) return;

        final ItemStack item = this.methods.getItemInHand(victim);
        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

        if (levelOf(enchantments, CEnchantments.ARROW_BREAK) < 1) return;
        if (!EnchantUtils.isEventActive(CEnchantments.ARROW_BREAK, victim, item, enchantments)) return;

        event.setCancelled(true);
        arrow.remove();
    }

    /**
     * Records a landed, known-hostile hit only while the victim is wielding Anti Gank.
     * In particular the first hit by a new attacker counts when the wielder retaliates.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAntiGankTrack(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof Player wielder) || !Bukkit.isOwnedByCurrentRegion(wielder)) return;
        if (!CEnchantments.ANTI_GANK.isActivated() || !(event.getFinalDamage() > 0.0)) return;

        final CombatState state = this.combatState;
        // Any hostile attacker counts, including an unarmed player or a projectile's shooter.
        final Entity source = event.getDamageSource().getCausingEntity();

        if (!(source instanceof Player attacker) || !Bukkit.isOwnedByCurrentRegion(attacker)
                || attacker.getUniqueId().equals(wielder.getUniqueId())) return;

        final ItemStack item = this.methods.getItemInHand(wielder);
        final CEnchantment antiGank = CEnchantments.ANTI_GANK.getEnchantment();
        if (item.isEmpty() || antiGank == null) return;
        if (this.enchantmentBookSettings.getEnchantments(item).getOrDefault(antiGank, 0) < 1
                || (!wielder.isOp() && wielder.hasPermission(CEnchantments.ANTI_GANK.getDenyPermission()))
                || this.support.isFriendly(attacker, wielder)) return;

        final Map<UUID, Long> hits = state.recentAttackers.computeIfAbsent(wielder.getUniqueId(), id -> new HashMap<>());

        TuningConfig.antiGank().record(hits, attacker.getUniqueId(), System.nanoTime());
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        clearPlayerState(event.getPlayer());
    }

    @EventHandler
    public void onWorldChange(final PlayerChangedWorldEvent event) {
        clearPlayerState(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombatDeath(final PlayerDeathEvent event) {
        clearPlayerState(event.getEntity());
    }

    private void clearPlayerState(final Player player) {
        final CombatState state = this.combatState;
        final UUID id = player.getUniqueId();
        state.recentAttackers.remove(id);
        state.rogueCooldowns.remove(id);
        state.debuffCooldown.clear(id);
    }

    private void onBleedDamage(final Player damager, final LivingEntity entity, final ItemStack item,
                               final Map<CEnchantment, Integer> enchantments) {
        final CEnchantment bleed = CEnchantments.BLEED.getEnchantment();
        final int bleedLevel = bleed == null ? 0 : enchantments.getOrDefault(bleed, 0);
        if (bleedLevel < 1) return;

        final CEnchantment deepWounds = CEnchantments.DEEP_WOUNDS.getEnchantment();
        final int deepWoundsLevel = deepWounds != null ? enchantments.getOrDefault(deepWounds, 0) : 0;
        final int baseChance = bleed.getChance() + bleed.getChanceIncrease() * (bleedLevel - 1);
        final DeepWoundsSettings settings = TuningConfig.deepWounds();

        if (EnchantUtils.isEventActive(CEnchantments.BLEED, damager, item, enchantments, settings.chanceMultiplier(baseChance, deepWoundsLevel))) {
            BleedSystem.apply(damager, entity, 1,
                    settings.boostedStackCap(TuningConfig.bleed().stackCap(), deepWoundsLevel));
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();

        if (player.getKiller() == null) return;

        if (!this.support.isCombatEnabled(player.getLocation())) return;

        Player damager = player.getKiller();
        ItemStack item = this.methods.getItemInHand(damager);

        if (EnchantUtils.isEventActive(CEnchantments.DECAPITATION, damager, item, this.enchantmentBookSettings.getEnchantments(item))) {
            event.getDrops().add(new ItemBuilder().setMaterial(Material.PLAYER_HEAD).setPlayerName(player.getName()).build());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();

        if (killer == null) return;

        ItemStack item = this.methods.getItemInHand(killer);
        Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);
        Material headMat = EntityUtils.getHeadMaterial(event.getEntity());

        if (headMat != null && !EventUtils.containsDrop(event, headMat)) {
            double multiplier = this.customManager.getDecapitationHeadMap().getOrDefault(headMat, 0.0);

            if (multiplier != 0.0 && EnchantUtils.isEventActive(CEnchantments.DECAPITATION, killer, item, enchantments, multiplier)) {
                final ItemBuilder headBuilder = new ItemBuilder().setMaterial(headMat);

                // Player heads need a profile, or the drop renders as an ownerless head.
                if (event.getEntity() instanceof Player killed) headBuilder.setPlayerName(killed.getName());

                event.getDrops().add(headBuilder.build());
            }
        }
    }

    private void removeBadPotions(Player player) {
        final List<PotionEffectType> bad = List.of(
                PotionEffectType.BLINDNESS,
                PotionEffectType.NAUSEA,
                PotionEffectType.HUNGER,
                PotionEffectType.POISON,
                PotionEffectType.SLOWNESS,
                PotionEffectType.MINING_FATIGUE,
                PotionEffectType.WEAKNESS,
                PotionEffectType.WITHER
        );

        // Bleed's movement-speed attribute modifier is independent of potion Slowness.
        bad.forEach(player::removePotionEffect);
    }
}
