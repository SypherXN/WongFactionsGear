package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.EnchantedArrow;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public class BowUtils {

    // Plan S06: a shot snapshot lives 60 s at most and a shooter may hold 64.
    private static final long ARROW_TTL_MILLIS = 60_000L;

    private static final int MAX_ARROWS_PER_SHOOTER = 64;

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final SupportUtils support = this.platform.getSupport();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // Sticky Shot. Region threads place and retract webs, so the set is concurrent.
    private final Set<Block> webBlocks = ConcurrentHashMap.newKeySet();

    // S06: per-shot records are read-mostly and written once at shoot time, so
    // they are keyed by projectile UUID instead of a list that has to be scanned
    // and can be left behind when the arrow never reports a hit.
    private final Map<UUID, TrackedArrow> enchantedArrows = new ConcurrentHashMap<>();
    private final Map<UUID, ConcurrentHashMap<UUID, TrackedArrow>> shooterArrows = new ConcurrentHashMap<>();

    private final AtomicLong lastArrowSweep = new AtomicLong(Long.MIN_VALUE);

    /**
     * A snapshot plus the two facts the sweep and the S06 cap need. The arrow
     * itself cannot carry the timestamp: {@link EnchantedArrow} is a public
     * record this class does not own.
     */
    record TrackedArrow(EnchantedArrow arrow, UUID shooter, long expiresAtMillis) {

        boolean expired(final long nowMillis) {
            return nowMillis >= this.expiresAtMillis;
        }
    }

    public void addArrow(AbstractArrow arrow, ItemStack bow, Map<CEnchantment, Integer> enchantments) {
        if (arrow == null) return;

        final long now = nowMillis();

        sweep(now);

        final UUID shooter = shooterId(arrow);

        // Snapshot owns its references: the caller's live bow and enchant map may change later.
        final ItemStack snapshotBow = bow == null ? null : bow.clone();
        final Map<CEnchantment, Integer> snapshotEnchantments = enchantments == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(enchantments));
        final TrackedArrow tracked = new TrackedArrow(new EnchantedArrow(arrow, snapshotBow, snapshotEnchantments),
                shooter, now + ARROW_TTL_MILLIS);

        registerArrow(this.enchantedArrows, this.shooterArrows, arrow.getUniqueId(), tracked, now);
    }

    /**
     * Evicts/prunes and inserts under one per-shooter compute, so a concurrent retirement
     * cannot make the cap see a stale live count or detach the new bucket.
     */
    static void registerArrow(final Map<UUID, TrackedArrow> arrows,
                              final Map<UUID, ConcurrentHashMap<UUID, TrackedArrow>> shooterArrows,
                              final UUID projectileId, final TrackedArrow tracked, final long now) {
        final UUID shooter = tracked.shooter();

        if (shooter == null) {
            arrows.put(projectileId, tracked);

            return;
        }

        shooterArrows.compute(shooter, (id, bucket) -> {
            if (bucket == null) bucket = new ConcurrentHashMap<>();

            UUID oldest = null;
            long oldestExpiry = Long.MAX_VALUE;
            int live = 0;

            // ponytail: O(n) over this shooter's snapshots per shot; bounded by 64 per shooter.
            for (final Map.Entry<UUID, TrackedArrow> entry : bucket.entrySet()) {
                final TrackedArrow existing = entry.getValue();

                if (existing.expired(now)) {
                    if (bucket.remove(entry.getKey(), existing)) arrows.remove(entry.getKey(), existing);

                    continue;
                }

                live++;

                if (existing.expiresAtMillis() < oldestExpiry) {
                    oldestExpiry = existing.expiresAtMillis();
                    oldest = entry.getKey();
                }
            }

            if (live >= MAX_ARROWS_PER_SHOOTER && oldest != null) {
                final TrackedArrow removed = bucket.remove(oldest);

                if (removed != null) arrows.remove(oldest, removed);
            }

            bucket.put(projectileId, tracked);
            arrows.put(projectileId, tracked);

            return bucket;
        });
    }

    public void removeArrow(EnchantedArrow enchantedArrow) {
        if (enchantedArrow == null || enchantedArrow.arrow() == null) return;

        removeTracked(enchantedArrow.arrow().getUniqueId(), this.enchantedArrows.get(enchantedArrow.arrow().getUniqueId()));
    }

    /**
     * Drops the snapshot of a projectile that leaves the world without a hit:
     * despawn, void, chunk unload or shooter quit. Without this the only removal
     * would be a {@code ProjectileHitEvent} that never comes.
     */
    public void removeArrow(UUID projectileId) {
        if (projectileId == null) return;

        removeTracked(projectileId, this.enchantedArrows.get(projectileId));
    }

    public boolean isBowEnchantActive(CEnchantments customEnchant, EnchantedArrow enchantedArrow) {
        return customEnchant.isActivated() &&
                enchantedArrow.hasEnchantment(customEnchant) &&
                customEnchant.chanceSuccessful(enchantedArrow.getLevel(customEnchant));
    }

    public boolean allowsCombat(Entity entity) {
        return this.support.isCombatEnabled(entity.getLocation());
    }

    public EnchantedArrow getEnchantedArrow(AbstractArrow arrow) {
        if (arrow == null) return null;

        final UUID projectileId = arrow.getUniqueId();
        final TrackedArrow tracked = this.enchantedArrows.get(projectileId);

        if (tracked == null) return null;

        // A missed record must never be handed out even if no sweep has run yet.
        if (tracked.expired(nowMillis())) {
            removeTracked(projectileId, tracked);

            return null;
        }

        return tracked.arrow();
    }

    private void removeTracked(final UUID projectileId, final TrackedArrow tracked) {
        removeTracked(this.enchantedArrows, this.shooterArrows, projectileId, tracked);
    }

    static void removeTracked(final Map<UUID, TrackedArrow> arrows,
                              final Map<UUID, ConcurrentHashMap<UUID, TrackedArrow>> shooterArrows,
                              final UUID projectileId, final TrackedArrow tracked) {
        if (projectileId == null || tracked == null) return;

        final UUID shooter = tracked.shooter();

        if (shooter == null) {
            arrows.remove(projectileId, tracked);

            return;
        }

        // Update the bucket and global map under the same per-shooter lock as registerArrow.
        shooterArrows.compute(shooter, (id, bucket) -> {
            if (bucket != null) bucket.remove(projectileId, tracked);

            arrows.remove(projectileId, tracked);

            return bucket == null || bucket.isEmpty() ? null : bucket;
        });
    }

    /**
     * Removes expired records, at most once per second so a lookup never turns
     * into a scan.
     */
    private void sweep(final long now) {
        final long previous = this.lastArrowSweep.get();

        if (previous != Long.MIN_VALUE && now - previous < 1_000L) return;
        if (!this.lastArrowSweep.compareAndSet(previous, now)) return;

        for (final Map.Entry<UUID, TrackedArrow> entry : this.enchantedArrows.entrySet()) {
            final TrackedArrow tracked = entry.getValue();

            if (tracked.expired(now)) removeTracked(entry.getKey(), tracked);
        }
    }

    private static UUID shooterId(final AbstractArrow arrow) {
        return arrow.getShooter() instanceof Entity shooter ? shooter.getUniqueId() : null;
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    // Multi Arrow Start!

    public AbstractArrow spawnArrows(LivingEntity shooter, AbstractArrow projectile, ItemStack bow) {
        Arrow spawnedArrow = shooter.getWorld().spawn(projectile.getLocation(), Arrow.class);

        // A spawned arrow has no weapon of its own, so every bow enchant that
        // reads getWeapon() would skip it. The shot came from this bow.
        spawnedArrow.setWeapon(bow);

        spawnedArrow.setShooter(shooter);

        final float spread = TuningConfig.fork().multiArrow().spread();
        Vector vector = new Vector(randomSpread(spread), 0, randomSpread(spread));

        spawnedArrow.setVelocity(projectile.getVelocity().add(vector));

        if (projectile.isCritical()) spawnedArrow.setCritical(true);

        if (projectile.getFireTicks() > 0) spawnedArrow.setFireTicks(projectile.getFireTicks());

        spawnedArrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);

        addArrow(spawnedArrow, bow, shooter instanceof Player holder
                ? this.enchantmentBookSettings.getEnchantments(holder, bow)
                : this.enchantmentBookSettings.getEnchantments(bow));

        return spawnedArrow;
    }

    private float randomSpread(float spread) {
        return -spread + (float) (Math.random() * (spread * 2));
    }
    // Multi Arrow End!

    // Sticky Shot Start!
    public Set<Block> getWebBlocks() {
        return this.webBlocks;
    }

    /** The impact handler supplies proc admission; do not roll without room for a web. */
    @ApiStatus.Internal
    public void spawnWebs(final Entity hitEntity, final AbstractArrow arrow, final int durationTicks, final BooleanSupplier accept) {
        if (!Bukkit.isOwnedByCurrentRegion(arrow)
                || (hitEntity != null && !Bukkit.isOwnedByCurrentRegion(hitEntity))) return;

        final List<Block> blocks;
        if (hitEntity == null) {
            final Block block = arrow.getLocation().getBlock();
            if (block.getType() != Material.AIR) return;
            blocks = List.of(block);
        } else {
            blocks = getCube(hitEntity.getLocation());
        }

        if (blocks.isEmpty() || !accept.getAsBoolean()) return;

        boolean placed = false;
        for (final Block block : blocks) {
            if (block.getType() != Material.AIR) continue; // The use event may have filled the spot.
            block.setType(Material.COBWEB);
            this.webBlocks.add(block);
            placed = true;

            new FoliaScheduler(this.plugin, block.getLocation()) {
                @Override
                public void run() {
                    if (block.getType() == Material.COBWEB) block.setType(Material.AIR);
                    webBlocks.remove(block);
                }
            }.runDelayed(durationTicks);
        }

        if (!placed) return;

        // Finish the native impact and let all damage listeners see the arrow and its shot data.
        try {
            arrow.getScheduler().run(this.plugin, task -> {
                if (arrow.isValid()) arrow.remove();
            }, null);
        } catch (final IllegalPluginAccessException ignored) {
            // The plugin or scheduler is shutting down.
        }
    }

    // Sticky Shot End!

    private List<Block> getCube(Location start) {
        List<Block> newBlocks = new ArrayList<>();

        for (double x = start.getX() - 1; x <= start.getX() + 1; x++) {
            for (double z = start.getZ() - 1; z <= start.getZ() + 1; z++) {
                Location loc = new Location(start.getWorld(), x, start.getY(), z);
                if (!Bukkit.isOwnedByCurrentRegion(loc)) continue;
                final Block block = loc.getBlock();
                if (block.getType() == Material.AIR) newBlocks.add(block);
            }
        }

        return newBlocks;
    }
}
