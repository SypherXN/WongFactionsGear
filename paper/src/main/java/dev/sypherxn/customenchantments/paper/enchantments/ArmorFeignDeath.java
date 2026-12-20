package dev.sypherxn.customenchantments.paper.enchantments;

import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.FeignDeathSettings;
import dev.sypherxn.customenchantments.paper.api.utils.FeignVisibility;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;

final class ArmorFeignDeath {

    private final Plugin plugin;
    private final FusionPaper fusion;
    private final ArmorPieces armorPieces;
    private final BiConsumer<Entity, Runnable> runOnOwner;
    private final LongPredicate staleProc;
    private final BooleanSupplier stopped;

    private final ConcurrentHashMap<UUID, FeignRun> feignRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, FeignView> feignViews = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> feignCooldowns = new ConcurrentHashMap<>();

    // Hit counts belong to the wearer's region. Settings identity stamps each run.
    private static final class FeignRun {
        private final Player wearer;
        private final FeignDeathSettings settings;
        private final int level;
        private volatile ScheduledTask task;
        private int hits;

        private FeignRun(final Player wearer, final int level, final FeignDeathSettings settings) {
            this.wearer = wearer;
            this.level = level;
            this.settings = settings;
        }
    }

    // A rejoin has a new session even if the UUID is the same.
    private record FeignView(Player player, FeignVisibility visibility) {}

    // Paper scopes hide/show to this plugin, the viewer, and the target. No entity state changes.
    private final FeignVisibility.Visibility bukkitVisibility = new FeignVisibility.Visibility() {
        @Override
        public void hide(final Player viewer, final Player target) {
            viewer.hideEntity(ArmorFeignDeath.this.plugin, target);
        }

        @Override
        public void show(final Player viewer, final Player target) {
            viewer.showEntity(ArmorFeignDeath.this.plugin, target);
        }
    };

    ArmorFeignDeath(final Plugin plugin, final FusionPaper fusion, final ArmorPieces armorPieces,
                    final BiConsumer<Entity, Runnable> runOnOwner, final LongPredicate staleProc,
                    final BooleanSupplier stopped) {
        this.plugin = plugin;
        this.fusion = fusion;
        this.armorPieces = armorPieces;
        this.runOnOwner = runOnOwner;
        this.staleProc = staleProc;
        this.stopped = stopped;
    }

    boolean tryFeignDeath(final EntityDamageEvent event, final Player wearer, final long epoch) {
        final UUID id = wearer.getUniqueId();

        if (this.feignRuns.containsKey(id)) return false;

        final FeignDeathSettings settings = TuningConfig.feignDeath();
        final long now = System.nanoTime();

        // Eligibility without spending: on cooldown, nothing rolls and no use event fires.
        if (!settings.ready(this.feignCooldowns, id, now)) return false;
        if (!hasFeignDeathPayload(wearer)) return false;

        final double finalDamage = HitAccumulator.finalDamage(event);
        final ItemStack[] armor = wearer.getEquipment().getArmorContents();

        if (!settings.triggers(wearer.getHealth() - finalDamage, wearer.getMaxHealth())) {
            return !EnchantUtils.denied(wearer, CEnchantments.FEIGN_DEATH)
                    && this.armorPieces.wornHighest(wearer, CEnchantments.FEIGN_DEATH, armor) > 0;
        }
        if (!(finalDamage > 0.0)) return false;

        // One attempt over the whole worn set: one roll and exactly one cancellable use event
        // for the selected piece, instead of one event per worn piece.
        final int level = this.armorPieces.combinedPieceAttempt(wearer, CEnchantments.FEIGN_DEATH, armor);

        if (level < 1 || event.isCancelled()) return false;
        if (this.staleProc.test(epoch) || this.feignRuns.containsKey(id)) return false;
        if (!settings.claim(this.feignCooldowns, id, now)) return false;

        // Negate the hit entirely; no healing or teleport.
        event.setCancelled(true);
        event.setDamage(0.0);

        startFeign(wearer, id, level, settings);

        return false;
    }

    private static boolean hasFeignDeathPayload(final Player player) {
        final var inventory = player.getInventory();

        return ArmorPieces.hasEnchantData(inventory.getHelmet()) || ArmorPieces.hasEnchantData(inventory.getChestplate())
                || ArmorPieces.hasEnchantData(inventory.getLeggings()) || ArmorPieces.hasEnchantData(inventory.getBoots());
    }

    private void startFeign(final Player wearer, final UUID id, final int level, final FeignDeathSettings settings) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final FeignRun run = new FeignRun(wearer, level, settings);

        if (this.feignRuns.putIfAbsent(id, run) != null) return;

        // The expiry is established before the fan-out: a viewer's visibility call that throws
        // must still leave a run that reaches its timer and reveals everyone.
        try {
            run.task = wearer.getScheduler().runDelayed(this.plugin, task -> endFeign(id, run), null, settings.durationTicks());
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
        } finally {
            // A refused task (or a rethrown failure) must never leave a run with no expiry.
            if (run.task == null) endFeign(id, run);
        }

        if (run.task == null) return;

        try {
            hideFromOthers(wearer);
        } catch (final RuntimeException failure) {
            // The timer still ends the vanish and releases every hide that was recorded.
            this.fusion.log(Level.WARNING, "Feign Death could not hide %s from every viewer: %s", wearer.getName(), failure.getMessage());
        }
    }

    void onFeignHit(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getFinalDamage() > 0.0)) return;

        final Entity damager = event.getDamager();
        final Entity causing = event.getDamageSource().getCausingEntity();
        final boolean directPlayer = damager instanceof Player;
        final boolean shotByPlayer = damager instanceof Projectile && causing instanceof Player;

        // A landed arrow or trident counts as its shooter's hit; a projectile with no player
        // shooter (a dispenser, a skeleton) does not.
        if (!FeignDeathSettings.countsAsOutgoingHit(event.getEntity() instanceof Player, directPlayer, shotByPlayer)) return;

        final Player attacker = directPlayer ? (Player) damager : (Player) causing;
        final FeignRun run = this.feignRuns.get(attacker.getUniqueId());

        if (run == null) return;

        // This event fires on the victim's region, but the counter belongs to the wearer.
        this.runOnOwner.accept(run.wearer, () -> {
            if (this.feignRuns.get(attacker.getUniqueId()) != run) return;

            if (FeignDeathSettings.endsAfter(run.level, ++run.hits)) endFeign(attacker.getUniqueId(), run);
        });
    }

    private void endFeign(final UUID id, final FeignRun run) {
        // Remove first: every queued callback then reads "not active" and settles to shown.
        if (!this.feignRuns.remove(id, run)) return;

        if (run.task != null) run.task.cancel();

        revealToAll(run.wearer);
    }

    private void hideFromOthers(final Player wearer) {
        for (final Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.getUniqueId().equals(wearer.getUniqueId())) continue;

            reconcileViewer(wearer, viewer);
        }
    }

    private void revealToAll(final Player target) {
        for (final Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.getUniqueId().equals(target.getUniqueId())) continue;

            reconcileViewer(target, viewer);
        }
    }

    /**
     * Settles one viewer session towards the state it should be in for one target.
     * The record, desired state and visibility call all run on the viewer's owner.
     */
    private void reconcileViewer(final Player target, final Player viewer) {
        if (viewer == target || !viewer.isConnected()) return;

        this.runOnOwner.accept(viewer, () -> {
            // Bind to this captured session: never resolve a fresh Player object here.
            if (!viewer.isConnected()) return;

            final FeignView view = viewOf(viewer);

            // A late callback must never recreate the discarded session.
            if (view == null) return;

            // Re-read desired state at execution time and again after a hide to settle races.
            view.visibility.reconcile(viewer, target,
                    () -> FeignDeathSettings.active(this.feignRuns, target.getUniqueId()), target.isConnected());
        });
    }

    private FeignView viewOf(final Player viewer) {
        final FeignView existing = this.feignViews.get(viewer.getUniqueId());

        return existing != null && existing.player == viewer ? existing : null;
    }

    void seedViewer(final Player player) {
        this.feignViews.putIfAbsent(player.getUniqueId(), new FeignView(player, new FeignVisibility(this.bukkitVisibility)));
    }

    void joinViewer(final Player player) {
        this.feignViews.put(player.getUniqueId(), new FeignView(player, new FeignVisibility(this.bukkitVisibility)));
    }

    void discardViewer(final Player player, final UUID id) {
        this.feignViews.computeIfPresent(id, (key, view) -> view.player == player ? null : view);
    }

    void hideActiveVanishFrom(final Player viewer) {
        for (final FeignRun run : this.feignRuns.values()) {
            if (run.wearer.getUniqueId().equals(viewer.getUniqueId())) continue;

            reconcileViewer(run.wearer, viewer);
        }
    }

    void reconcileRun(final UUID id) {
        final FeignRun feign = this.feignRuns.get(id);

        if (feign != null && feign.settings != TuningConfig.feignDeath()) endFeign(id, feign);
    }

    void endRun(final UUID id) {
        final FeignRun feign = this.feignRuns.get(id);

        if (feign != null) endFeign(id, feign);
    }

    void endAllRuns() {
        this.feignRuns.forEach(this::endFeign);
    }

    void releaseViewers() {
        for (final FeignView view : this.feignViews.values()) releaseAll(view);

        this.feignViews.clear();
    }

    /**
     * Release on the captured viewer's region. The injected owner hop can still queue
     * terminal work during disable, and the task uses the view even after the map is cleared.
     */
    private void releaseAll(final FeignView view) {
        final Player viewer = view.player;

        this.runOnOwner.accept(viewer, () -> {
            for (final Player target : view.visibility.targets()) {
                view.visibility.release(viewer, target, target.isConnected());
            }
        });
    }

    void clearCooldowns() {
        this.feignCooldowns.clear();
    }
}
