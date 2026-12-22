package dev.sypherxn.customenchantments.paper.enchantments;

import dev.durabilitymodifier.DurabilityModule;
import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.managers.BowEnchantmentManager;
import dev.sypherxn.customenchantments.paper.api.objects.BowEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.PotionEffects;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.BowBlastContext;
import dev.sypherxn.customenchantments.paper.api.utils.BowUtils;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.DebuffCooldown;
import dev.sypherxn.customenchantments.paper.api.utils.EagleEyeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.ExplosionHelper;
import dev.sypherxn.customenchantments.paper.api.utils.ExplosionHelper.Blast;
import dev.sypherxn.customenchantments.paper.api.utils.ExplosiveSettings;
import dev.sypherxn.customenchantments.paper.api.utils.FarcastSettings;
import dev.sypherxn.customenchantments.paper.api.utils.HellfireSettings;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.InfernalSettings;
import dev.sypherxn.customenchantments.paper.api.utils.PacifySettings.PacifyState;
import dev.sypherxn.customenchantments.paper.api.utils.SniperSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SprintLock;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TeleportationSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.api.utils.UnfocusSettings.Effect;
import dev.sypherxn.customenchantments.paper.api.utils.VirusSettings;
import dev.sypherxn.customenchantments.paper.api.utils.WeaponHit;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public class BowEnchantments implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final FusionPaper fusion = this.platform.getFusion();

    private final SupportUtils support = this.platform.getSupport();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // Plugin Managers.
    @NotNull
    private final BowEnchantmentManager bowEnchantmentManager = this.starter.getBowEnchantmentManager();

    @NotNull
    private final BowUtils bowUtils = this.starter.getBowUtils();

    @NotNull
    private final SprintLock sprintLock = this.starter.getSprintLock();

    private final Map<UUID, Effect> unfocusEffects = new ConcurrentHashMap<>();
    private final Map<EntityDamageByEntityEvent, PendingLifesteal> pendingLifesteal =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<EntityDamageByEntityEvent, PendingTether> pendingTether =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<EntityDamageByEntityEvent, PendingVenom> pendingVenom =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final DebuffCooldown<CEnchantments> debuffCooldown = new DebuffCooldown<>(() -> ArmorEnchantments.debuffEpoch(this.plugin));
    private final NamespacedKey stickyShotAttempted = new NamespacedKey(this.plugin, "sticky_shot_attempted");
    private final Map<UUID, SniperSettings.Shot> drawnShots = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<DrawKey, Long> overdrawDrawStarts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Double> overdrawDamage = new ConcurrentHashMap<>();
    private final Set<UUID> quickdrawShots = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, Long> teleportCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> farcastCooldowns = new ConcurrentHashMap<>();
    // Explosive: shooter -> millis of the last accepted blast, shared by melee and arrow hits.
    private final ConcurrentHashMap<UUID, Long> explosiveCooldowns = new ConcurrentHashMap<>();
    private final Set<UUID> pendingTeleports = ConcurrentHashMap.newKeySet();
    private final AtomicLong lastBowStateCleanup = new AtomicLong(Long.MIN_VALUE);
    private final Map<UUID, HellfireSettings.Window> hellfireWindows = new ConcurrentHashMap<>();

    private record PendingLifesteal(Player shooter, ItemStack bow, int level) {}
    private record PendingTether(Player shooter, LivingEntity victim, WeaponHit hit) {}

    /**
     * A Venom proc that already rolled and already added its burst, waiting for
     * the uncancelled hit to apply its poison. {@code poison} is the finished
     * effect list, built from the level and potion descriptor read before the
     * proc's use event ran, so nothing is looked up again at MONITOR after a
     * reload. {@code virusDeferred} is set by the HIGHEST handler when Virus
     * has to wait for that poison.
     */
    private record PendingVenom(Player shooter, LivingEntity victim, WeaponHit hit, List<PotionEffect> poison,
                                boolean virusDeferred) {
        PendingVenom withVirusDeferred() {
            return new PendingVenom(this.shooter, this.victim, this.hit, this.poison, true);
        }
    }
    private record DrawKey(UUID player, EquipmentSlot hand) {}

    /*
     * Cross-region rule for every bow handler below: an effect runs only when
     * the shooter, the arrow and the victim are all owned by the calling
     * region. Folia gives no safe way to read or move an entity that another
     * region owns, so a shot across a region border is skipped. The skip is
     * written out at each site, never hidden in a helper, so no handler can
     * "apply" while the next one silently does not.
     */

    /**
     * Quickdraw: a partial draw at or above the level's threshold is scaled to
     * the velocity of a full draw and marked fully drawn for Sniper. Stage LOW,
     * before the HIGHEST shot handler.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onQuickdraw(final EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (EventUtils.isIgnoredEvent(event) || EventUtils.isIgnoredUUID(player.getUniqueId())) return;
        if (!(event.getProjectile() instanceof AbstractArrow arrow) || arrow instanceof Trident) return;

        final ItemStack bow = event.getBow();

        if (bow == null || bow.isEmpty()) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(player, bow);
        final int level = storedLevel(CEnchantments.QUICKDRAW, enchantments);

        if (level <= 0) return;

        final var settings = TuningConfig.fork().quickdraw();
        final float force = event.getForce();

        // Real draw evidence: a partial release force in (0, 1); a crossbow or
        // a missing/NaN force never activates or rolls.
        if (!Float.isFinite(force) || !settings.activates(level, force)) return;
        if (!EnchantUtils.isEventActive(CEnchantments.QUICKDRAW, player, bow, enchantments)) return;

        arrow.setVelocity(arrow.getVelocity().multiply(settings.velocityMultiplier(force)));
        this.quickdrawShots.add(arrow.getUniqueId());
    }

    /**
     * Overdraw starts its clock when the player begins drawing a bow. The shot
     * handler reads the elapsed hold time and compares it against the full-draw
     * clock, or Quickdraw's earlier threshold time when the draw qualifies.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBowDrawStart(final PlayerInteractEvent event) {
        if (event.isCancelled()) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.useItemInHand() == Event.Result.DENY || event.useInteractedBlock() == Event.Result.DENY) return;

        final EquipmentSlot hand = event.getHand();

        if (hand == null) return;

        final Player player = event.getPlayer();
        final ItemStack item = player.getInventory().getItem(hand);

        if (item.getType() != Material.BOW) return;

        this.overdrawDrawStarts.put(new DrawKey(player.getUniqueId(), hand), nowMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBowDrawReset(final PlayerItemHeldEvent event) {
        this.overdrawDrawStarts.remove(new DrawKey(event.getPlayer().getUniqueId(), EquipmentSlot.HAND));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBowDrawSwap(final PlayerSwapHandItemsEvent event) {
        final UUID id = event.getPlayer().getUniqueId();

        this.overdrawDrawStarts.remove(new DrawKey(id, EquipmentSlot.HAND));
        this.overdrawDrawStarts.remove(new DrawKey(id, EquipmentSlot.OFF_HAND));
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        final UUID id = event.getPlayer().getUniqueId();
        this.debuffCooldown.clear(id);
        clearDrawStarts(id);
    }

    @EventHandler
    public void onWorldChange(final PlayerChangedWorldEvent event) {
        final UUID id = event.getPlayer().getUniqueId();
        this.debuffCooldown.clear(id);
        clearDrawStarts(id);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombatDeath(final PlayerDeathEvent event) {
        final UUID id = event.getEntity().getUniqueId();
        this.debuffCooldown.clear(id);
        clearDrawStarts(id);
    }

    private void clearDrawStarts(final UUID id) {
        this.overdrawDrawStarts.remove(new DrawKey(id, EquipmentSlot.HAND));
        this.overdrawDrawStarts.remove(new DrawKey(id, EquipmentSlot.OFF_HAND));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBowShoot(final EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (EventUtils.isIgnoredEvent(event) || EventUtils.isIgnoredUUID(event.getEntity().getUniqueId())) {
            return;
        }
        if (!(event.getProjectile() instanceof AbstractArrow arrow) || arrow instanceof Trident) {
            return;
        }

        final ItemStack bow = event.getBow();

        // Deliberately not gated on isCombatEnabled here: that check belongs to
        // the impact, not the shot. Gating the shot meant every bow enchant went
        // silently dead whenever the archer stood somewhere combat is disabled
        // (own faction land, a WorldGuard region, a safezone), including the
        // harmless ones like Multi Arrow. Each damaging path still checks the
        // impact location before it hurts anyone.

        Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getEnchantments(player, bow);
        if (enchants.isEmpty()) {
            return;
        }

        // Quickdraw ran at LOW and scaled the arrow to full velocity. Its shot
        // counts as fully drawn for Sniper and the extra arrows even though the
        // event force still reports the original partial draw. Overdraw also
        // reads the original force and the Quickdraw flag for its earlier ramp.
        final boolean quickdraw = this.quickdrawShots.remove(arrow.getUniqueId());
        final float shotForce = quickdraw ? 1.0f : event.getForce();

        // Add the arrow to the list.
        this.bowUtils.addArrow(arrow, bow, enchants);

        final List<AbstractArrow> shotArrows = new ArrayList<>();
        shotArrows.add(arrow);

        // Sniper needs the draw force at the moment of the shot; a missing/NaN
        // force is not shot data and weak shots never headshot.
        final boolean sniper = Float.isFinite(shotForce) && storedLevel(CEnchantments.SNIPER, enchants) > 0;

        if (sniper) {
            pruneBowState(nowMillis());
            this.drawnShots.put(arrow.getUniqueId(), SniperSettings.Shot.inFlight(shotForce, nowMillis()));
        }

        // MultiArrow only code below.
        if (EnchantUtils.isEventActive(CEnchantments.MULTIARROW, player, bow, enchants)) {
            int power = enchants.get(CEnchantments.MULTIARROW.getEnchantment())
                    * TuningConfig.fork().multiArrow().extraArrowsPerLevel();

            for (int i = 1; i <= power; i++) {
                final AbstractArrow extra = this.bowUtils.spawnArrows(player, arrow, bow);

                shotArrows.add(extra);

                // The draw force belongs to the shot, so the extra arrows headshot too.
                if (sniper) this.drawnShots.put(extra.getUniqueId(), SniperSettings.Shot.inFlight(shotForce, nowMillis()));
            }
        }

        applyOverdraw(player, bow, enchants, event.getHand(), quickdraw, event.getForce(), shotArrows);
        applyStraightShot(player, bow, enchants, shotArrows);
    }

    /**
     * Overdraw: multiplies the arrow's speed and base damage by the hold ramp.
     * The hold is measured from the right-click that started the draw. A real
     * full draw must be held past the full-draw clock; a Quickdraw draw at or
     * above its threshold counts as fully drawn from the pull curve's time to
     * that threshold, and a Quickdraw bow held to full draw keeps that earlier
     * start. Below the threshold, or without available Quickdraw, nothing changes.
     */
    private void applyOverdraw(final Player player, final ItemStack bow, final Map<CEnchantment, Integer> enchantments,
                               final EquipmentSlot hand, final boolean quickdraw, final float originalForce,
                               final List<AbstractArrow> arrows) {
        final int level = storedLevel(CEnchantments.OVERDRAW, enchantments);
        final DrawKey key = hand == null ? null : new DrawKey(player.getUniqueId(), hand);
        final Long started = key == null ? null : this.overdrawDrawStarts.remove(key);

        if (level <= 0 || hand == null || started == null) return;

        final var settings = TuningConfig.fork().overdraw();
        final double heldSeconds = (nowMillis() - started) / 1000.0;

        // A missing/NaN force or hold time is not a draw.
        if (!Float.isFinite(originalForce) || !Double.isFinite(heldSeconds)) return;

        // A partial Quickdraw shot already rolled at LOW; a full draw never
        // rolls or notifies Quickdraw again, so only check availability.
        final int quickdrawLevel = quickdraw
                ? storedLevel(CEnchantments.QUICKDRAW, enchantments)
                : (originalForce >= 0.999f && EnchantUtils.isAvailable(CEnchantments.QUICKDRAW, player, enchantments)
                    ? storedLevel(CEnchantments.QUICKDRAW, enchantments) : 0);
        final var quickdrawSettings = TuningConfig.fork().quickdraw();
        final boolean qualifies = originalForce >= 0.999f
                || (quickdrawLevel > 0 && quickdrawSettings.reaches(quickdrawLevel, originalForce));
        final double rampStart = settings.rampStartSeconds(quickdrawSettings, quickdrawLevel, originalForce);

        if (!qualifies || heldSeconds <= rampStart) return;
        if (!EnchantUtils.isEventActive(CEnchantments.OVERDRAW, player, bow, enchantments)) return;

        final double speed = settings.speedMultiplier(level, heldSeconds, rampStart);
        final double damage = settings.damageMultiplier(level, heldSeconds, rampStart);

        for (final AbstractArrow arrow : arrows) {
            arrow.setVelocity(arrow.getVelocity().multiply(speed));

            // AbstractArrow#setDamage is deprecated for removal; the damage
            // share is applied to the hit event instead, where it is part of
            // the base every later bow bonus measures from.
            if (damage > 1.0) this.overdrawDamage.put(arrow.getUniqueId(), damage);
        }
    }

    /** Straight Shot: gravity off, removed after the configured flight time. */
    private void applyStraightShot(final Player player, final ItemStack bow,
                                   final Map<CEnchantment, Integer> enchantments, final List<AbstractArrow> arrows) {
        if (storedLevel(CEnchantments.STRAIGHT_SHOT, enchantments) <= 0) return;
        if (!EnchantUtils.isEventActive(CEnchantments.STRAIGHT_SHOT, player, bow, enchantments)) return;

        final int ticks = TuningConfig.fork().straightShot().maxFlightTicks();

        for (final AbstractArrow arrow : arrows) {
            arrow.setGravity(false);
            arrow.setPersistent(false);

            try {
                arrow.getScheduler().runDelayed(this.plugin, task -> {
                    if (arrow.isValid()) arrow.remove();
                }, null, ticks);
            } catch (final IllegalPluginAccessException ignored) {
                // The arrow or scheduler is already gone.
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLand(ProjectileHitEvent event) {
        final Projectile entity = event.getEntity();

        if (!(entity.getShooter() instanceof Player shooter)) {
            return;
        }
        if (!(entity instanceof AbstractArrow entityArrow)) {
            return;
        }

        // Cross-region rule: a remote shooter skips the whole landing.
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(entityArrow)) {
            return;
        }

        // Capture the impact point here: by the damage event the arrow may have moved.
        // A living victim still has its damage event to come; a block or a
        // non-living entity never will, so the captured draw goes there.
        final Entity hitEntity = event.getHitEntity();

        if (hitEntity != null) {
            SniperSettings.recordImpact(this.drawnShots, entityArrow.getUniqueId(),
                    hitEntity instanceof LivingEntity, entityArrow.getLocation().getY());
        }

        final WeaponHit hit = WeaponHit.arrow(entityArrow, this.enchantmentBookSettings, this.bowUtils);

        if (hit == null) {
            return;
        }

        // Healing and Teleportation on an ally are handled here, at the hit, not in the damage
        // event. A friendly-fire plugin cancels the arrow's damage to an ally (that cancel is the
        // "bounce"), and both handlers below are ignoreCancelled, so they never saw the hit. They
        // also sit before the combat gate on purpose: they hurt nobody, and allies stand in the
        // territory where combat is off.
        if (hitEntity instanceof LivingEntity ally && !ally.getUniqueId().equals(shooter.getUniqueId())
                && this.support.isFriendly(shooter, ally)) {
            applyAllyArrow(shooter, ally, entityArrow, hit);
        }

        final boolean combat = this.support.isCombatEnabled(entityArrow.getLocation());

        if (!combat) return;

        // Boom no longer rolls here: it is an extra explosion after a landed hit (see applyBoom).

        if (EnchantUtils.isEventActive(CEnchantments.LIGHTNING, shooter, hit.weapon(), hit.enchantments())) {
            Location location = entityArrow.getLocation();

            location.getWorld().strikeLightningEffect(location);

            int lightningSoundRange = FileKeys.CONFIG.getConfiguration().getInt("Settings.EnchantmentOptions.Lightning-Sound-Range", 160);

            try {
                location.getWorld().playSound(location, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, (float) lightningSoundRange / 16f, 1);
            } catch (Exception ignore) {
            }

            final UUID shooterId = shooter.getUniqueId();
            final UUID directVictim = hitEntity == null ? null : hitEntity.getUniqueId();
            final var lightning = TuningConfig.fork().lightning();

            EventUtils.addIgnoredUUID(shooterId);

            try {
                for (LivingEntity livingEntity : this.methods.getNearbyLivingEntities(lightning.radius(), entityArrow)) {
                    // The arrow's own victim is damaged by the arrow right after this
                    // event; a hit here would burn its i-frames and replace that hit
                    // with these HP.
                    if (directVictim != null && directVictim.equals(livingEntity.getUniqueId())) continue;

                    if (this.support.isFriendly(shooter, livingEntity)) continue;
                    if (shooterId.equals(livingEntity.getUniqueId())) continue;

                    // The real attributed hit: other plugins can still cancel it.
                    SyntheticHit.damage(shooter, livingEntity, lightning.damageHp());
                }
            } finally {
                // Never leave the shooter marked for the next, unrelated hit.
                EventUtils.removeIgnoredUUID(shooterId);
            }
        }

        final UUID projectileId = entityArrow.getUniqueId();

        new FoliaScheduler(this.plugin, null, entityArrow) {
            @Override
            public void run() {
                bowUtils.removeArrow(projectileId);
            }
        }.runDelayed(5);
    }

    /** Registered after Feign Death, Arrow Deflect and the other bow resolution callbacks. */
    public void onStickyShotResolved(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isSynthetic() || EventUtils.isIgnoredEvent(event)) return;
        if (event.getCause() != DamageCause.PROJECTILE || !(event.getDamager() instanceof AbstractArrow arrow)
                || !(event.getEntity() instanceof LivingEntity victim)) return;

        final BooleanSupplier accepted = () -> stickyShotHitAccepted(event.isCancelled(), event.getFinalDamage());
        if (!accepted.getAsBoolean()) return;

        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit != null) applyStickyShot(victim, arrow, hit, accepted);
    }

    static boolean stickyShotHitAccepted(final boolean cancelled, final double finalDamage) {
        return !cancelled && finalDamage > 0.0 && Double.isFinite(finalDamage);
    }

    private boolean stickyShotReady(final LivingEntity victim, final AbstractArrow arrow, final Player shooter,
                                    final BooleanSupplier accepted) {
        if (!accepted.getAsBoolean() || !Bukkit.isOwnedByCurrentRegion(shooter)
                || !Bukkit.isOwnedByCurrentRegion(arrow) || !shooter.isOnline() || shooter.isDead()
                || !arrow.isValid() || isIgnored(shooter) || isIgnored(arrow)) return false;
        return this.support.isCombatEnabled(arrow.getLocation())
                && (victim == null || (movementArrowTargetReady(shooter, victim)
                        && this.support.isCombatEnabled(victim.getLocation())));
    }

    private void applyStickyShot(final LivingEntity victim, final AbstractArrow arrow, final WeaponHit hit,
                                 final BooleanSupplier accepted) {
        final Player shooter = hit.attacker();
        if (storedLevel(CEnchantments.STICKY_SHOT, hit.enchantments()) <= 0
                || !stickyShotReady(victim, arrow, shooter, accepted)) return;

        final var data = arrow.getPersistentDataContainer();
        if (data.has(this.stickyShotAttempted)) return;

        final int ticks = TuningConfig.fork().stickyShotDurationTicks();
        this.bowUtils.spawnWebs(victim, arrow, ticks,
                () -> this.debuffCooldown.tryProc(shooter.getUniqueId(), CEnchantments.STICKY_SHOT, ticks, () -> {
                    // Piercing/ricocheting projectiles can report another impact even if the roll misses.
                    data.set(this.stickyShotAttempted, PersistentDataType.BOOLEAN, true);
                    return EnchantUtils.isEventActive(CEnchantments.STICKY_SHOT, shooter, hit.weapon(), hit.enchantments())
                            && stickyShotReady(victim, arrow, shooter, accepted);
                }));
    }

    /**
     * One explicit HIGHEST damage entry so Bukkit's method reflection order can
     * never swap the two bow stages. {@code onArrowDamage} (Overdraw, Pull,
     * generic bow lanes, Sniper, Virus, Tether) still runs before
     * {@code onBowDamageModifiers} (Unfocus, Longbow).
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArrowHit(final EntityDamageByEntityEvent event) {
        onArrowDamage(event);
        if (event.isCancelled()) return;
        onBowDamageModifiers(event);
    }

    public void onArrowDamage(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isSynthetic() || EventUtils.isIgnoredEvent(event)) return;

        // Cross-region rule: no bow effect may read a remote damager, shooter or victim.
        if (!Bukkit.isOwnedByCurrentRegion(event.getEntity()) || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) {
            return;
        }
        if (isIgnored(event.getDamager())) return;
        if (!(event.getEntity() instanceof LivingEntity entity)) return;

        final AbstractArrow entityArrow = event.getDamager() instanceof AbstractArrow arrow ? arrow : null;
        final UUID arrowId = entityArrow == null ? null : entityArrow.getUniqueId();

        // Consume the draw entry up front so an ally hit, a cancelled hit or a
        // re-entrant handler can never leave it to the TTL.
        final SniperSettings.Shot drawnShot = arrowId == null ? null : this.drawnShots.remove(arrowId);

        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null) {
            return;
        }

        // Overdraw may already have procced at launch even if no enchants resolve at impact.
        final boolean noEnchants = hit.enchantments().isEmpty();
        if (noEnchants && (arrowId == null || !this.overdrawDamage.containsKey(arrowId))) return;

        final Player shooter = hit.attacker();
        if (!Bukkit.isOwnedByCurrentRegion(shooter)) {
            return;
        }
        if (isIgnored(shooter) || (entityArrow != null && isIgnored(entityArrow))) return;

        final Location impact = entityArrow != null ? entityArrow.getLocation() : entity.getLocation();
        final boolean combat = this.support.isCombatEnabled(impact);

        if (!combat) return;

        // Overdraw's damage share is part of the base every later bonus uses.
        // Read it up front so a friendly or cancelled hit cannot leave it behind,
        // but only apply it after the friendly check below.
        final Double overdraw = arrowId == null ? null : this.overdrawDamage.remove(arrowId);

        // Healing / Teleportation on an ally now run from onLand (the hit), so a cancelled ally hit still
        // procs them; running them here too would double-apply. A friendly victim gets no enemy effects.
        if (this.support.isFriendly(shooter, entity)) return;

        if (overdraw != null && overdraw > 1.0) HitAccumulator.multiply(event, overdraw);
        if (noEnchants) return;

        // The direction is validated before the roll: overlapping or non-finite
        // positions must not consume a proc or fire the use event.
        final Vector pullVelocity = pullVelocity(shooter.getLocation().toVector(),
                entity.getLocation().toVector(), TuningConfig.fork().pullStrength());
        if (pullVelocity != null
                && EnchantUtils.isEventActive(CEnchantments.PULL, shooter, hit.weapon(), hit.enchantments())
                && Bukkit.isOwnedByCurrentRegion(shooter) && Bukkit.isOwnedByCurrentRegion(entity)) {
            entity.setVelocity(pullVelocity);
        }

        for (BowEnchantment bowEnchantment : this.bowEnchantmentManager.getBowEnchantments()) {
            CEnchantments enchantment = bowEnchantment.getEnchantment();

            // Venom rolled once at LOWEST (onVenomHit); its poison lands in
            // onVenomResolved. Rolling it here too would be a second proc.
            if (enchantment == CEnchantments.VENOM) continue;

            final boolean active;
            if (enchantment == CEnchantments.SNARE) {
                if (storedLevel(enchantment, hit.enchantments()) <= 0 || event.isCancelled()
                        || !movementArrowTargetReady(shooter, entity)) continue;
                final int ticks = bowEnchantment.getPotionEffects().stream().mapToInt(PotionEffects::duration).max().orElse(0);
                active = this.debuffCooldown.tryProc(shooter.getUniqueId(), enchantment, ticks,
                        () -> EnchantUtils.isEventActive(enchantment, shooter, hit.weapon(), hit.enchantments())
                                && !event.isCancelled() && movementArrowTargetReady(shooter, entity));
            } else {
                active = EnchantUtils.isEventActive(enchantment, shooter, hit.weapon(), hit.enchantments());
            }
            if (!active) continue;

            if (bowEnchantment.isPotionEnchantment()) {
                bowEnchantment.getPotionEffects().forEach(effect -> entity.addPotionEffect(new PotionEffect(effect.potionEffect(), effect.duration(),
                        (bowEnchantment.isLevelAddedToAmplifier() ? hit.enchantments().get(enchantment.getEnchantment()) : 0) + effect.amplifier())));
            } else {
                HitAccumulator.multiply(event, (bowEnchantment.isLevelAddedToAmplifier() ? hit.enchantments().get(enchantment.getEnchantment()) : 0) + bowEnchantment.getDamageAmplifier());
            }
        }

        if (!eligibleArrowTarget(shooter, entity)) return;

        // Sniper is projectile-only: it needs the arrow's recorded shot and impact.
        if (entityArrow != null) applyHeadshot(drawnShot, entity, shooter, hit, event);

        // A pending Venom poison does not exist yet, and Virus extends poison.
        // That hit's Virus runs in onVenomResolved right after the poison lands,
        // so it is rolled once and still sees Venom's poison. Without a pending
        // Venom proc Virus runs here exactly as before.
        if (!deferVirusToVenom(event)) applyVirus(entity, shooter, hit);

        // Tether is a proc, so it waits for the uncancelled MONITOR pass after
        // Arrow Deflect has had its say.
        if (storedLevel(CEnchantments.TETHER, hit.enchantments()) > 0) {
            this.pendingTether.put(event, new PendingTether(shooter, entity, hit));
        }
    }

    /**
     * Venom's one roll and its burst. LOWEST runs before every other arrow
     * handler, so the burst is part of the arrow's base damage: Heavy, Valor and
     * the armor gates (Tenacity LOW, Bulwark NORMAL, Last Stand HIGHEST) all see
     * the true incoming hit, and Marksman, Overdraw, Sniper and Longbow multiply
     * it like any other base damage. Nothing changes the damage at MONITOR.
     *
     * <p>The roll is made here, once, with the same gates the other bow effects
     * use at the hit: an ignored event, an untracked arrow, a remote region, a
     * non-player shooter, disabled combat and an ineligible or friendly victim
     * are skipped. The burst spends the shared outgoing budget against the
     * damage before the burst, and nothing is requested without a proc, so a
     * non-proc never fixes or shrinks that budget. The poison waits in
     * {@link #pendingVenom} for {@link #onVenomResolved}, so a hit cancelled
     * after this point never lands, its burst is moot and it gets no poison.
     * The proc itself is already spent by then, as with every other roll.</p>
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onVenomHit(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isSynthetic() || EventUtils.isIgnoredEvent(event)) return;

        // Cross-region rule: ownership before any entity state is read.
        if (!Bukkit.isOwnedByCurrentRegion(event.getEntity()) || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) return;
        if (isIgnored(event.getDamager())) return;
        if (!(event.getEntity() instanceof LivingEntity entity)) return;

        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null) return;

        final Player shooter = hit.attacker();
        if (!Bukkit.isOwnedByCurrentRegion(shooter)) return;
        if (isIgnored(shooter)) return;

        // The level and the potion descriptor are read now, before the use event
        // below runs plugin code: a registry reload during it must not leave this
        // hit's enchantment key stale for a later lookup or change the poison.
        final int level = storedLevel(CEnchantments.VENOM, hit.enchantments());
        final BowEnchantment venom = this.bowEnchantmentManager.getVenom();

        if (level <= 0 || venom == null) return;

        final List<PotionEffect> poison = venomPoison(venom, level);

        final Location impact = event.getDamager() instanceof AbstractArrow arrow
                ? arrow.getLocation() : entity.getLocation();
        if (!this.support.isCombatEnabled(impact)) return;
        if (!eligibleArrowTarget(shooter, entity)) return;
        if (!EnchantUtils.isEventActive(CEnchantments.VENOM, shooter, hit.weapon(), hit.enchantments())) return;

        // The use event can run plugin code that moves a participant; recheck
        // ownership before the burst and the pending proc touch the hit.
        if (!Bukkit.isOwnedByCurrentRegion(event.getDamager()) || !Bukkit.isOwnedByCurrentRegion(entity)
                || !Bukkit.isOwnedByCurrentRegion(shooter)) return;

        // Intentional existing budget semantics: with a bonus cap configured, the
        // burst draws first (it is the earliest modifier), so a later Sniper or
        // Longbow bonus on the same hit gets the remainder.
        DamageModifiers.applyOutgoingBonus(event, event.getDamage(), BowEnchantmentManager.venomBurstHp(level));
        this.pendingVenom.put(event, new PendingVenom(shooter, entity, hit, poison, false));
    }

    /** The finished Venom poison for {@code level}: same duration, amplifier = level plus the descriptor's offset. */
    private static List<PotionEffect> venomPoison(final BowEnchantment venom, final int level) {
        final List<PotionEffect> poison = new ArrayList<>();

        for (final var effect : venom.getPotionEffects()) {
            poison.add(new PotionEffect(effect.potionEffect(), effect.duration(),
                    (venom.isLevelAddedToAmplifier() ? level : 0) + effect.amplifier()));
        }

        return List.copyOf(poison);
    }

    private static boolean venomParticipantsOwned(final Player shooter, final LivingEntity victim) {
        return Bukkit.isOwnedByCurrentRegion(shooter) && Bukkit.isOwnedByCurrentRegion(victim);
    }

    /** Marks this hit's pending Venom so Virus runs after its poison; false when there is none. */
    private boolean deferVirusToVenom(final EntityDamageByEntityEvent event) {
        synchronized (this.pendingVenom) {
            final PendingVenom pending = this.pendingVenom.get(event);

            if (pending == null) return false;

            this.pendingVenom.put(event, pending.withVirusDeferred());

            return true;
        }
    }

    /**
     * Venom's poison, applied only to a hit that was not cancelled. Registered
     * explicitly at MONITOR after Arrow Deflect and Feign Death (see
     * CustomEnchantments), with cancelled hits included so a cancelled proc is
     * dropped. Same duration and amplifier as before. When Virus was deferred it
     * runs here, after the poison, so it can still extend it. This callback
     * never touches the hit's damage.
     */
    public void onVenomResolved(final EntityDamageByEntityEvent event) {
        final PendingVenom pending = this.pendingVenom.remove(event);

        if (pending == null || event.isCancelled()) return;

        final Player shooter = pending.shooter();
        final LivingEntity victim = pending.victim();

        // Ownership first: no entity state is read until all three are ours.
        if (!venomParticipantsOwned(shooter, victim) || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) return;
        if (!victim.isValid() || victim.isDead()) return;

        // The poison was finished at the roll; nothing is looked up again here.
        for (final PotionEffect effect : pending.poison()) {
            victim.addPotionEffect(effect);

            // Adding an effect calls other plugins, which may move a participant.
            if (!venomParticipantsOwned(shooter, victim) || !victim.isValid() || victim.isDead()) return;
        }

        if (pending.virusDeferred()) applyVirus(victim, shooter, pending.hit());
    }

    /**
     * Tether's resolution pass. Registered explicitly at MONITOR after Arrow
     * Deflect and Feign Death, so a cancelled hit can neither stop a sprint nor
     * roll the chance and fire its use event.
     */
    public void onTetherResolved(final EntityDamageByEntityEvent event) {
        final PendingTether pending = this.pendingTether.remove(event);

        if (pending == null) return;
        if (event.isCancelled() || !(event.getFinalDamage() > 0.0)) return;

        final Player shooter = pending.shooter();
        final LivingEntity victim = pending.victim();

        if (!tetherTargetReady(shooter, victim, Bukkit::isOwnedByCurrentRegion)) return;

        applyTether(victim, shooter, pending.hit());
    }

    /** Ownership is checked before any live read; Folia forbids reading entities another region owns. */
    static boolean tetherTargetReady(final Player shooter, final LivingEntity victim,
                                     final java.util.function.Predicate<Entity> owned) {
        if (!owned.test(shooter) || !owned.test(victim)) return false;

        return shooter.isOnline() && victim.isValid() && !victim.isDead();
    }

    /** Pull velocity from the victim toward the shooter, or null when the direction is zero-length or non-finite. */
    static Vector pullVelocity(final Vector shooter, final Vector victim, final double strength) {
        final Vector direction = shooter.clone().subtract(victim);
        final double lengthSquared = direction.lengthSquared();

        if (!Double.isFinite(lengthSquared) || !(lengthSquared > 0.0)) return null;

        final Vector velocity = direction.normalize().multiply(strength);

        return Double.isFinite(velocity.getX()) && Double.isFinite(velocity.getY())
                && Double.isFinite(velocity.getZ()) ? velocity : null;
    }

    /** Eagle Eye distance: finite and non-negative, otherwise null (no roll). */
    static Double eagleEyeDistance(final Location origin, final Location impact) {
        // Same-world is already established by the caller; only the coordinates matter here.
        final double dx = origin.getX() - impact.getX();
        final double dy = origin.getY() - impact.getY();
        final double dz = origin.getZ() - impact.getZ();
        final double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

        return validEagleEyeDistance(distance) ? distance : null;
    }

    static boolean validEagleEyeDistance(final double distance) {
        return Double.isFinite(distance) && distance >= 0.0;
    }

    /**
     * Tether: a player victim is stopped and, when configured, cannot start
     * sprinting again for the short window. Mobs get Slowness instead, because
     * they have no sprint toggle to block.
     */
    private void applyTether(final LivingEntity victim, final Player shooter, final WeaponHit hit) {
        final int level = storedLevel(CEnchantments.TETHER, hit.enchantments());

        if (level <= 0) return;

        final var settings = TuningConfig.fork().tether();
        final int ticks = settings.durationTicks(level);
        // The use event can move or kill a participant before the proc is accepted.
        if (!this.debuffCooldown.tryProc(shooter.getUniqueId(), CEnchantments.TETHER, ticks,
                () -> EnchantUtils.isEventActive(CEnchantments.TETHER, shooter, hit.weapon(), hit.enchantments())
                        && tetherTargetReady(shooter, victim, Bukkit::isOwnedByCurrentRegion))) return;

        if (victim instanceof Player player) {
            player.setSprinting(false);

            if (settings.blockReSprint()) {
                this.sprintLock.lockUntil(player.getUniqueId(), nowMillis() + ticks * 50L);
            }

            return;
        }

        victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, settings.mobSlownessAmplifier()));
    }

    /**
     * Sniper: a fully drawn arrow whose impact lands in the top of the victim's
     * box multiplies the hit. The bonus is requested from the shared outgoing
     * budget instead of capping the hit again on its own, so Sniper and Longbow
     * on the same arrow share one limit. The accepted amount is applied by the
     * shared helper and must never be added a second time.
     */
    private void applyHeadshot(final SniperSettings.Shot shot, final LivingEntity victim, final Player shooter,
                               final WeaponHit hit, final EntityDamageByEntityEvent event) {
        final long now = nowMillis();
        pruneBowState(now);

        if (shot == null || !shot.impactKnown()) return;

        final SniperSettings settings = TuningConfig.sniper();
        if (shot.expired(now, settings.forceTtlMillis())) return;
        if (!settings.fullyDrawn(shot.force())) return;
        if (!settings.headshot(shot.impactY(), victim.getBoundingBox().getMinY(), victim.getBoundingBox().getHeight())) return;

        final int level = activeLevel(CEnchantments.SNIPER, shooter, hit.weapon(), hit.enchantments());
        if (level <= 0) return;

        HitAccumulator.addBonus(event, HitAccumulator.current(event) * (settings.multiplier(level) - 1.0));
    }

    /**
     * Virus: extends the remaining Wither and Poison of the victim by a share of
     * what is left, capped at twenty seconds per effect, raises each effect's
     * amplifier (so its damage ticks faster) up to the configured cap, then strips
     * Regeneration.
     * With neither debuff present the proc does nothing at all, so it never eats
     * a Regeneration the victim did not earn back.
     */
    private void applyVirus(final LivingEntity victim, final Player shooter, final WeaponHit hit) {
        final int level = activeLevel(CEnchantments.VIRUS, shooter, hit.weapon(), hit.enchantments());
        if (level <= 0) return;

        final PotionEffect wither = runningEffect(victim.getPotionEffect(PotionEffectType.WITHER));
        final PotionEffect poison = runningEffect(victim.getPotionEffect(PotionEffectType.POISON));

        if (wither == null && poison == null) return;

        final VirusSettings settings = TuningConfig.virus();

        extendEffect(victim, PotionEffectType.WITHER, wither, settings, level);
        extendEffect(victim, PotionEffectType.POISON, poison, settings, level);
        victim.removePotionEffect(PotionEffectType.REGENERATION);
    }

    /**
     * A negative duration is the vanilla infinite marker. It is not a running
     * timer, so it must never be extended, re-added with duration 0, or used as
     * a reason to strip Regeneration.
     */
    private static PotionEffect runningEffect(final PotionEffect effect) {
        if (effect == null) return null;

        return VirusSettings.present(effect.getDuration()) ? effect : null;
    }

    private static void extendEffect(final LivingEntity victim, final PotionEffectType type, final PotionEffect effect,
                                     final VirusSettings settings, final int level) {
        if (effect == null) return;

        final int ticks = settings.extendedTicks(effect.getDuration(), level);
        final int amplifier = settings.boostedAmplifier(effect.getAmplifier(), level);
        if (ticks <= effect.getDuration() && amplifier <= effect.getAmplifier()) return;

        victim.addPotionEffect(new PotionEffect(type, Math.max(ticks, effect.getDuration()), amplifier,
                effect.isAmbient(), effect.hasParticles(), effect.hasIcon()));
    }

    /**
     * Healing and Teleportation for an arrow that reached an ally. Runs from the hit event, so it never
     * depends on the ally's damage going through. The caller has already checked friendliness.
     */
    private void applyAllyArrow(final Player shooter, final LivingEntity ally, final AbstractArrow arrow,
                                final WeaponHit hit) {
        // Cross-region rule: shooter, ally and arrow must all belong to this region.
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(ally)
                || !Bukkit.isOwnedByCurrentRegion(arrow)) return;
        if (!shooter.isOnline() || shooter.isDead() || ally.isDead()) return;

        final ItemStack bow = hit.weapon();
        final Map<CEnchantment, Integer> enchantments = hit.enchantments();

        // Operators get no guaranteed proc; isEventActive rolls the chance and honours <name>.deny.
        if (EnchantUtils.isEventActive(CEnchantments.HEALING, shooter, bow, enchantments)) {
            final var healing = TuningConfig.classic().healing();
            final double heal = healing.baseHealHp() + healing.healPerLevelHp() * storedLevel(CEnchantments.HEALING, enchantments);

            // One tick later: a hit that is not cancelled applies its damage first, and healing before it
            // would be wasted on a full-health ally.
            try {
                ally.getScheduler().run(this.plugin, task -> {
                    if (ally.isDead()) return;

                    final AttributeInstance max = ally.getAttribute(Attribute.MAX_HEALTH);

                    if (max == null) {
                        this.fusion.log(Level.WARNING, "Entity %s did not have the MAX_HEALTH attribute when using %s enchantment!", ally.getName(), "Healing");

                        return;
                    }

                    ally.setHealth(Math.min(max.getValue(), ally.getHealth() + BlightState.reduced(ally, heal)));
                }, null);
            } catch (final Throwable ignored) {
                // The ally was removed or the scheduler is shutting down.
            }
        }

        tryTeleportation(shooter, ally, bow, enchantments);
    }

    /**
     * Teleportation: an arrow that lands on an ally moves the shooter to the
     * nearest safe spot around that ally. Every precondition failing is a silent
     * no-op, and the per-shooter window is spent only by a real teleport.
     */
    private void tryTeleportation(final Player shooter, final LivingEntity ally, final ItemStack bow,
                                  final Map<CEnchantment, Integer> enchantments) {
        if (shooter.getUniqueId().equals(ally.getUniqueId())) return;
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(ally)) return;
        if (!shooter.isOnline() || shooter.isDead() || ally.isDead()) return;

        final World world = ally.getWorld();
        if (!world.equals(shooter.getWorld())) return;

        final long now = nowMillis();
        final TeleportationSettings settings = TuningConfig.teleportation();
        if (!settings.available(this.teleportCooldowns, shooter.getUniqueId(), now)) return;

        final double distance = shooter.getLocation().distance(ally.getLocation());
        if (!settings.withinRange(distance)) return;

        final int level = activeLevel(CEnchantments.TELEPORTATION, shooter, bow, enchantments);
        if (level <= 0) return;

        final Location landing = safeLandingNear(ally.getLocation(), shooter, settings);
        if (landing == null) return;

        final UUID shooterId = shooter.getUniqueId();

        try {
            // Teleporting must run on the shooter's own region, never the victim's.
            shooter.getScheduler().run(this.plugin, scheduled -> {
                if (!shooter.isOnline() || shooter.isDead()) return;
                if (!settings.available(this.teleportCooldowns, shooterId, nowMillis())) return;
                // Several arrows can land in one tick; only one teleport may be in flight.
                if (!this.pendingTeleports.add(shooterId)) return;

                final long claimedAt = nowMillis();

                if (!landing.isChunkLoaded() || (Bukkit.isOwnedByCurrentRegion(landing) && !landingIsSafe(landing))) {
                    this.pendingTeleports.remove(shooterId);

                    return;
                }

                // teleportAsync is the only Folia-safe teleport; the window is spent only when it succeeds.
                // whenComplete, not thenAccept: a failed teleport must still release the in-flight flag.
                shooter.teleportAsync(landing).whenComplete((success, error) -> {
                    this.pendingTeleports.remove(shooterId);

                    if (error == null && Boolean.TRUE.equals(success)) settings.claim(this.teleportCooldowns, shooterId, claimedAt);
                });
            }, null);
        } catch (final Throwable ignored) {
            // The shooter left or the server is shutting the scheduler down.
        }
    }

    private static Location safeLandingNear(final Location ally, final Player shooter, final TeleportationSettings settings) {
        final World world = ally.getWorld();

        for (final TeleportationSettings.Offset offset : settings.offsets()) {
            // An ally mid-jump has no floor at its own height, so also look one up and two down.
            for (final int dy : new int[]{0, 1, -1, -2}) {
                final Location candidate = ally.clone().add(offset.dx(), dy, offset.dz());

                // A two-block search can cross a region border; never read another region's blocks.
                if (!Bukkit.isOwnedByCurrentRegion(candidate)) continue;
                if (candidate.getY() <= world.getMinHeight() + 1) continue;
                if (!landingIsSafe(candidate)) continue;

                final Location landing = candidate.getBlock().getLocation().add(0.5, 0.0, 0.5);
                landing.setYaw(shooter.getLocation().getYaw());
                landing.setPitch(shooter.getLocation().getPitch());

                return landing;
            }
        }

        return null;
    }

    private static boolean landingIsSafe(final Location location) {
        final Block feet = location.getBlock();
        final Block head = feet.getRelative(BlockFace.UP);
        final Block below = feet.getRelative(BlockFace.DOWN);

        final boolean hazard = hazard(feet.getType()) || hazard(head.getType()) || hazard(below.getType());

        return TeleportationSettings.safeLanding(feet.getType().isSolid(), head.getType().isSolid(),
                below.getType().isSolid(), hazard);
    }

    private static boolean hazard(final Material material) {
        return material == Material.LAVA || material == Material.FIRE || material == Material.SOUL_FIRE
                || material == Material.CACTUS || material == Material.POWDER_SNOW
                || material == Material.MAGMA_BLOCK || material == Material.CAMPFIRE
                || material == Material.SOUL_CAMPFIRE || material == Material.SWEET_BERRY_BUSH
                || material == Material.WITHER_ROSE || material == Material.COBWEB;
    }

    /**
     * Farcast: a melee hit on a bow-holding player pushes the attacker away with
     * no damage. Projectiles, thorns and allies never proc it.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFarcast(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        final DamageCause cause = event.getCause();
        if (cause != DamageCause.ENTITY_ATTACK && cause != DamageCause.ENTITY_SWEEP_ATTACK) return;

        if (!(event.getEntity() instanceof Player shooter)) return;
        if (!(event.getDamager() instanceof LivingEntity attacker)) return;
        if (attacker.getUniqueId().equals(shooter.getUniqueId())) return;
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(attacker)) return;
        if (isIgnored(shooter) || isIgnored(attacker) || !shooter.isOnline() || shooter.isDead()) return;

        final ItemStack weapon = shooter.getInventory().getItemInMainHand();
        if (this.support.isFriendly(attacker, shooter)) return;
        if (!this.support.isCombatEnabled(shooter.getLocation())) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(shooter, weapon);
        if (enchantments.isEmpty()) return;

        final FarcastSettings settings = TuningConfig.farcast();
        final long now = nowMillis();
        if (!settings.available(this.farcastCooldowns, shooter.getUniqueId(), now)) return;

        final AttributeInstance maxHealth = shooter.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth == null) return;

        final double multiplier = settings.chanceMultiplier(shooter.getHealth(), maxHealth.getValue());
        if (!EnchantUtils.isEventActive(CEnchantments.FARCAST, shooter, weapon, enchantments, multiplier)) return;

        final Location from = shooter.getLocation();
        final Location to = attacker.getLocation();
        final FarcastSettings.Push push = settings.push(to.getX() - from.getX(), to.getZ() - from.getZ());
        if (push.x() == 0.0 && push.z() == 0.0) return;

        attacker.setVelocity(new Vector(push.x(), 0.0, push.z()));
        settings.claim(this.farcastCooldowns, shooter.getUniqueId(), now);
    }

    public void onBowDamageModifiers(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isSynthetic() || EventUtils.isIgnoredEvent(event)) return;

        final Entity hit = event.getEntity();
        final AbstractArrow arrow = event.getCause() == DamageCause.PROJECTILE
                && event.getDamager() instanceof AbstractArrow projectile ? projectile : null;

        if (arrow != null) {
            // Unfocus is stored under the victim's UUID by whoever shot it, so the
            // debuff has to scale a mob's arrow too. A dispenser's block source is
            // not a living shooter and is skipped here. Melee hits never carry it.
            if (!Bukkit.isOwnedByCurrentRegion(arrow) || !Bukkit.isOwnedByCurrentRegion(hit)) return;
            final LivingEntity shooter = livingShooter(arrow);
            if (shooter == null) return;
            if (!Bukkit.isOwnedByCurrentRegion(shooter)) return;
            if (isIgnored(arrow) || isIgnored(shooter) || isIgnored(hit)) return;

            final UUID shooterId = shooter.getUniqueId();
            final Effect effect = this.unfocusEffects.get(shooterId);
            if (effect != null) {
                if (effect.active(nowMillis())) HitAccumulator.multiply(event, effect.multiplier());
                else this.unfocusEffects.remove(shooterId, effect);
            }
        }

        // Longbow still rolls only for a player's resolved weapon, melee or projectile.
        final WeaponHit weaponHit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (weaponHit == null) return;

        final Player player = weaponHit.attacker();
        if (isIgnored(player) || isIgnored(hit)) return;

        if (!(hit instanceof LivingEntity target)) return;
        final EntityEquipment equipment = target.getEquipment();
        if (equipment == null || !isBow(equipment.getItemInMainHand().getType())) return;

        final Location impact = arrow != null ? arrow.getLocation() : target.getLocation();
        if (!eligibleArrowTarget(player, target)
                || !this.support.isCombatEnabled(impact)) return;

        final int level = activeLevel(CEnchantments.LONGBOW, player, weaponHit.weapon(), weaponHit.enchantments());

        // Requested, not applied: the shared helper caps the hit's total CE bonus.
        if (level > 0) HitAccumulator.addBonus(event, HitAccumulator.current(event) * (TuningConfig.longbow().multiplier(level) - 1.0));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLandedBowDamage(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isSynthetic() || EventUtils.isIgnoredEvent(event)) {
            return;
        }
        // Cross-region rule: the damager, the shooter and the victim must all be here.
        if (!Bukkit.isOwnedByCurrentRegion(event.getEntity()) || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) {
            return;
        }
        if (isIgnored(event.getDamager())) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;

        final AbstractArrow arrow = event.getDamager() instanceof AbstractArrow projectile ? projectile : null;

        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null) return;

        final Map<CEnchantment, Integer> enchantments = hit.enchantments();
        if (enchantments.isEmpty()) return;

        final Player player = hit.attacker();
        if (!Bukkit.isOwnedByCurrentRegion(player)) return;
        if (isIgnored(player) || (arrow != null && isIgnored(arrow)) || isIgnored(target)
                || !player.isOnline() || target.isDead()) {
            return;
        }

        // An absorbed hit still lands, but lifesteal only counts damage that will remove health.
        final double effectiveDamage = event.getFinalDamage() - event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION);

        if (!(effectiveDamage > 0.0)) return;

        final Location impact = arrow != null ? arrow.getLocation() : target.getLocation();

        final boolean combat = this.support.isCombatEnabled(impact);

        if (!combat) return;

        final ItemStack bow = hit.weapon();

        // Fold eligible direct splash into this hit, never a second hit during the target's i-frames.
        final List<Blast> blasts = rollExplosions(player, bow, enchantments, eligibleArrowTarget(player, target));

        final double arrowDamage = event.getDamage();
        final double combinedDamage = ExplosionHelper.explode(player, impact, blasts,
                target, arrowDamage, this.support);

        // Bystander damage events can let another plugin move one of the original participants.
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(target)
                || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) return;

        if (combinedDamage > arrowDamage) {
            // The fold is the only place the splash reaches this event: the armor
            // side reads the extra HP through BowBlastContext while it is applied.
            BowBlastContext.fold(event, combinedDamage - arrowDamage, () -> event.setDamage(combinedDamage));
        }

        if (!eligibleArrowTarget(player, target)) return;

        applyHellfire(player, target, bow, enchantments);
        applyBoom(player, target, bow, enchantments, impact, effectiveDamage);

        final double finalDamage = event.getFinalDamage();
        final UUID targetId = target.getUniqueId();
        final long now = nowMillis();
        final int unfocus = activeLevel(CEnchantments.UNFOCUS, player, bow, enchantments);
        if (unfocus > 0) applyUnfocus(targetId, unfocus, now);

        if (target instanceof Player) {
            final int pacify = activeLevel(CEnchantments.PACIFY, player, bow, enchantments);
            if (pacify > 0) {
                pruneBowState(now);
                PacifyState.apply(targetId, TuningConfig.pacify(), pacify, now);
            }
        }

        if (finalDamage > 0.0 && event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) >= 0.0) {
            final int level = activeLevel(CEnchantments.ARROW_LIFESTEAL, player, bow, enchantments);
            if (level > 0) this.pendingLifesteal.put(event, new PendingLifesteal(player, bow, level));
        }

        // Eagle Eye is projectile-only: it needs the arrow's real shot origin.
        if (arrow != null && target instanceof Player victim) {
            final Location origin = arrow.getOrigin();
            final DurabilityModule durability = this.plugin.getDurabilityModule();
            // Eagle Eye needs shot data: a known shot origin in this world. Missing
            // data means no roll and no durability vulnerability.
            if (durability != null && origin != null && origin.isWorldLoaded() && origin.getWorld().equals(impact.getWorld())) {
                // Distance is validated before the roll: NaN must not fall through to the top tier.
                final Double distance = eagleEyeDistance(origin, impact);
                final int level = distance == null ? 0 : activeLevel(CEnchantments.EAGLE_EYE, player, bow, enchantments);
                if (level > 0) {
                    final EagleEyeSettings ee = TuningConfig.eagleEye();
                    final int tier = ee.wearPoints(distance);
                    durability.applyVulnerability(victim.getUniqueId(), ee.multiplierFactor(tier), tier, ee.durationMillis());
                }
            }
        }
    }

    /**
     * Boom: an extra explosion after a landed melee or ranged hit. It rolls only for a hit that
     * removes health and leaves the target alive, then runs next tick on the target's scheduler so
     * the hit's own hurt window is settled first. The blast is damaged as a synthetic blast, so it
     * can never roll Boom (or any on-hit enchant) again. Block impacts roll separately
     * ({@link #applyBoomAtBlock}).
     */
    private void applyBoom(final Player player, final LivingEntity target, final ItemStack bow,
                           final Map<CEnchantment, Integer> enchantments, final Location impact,
                           final double effectiveDamage) {
        if (storedLevel(CEnchantments.BOOM, enchantments) <= 0) return;
        // A lethal hit ends the target; there is nothing left for the blast to follow.
        if (target.getHealth() - effectiveDamage <= 0.0) return;
        if (activeLevel(CEnchantments.BOOM, player, bow, enchantments) <= 0) return;

        final Location center = impact.clone();
        final UUID playerId = player.getUniqueId();

        try {
            target.getScheduler().runDelayed(this.plugin, task -> {
                final Player shooter = Bukkit.getPlayer(playerId);
                if (shooter == null || !shooter.isOnline() || shooter.isDead()) return;
                if (!Bukkit.isOwnedByCurrentRegion(target) || !Bukkit.isOwnedByCurrentRegion(shooter)) return;
                if (!target.isValid() || target.isDead()) return;

                this.methods.explodeAfterHit(shooter, target, center,
                        victim -> applyBlastStatuses(shooter, bow, enchantments, victim));
            }, null, 1L);
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
        }
    }

    /**
     * Boom on a block impact: the same separate synthetic blast at the arrow's impact point, with no
     * direct victim. This runs inside the arrow's own hit event, already on the owning region, so
     * it needs no scheduler; entities another region owns are skipped by the blast itself.
     */
    private void applyBoomAtBlock(final Player player, final ItemStack bow,
                                  final Map<CEnchantment, Integer> enchantments, final Location impact) {
        if (storedLevel(CEnchantments.BOOM, enchantments) <= 0) return;
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(impact)) return;
        if (activeLevel(CEnchantments.BOOM, player, bow, enchantments) <= 0) return;

        this.methods.explodeAfterHit(player, null, impact.clone(),
                victim -> applyBlastStatuses(player, bow, enchantments, victim));
    }

    /**
     * Status-only bow enchants for one victim of a Boom blast, rolled per victim with the same
     * {@code activeLevel}/use-event rules as a landed arrow. The blast is a synthetic hit, so this applies
     * the effects directly and never opens a damage event.
     *
     * <p>Included: Poison Shot, Venom's poison (not its burst), Snare, Virus, Tether, Hellfire's ignite and
     * Cauterize, Unfocus and Pacify. Excluded: anything that changes damage (Piercing, Sniper, Longbow,
     * Overdraw, Venom's burst), heals the shooter (Arrow Lifesteal), spawns blasts (Explosive, Infernal, Boom),
     * moves the shooter or victim (Pull, Teleportation, Farcast), or needs the arrow (Eagle Eye, Sticky Shot,
     * Lightning, Healing).</p>
     *
     * <p>The caller only passes victims this region owns, that are alive and not friendly or the shooter.</p>
     */
    private void applyBlastStatuses(final Player shooter, final ItemStack bow,
                                    final Map<CEnchantment, Integer> enchantments, final LivingEntity victim) {
        if (enchantments.isEmpty()) return;
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(victim)) return;
        if (isIgnored(shooter) || !eligibleArrowTarget(shooter, victim)) return;

        for (final BowEnchantment bowEnchantment : this.bowEnchantmentManager.getBowEnchantments()) {
            if (!bowEnchantment.isPotionEnchantment()) continue; // Piercing is damage

            final CEnchantments enchantment = bowEnchantment.getEnchantment();
            final int level = storedLevel(enchantment, enchantments);
            if (level <= 0) continue;

            final boolean active;
            if (enchantment == CEnchantments.SNARE) {
                if (!movementArrowTargetReady(shooter, victim)) continue;
                final int ticks = bowEnchantment.getPotionEffects().stream().mapToInt(PotionEffects::duration).max().orElse(0);
                active = this.debuffCooldown.tryProc(shooter.getUniqueId(), enchantment, ticks,
                        () -> EnchantUtils.isEventActive(enchantment, shooter, bow, enchantments)
                                && movementArrowTargetReady(shooter, victim));
            } else {
                active = EnchantUtils.isEventActive(enchantment, shooter, bow, enchantments);
            }
            if (!active || !Bukkit.isOwnedByCurrentRegion(victim) || victim.isDead()) continue;

            bowEnchantment.getPotionEffects().forEach(effect -> victim.addPotionEffect(new PotionEffect(effect.potionEffect(),
                    effect.duration(), (bowEnchantment.isLevelAddedToAmplifier() ? level : 0) + effect.amplifier())));
        }

        if (!Bukkit.isOwnedByCurrentRegion(victim) || victim.isDead()) return;

        // Virus and Tether read only the weapon and its enchants, never the delivery.
        final WeaponHit hit = new WeaponHit(shooter, bow, WeaponHit.Delivery.ARROW, enchantments);
        applyVirus(victim, shooter, hit);
        if (storedLevel(CEnchantments.TETHER, enchantments) > 0) applyTether(victim, shooter, hit);

        applyHellfire(shooter, victim, bow, enchantments);

        final long now = nowMillis();
        final int unfocus = activeLevel(CEnchantments.UNFOCUS, shooter, bow, enchantments);
        if (unfocus > 0) applyUnfocus(victim.getUniqueId(), unfocus, now);

        if (victim instanceof Player) {
            final int pacify = activeLevel(CEnchantments.PACIFY, shooter, bow, enchantments);
            if (pacify > 0) {
                pruneBowState(now);
                PacifyState.apply(victim.getUniqueId(), TuningConfig.pacify(), pacify, now);
            }
        }
    }

    // Explicitly registered at MONITOR after Creeper Armor and Feign Death, including cancelled hits.
    public void onArrowLifestealResolved(final EntityDamageByEntityEvent event) {
        final PendingLifesteal pending = this.pendingLifesteal.remove(event);
        if (pending == null || event.isCancelled() || SyntheticHit.isSynthetic() || EventUtils.isIgnoredEvent(event)) return;

        final double finalDamage = event.getFinalDamage();
        if (!(finalDamage > 0.0 && event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) >= 0.0)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;

        final Player player = pending.shooter();
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(target)
                || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) return;
        if (!player.isOnline() || player.isDead() || target.isDead()) return;

        final var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth == null) return;

        final double health = player.getHealth();
        final double healthDamage = Math.min(finalDamage, target.getHealth());
        final double healed = TuningConfig.arrowLifesteal().healedHealth(health, maxHealth.getValue(), healthDamage);
        if (healed > health) player.setHealth(health + BlightState.reduced(player, healed - health));
    }

    private void applyUnfocus(final UUID targetId, final int level, final long now) {
        pruneBowState(now);
        final var settings = TuningConfig.unfocus();
        this.unfocusEffects.compute(targetId, (id, oldEffect) -> settings.refresh(oldEffect, level, now));
    }

    private void pruneBowState(final long now) {
        final long previous = this.lastBowStateCleanup.get();
        if ((previous == Long.MIN_VALUE || now - previous >= 1_000L)
                && this.lastBowStateCleanup.compareAndSet(previous, now)) {
            // Expire idle mobs that never shoot again and never fire a player-quit event.
            this.unfocusEffects.values().removeIf(effect -> !effect.active(now));
            PacifyState.prune(now);
            this.drawnShots.values().removeIf(shot -> shot.expired(now, TuningConfig.sniper().forceTtlMillis()));
            this.teleportCooldowns.values().removeIf(last -> now - last >= TuningConfig.teleportation().cooldownMillis());
            this.farcastCooldowns.values().removeIf(last -> now - last >= TuningConfig.farcast().cooldownMillis());
            this.explosiveCooldowns.values().removeIf(last -> now - last >= TuningConfig.explosive().cooldownMillis());
            this.sprintLock.prune(now);
            // A legitimate bow draw can be held indefinitely, even past the ramp's cap, so
            // age is not an expiry: only an offline player's draw is abandoned. Active
            // entries are consumed by the shot or cleared by the reset/quit/death handlers.
            this.overdrawDrawStarts.keySet().removeIf(key -> Bukkit.getPlayer(key.player()) == null);
            // Keep a recent window even across logout so reconnecting does not reset the limit.
            this.hellfireWindows.values().removeIf(window -> window.expired(now));
        }
    }

    /**
     * The captured draw belongs to one hit. This runs for every arrow damage
     * event, cancelled or not, so an i-frame hit or a handler that returned
     * early cannot leave the entry for a later hit or the TTL.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onArrowDrawConsumed(final EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof AbstractArrow arrow) this.drawnShots.remove(arrow.getUniqueId());
    }

    /**
     * A shot snapshot must not outlive its projectile: despawn, void, chunk
     * unload and shooter quit never fire a hit this class could clean up on.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onProjectileRemoved(final EntityRemoveEvent event) {
        if (event.getEntity() instanceof AbstractArrow arrow) {
            this.bowUtils.removeArrow(arrow.getUniqueId());
            this.quickdrawShots.remove(arrow.getUniqueId());
            this.overdrawDamage.remove(arrow.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBowBlockImpact(final ProjectileHitEvent event) {
        // A stuck arrow is an arrow removal: drop its captured draw force. Entity
        // impacts keep the entry until the damage event consumes it.
        if (event.getHitEntity() == null && event.getEntity() instanceof AbstractArrow grounded) {
            this.drawnShots.remove(grounded.getUniqueId());
        }

        // Entity impacts use the damage event so protection and arrow cancellation win.
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)
                || event.getHitEntity() != null || event.getHitBlock() == null) {
            return;
        }
        // Cross-region rule: the arrow and the shooter must both be here.
        if (!(event.getEntity() instanceof AbstractArrow arrow) || !Bukkit.isOwnedByCurrentRegion(arrow)) {
            return;
        }
        if (!(arrow.getShooter() instanceof Player player) || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        if (isIgnored(arrow) || isIgnored(player) || !player.isOnline()) {
            return;
        }

        final Location impact = arrow.getLocation();

        final boolean combat = this.support.isCombatEnabled(impact);

        if (!combat) return;

        final WeaponHit hit = WeaponHit.arrow(arrow, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null) return;

        // A block impact (ground or wall, so a miss too) fires Explosive, which spends its shared
        // cooldown here as it does on a landed hit, and Boom, at the arrow's impact point.
        final List<Blast> blasts = rollExplosions(player, hit.weapon(), hit.enchantments(), true);

        ExplosionHelper.explode(player, impact, blasts, null, 0.0, this.support);
        applyBoomAtBlock(player, hit.weapon(), hit.enchantments(), impact);
        applyStickyShot(null, arrow, hit, () -> !event.isCancelled());
    }

    /**
     * @param allowExplosive true for an eligible landed hit that removes health, or for an arrow's
     *                       block impact. Explosive is reliable rather than chance-based, so it is
     *                       gated by its per-shooter cooldown, which either of those spends.
     */
    private List<Blast> rollExplosions(final Player player, final ItemStack bow, final Map<CEnchantment, Integer> enchantments,
                                       final boolean allowExplosive) {
        if (enchantments.isEmpty()) return List.of();

        final int infernal = activeLevel(CEnchantments.INFERNAL, player, bow, enchantments);
        final int explosive = allowExplosive ? claimExplosive(player, bow, enchantments) : 0;
        if (infernal == 0 && explosive == 0) return List.of();

        final List<Blast> blasts = new ArrayList<>(2);
        if (infernal > 0) {
            final InfernalSettings fire = TuningConfig.infernal();
            blasts.add(new Blast(fire.radius(), fire.damageHp(), fire.fireTicks(infernal), fire.fireTicks(infernal)));
        }
        if (explosive > 0) {
            final ExplosiveSettings blast = TuningConfig.explosive();
            blasts.add(new Blast(blast.radius(), blast.damageHp(explosive), 0, 0));
        }
        return blasts;
    }

    /**
     * Explosive's level when it fires, else 0. The cooldown is read first so a cooling-down
     * enchant sends no use event or proc notification, and spent only after the use event
     * and permission checks accept the activation.
     */
    private int claimExplosive(final Player player, final ItemStack bow, final Map<CEnchantment, Integer> enchantments) {
        if (storedLevel(CEnchantments.EXPLOSIVE, enchantments) <= 0) return 0;

        final ExplosiveSettings settings = TuningConfig.explosive();
        final UUID shooterId = player.getUniqueId();
        pruneBowState(nowMillis());
        if (settings.onCooldown(this.explosiveCooldowns, shooterId, nowMillis())) return 0;

        final int level = activeLevel(CEnchantments.EXPLOSIVE, player, bow, enchantments);
        if (level <= 0) return 0;

        return settings.claim(this.explosiveCooldowns, shooterId, nowMillis()) ? level : 0;
    }

    /**
     * Hellfire is a direct-target effect only: no blast, no bystanders and no
     * block-impact proc. The hit has already landed on an eligible target.
     */
    private void applyHellfire(final Player player, final LivingEntity target, final ItemStack bow,
                               final Map<CEnchantment, Integer> enchantments) {
        final int level = activeLevel(CEnchantments.HELLFIRE, player, bow, enchantments);
        if (level <= 0) return;

        final HellfireSettings settings = TuningConfig.hellfire();
        final int fireTicks = settings.fireTicks();
        final boolean cauterizes = settings.hasCauterize(level);
        if (fireTicks <= 0 && !cauterizes) return;
        if (!claimHellfire(player.getUniqueId())) return;

        if (fireTicks > 0) target.setFireTicks(Math.max(target.getFireTicks(), fireTicks));
        if (cauterizes) BlightState.applyCauterize(target, level);
    }

    private boolean claimHellfire(final UUID shooter) {
        pruneBowState(nowMillis());
        final boolean[] accepted = {false};
        this.hellfireWindows.compute(shooter, (id, previous) -> {
            final HellfireSettings.Window current = previous == null ? HellfireSettings.Window.EMPTY : previous;
            final HellfireSettings.Window next = current.claim(nowMillis());
            accepted[0] = next != current;
            return next;
        });
        return accepted[0];
    }

    private boolean movementArrowTargetReady(final Player shooter, final LivingEntity target) {
        return Bukkit.isOwnedByCurrentRegion(shooter) && Bukkit.isOwnedByCurrentRegion(target)
                && shooter.isOnline() && target.isValid() && eligibleArrowTarget(shooter, target);
    }

    private boolean eligibleArrowTarget(final Player player, final LivingEntity target) {
        return !isIgnored(target) && !target.isDead() && !player.getUniqueId().equals(target.getUniqueId())
                && !this.support.isFriendly(player, target);
    }

    private static int activeLevel(final CEnchantments enchant, final Player player, final ItemStack bow,
                                   final Map<CEnchantment, Integer> enchantments) {
        final CEnchantment key = enchant.getEnchantment();
        final int level = key == null ? 0 : enchantments.getOrDefault(key, 0);
        return level > 0 && EnchantUtils.isEventActive(enchant, player, bow, enchantments) ? level : 0;
    }

    private static int storedLevel(final CEnchantments enchant, final Map<CEnchantment, Integer> enchantments) {
        final CEnchantment key = enchant.getEnchantment();

        return key == null ? 0 : Math.max(0, enchantments.getOrDefault(key, 0));
    }

    /**
     * Longbow's victim condition: the target must be holding a bow or a
     * crossbow. Carrier materials are not gated; book application still
     * excludes crossbows ({@code Enchantment-Types.yml}).
     */
    private static boolean isBow(final Material material) {
        return material == Material.BOW || material == Material.CROSSBOW;
    }

    /**
     * An arrow's living shooter, player or mob. A dispenser arrow reports a
     * {@link BlockProjectileSource} as its shooter, which is not an entity at
     * all, so its shooter is never cast to one.
     */
    static @Nullable LivingEntity livingShooter(final AbstractArrow arrow) {
        return arrow.getShooter() instanceof LivingEntity living ? living : null;
    }

    private static boolean isIgnored(final Entity entity) {
        return EventUtils.isIgnoredUUID(entity.getUniqueId());
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onWebBreak(BlockBreakEvent event) {
        if (!EventUtils.isIgnoredEvent(event) && this.bowUtils.getWebBlocks().contains(event.getBlock())) event.setCancelled(true);
    }
}
