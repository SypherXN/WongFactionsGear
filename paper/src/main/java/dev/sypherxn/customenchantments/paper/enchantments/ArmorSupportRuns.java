package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.utils.AngelicSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.LifebloomSettings;
import dev.sypherxn.customenchantments.paper.api.utils.RocketEscapeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SpiritLinkSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SpiritsSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import dev.sypherxn.customenchantments.paper.api.utils.EntityUtils;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;

import static dev.sypherxn.customenchantments.paper.enchantments.ArmorPieces.highest;

final class ArmorSupportRuns {

    private final Plugin plugin;
    private final ArmorPieces armorPieces;
    private final ArmorAllyPolicy allyPolicy;
    private final BooleanSupplier stopped;
    private final BooleanSupplier reloading;
    private final LongSupplier reloadEpoch;
    private final LongPredicate staleProc;

    private final NamespacedKey spiritBlazeKey = new NamespacedKey("customenchantments", "spirit_blaze");
    private final ConcurrentHashMap<UUID, SupportRun> angelicRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, SupportRun> spiritsRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> spiritsCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> spiritLinkCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, SupportRun> rocketHealRuns = new ConcurrentHashMap<>();

    private static final class SupportRun {
        private final List<Blaze> blazes = new CopyOnWriteArrayList<>();
        private volatile ScheduledTask task;
        private long age;
    }

    ArmorSupportRuns(final Plugin plugin, final ArmorPieces armorPieces, final ArmorAllyPolicy allyPolicy,
                     final BooleanSupplier stopped, final BooleanSupplier reloading, final LongSupplier reloadEpoch,
                     final LongPredicate staleProc) {
        this.plugin = plugin;
        this.armorPieces = armorPieces;
        this.allyPolicy = allyPolicy;
        this.stopped = stopped;
        this.reloading = reloading;
        this.reloadEpoch = reloadEpoch;
        this.staleProc = staleProc;
    }

    void onSupportDamage(final Player wearer, final Entity attacker, final long epoch) {
        final UUID attackerId = attacker == null ? null : attacker.getUniqueId();
        if (attackerId != null && EventUtils.isIgnoredUUID(attackerId)) return;

        final UUID id = wearer.getUniqueId();

        // All three procs require a living, non-self, owner-local hostile source.
        final boolean hostile = attacker instanceof LivingEntity && SpiritsSettings.hostileSource(
                id.equals(attackerId), Bukkit.isOwnedByCurrentRegion(attacker), () -> this.allyPolicy.isSupportAlly(wearer, attacker));

        // The eligibility provider can reload the registry before the decision returns.
        if (this.staleProc.test(epoch)) return;

        if (hostile) {
            final ItemStack[] armor = wearer.getEquipment().getArmorContents();

            // One roll and one veto for the worn set; never start a second healing run.
            if (!this.angelicRuns.containsKey(id) && this.armorPieces.combinedPieceAttempt(wearer, CEnchantments.ANGELIC, armor) > 0
                    && !this.staleProc.test(epoch)) {
                startAngelic(wearer, id);
            }

            final SpiritLinkSettings settings = TuningConfig.spiritLink();
            final long now = System.nanoTime();

            // Check the cooldown before rolling or firing the use event.
            if (settings.ready(this.spiritLinkCooldowns, id, now)) {
                final int link = highest(this.armorPieces.pieceLevels(wearer, CEnchantments.SPIRIT_LINK, wearer.getEquipment().getChestplate()));

                if (link > 0 && !this.staleProc.test(epoch) && settings.claim(this.spiritLinkCooldowns, id, now)) {
                    healAllies(wearer, wearer, attackerId, settings.radius(), settings.heal(link), false);
                }
            }

            if (!this.spiritsRuns.containsKey(id)) {
                final SpiritsSettings spiritsSettings = TuningConfig.spirits();
                final long spiritsNow = System.nanoTime();

                if (spiritsSettings.ready(this.spiritsCooldowns, id, spiritsNow)) {
                    final int spirits = this.armorPieces.combinedPieceAttempt(wearer, CEnchantments.SPIRITS, armor);
                    if (spirits > 0 && !this.staleProc.test(epoch)) startSpirits(wearer, id, attackerId, spirits);
                }
            }
        }
    }

    void onSupportDeath(final PlayerDeathEvent event, final Player wearer) {
        if (this.armorPieces.pieceLevels(wearer, CEnchantments.LIFEBLOOM, wearer.getEquipment().getLeggings()).length == 0) return;

        final Entity causing = event.getDamageSource().getCausingEntity();
        final Player killer = causing == null ? wearer.getKiller() : null;
        final UUID attacker = causing != null ? causing.getUniqueId()
                : killer != null && Bukkit.isOwnedByCurrentRegion(killer) ? killer.getUniqueId() : null;
        healAllies(wearer, wearer, attacker,
                TuningConfig.lifebloom().radius(), Double.POSITIVE_INFINITY, false);
    }

    private void startAngelic(final Player wearer, final UUID id) {
        if (this.stopped.getAsBoolean() || !wearer.isValid() || wearer.isDead()) return;
        final AngelicSettings settings = TuningConfig.angelic();
        final SupportRun run = new SupportRun();
        if (!AngelicSettings.claim(this.angelicRuns, id, run)) return;

        scheduleSupportRun(wearer, id, this.angelicRuns, run, settings.durationTicks(),
                () -> settings == TuningConfig.angelic(), age -> {
                    if (age % AngelicSettings.PULSE_TICKS == 0) heal(wearer, settings.healPerSecond());
                });
    }

    private void startSpirits(final Player wearer, final UUID id, final UUID attacker, final int level) {
        if (this.stopped.getAsBoolean() || !wearer.isValid() || wearer.isDead()) return;
        final SpiritsSettings settings = TuningConfig.spirits();
        final long now = System.nanoTime();
        if (!settings.claim(this.spiritsCooldowns, id, now)) return;

        final SupportRun run = new SupportRun();
        if (this.spiritsRuns.putIfAbsent(id, run) != null) return;

        try {
            spawnSpirits(wearer.getLocation(), id, run, settings.blazeCount(level));
            if (!run.blazes.isEmpty()) {
                scheduleSupportRun(wearer, id, this.spiritsRuns, run, settings.lifetimeTicks(),
                        () -> settings == TuningConfig.spirits(), age -> {
                            if (age % settings.cadenceTicks() != 0) return;

                            // Retire the run once its last blaze is gone, rather than
                            // await expiry after a chunk unload or removal by another plugin.
                            boolean living = false;

                            for (final Blaze blaze : run.blazes) {
                                if (!Bukkit.isOwnedByCurrentRegion(blaze)) {
                                    // An off-region blaze still belongs to this run.
                                    living = true;
                                    continue;
                                }

                                if (!blaze.isValid() || blaze.isDead()) {
                                    run.blazes.remove(blaze);
                                    continue;
                                }

                                living = true;

                                healAllies(wearer, blaze, attacker, settings.radius(), settings.heal(), true);
                            }

                            if (!living) finishSupportRun(this.spiritsRuns, id, run, true);
                        });
            } else {
                this.spiritsCooldowns.remove(id, now);
            }
        } finally {
            if (run.task == null) finishSupportRun(this.spiritsRuns, id, run, true);
        }
    }

    private void scheduleSupportRun(final Player wearer, final UUID id, final ConcurrentHashMap<UUID, SupportRun> active,
                                    final SupportRun run, final long duration, final BooleanSupplier current,
                                    final LongConsumer pulse) {
        try {
            if (this.stopped.getAsBoolean() || active.get(id) != run) return;
            run.task = wearer.getScheduler().runAtFixedRate(this.plugin, task -> {
                if (this.stopped.getAsBoolean() || active.get(id) != run || !current.getAsBoolean()
                        || wearer.isDead() || !wearer.isValid()) {
                    finishSupportRun(active, id, run, true);
                    return;
                }

                // No heal pulse may straddle registry publication, matching the always-on runs.
                if (this.reloading.getAsBoolean()) return;

                try {
                    pulse.accept(++run.age);
                } finally {
                    if (run.age >= duration) finishSupportRun(active, id, run, true);
                }
            }, () -> finishSupportRun(active, id, run, false), 1L, 1L);
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
        } finally {
            if (this.stopped.getAsBoolean() || run.task == null) finishSupportRun(active, id, run, true);
            if (active.get(id) != run && run.task != null) run.task.cancel();
        }
    }

    private void spawnSpirits(final Location center, final UUID id, final SupportRun run, final int count) {
        final var world = center.getWorld();
        final int[][] offsets = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (final int[] offset : offsets) {
            if (run.blazes.size() >= count || this.stopped.getAsBoolean() || this.spiritsRuns.get(id) != run) return;
            for (final int dy : new int[]{0, 1, -1, 2}) {
                final Location at = new Location(world, center.getBlockX() + offset[0] + 0.5,
                        center.getBlockY() + dy, center.getBlockZ() + offset[1] + 0.5);
                if (at.getBlockY() < world.getMinHeight() || at.getBlockY() + 1 >= world.getMaxHeight()) continue;
                if (!Bukkit.isOwnedByCurrentRegion(at) || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
                if (!at.getBlock().getType().isAir() || !at.getBlock().getRelative(0, 1, 0).getType().isAir()) continue;

                final Blaze blaze = world.spawn(at, Blaze.class, SpawnReason.CUSTOM, false, this::configureSpirit);
                if (blaze == null || !blaze.isValid()) continue; // another plugin can cancel the spawn
                run.blazes.add(blaze);
                if (this.stopped.getAsBoolean() || this.spiritsRuns.get(id) != run) {
                    removeSpirit(blaze, true);
                    return;
                }
                break;
            }
        }
    }

    private void configureSpirit(final Blaze blaze) {
        blaze.getPersistentDataContainer().set(this.spiritBlazeKey, PersistentDataType.BOOLEAN, true);
        blaze.setAI(false);
        blaze.setAware(false);
        blaze.setTarget(null);
        blaze.setAggressive(false);
        blaze.setInvulnerable(true);
        blaze.setCollidable(false);
        blaze.setGravity(false);
        blaze.setRemoveWhenFarAway(false);
        blaze.setPersistent(false);
        blaze.setLootTable(null);
    }

    private boolean isSpirit(final Entity entity) {
        return entity instanceof Blaze && Bukkit.isOwnedByCurrentRegion(entity)
                && entity.getPersistentDataContainer().has(this.spiritBlazeKey, PersistentDataType.BOOLEAN);
    }

    void onSpiritTarget(final EntityTargetEvent event) {
        if (event.getTarget() != null && (isSpirit(event.getEntity()) || isSpirit(event.getTarget()))) {
            event.setCancelled(true);
        }
    }

    void onSpiritDamage(final EntityDamageEvent event, final Function<EntityDamageEvent, Entity> attacker) {
        if (isSpirit(event.getEntity()) || isSpirit(attacker.apply(event))) event.setCancelled(true);
    }

    void onSpiritDeath(final EntityDeathEvent event) {
        if (!isSpirit(event.getEntity())) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    void stopSupportRuns(final UUID id) {
        final SupportRun angelic = this.angelicRuns.get(id);
        if (angelic != null) finishSupportRun(this.angelicRuns, id, angelic, true);
        final SupportRun spirits = this.spiritsRuns.get(id);
        if (spirits != null) finishSupportRun(this.spiritsRuns, id, spirits, true);
    }

    void stopAllSupportRuns() {
        this.angelicRuns.forEach((id, run) -> finishSupportRun(this.angelicRuns, id, run, true));
        this.spiritsRuns.forEach((id, run) -> finishSupportRun(this.spiritsRuns, id, run, true));
        this.spiritsCooldowns.clear();
        this.spiritLinkCooldowns.clear();
    }

    private static void finishSupportRun(final ConcurrentHashMap<UUID, SupportRun> active, final UUID id,
                                         final SupportRun run, final boolean mayRemoveDirectly) {
        if (!active.remove(id, run)) return;
        if (run.task != null) run.task.cancel();
        for (final Blaze blaze : run.blazes) removeSpirit(blaze, mayRemoveDirectly);
    }

    private static void removeSpirit(final Blaze blaze, final boolean mayRemoveDirectly) {
        if (mayRemoveDirectly && Bukkit.isOwnedByCurrentRegion(blaze)) {
            if (blaze.isValid()) blaze.remove();
        } else {
            // The public scheduler rejects new work from a disabled plugin. Queue only this
            // terminal removal on the owning thread, even during disable or scheduler retirement.
            EntityUtils.scheduleTerminal(blaze, Entity::remove, null);
        }
    }

    private void healAllies(final Player wearer, final LivingEntity center, final UUID attacker, final double radius,
                            final double amount, final boolean includeWearer) {
        if (!Bukkit.isOwnedByCurrentRegion(wearer) || !Bukkit.isOwnedByCurrentRegion(center)) return;

        final Location origin = center.getLocation();
        final double radiusSquared = radius * radius;
        for (final LivingEntity target : origin.getWorld().getNearbyLivingEntities(origin, radius)) {
            if (!Bukkit.isOwnedByCurrentRegion(target) || (target == center && target != wearer)) continue;
            if (target.getLocation().distanceSquared(origin) > radiusSquared) continue;
            final boolean dead = target.isDead() || target.getHealth() <= 0.0;
            final boolean self = target == wearer;
            // Self-inflicted triggers pass the wearer as the attacker; that must not exclude the wearer from their own heal.
            final boolean hitBy = !self && target.getUniqueId().equals(attacker);
            final boolean friendly = !dead && !hitBy && !self && this.allyPolicy.isSupportAlly(wearer, target);
            if (LifebloomSettings.eligible(dead, hitBy, self, includeWearer, friendly)) heal(target, amount);
        }
    }

    private static void heal(final LivingEntity entity, final double amount) {
        if (!Bukkit.isOwnedByCurrentRegion(entity) || entity.isDead()) return;
        final double health = entity.getHealth();
        final double healed = LifebloomSettings.healedHealth(false, health, entity.getMaxHealth(), BlightState.reduced(entity, amount));
        if (healed > health) entity.setHealth(healed);
    }

    /** Starts the next 50 heals on an accepted launch, replacing the wearer's prior heal run. */
    void startRocketEscapeHeal(final Player wearer) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final RocketEscapeSettings settings = TuningConfig.rocketEscape();
        final UUID id = wearer.getUniqueId();

        if (settings.healTicks() <= 0 || settings.healPerTick() <= 0.0) {
            stopRocketEscapeHeal(id);
            return;
        }

        final long epoch = this.reloadEpoch.getAsLong();
        final SupportRun run = new SupportRun();
        final SupportRun previous = this.rocketHealRuns.put(id, run);

        if (previous != null && previous.task != null) previous.task.cancel();

        scheduleSupportRun(wearer, id, this.rocketHealRuns, run, settings.healTicks(),
                () -> this.reloadEpoch.getAsLong() == epoch, age -> heal(wearer, settings.healPerTick()));
    }

    void stopRocketEscapeHeal(final UUID id) {
        final SupportRun run = this.rocketHealRuns.get(id);

        if (run != null) finishSupportRun(this.rocketHealRuns, id, run, true);
    }

    void stopAllRocketEscapeHeals() {
        this.rocketHealRuns.forEach((id, run) -> finishSupportRun(this.rocketHealRuns, id, run, true));
    }
}
