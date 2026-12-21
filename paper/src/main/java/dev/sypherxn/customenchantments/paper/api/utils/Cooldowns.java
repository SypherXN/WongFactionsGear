package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.Map;

/**
 * Pure, stateless cooldown helpers over caller-owned timestamp maps.
 * Caller supplies consistent time units (milliseconds or nanoseconds) and
 * owns map lifetime, pruning, and rollback. No Bukkit types.
 */
public final class Cooldowns {

    private Cooldowns() {}

    /** Monotonic current time in milliseconds (immune to wall-clock jumps). */
    public static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    /** Whether a last-claim timestamp has never been recorded or {@code window} has elapsed. */
    public static boolean ready(final Long last, final long now, final long window) {
        return last == null || now - last >= window;
    }

    /** Whether {@code key} in {@code cooldowns} is absent or its {@code window} has elapsed. */
    public static <K> boolean ready(final Map<K, Long> cooldowns, final K key, final long now, final long window) {
        return ready(cooldowns.get(key), now, window);
    }

    /**
     * Records {@code now} for {@code key} if absent or its {@code window} has elapsed.
     * Concurrent callers must supply a map with atomic {@link Map#compute} updates.
     * Returns true only when this call claimed the window, even if timestamps match.
     */
    public static <K> boolean tryClaim(final Map<K, Long> cooldowns, final K key, final long now, final long window) {
        final boolean[] claimed = {false};

        cooldowns.compute(key, (id, last) -> {
            claimed[0] = ready(last, now, window);
            if (!claimed[0]) return last;

            return now;
        });

        return claimed[0];
    }
}
