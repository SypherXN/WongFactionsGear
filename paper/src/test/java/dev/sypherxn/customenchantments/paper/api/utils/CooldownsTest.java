package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CooldownsTest {

    @Test
    void readyUsesInclusiveElapsedBoundary() {
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID key = UUID.randomUUID();

        assertTrue(Cooldowns.ready(cooldowns, key, 1_000L, 500L));
        cooldowns.put(key, 1_000L);

        assertFalse(Cooldowns.ready(cooldowns, key, 1_000L, 500L));
        assertFalse(Cooldowns.ready(cooldowns, key, 1_499L, 500L));
        assertTrue(Cooldowns.ready(cooldowns, key, 1_500L, 500L));
        assertTrue(Cooldowns.ready(cooldowns, key, 2_000L, 500L));
    }

    @Test
    void readyHandlesZeroWindowAndNegativeTimestamps() {
        assertTrue(Cooldowns.ready((Long) null, -100L, 0L));
        assertTrue(Cooldowns.ready(-100L, -100L, 0L));
        assertFalse(Cooldowns.ready(-100L, -51L, 50L));
        assertTrue(Cooldowns.ready(-100L, -50L, 50L));
    }

    @Test
    void tryClaimReportsActualClaimAcrossBoundaryAndZeroWindow() {
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID key = UUID.randomUUID();
        final UUID other = UUID.randomUUID();

        assertTrue(Cooldowns.tryClaim(cooldowns, key, 1_000L, 500L));
        assertEquals(1_000L, cooldowns.get(key));

        assertFalse(Cooldowns.tryClaim(cooldowns, key, 1_499L, 500L));
        assertEquals(1_000L, cooldowns.get(key));

        assertTrue(Cooldowns.tryClaim(cooldowns, other, 1_000L, 500L));

        assertTrue(Cooldowns.tryClaim(cooldowns, key, 1_500L, 500L));
        assertEquals(1_500L, cooldowns.get(key));
        assertFalse(Cooldowns.tryClaim(cooldowns, key, 1_500L, 500L));

        final UUID zeroKey = UUID.randomUUID();
        assertTrue(Cooldowns.tryClaim(cooldowns, zeroKey, 5_000L, 0L));
        assertTrue(Cooldowns.tryClaim(cooldowns, zeroKey, 5_000L, 0L));
        assertEquals(5_000L, cooldowns.get(zeroKey));
    }

    @Test
    void tryClaimAllowsExactlyOneWinnerUnderContention() throws Exception {
        final int threads = 8;
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID key = UUID.randomUUID();
        final CountDownLatch ready = new CountDownLatch(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger winners = new AtomicInteger();

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            final Future<?>[] futures = new Future<?>[threads];

            for (int i = 0; i < threads; i++) {
                futures[i] = executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    if (Cooldowns.tryClaim(cooldowns, key, 10_000L, 1_000L)) {
                        winners.incrementAndGet();
                    }
                    return null;
                });
            }

            ready.await();
            start.countDown();

            for (final Future<?> future : futures) {
                future.get();
            }
        }

        assertEquals(1, winners.get());
        assertEquals(10_000L, cooldowns.get(key));
    }

    @Test
    void nowMillisIsMonotonic() {
        final long first = Cooldowns.nowMillis();
        final long second = Cooldowns.nowMillis();

        assertTrue(second >= first);
    }

    @Test
    void spiritLinkClaimPrunesExpiredEntries() {
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID expired = UUID.randomUUID();
        final UUID active = UUID.randomUUID();
        final UUID claimer = UUID.randomUUID();
        final long window = SpiritLinkSettings.DEFAULTS.cooldownNanos();

        cooldowns.put(expired, 0L);
        cooldowns.put(active, 1L);

        assertTrue(SpiritLinkSettings.DEFAULTS.claim(cooldowns, claimer, window));
        assertFalse(cooldowns.containsKey(expired));
        assertTrue(cooldowns.containsKey(active));
        assertEquals(window, cooldowns.get(claimer));
    }
}
