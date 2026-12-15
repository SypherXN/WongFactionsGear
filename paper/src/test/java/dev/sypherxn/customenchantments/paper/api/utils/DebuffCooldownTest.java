package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

class DebuffCooldownTest {
    private final UUID source = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final AtomicLong clock = new AtomicLong(100);
    private final AtomicLong epoch = new AtomicLong();
    private final DebuffCooldown<String> cooldown = new DebuffCooldown<>(this.epoch::get, this.clock::get);

    @Test
    void acceptedDurationSetsTheWindowPerSourceAndEnchant() {
        assertEquals(6000L, DebuffCooldown.cooldownMillis(60));
        assertEquals(100L * Integer.MAX_VALUE, DebuffCooldown.cooldownMillis(Integer.MAX_VALUE));
        assertTrue(this.cooldown.tryProc(this.source, "slow", 80, () -> true));
        assertTrue(this.cooldown.tryProc(this.source, "blind", 60, () -> true));
        assertTrue(this.cooldown.tryProc(this.other, "slow", 60, () -> true));

        this.clock.addAndGet(7999);
        assertFalse(this.cooldown.tryProc(this.source, "slow", 60, () -> fail("cooling down; must not roll")));
        this.clock.incrementAndGet();
        assertTrue(this.cooldown.tryProc(this.source, "slow", 60, () -> true));
    }

    @Test
    void rejectedAndThrowingRollsReleaseTheReservation() {
        assertFalse(this.cooldown.tryProc(this.source, "slow", 60, () -> {
            assertFalse(this.cooldown.tryProc(this.source, "slow", 60, () -> fail("no reentrant roll")));
            return false; // Miss or cancelled use event.
        }));
        assertThrows(IllegalStateException.class,
                () -> this.cooldown.tryProc(this.source, "slow", 60, () -> { throw new IllegalStateException(); }));
        assertTrue(this.cooldown.tryProc(this.source, "slow", 60, () -> true));
    }

    @Test
    void aConcurrentAttemptCannotRollWhileTheFirstUseEventIsOpen() throws Exception {
        final CountDownLatch rolling = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            final var first = executor.submit(() -> this.cooldown.tryProc(this.source, "slow", 60, () -> {
                rolling.countDown();
                try {
                    return release.await(5, SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }));
            try {
                assertTrue(rolling.await(5, SECONDS));
                assertFalse(this.cooldown.tryProc(this.source, "slow", 60, () -> fail("already rolling")));
            } finally {
                release.countDown();
            }
            assertTrue(first.get(5, SECONDS));
        }
    }

    @Test
    void clearsInvalidateWindowsAndInFlightClaimsWithoutClearingOtherSources() {
        assertTrue(this.cooldown.tryProc(this.other, "slow", 60, () -> true));
        assertFalse(this.cooldown.tryProc(this.source, "slow", 60, () -> {
            this.cooldown.clear(this.source);
            return true;
        }));
        assertTrue(this.cooldown.tryProc(this.source, "slow", 60, () -> true));
        assertFalse(this.cooldown.tryProc(this.other, "slow", 60, () -> fail("other source was not cleared")));

        this.epoch.set(-1);
        assertFalse(this.cooldown.tryProc(this.other, "slow", 60, () -> fail("registry is reloading")));
        this.epoch.set(1);
        assertTrue(this.cooldown.tryProc(this.other, "slow", 60, () -> true));
        assertFalse(this.cooldown.tryProc(this.source, "slow", 60, () -> {
            this.epoch.incrementAndGet();
            return true;
        }));
        assertTrue(this.cooldown.tryProc(this.source, "slow", 60, () -> true));
        this.cooldown.clear();
        assertTrue(this.cooldown.tryProc(this.source, "slow", 60, () -> true));
    }
}
