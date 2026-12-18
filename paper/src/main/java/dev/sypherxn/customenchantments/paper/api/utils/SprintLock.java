package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerToggleSprintEvent;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one plugin-scoped sprint lock shared by Tether and Trap. Each owner
 * stops the victim sprinting at the hit; this listener cancels only new sprint
 * starts during the remaining window. A longer lock already running is kept
 * atomically, and expired entries are removed without dropping a lock that was
 * extended concurrently.
 */
public final class SprintLock implements Listener {

    private final ConcurrentHashMap<UUID, Long> lockedUntil = new ConcurrentHashMap<>();

    /** Locks the player until {@code untilMillis}, keeping a longer existing lock. */
    public void lockUntil(final UUID player, final long untilMillis) {
        this.lockedUntil.merge(player, untilMillis, Math::max);
    }

    /** Whether the player is locked at {@code nowMillis}; an expired entry is removed. */
    public boolean isLocked(final UUID player, final long nowMillis) {
        return this.lockedUntil.computeIfPresent(player, (id, until) -> nowMillis < until ? until : null) != null;
    }

    /** Removes only entries that have already expired, leaving locks extended concurrently intact. */
    public void prune(final long nowMillis) {
        this.lockedUntil.forEach((id, until) -> {
            if (nowMillis >= until) this.lockedUntil.remove(id, until);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSprintToggle(final PlayerToggleSprintEvent event) {
        if (!event.isSprinting()) return;
        if (isLocked(event.getPlayer().getUniqueId(), nowMillis())) event.setCancelled(true);
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }
}
