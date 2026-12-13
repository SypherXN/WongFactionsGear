package com.badbones69.crazyenchantments.paper.enchantments;

import com.badbones69.crazyenchantments.paper.CrazyEnchantments;
import com.badbones69.crazyenchantments.paper.Methods;
import com.badbones69.crazyenchantments.paper.Starter;
import com.badbones69.crazyenchantments.paper.api.CrazyPlatform;
import com.badbones69.crazyenchantments.paper.api.enums.CEnchantments;
import com.badbones69.crazyenchantments.paper.api.enums.keys.FileKeys;
import com.badbones69.crazyenchantments.paper.api.managers.BowEnchantmentManager;
import com.badbones69.crazyenchantments.paper.api.objects.BowEnchantment;
import com.badbones69.crazyenchantments.paper.api.objects.CEnchantment;
import com.badbones69.crazyenchantments.paper.api.objects.EnchantedArrow;
import com.badbones69.crazyenchantments.paper.api.utils.BlightState;
import com.badbones69.crazyenchantments.paper.api.utils.BowBlastContext;
import com.badbones69.crazyenchantments.paper.api.utils.BowUtils;
import com.badbones69.crazyenchantments.paper.api.utils.DamageModifiers;
import com.badbones69.crazyenchantments.paper.api.utils.EagleEyeSettings;
import com.badbones69.crazyenchantments.paper.api.utils.EnchantUtils;
import com.badbones69.crazyenchantments.paper.api.utils.EventUtils;
import com.badbones69.crazyenchantments.paper.api.utils.ExplosionHelper;
import com.badbones69.crazyenchantments.paper.api.utils.ExplosionHelper.Blast;
import com.badbones69.crazyenchantments.paper.api.utils.ExplosiveSettings;
import com.badbones69.crazyenchantments.paper.api.utils.FarcastSettings;
import com.badbones69.crazyenchantments.paper.api.utils.HellfireSettings;
import com.badbones69.crazyenchantments.paper.api.utils.InfernalSettings;
import com.badbones69.crazyenchantments.paper.api.utils.PacifySettings.PacifyState;
import com.badbones69.crazyenchantments.paper.api.utils.SniperSettings;
import com.badbones69.crazyenchantments.paper.api.utils.SyntheticHit;
import com.badbones69.crazyenchantments.paper.api.utils.TeleportationSettings;
import com.badbones69.crazyenchantments.paper.api.utils.TuningConfig;
import com.badbones69.crazyenchantments.paper.api.utils.UnfocusSettings.Effect;
import com.badbones69.crazyenchantments.paper.api.utils.VirusSettings;
import com.badbones69.crazyenchantments.paper.controllers.settings.EnchantmentBookSettings;
import com.badbones69.crazyenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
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
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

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

public class BowEnchantments implements Listener {

    private final CrazyEnchantments plugin = JavaPlugin.getPlugin(CrazyEnchantments.class);

    private final CrazyPlatform platform = this.plugin.getPlatform();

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

    private final Map<UUID, Effect> unfocusEffects = new ConcurrentHashMap<>();
    private final Map<EntityDamageByEntityEvent, PendingLifesteal> pendingLifesteal =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<EntityDamageByEntityEvent, PendingTether> pendingTether =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<EntityDamageByEntityEvent, PendingVenom> pendingVenom =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<UUID, SniperSettings.Shot> drawnShots = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<DrawKey, Long> overdrawDrawStarts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Double> overdrawDamage = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> tetherSprintBlockedUntil = new ConcurrentHashMap<>();
    private final Set<UUID> quickdrawShots = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<UUID, Long> teleportCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> farcastCooldowns = new ConcurrentHashMap<>();
    private final Set<UUID> pendingTeleports = ConcurrentHashMap.newKeySet();
    private final AtomicLong lastBowStateCleanup = new AtomicLong(Long.MIN_VALUE);
    private final Map<UUID, HellfireSettings.Window> hellfireWindows = new ConcurrentHashMap<>();
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private record PendingLifesteal(Player shooter, ItemStack bow, int level) {}
    private record PendingTether(Player shooter, LivingEntity victim, EnchantedArrow arrow) {}

    /**
     * A Venom proc that already rolled and already added its burst, waiting for
     * the uncancelled hit to apply its poison. {@code poison} is the finished
     * effect list, built from the level and potion descriptor read before the
     * proc's use event ran, so nothing is looked up again at MONITOR after a
     * reload. {@code virusDeferred} is set by the HIGHEST handler when Virus
     * has to wait for that poison.
     */
    private record PendingVenom(Player shooter, LivingEntity victim, EnchantedArrow arrow, List<PotionEffect> poison,
                                boolean virusDeferred) {
        PendingVenom withVirusDeferred() {
            return new PendingVenom(this.shooter, this.victim, this.arrow, this.poison, true);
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

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(bow);
        final int level = storedLevel(CEnchantments.QUICKDRAW, enchantments);

        if (level <= 0) return;

        final var settings = TuningConfig.fork().quickdraw();
        final float force = event.getForce();

        if (!settings.activates(level, force)) return;
        if (!EnchantUtils.isEventActive(CEnchantments.QUICKDRAW, player, bow, enchantments)) return;

        arrow.setVelocity(arrow.getVelocity().multiply(settings.velocityMultiplier(force)));
        this.quickdrawShots.add(arrow.getUniqueId());
    }

    /**
     * Overdraw starts its clock when the player begins drawing a bow. The shot
     * handler reads the elapsed hold time, so Quickdraw's early release cannot
     * satisfy the fully-drawn requirement.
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

    /**
     * Tether's re-sprint lock: cancelling the sprint toggle keeps the player at
     * walking speed for the remaining window. Only new sprint starts are
     * blocked; the initial stop is applied at the arrow hit.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSprintToggle(final PlayerToggleSprintEvent event) {
        if (!event.isSprinting()) return;

        final UUID id = event.getPlayer().getUniqueId();
        final Long until = this.tetherSprintBlockedUntil.get(id);

        if (until == null) return;

        if (nowMillis() < until) {
            event.setCancelled(true);

            return;
        }

        this.tetherSprintBlockedUntil.remove(id, until);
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

        Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getEnchantments(bow);
        if (enchants.isEmpty()) {
            return;
        }

        // Quickdraw ran at LOW and scaled the arrow to full velocity. Its shot
        // counts as fully drawn for Sniper and the extra arrows even though the
        // event force still reports the original partial draw.
        final boolean quickdraw = this.quickdrawShots.remove(arrow.getUniqueId());
        final float shotForce = quickdraw ? 1.0f : event.getForce();

        // Add the arrow to the list.
        this.bowUtils.addArrow(arrow, bow, enchants);

        final List<AbstractArrow> shotArrows = new ArrayList<>();
        shotArrows.add(arrow);

        // Sniper needs the draw force at the moment of the shot; weak shots never headshot.
        final boolean sniper = storedLevel(CEnchantments.SNIPER, enchants) > 0;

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

        applyOverdraw(player, bow, enchants, event.getHand(), event.getForce(), shotArrows);
        applyStraightShot(player, bow, enchants, shotArrows);
    }

    /**
     * Overdraw: multiplies the arrow's speed and base damage by the hold ramp.
     * The fully-drawn hold is measured from the right-click that started the
     * draw; the original shot force must also be a full draw, so an early
     * Quickdraw release cannot earn the ramp from wall-clock time alone.
     */
    private void applyOverdraw(final Player player, final ItemStack bow, final Map<CEnchantment, Integer> enchantments,
                               final EquipmentSlot hand, final float originalForce, final List<AbstractArrow> arrows) {
        final int level = storedLevel(CEnchantments.OVERDRAW, enchantments);

        if (level <= 0 || hand == null) return;

        final Long started = this.overdrawDrawStarts.remove(new DrawKey(player.getUniqueId(), hand));

        if (started == null) return;

        final var settings = TuningConfig.fork().overdraw();
        final double heldSeconds = (nowMillis() - started) / 1000.0;

        // Use the force the shot really had, not Quickdraw's internal full marker:
        // a partial release remains a partial release even if its velocity was
        // scaled to full power.
        if (originalForce < 0.999f || heldSeconds <= settings.fullDrawSeconds()) return;
        if (!EnchantUtils.isEventActive(CEnchantments.OVERDRAW, player, bow, enchantments)) return;

        final double speed = settings.speedMultiplier(level, heldSeconds);
        final double damage = settings.damageMultiplier(level, heldSeconds);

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

        EnchantedArrow enchantedArrow = this.bowUtils.getEnchantedArrow(entityArrow);

        if (enchantedArrow == null) {
            return;
        }

        // Healing and Teleportation on an ally are handled here, at the hit, not in the damage
        // event. A friendly-fire plugin cancels the arrow's damage to an ally (that cancel is the
        // "bounce"), and both handlers below are ignoreCancelled, so they never saw the hit. They
        // also sit before the combat gate on purpose: they hurt nobody, and allies stand in the
        // territory where combat is off.
        if (hitEntity instanceof LivingEntity ally && !ally.getUniqueId().equals(shooter.getUniqueId())
                && this.support.isFriendly(shooter, ally)) {
            applyAllyArrow(shooter, ally, enchantedArrow);
        }

        final boolean combat = this.support.isCombatEnabled(entityArrow.getLocation());

        if (!combat) return;

        // Spawn webs related to STICKY_SHOT.
        this.bowUtils.spawnWebs(event.getHitEntity(), enchantedArrow);

        if (EnchantUtils.isEventActive(CEnchantments.BOOM, shooter, enchantedArrow.bow(), enchantedArrow.enchantments())) {
            this.methods.explode(enchantedArrow.getShooter(), enchantedArrow.arrow());
            enchantedArrow.arrow().remove();
        }

        if (EnchantUtils.isEventActive(CEnchantments.LIGHTNING, shooter, enchantedArrow.bow(), enchantedArrow.enchantments())) {
            Location location = enchantedArrow.arrow().getLocation();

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
                for (LivingEntity livingEntity : this.methods.getNearbyLivingEntities(lightning.radius(), enchantedArrow.arrow())) {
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

        new FoliaScheduler(this.plugin, null, entityArrow) {
            @Override
            public void run() {
                bowUtils.removeArrow(enchantedArrow);
            }
        }.runDelayed(5);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArrowDamage(EntityDamageByEntityEvent event) {
        if (EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getDamager() instanceof AbstractArrow entityArrow)) return;
        if (!(event.getEntity() instanceof LivingEntity entity)) return;

        // Consume the draw entry up front so an ally hit, a cancelled hit or a
        // re-entrant handler can never leave it to the TTL.
        final SniperSettings.Shot drawnShot = this.drawnShots.remove(entityArrow.getUniqueId());

        EnchantedArrow enchantedArrow = this.bowUtils.getEnchantedArrow(entityArrow);
        if (enchantedArrow == null) {
            return;
        }

        // Cross-region rule: no bow effect may read a remote arrow, shooter or victim.
        if (!Bukkit.isOwnedByCurrentRegion(entityArrow) || !Bukkit.isOwnedByCurrentRegion(entity)) {
            return;
        }

        final Entity arrowShooter = enchantedArrow.getShooter();

        if (arrowShooter == null || !Bukkit.isOwnedByCurrentRegion(arrowShooter)) {
            return;
        }

        final boolean combat = this.support.isCombatEnabled(enchantedArrow.arrow().getLocation());

        if (!combat) return;

        // Overdraw's damage share is part of the base every later bonus uses.
        // Read it up front so a friendly or cancelled hit cannot leave it behind,
        // but only apply it after the friendly check below.
        final Double overdraw = this.overdrawDamage.remove(entityArrow.getUniqueId());

        final Player shooter = arrowShooter instanceof Player player ? player : null;

        // Healing / Teleportation on an ally now run from onLand (the hit), so a cancelled ally hit still
        // procs them; running them here too would double-apply. A friendly victim gets no enemy effects.
        if (this.support.isFriendly(arrowShooter, entity)) return;

        if (overdraw != null && overdraw > 1.0) event.setDamage(event.getDamage() * overdraw);

        // The damage entering this handler is the base the shared outgoing-bonus
        // budget is measured from; the first CE handler to ask fixes it for the event.
        final double baseDamage = event.getDamage();

        this.bowUtils.spawnWebs(event.getEntity(), enchantedArrow);

        if (EnchantUtils.isEventActive(CEnchantments.PULL, arrowShooter, enchantedArrow.bow(), enchantedArrow.enchantments())) {
            Vector v = arrowShooter.getLocation().toVector().subtract(entity.getLocation().toVector()).normalize()
                    .multiply(TuningConfig.fork().pullStrength());
            entity.setVelocity(v);
        }

        for (BowEnchantment bowEnchantment : this.bowEnchantmentManager.getBowEnchantments()) {
            CEnchantments enchantment = bowEnchantment.getEnchantment();

            // Venom rolled once at LOWEST (onVenomHit); its poison lands in
            // onVenomResolved. Rolling it here too would be a second proc.
            if (enchantment == CEnchantments.VENOM) continue;

            if (!EnchantUtils.isEventActive(enchantment, arrowShooter, enchantedArrow.bow(), enchantedArrow.enchantments())) continue;

            if (bowEnchantment.isPotionEnchantment()) {
                bowEnchantment.getPotionEffects().forEach(effect -> entity.addPotionEffect(new PotionEffect(effect.potionEffect(), effect.duration(),
                        (bowEnchantment.isLevelAddedToAmplifier() ? enchantedArrow.getLevel(enchantment) : 0) + effect.amplifier())));
            } else {
                event.setDamage(event.getDamage() * ((bowEnchantment.isLevelAddedToAmplifier() ? enchantedArrow.getLevel(enchantment) : 0) + bowEnchantment.getDamageAmplifier()));
            }
        }

        if (shooter == null) return;
        if (!eligibleArrowTarget(shooter, entity)) return;

        applyHeadshot(drawnShot, entity, shooter, enchantedArrow, event, baseDamage);

        // A pending Venom poison does not exist yet, and Virus extends poison.
        // That hit's Virus runs in onVenomResolved right after the poison lands,
        // so it is rolled once and still sees Venom's poison. Without a pending
        // Venom proc Virus runs here exactly as before.
        if (!deferVirusToVenom(event)) applyVirus(entity, shooter, enchantedArrow);

        // Tether is a proc, so it waits for the uncancelled MONITOR pass after
        // Arrow Deflect has had its say.
        if (storedLevel(CEnchantments.TETHER, enchantedArrow.enchantments()) > 0) {
            this.pendingTether.put(event, new PendingTether(shooter, entity, enchantedArrow));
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
        if (EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getDamager() instanceof AbstractArrow entityArrow)) return;
        if (!(event.getEntity() instanceof LivingEntity entity)) return;

        final EnchantedArrow enchantedArrow = this.bowUtils.getEnchantedArrow(entityArrow);

        if (enchantedArrow == null) return;

        // The level and the potion descriptor are read now, before the use event
        // below runs plugin code: a registry reload during it must not leave this
        // arrow's enchantment key stale for a later lookup or change the poison.
        final int level = storedLevel(CEnchantments.VENOM, enchantedArrow.enchantments());
        final BowEnchantment venom = this.bowEnchantmentManager.getVenom();

        if (level <= 0 || venom == null) return;

        final List<PotionEffect> poison = venomPoison(venom, level);

        // Cross-region rule: same skip as onArrowDamage.
        if (!Bukkit.isOwnedByCurrentRegion(entityArrow) || !Bukkit.isOwnedByCurrentRegion(entity)) return;

        final Entity arrowShooter = enchantedArrow.getShooter();

        if (!(arrowShooter instanceof Player shooter) || !Bukkit.isOwnedByCurrentRegion(shooter)) return;
        if (!this.support.isCombatEnabled(entityArrow.getLocation())) return;
        if (!eligibleArrowTarget(shooter, entity)) return;
        if (!EnchantUtils.isEventActive(CEnchantments.VENOM, shooter, enchantedArrow.bow(), enchantedArrow.enchantments())) return;

        // The use event can run plugin code that moves a participant; recheck
        // ownership before the burst and the pending proc touch the hit.
        if (!Bukkit.isOwnedByCurrentRegion(entityArrow) || !Bukkit.isOwnedByCurrentRegion(entity)
                || !Bukkit.isOwnedByCurrentRegion(shooter)) return;

        // Intentional existing budget semantics: with a bonus cap configured, the
        // burst draws first (it is the earliest modifier), so a later Sniper or
        // Longbow bonus on the same hit gets the remainder.
        DamageModifiers.applyOutgoingBonus(event, event.getDamage(), BowEnchantmentManager.venomBurstHp(level));
        this.pendingVenom.put(event, new PendingVenom(shooter, entity, enchantedArrow, poison, false));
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
     * CrazyEnchantments), with cancelled hits included so a cancelled proc is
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

        if (pending.virusDeferred()) applyVirus(victim, shooter, pending.arrow());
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

        if (!shooter.isOnline() || !victim.isValid() || victim.isDead()) return;
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(victim)) return;

        applyTether(victim, shooter, pending.arrow());
    }

    /**
     * Tether: a player victim is stopped and, when configured, cannot start
     * sprinting again for the short window. Mobs get Slowness instead, because
     * they have no sprint toggle to block.
     */
    private void applyTether(final LivingEntity victim, final Player shooter, final EnchantedArrow enchantedArrow) {
        final int level = activeLevel(CEnchantments.TETHER, shooter, enchantedArrow.bow(), enchantedArrow.enchantments());

        if (level <= 0) return;

        final var settings = TuningConfig.fork().tether();
        final int ticks = settings.durationTicks(level);

        if (victim instanceof Player player) {
            player.setSprinting(false);

            if (settings.blockReSprint()) {
                this.tetherSprintBlockedUntil.put(player.getUniqueId(), nowMillis() + ticks * 50L);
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
                               final EnchantedArrow enchantedArrow, final EntityDamageByEntityEvent event,
                               final double baseDamage) {
        final long now = nowMillis();
        pruneBowState(now);

        if (shot == null || !shot.impactKnown()) return;

        final SniperSettings settings = TuningConfig.sniper();
        if (shot.expired(now, settings.forceTtlMillis())) return;
        if (!settings.fullyDrawn(shot.force())) return;
        if (!settings.headshot(shot.impactY(), victim.getBoundingBox().getMinY(), victim.getBoundingBox().getHeight())) return;

        final int level = activeLevel(CEnchantments.SNIPER, shooter, enchantedArrow.bow(), enchantedArrow.enchantments());
        if (level <= 0) return;

        DamageModifiers.applyOutgoingBonus(event, baseDamage, event.getDamage() * (settings.multiplier(level) - 1.0));
    }

    /**
     * Virus: extends the remaining Wither and Poison of the victim by a share of
     * what is left, capped at twenty seconds per effect, then strips Regeneration.
     * With neither debuff present the proc does nothing at all, so it never eats
     * a Regeneration the victim did not earn back.
     */
    private void applyVirus(final LivingEntity victim, final Player shooter, final EnchantedArrow enchantedArrow) {
        final int level = activeLevel(CEnchantments.VIRUS, shooter, enchantedArrow.bow(), enchantedArrow.enchantments());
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
        if (ticks <= effect.getDuration()) return;

        victim.addPotionEffect(new PotionEffect(type, ticks, effect.getAmplifier(),
                effect.isAmbient(), effect.hasParticles(), effect.hasIcon()));
    }

    /**
     * Healing and Teleportation for an arrow that reached an ally. Runs from the hit event, so it never
     * depends on the ally's damage going through. The caller has already checked friendliness.
     */
    private void applyAllyArrow(final Player shooter, final LivingEntity ally, final EnchantedArrow enchantedArrow) {
        // Cross-region rule: shooter, ally and arrow must all belong to this region.
        if (!Bukkit.isOwnedByCurrentRegion(shooter) || !Bukkit.isOwnedByCurrentRegion(ally)
                || !Bukkit.isOwnedByCurrentRegion(enchantedArrow.arrow())) return;
        if (!shooter.isOnline() || shooter.isDead() || ally.isDead()) return;

        final ItemStack bow = enchantedArrow.bow();
        final Map<CEnchantment, Integer> enchantments = enchantedArrow.enchantments();

        // Operators get no guaranteed proc; isEventActive rolls the chance and honours <name>.deny.
        if (EnchantUtils.isEventActive(CEnchantments.DOCTOR, shooter, bow, enchantments)) {
            final int heal = 1 + enchantedArrow.getLevel(CEnchantments.DOCTOR);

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
        if (!isBow(weapon.getType())) return;
        if (this.support.isFriendly(attacker, shooter)) return;
        if (!this.support.isCombatEnabled(shooter.getLocation())) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(weapon);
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

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBowDamageModifiers(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event) || event.getCause() != DamageCause.PROJECTILE) return;
        if (!(event.getDamager() instanceof AbstractArrow arrow)) return;
        if (!(arrow.getShooter() instanceof LivingEntity shooter)) return;
        final Entity hit = event.getEntity();
        if (isIgnored(arrow) || isIgnored(shooter) || isIgnored(hit)) return;

        // Cross-region rule: same skip as every other bow handler.
        if (!Bukkit.isOwnedByCurrentRegion(arrow) || !Bukkit.isOwnedByCurrentRegion(shooter)
                || !Bukkit.isOwnedByCurrentRegion(hit)) return;

        // Captured before this handler touches the hit, so Longbow and Sniper can
        // share one outgoing-bonus budget measured from the same base.
        final double baseDamage = event.getDamage();

        final ItemStack bow = bowWeapon(arrow);
        if (bow == null) return;

        final UUID shooterId = shooter.getUniqueId();
        final Effect effect = this.unfocusEffects.get(shooterId);
        if (effect != null) {
            if (effect.active(nowMillis())) event.setDamage(event.getDamage() * effect.multiplier());
            else this.unfocusEffects.remove(shooterId, effect);
        }

        if (!(hit instanceof LivingEntity target)) return;
        final EntityEquipment equipment = target.getEquipment();
        if (equipment == null || !isBow(equipment.getItemInMainHand().getType())) return;
        if (!(shooter instanceof Player player) || !eligibleArrowTarget(player, target)
                || !this.support.isCombatEnabled(arrow.getLocation())) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(bow);
        final int level = activeLevel(CEnchantments.LONGBOW, player, bow, enchantments);

        // Requested, not applied: the shared helper caps the hit's total CE bonus.
        if (level > 0) DamageModifiers.applyOutgoingBonus(event, baseDamage, event.getDamage() * (TuningConfig.longbow().multiplier(level) - 1.0));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLandedBowDamage(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event) || event.getCause() != DamageCause.PROJECTILE) {
            return;
        }
        // Cross-region rule: the arrow, the shooter and the victim must all be here.
        if (!(event.getDamager() instanceof AbstractArrow arrow) || !Bukkit.isOwnedByCurrentRegion(arrow)) {
            return;
        }
        if (!(arrow.getShooter() instanceof Player player) || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity target) || !Bukkit.isOwnedByCurrentRegion(target)) {
            return;
        }
        if (isIgnored(arrow) || isIgnored(player) || isIgnored(target) || !player.isOnline() || target.isDead()) {
            return;
        }

        // An absorbed hit still lands, but lifesteal only counts damage that will remove health.
        final double effectiveDamage = event.getFinalDamage() - event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION);

        if (!(effectiveDamage > 0.0)) return;

        final ItemStack bow = bowWeapon(arrow);
        final Location impact = arrow.getLocation();

        final boolean combat = this.support.isCombatEnabled(impact);

        if (bow == null || !combat) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(bow);
        if (enchantments.isEmpty()) {
            return;
        }

        // Fold eligible direct splash into this hit, never a second hit during the target's i-frames.
        final List<Blast> blasts = rollExplosions(player, bow, enchantments);

        final double arrowDamage = event.getDamage();
        final double combinedDamage = ExplosionHelper.explode(player, impact, blasts,
                target, arrowDamage, this.support);

        // Bystander damage events can let another plugin move one of the original participants.
        if (!Bukkit.isOwnedByCurrentRegion(player) || !Bukkit.isOwnedByCurrentRegion(target)
                || !Bukkit.isOwnedByCurrentRegion(arrow)) return;

        if (combinedDamage > arrowDamage) {
            // The fold is the only place the splash reaches this event: the armor
            // side reads the extra HP through BowBlastContext while it is applied.
            BowBlastContext.fold(event, combinedDamage - arrowDamage, () -> event.setDamage(combinedDamage));
        }

        if (!eligibleArrowTarget(player, target)) return;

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

        if (activeLevel(CEnchantments.EAGLE_EYE, player, bow, enchantments) > 0) {
            final Location origin = arrow.getOrigin();
            if (origin != null && origin.isWorldLoaded() && origin.getWorld().equals(impact.getWorld())) {
                wearArmor(target, TuningConfig.eagleEye().wearPoints(origin.distance(impact)));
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
        final double dealt = Math.min(finalDamage, target.getHealth());
        final double healed = TuningConfig.arrowLifesteal().healedHealth(health, maxHealth.getValue(), dealt);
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
            this.tetherSprintBlockedUntil.values().removeIf(until -> now >= until);
            final var overdraw = TuningConfig.fork().overdraw();
            final long drawTtl = Math.min(60_000L, Math.max(1_000L,
                    (long) Math.ceil((overdraw.fullDrawSeconds() + overdraw.rampSeconds()) * 1000.0)));
            this.overdrawDrawStarts.values().removeIf(start -> now - start >= drawTtl);
            // Keep a recent window even across logout so reconnecting does not reset the limit.
            this.hellfireWindows.values().removeIf(window -> window.expired(now));
        }
    }

    /**
     * Eagle Eye wears the victim's armor through the vanilla damage path, so
     * Unbreaking, PlayerItemDamageEvent hooks (Reforged, Hardened) and the
     * breaking of a piece all behave. The returned stack may be empty and is
     * what the slot must hold afterwards.
     */
    private static void wearArmor(final LivingEntity target, final int points) {
        if (points <= 0) return;

        final EntityEquipment equipment = target.getEquipment();
        if (equipment == null) return;

        if (!(target instanceof Player player)) {
            // Mobs have no PlayerItemDamageEvent and no Hardened hook: raw wear.
            for (final EquipmentSlot slot : ARMOR_SLOTS) {
                final ItemStack piece = equipment.getItem(slot);
                if (piece.getType().isAir() || !(piece.getItemMeta() instanceof Damageable meta) || meta.isUnbreakable()) continue;

                final int max = meta.hasMaxDamage() ? meta.getMaxDamage() : piece.getType().getMaxDurability();
                final int worn = EagleEyeSettings.wornDamage(meta.getDamage(), max, points);
                if (worn <= meta.getDamage()) continue;

                meta.setDamage(worn);
                piece.setItemMeta(meta);
                equipment.setItem(slot, piece);
            }

            return;
        }

        for (final EquipmentSlot slot : ARMOR_SLOTS) {
            final ItemStack piece = equipment.getItem(slot);
            if (piece.getType().isAir()) continue;

            final ItemStack worn = Methods.wearArmor(player, piece, points);

            // An empty result means the piece broke in this hit.
            if (worn != piece) equipment.setItem(slot, worn);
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

        final ItemStack bow = bowWeapon(arrow);
        final Location impact = arrow.getLocation();

        final boolean combat = this.support.isCombatEnabled(impact);

        if (bow == null || !combat) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(bow);
        final List<Blast> blasts = rollExplosions(player, bow, enchantments);

        ExplosionHelper.explode(player, impact, blasts, null, 0.0, this.support);
    }

    private List<Blast> rollExplosions(final Player player, final ItemStack bow, final Map<CEnchantment, Integer> enchantments) {
        if (enchantments.isEmpty()) return List.of();

        final int infernal = activeLevel(CEnchantments.INFERNAL, player, bow, enchantments);
        final int explosive = activeLevel(CEnchantments.EXPLOSIVE, player, bow, enchantments);
        final int hellfire = activeLevel(CEnchantments.HELLFIRE, player, bow, enchantments);
        if (infernal == 0 && explosive == 0 && hellfire == 0) return List.of();

        final List<Blast> blasts = new ArrayList<>(3);
        if (infernal > 0) {
            final InfernalSettings fire = TuningConfig.infernal();
            blasts.add(new Blast(fire.radius(), fire.damageHp(), fire.fireTicks(infernal), fire.fireTicks(infernal)));
        }
        if (explosive > 0) {
            final ExplosiveSettings blast = TuningConfig.explosive();
            blasts.add(new Blast(blast.radius(), blast.damageHp(explosive), 0, 0));
        }
        if (hellfire > 0 && claimHellfire(player.getUniqueId())) {
            final HellfireSettings hell = TuningConfig.hellfire();
            blasts.add(new Blast(hell.radius(), hell.damageHp(hellfire), 0, hell.fireTicks()));
        }
        return blasts;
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
     * The bow behind an arrow hit. A MultiArrow arrow is spawned without its own
     * weapon on some paths, so the shot snapshot's bow is the fallback; the
     * caller must already own the arrow's region.
     */
    private ItemStack bowWeapon(final AbstractArrow arrow) {
        final ItemStack weapon = arrow.getWeapon();

        if (weapon != null && isBow(weapon.getType())) return weapon;

        final EnchantedArrow tracked = this.bowUtils.getEnchantedArrow(arrow);

        if (tracked == null || tracked.bow() == null) return null;

        return isBow(tracked.bow().getType()) ? tracked.bow() : null;
    }

    private static boolean isBow(final Material material) {
        return material == Material.BOW || material == Material.CROSSBOW;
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
