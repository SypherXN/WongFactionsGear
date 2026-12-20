package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.utils.ExplosionHelper;
import dev.sypherxn.customenchantments.paper.api.utils.PlagueCarrierSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import dev.sypherxn.customenchantments.paper.api.utils.EntityUtils;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

final class ArmorPlagueBursts {

    private final Plugin plugin;
    private final SupportUtils support;
    private final ArmorAllyPolicy allyPolicy;
    private final BooleanSupplier stopped;
    private final NamespacedKey plagueCreeperKey = new NamespacedKey("customenchantments", "plague_creeper");
    private final ConcurrentHashMap<UUID, PlagueRun> plagueRuns = new ConcurrentHashMap<>();

    private static final class PlagueRun {
        private final Player wearer;
        private final PlagueCarrierSettings settings;
        private final List<Creeper> creepers = new CopyOnWriteArrayList<>();
        private final List<ScheduledTask> fuses = new CopyOnWriteArrayList<>();
        private final AtomicBoolean retired = new AtomicBoolean();

        private PlagueRun(final Player wearer, final PlagueCarrierSettings settings) {
            this.wearer = wearer;
            this.settings = settings;
        }
    }

    ArmorPlagueBursts(final Plugin plugin, final SupportUtils support, final ArmorAllyPolicy allyPolicy,
                      final BooleanSupplier stopped) {
        this.plugin = plugin;
        this.support = support;
        this.allyPolicy = allyPolicy;
        this.stopped = stopped;
    }

    /** The creepers are best effort. Capture the poison origin before any spawn callback. */
    void firePlague(final Player wearer, final int level, final PlagueCarrierSettings settings) {
        final Location origin = wearer.getLocation();

        spawnPlagueBurst(wearer, level, settings);
        poisonEnemies(wearer, origin, settings);
    }

    private void spawnPlagueBurst(final Player wearer, final int level, final PlagueCarrierSettings settings) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final PlagueRun run = new PlagueRun(wearer, settings);

        if (this.plagueRuns.putIfAbsent(wearer.getUniqueId(), run) != null) return;

        spawnPlagueCreepers(run, settings.creepers(level));

        // A spawn callback can retire the run before spawn returns; the detached run must
        // never schedule a fuse, and the creepers it did spawn must come back off.
        if (this.plagueRuns.get(wearer.getUniqueId()) != run || run.retired.get() || run.creepers.isEmpty()) {
            retirePlagueRun(run, true);

            return;
        }

        for (final Creeper creeper : run.creepers) scheduleFuse(wearer, run, creeper, settings);
    }

    private void spawnPlagueCreepers(final PlagueRun run, final int count) {
        final Location center = run.wearer.getLocation();
        final var world = center.getWorld();
        final int[][] offsets = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};

        for (final int[] offset : offsets) {
            if (run.creepers.size() >= count || this.stopped.getAsBoolean() || run.retired.get()
                    || this.plagueRuns.get(run.wearer.getUniqueId()) != run) return;

            for (final int dy : new int[]{0, 1, -1, 2}) {
                final Location at = new Location(world, center.getBlockX() + offset[0] + 0.5,
                        center.getBlockY() + dy, center.getBlockZ() + offset[1] + 0.5);

                if (at.getBlockY() < world.getMinHeight() || at.getBlockY() + 1 >= world.getMaxHeight()) continue;
                if (!Bukkit.isOwnedByCurrentRegion(at) || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
                if (!at.getBlock().getType().isAir() || !at.getBlock().getRelative(0, 1, 0).getType().isAir()) continue;

                final Creeper creeper = world.spawn(at, Creeper.class, SpawnReason.CUSTOM, false, this::configurePlagueCreeper);

                if (creeper == null || !creeper.isValid()) continue;

                run.creepers.add(creeper);

                // A spawn callback may have retired the run. Remove its unclaimed creeper.
                if (run.retired.get() || this.plagueRuns.get(run.wearer.getUniqueId()) != run) {
                    run.creepers.remove(creeper);

                    removeSummon(creeper, true);

                    return;
                }

                break;
            }
        }
    }

    private void scheduleFuse(final Player wearer, final PlagueRun run, final Creeper creeper, final PlagueCarrierSettings settings) {
        try {
            // Retire even if the creeper disappears before the fuse fires.
            final ScheduledTask task = creeper.getScheduler().runDelayed(this.plugin, fuse -> {
                if (!PlagueCarrierSettings.mayDetonate(this.stopped.getAsBoolean(), settings == TuningConfig.plagueCarrier(),
                        this.plagueRuns.get(wearer.getUniqueId()) == run, run.retired.get(), creeper.isValid(),
                        Bukkit.isOwnedByCurrentRegion(wearer))) {
                    retirePlagueCreeper(run, creeper, true);

                    return;
                }

                explodePlagueCreeper(wearer, run, creeper, settings);
            }, () -> retirePlagueCreeper(run, creeper, false), settings.fuseTicks());

            if (task == null) {
                // The entity scheduler refused the task; the creeper must not be left standing.
                retirePlagueCreeper(run, creeper, true);

                return;
            }

            run.fuses.add(task);

            // Retirement may have swept the fuses between task creation and this add.
            if (run.retired.get()) {
                task.cancel();
                run.fuses.remove(task);
                retirePlagueCreeper(run, creeper, true);
            }
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;

            retirePlagueCreeper(run, creeper, true);
        }
    }

    /** Visual and enemy damage only; the blast and poison share the same ally rule. */
    private void explodePlagueCreeper(final Player wearer, final PlagueRun run, final Creeper creeper,
                                     final PlagueCarrierSettings settings) {
        try {
            final boolean live = this.plagueRuns.get(wearer.getUniqueId()) == run && !run.retired.get()
                    && Bukkit.isOwnedByCurrentRegion(creeper) && creeper.isValid() && !creeper.isDead();

            if (live) {
                ExplosionHelper.explode(wearer, creeper.getLocation(),
                        List.of(new ExplosionHelper.Blast(settings.explosionRadius(), settings.explosionDamageHp(), 0, 0)),
                        null, 0.0, this.support, target -> !this.allyPolicy.isSupportAlly(wearer, target));
            }
        } finally {
            retirePlagueCreeper(run, creeper, true);
        }
    }

    private void retirePlagueCreeper(final PlagueRun run, final Creeper creeper, final boolean mayRemoveDirectly) {
        if (!run.creepers.remove(creeper)) return;

        removeSummon(creeper, mayRemoveDirectly);

        if (run.creepers.isEmpty()) retirePlagueRun(run, mayRemoveDirectly);
    }

    /** One caller wins retirement, drops the run, cancels the fuses and removes the creepers. */
    private void retirePlagueRun(final PlagueRun run, final boolean mayRemoveDirectly) {
        if (!run.retired.compareAndSet(false, true)) return;

        this.plagueRuns.remove(run.wearer.getUniqueId(), run);

        for (final ScheduledTask fuse : run.fuses) {
            if (fuse != null) fuse.cancel();
        }

        run.fuses.clear();

        for (final Creeper creeper : run.creepers) removeSummon(creeper, mayRemoveDirectly);

        run.creepers.clear();
    }

    private void poisonEnemies(final Player wearer, final Location center, final PlagueCarrierSettings settings) {
        final UUID id = wearer.getUniqueId();

        for (final LivingEntity target : center.getWorld().getNearbyLivingEntities(center, settings.poisonRadius())) {
            if (!Bukkit.isOwnedByCurrentRegion(target)) continue;
            if (id.equals(target.getUniqueId()) || target.isDead() || !target.isValid()) continue;
            if (!settings.withinPoison(target.getLocation().distanceSquared(center))) continue;
            if (this.allyPolicy.isSupportAlly(wearer, target)) continue;
            if (!this.support.isCombatEnabled(target.getLocation())) continue;

            // Fill a gap only: an existing Poison, from any source, is never overwritten.
            if (!PlagueCarrierSettings.mayPoison(target.hasPotionEffect(PotionEffectType.POISON))) continue;

            target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, settings.poisonTicks(), settings.poisonAmplifier()));
        }
    }

    void stopPlague(final UUID id, final boolean mayRemoveDirectly) {
        final PlagueRun run = this.plagueRuns.get(id);

        if (run == null) return;

        retirePlagueRun(run, mayRemoveDirectly);
    }

    void stopAllPlague() {
        this.plagueRuns.keySet().forEach(id -> stopPlague(id, false));
    }

    void reconcileRun(final UUID id) {
        final PlagueRun burst = this.plagueRuns.get(id);

        if (burst != null && burst.settings != TuningConfig.plagueCarrier()) {
            stopPlague(id, true);
            // A competing retirement may have claimed this run but not yet detached it.
            this.plagueRuns.remove(id, burst);
        }
    }

    private void configurePlagueCreeper(final Creeper creeper) {
        creeper.getPersistentDataContainer().set(this.plagueCreeperKey, PersistentDataType.BOOLEAN, true);
        creeper.setAI(false);
        creeper.setAware(false);
        creeper.setTarget(null);
        creeper.setInvulnerable(true);
        creeper.setCollidable(false);
        creeper.setRemoveWhenFarAway(false);
        creeper.setPersistent(false);
        creeper.setLootTable(null);
        creeper.setExplosionRadius(0);
        creeper.setPowered(false);
    }

    private boolean isPlagueCreeper(final Entity entity) {
        return entity instanceof Creeper && Bukkit.isOwnedByCurrentRegion(entity)
                && entity.getPersistentDataContainer().has(this.plagueCreeperKey, PersistentDataType.BOOLEAN);
    }

    void onPlagueTarget(final EntityTargetEvent event) {
        if (event.getTarget() != null && (isPlagueCreeper(event.getEntity()) || isPlagueCreeper(event.getTarget()))) {
            event.setCancelled(true);
        }
    }

    void onPlagueDamage(final EntityDamageEvent event, final Function<EntityDamageEvent, Entity> attacker) {
        if (isPlagueCreeper(event.getEntity()) || isPlagueCreeper(attacker.apply(event))) event.setCancelled(true);
    }

    void onPlagueDeath(final EntityDeathEvent event) {
        if (!isPlagueCreeper(event.getEntity())) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    private static void removeSummon(final Entity summon, final boolean mayRemoveDirectly) {
        // Never read validity from another region, even when retiring a burst.
        if (Bukkit.isOwnedByCurrentRegion(summon)) {
            if (!summon.isValid()) return;

            if (mayRemoveDirectly) {
                summon.remove();

                return;
            }
        }

        EntityUtils.scheduleTerminal(summon, Entity::remove, null);
    }
}
