package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiFunction;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Behavioural checks for BowUtils' per-shooter arrow index: cap, cleanup and race safety. */
class ShooterArrowIndexTest {

    private final Map<UUID, BowUtils.TrackedArrow> arrows = new ConcurrentHashMap<>();
    private final Map<UUID, ConcurrentHashMap<UUID, BowUtils.TrackedArrow>> shooterArrows = new ConcurrentHashMap<>();
    private final UUID shooter = UUID.randomUUID();

    @Test
    void capEvictsOnlyTheOldestArrowOfThatShooterFromBothMaps() {
        final long now = 10_000L;
        final UUID oldest = UUID.randomUUID();

        for (int i = 0; i < 64; i++) {
            final UUID id = i == 0 ? oldest : UUID.randomUUID();
            register(id, new BowUtils.TrackedArrow(null, shooter, now + 100L + i), now);
        }

        assertEquals(64, arrows.size());
        assertEquals(64, shooterArrows.get(shooter).size());

        final UUID newest = UUID.randomUUID();
        register(newest, new BowUtils.TrackedArrow(null, shooter, now + 5_000L), now);

        assertFalse(arrows.containsKey(oldest), "oldest arrow evicted from the projectile map");
        assertFalse(shooterArrows.get(shooter).containsKey(oldest), "oldest arrow evicted from the shooter bucket");
        assertEquals(64, arrows.size());
        assertEquals(64, shooterArrows.get(shooter).size());
        assertTrue(arrows.containsKey(newest));
        assertTrue(shooterArrows.get(shooter).containsKey(newest));
    }

    @Test
    void expiredEntriesAndEmptyBucketsAreCleanedUp() {
        final long now = 10_000L;
        final UUID expired = UUID.randomUUID();
        final UUID live = UUID.randomUUID();
        final BowUtils.TrackedArrow expiredArrow = new BowUtils.TrackedArrow(null, shooter, now - 1L);
        final BowUtils.TrackedArrow liveArrow = new BowUtils.TrackedArrow(null, shooter, now + 1_000L);

        register(expired, expiredArrow, now);
        register(live, liveArrow, now);

        assertFalse(arrows.containsKey(expired));
        assertFalse(shooterArrows.get(shooter).containsKey(expired));
        assertTrue(shooterArrows.get(shooter).containsKey(live));

        BowUtils.removeTracked(arrows, shooterArrows, live, liveArrow);

        assertTrue(arrows.isEmpty());
        assertFalse(shooterArrows.containsKey(shooter), "an emptied shooter bucket is removed");
    }

    @Test
    void concurrentRetirementOfTheLastArrowCannotDetachANewInsertion() throws Exception {
        final long now = 10_000L;
        final ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            for (int round = 0; round < 200; round++) {
                final UUID oldId = UUID.randomUUID();
                final UUID newId = UUID.randomUUID();
                final BowUtils.TrackedArrow oldArrow = new BowUtils.TrackedArrow(null, shooter, now + 1_000L);
                final BowUtils.TrackedArrow newArrow = new BowUtils.TrackedArrow(null, shooter, now + 2_000L);

                register(oldId, oldArrow, now);

                final CountDownLatch start = new CountDownLatch(1);
                final Future<?> retire = pool.submit(() -> {
                    start.await();
                    BowUtils.removeTracked(arrows, shooterArrows, oldId, oldArrow);

                    return null;
                });
                final Future<?> insert = pool.submit(() -> {
                    start.await();
                    BowUtils.registerArrow(arrows, shooterArrows, newId, newArrow, now);

                    return null;
                });

                start.countDown();
                retire.get();
                insert.get();

                assertEquals(newArrow, arrows.get(newId), "new arrow stays globally tracked");
                final ConcurrentHashMap<UUID, BowUtils.TrackedArrow> bucket = shooterArrows.get(shooter);
                assertNotNull(bucket, "the shooter bucket must not be detached");
                assertEquals(newArrow, bucket.get(newId), "new arrow stays counted toward the cap");

                BowUtils.removeTracked(arrows, shooterArrows, newId, newArrow);
                assertTrue(arrows.isEmpty());
                assertFalse(shooterArrows.containsKey(shooter));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void capOverlappingRetirementOfANonOldestArrowKeepsTheOldestArrow() throws Exception {
        final long now = 10_000L;
        final UUID oldest = UUID.randomUUID();
        final UUID retiring = UUID.randomUUID();
        final UUID incoming = UUID.randomUUID();
        final CountDownLatch retirementEntered = new CountDownLatch(1);
        final CountDownLatch releaseRetirement = new CountDownLatch(1);
        final CountDownLatch insertThreadReady = new CountDownLatch(1);
        final AtomicBoolean pauseRetirement = new AtomicBoolean(false);
        final Map<UUID, ConcurrentHashMap<UUID, BowUtils.TrackedArrow>> hooked =
                new ConcurrentHashMap<UUID, ConcurrentHashMap<UUID, BowUtils.TrackedArrow>>() {
            @Override
            public ConcurrentHashMap<UUID, BowUtils.TrackedArrow> compute(final UUID key,
                    final BiFunction<? super UUID, ? super ConcurrentHashMap<UUID, BowUtils.TrackedArrow>,
                            ? extends ConcurrentHashMap<UUID, BowUtils.TrackedArrow>> remapping) {
                if (pauseRetirement.compareAndSet(true, false)) {
                    return super.compute(key, (k, bucket) -> {
                        retirementEntered.countDown();

                        try {
                            releaseRetirement.await();
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(exception);
                        }

                        return remapping.apply(k, bucket);
                    });
                }

                return super.compute(key, remapping);
            }
        };

        BowUtils.registerArrow(this.arrows, hooked, oldest, new BowUtils.TrackedArrow(null, shooter, now + 100L), now);
        BowUtils.registerArrow(this.arrows, hooked, retiring, new BowUtils.TrackedArrow(null, shooter, now + 5_000L), now);
        for (int i = 0; i < 62; i++) {
            BowUtils.registerArrow(this.arrows, hooked, UUID.randomUUID(),
                    new BowUtils.TrackedArrow(null, shooter, now + 2_000L + i), now);
        }
        assertEquals(64, hooked.get(shooter).size());

        final BowUtils.TrackedArrow retiringArrow = this.arrows.get(retiring);
        pauseRetirement.set(true);

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> retire = pool.submit(() -> {
                BowUtils.removeTracked(this.arrows, hooked, retiring, retiringArrow);
            });

            assertTrue(retirementEntered.await(5, java.util.concurrent.TimeUnit.SECONDS));

            final BowUtils.TrackedArrow incomingArrow = new BowUtils.TrackedArrow(null, shooter, now + 6_000L);
            final Future<?> insert = pool.submit(() -> {
                insertThreadReady.countDown();
                BowUtils.registerArrow(this.arrows, hooked, incoming, incomingArrow, now);
            });

            assertTrue(insertThreadReady.await(5, java.util.concurrent.TimeUnit.SECONDS));
            releaseRetirement.countDown();
            retire.get();
            insert.get();

            assertTrue(this.arrows.containsKey(oldest), "the oldest live snapshot survives");
            assertTrue(hooked.get(shooter).containsKey(oldest), "oldest stays in the shooter bucket");
            assertFalse(this.arrows.containsKey(retiring), "the retiring arrow is gone");
            assertTrue(hooked.get(shooter).containsKey(incoming), "the new shot is tracked");
            assertEquals(64, hooked.get(shooter).size(), "the cap still holds after overlap");
        } finally {
            releaseRetirement.countDown();
            pool.shutdownNow();
        }
    }

    private void register(final UUID id, final BowUtils.TrackedArrow tracked, final long now) {
        BowUtils.registerArrow(this.arrows, this.shooterArrows, id, tracked, now);
    }
}
