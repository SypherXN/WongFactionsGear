package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.KillAuraLogic;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import com.bgsoftware.wildstacker.api.events.EntityUnstackEvent;
import com.bgsoftware.wildstacker.api.objects.StackedEntity;
import org.bukkit.Bukkit;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class KillAuraListener implements Listener {

    private static final long RECENT_DAMAGE_WINDOW_MILLIS = KillAuraLogic.RECENT_DAMAGE_WINDOW_MILLIS;

    private final CustomEnchantments plugin;
    private final Methods methods;
    private final EnchantmentBookSettings books;
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<UUID, Long>> recentDamage = new ConcurrentHashMap<>();
    private final Map<EntityUnstackEvent, BountyIncrease> bountyIncreases = new ConcurrentHashMap<>();

    private record BountyHit(UUID player, UUID mob, DamageSource source, long time) {}
    private record BountyIncrease(BountyHit hit, int before, int extras) {}

    public KillAuraListener(CustomEnchantments plugin) {
        this.plugin = plugin;
        this.methods = plugin.getStarter().getMethods();
        this.books = plugin.getStarter().getEnchantmentBookSettings();
        // The sweep expires records without accessing entities on another region.
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            pruneRecentDamage();
            BountyKillAuraRequests.REQUESTS.prune(System.currentTimeMillis());
        }, 100L, 100L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUnstack(EntityUnstackEvent event) {
        if (event.isAsynchronous()) return;
        if (!(event.getUnstackSource() instanceof Player player)) return;
        if (!Bukkit.isOwnedByCurrentRegion(player)) return;

        final BountyHit hit = findBountyHit(event, player);
        if (hit != null) this.bountyIncreases.put(event, new BountyIncrease(hit, 0, 0));

        final ItemStack item = this.methods.getItemInHand(player);
        final Map<CEnchantment, Integer> enchantments = this.books.getEnchantments(player, item);
        final CEnchantment key = CEnchantments.KILL_AURA.getEnchantment();
        if (key == null) return;

        final int level = enchantments.getOrDefault(key, 0);
        if (level <= 0) return;

        final StackedEntity stack = event.getEntity();
        // WildStacker cannot tell a kill unstack from an interaction/command one, so require a recent hit.
        if (stack == null || !recentlyDamaged(player, stack)) return;

        final int stackAmount;
        try {
            stackAmount = stack.getStackAmount();
        } catch (RuntimeException exception) {
            this.plugin.getLogger().log(Level.FINE, "Kill Aura could not read the WildStacker stack size", exception);
            return;
        }

        final int extra = KillAuraLogic.extraKills(level, TuningConfig.classic().killAura().extraKillsPerLevel(), stackAmount, event.getAmount());
        if (extra <= 0) return;

        // Roll last so a proc is never spent on a stack with nothing left to take.
        if (!EnchantUtils.isEventActive(CEnchantments.KILL_AURA, player, item, enchantments)) return;

        final int before = event.getAmount();
        event.setAmount(event.getAmount() + extra);
        if (hit != null) this.bountyIncreases.put(event, new BountyIncrease(hit, before, extra));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUnstackResolved(EntityUnstackEvent event) {
        final BountyIncrease increase = this.bountyIncreases.remove(event);
        if (event.isAsynchronous() || !(event.getUnstackSource() instanceof Player player)
                || !Bukkit.isOwnedByCurrentRegion(player)) return;

        final BountyHit hit = increase == null ? findBountyHit(event, player) : increase.hit();
        if (hit == null) return;
        BountyKillAuraRequests.REQUESTS.record(hit.player(), hit.mob(), hit.source(), hit.time(), event.isCancelled(),
                increase == null ? 0 : increase.before(), increase == null ? 0 : increase.extras(), event.getAmount());
    }

    private BountyHit findBountyHit(EntityUnstackEvent event, Player player) {
        final UUID playerId = player.getUniqueId();
        final Map<UUID, Long> victims = this.recentDamage.get(playerId);
        if (victims == null) return null;

        try {
            final StackedEntity stack = event.getEntity();
            final LivingEntity mob = stack == null ? null : stack.getLivingEntity();
            if (mob == null || mob instanceof Player || !Bukkit.isOwnedByCurrentRegion(mob)) return null;

            final UUID mobId = mob.getUniqueId();
            final Long hitTime = victims.get(mobId);
            if (hitTime == null || !isRecent(hitTime, System.currentTimeMillis(), RECENT_DAMAGE_WINDOW_MILLIS)) return null;

            final EntityDamageEvent damage = mob.getLastDamageCause();
            if (damage == null || damage.isCancelled() || !damage.getEntity().getUniqueId().equals(mobId)) return null;
            final DamageSource source = damage.getDamageSource();
            if (!(source.getCausingEntity() instanceof Player attacker) || !attacker.getUniqueId().equals(playerId)) return null;

            // WildStacker 2026.3 passes the same source object to the synthetic death. Keep only
            // the Kill Aura request, not a claim that the extras were actually removed.
            return new BountyHit(playerId, mobId, source, hitTime);
        } catch (RuntimeException | LinkageError failure) {
            return null; // Optional attribution; never affect WildStacker's unstack.
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity entity)) return;
        // Only stacked mobs can unstack for Kill Aura/Bounty attribution; player hits never matter.
        if (entity instanceof Player) return;
        if (event.isAsynchronous()) return;
        if (!Bukkit.isOwnedByCurrentRegion(entity)) return;

        final Player attacker;
        if (event.getDamager() instanceof Player player) {
            attacker = player;
        } else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            attacker = shooter;
        } else {
            return;
        }

        final long now = System.currentTimeMillis();
        final UUID victim = entity.getUniqueId();
        this.recentDamage.compute(attacker.getUniqueId(), (id, victims) -> {
            if (victims == null) victims = new ConcurrentHashMap<>();
            victims.merge(victim, now, Math::max);
            return victims;
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.recentDamage.remove(event.getPlayer().getUniqueId());
        BountyKillAuraRequests.REQUESTS.forget(event.getPlayer().getUniqueId());
    }

    private void pruneRecentDamage() {
        this.recentDamage.forEach((attacker, ignored) -> this.recentDamage.computeIfPresent(attacker, (id, victims) -> {
            final long now = System.currentTimeMillis();
            victims.values().removeIf(recordedAt -> !isRecent(recordedAt, now, RECENT_DAMAGE_WINDOW_MILLIS));
            return victims.isEmpty() ? null : victims;
        }));
    }

    private boolean recentlyDamaged(Player player, StackedEntity stack) {
        final ConcurrentHashMap<UUID, Long> victims = this.recentDamage.get(player.getUniqueId());
        if (victims == null) return false;

        final long now = System.currentTimeMillis();
        // WildStacker caches the original Bukkit UUID on the stack. Accept the current representative's UUID
        // as well: after a restack either one may be the entity hit, and they still identify this same stack.
        try {
            if (recentlyDamaged(victims, stack.getUniqueId(), now)) return true;
        } catch (RuntimeException | LinkageError exception) {
            this.plugin.getLogger().log(Level.FINE, "Kill Aura could not read the WildStacker stack UUID", exception);
        }

        try {
            final LivingEntity living = stack.getLivingEntity();
            return living != null && recentlyDamaged(victims, living.getUniqueId(), now);
        } catch (RuntimeException exception) {
            this.plugin.getLogger().log(Level.FINE, "Kill Aura could not read the WildStacker living entity", exception);
            return false;
        }
    }

    private static boolean recentlyDamaged(Map<UUID, Long> victims, UUID victim, long now) {
        final Long recordedAt = victim == null ? null : victims.get(victim);
        return recordedAt != null && isRecent(recordedAt, now, RECENT_DAMAGE_WINDOW_MILLIS);
    }

    public static boolean isRecent(long recordedAt, long now, long windowMillis) {
        return KillAuraLogic.isRecent(recordedAt, now, windowMillis);
    }
}
