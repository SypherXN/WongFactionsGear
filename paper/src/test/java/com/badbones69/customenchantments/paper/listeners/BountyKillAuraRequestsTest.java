package com.badbones69.customenchantments.paper.listeners;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BountyKillAuraRequestsTest {

    private final BountyKillAuraRequests requests = new BountyKillAuraRequests();
    private final UUID player = new UUID(0, 1);
    private final UUID mob = new UUID(0, 2);
    private final Object source = new String("hit");

    @Test
    void onlyTheExactHitCanConsumeTheRequestAndOnlyOnce() {
        UUID otherPlayer = new UUID(0, 3);
        UUID otherMob = new UUID(0, 4);
        Object otherSource = new String("hit");
        requests.record(player, mob, source, 1_000, false, 1, 2, 3);
        requests.record(otherPlayer, mob, otherSource, 1_001, false, 1, 1, 2);

        assertEquals(0, requests.consume(otherPlayer, mob, source, 1_002));
        assertEquals(0, requests.consume(player, otherMob, source, 1_002));
        assertEquals(0, requests.consume(player, mob, otherSource, 1_002));
        assertEquals(2, requests.consume(player, mob, source, 1_002));
        assertEquals(0, requests.consume(player, mob, source, 1_002));
        assertEquals(1, requests.consume(otherPlayer, mob, otherSource, 1_002));
    }

    @Test
    void cancelledAndExpiredRequestsCannotBeClaimed() {
        requests.record(player, mob, source, 1_000, true, 1, 2, 3);
        requests.record(player, mob, source, 1_001, false, 1, 2, 3);
        assertEquals(0, requests.consume(player, mob, source, 1_002));

        requests.record(player, mob, source, 1_000, false, 1, 2, 3);
        assertEquals(0, requests.consume(player, mob, source, 6_001));
        requests.record(player, mob, source, 1_000, false, 1, 2, 3);
        requests.prune(6_001);
        assertEquals(0, requests.consume(player, mob, source, 1_001));

        requests.record(player, mob, source, 6_002, false, 1, 2, 3);
        requests.forget(player);
        assertEquals(0, requests.consume(player, mob, source, 6_003));
    }

    @Test
    void onlyKillAurasIncreaseCountsAndLaterReductionsAreHonored() {
        requests.record(player, mob, source, 1_000, false, 5, 3, 10);
        assertEquals(3, requests.consume(player, mob, source, 1_000));
        requests.record(player, mob, source, 1_001, false, 5, 3, 6);
        assertEquals(1, requests.consume(player, mob, source, 1_001));
        requests.record(player, mob, source, 1_002, false, 5, 0, 10);
        assertEquals(0, requests.consume(player, mob, source, 1_002));
    }

    @Test
    void rollsOncePerRequestedExtraPlusExactlyOneBaseRoll() {
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger payments = new AtomicInteger();
        requests.record(player, mob, source, 1_000, false, 1, 2, 3);
        BountyKillAuraRequests.roll(requests.consume(player, mob, source, 1_001),
                () -> attempts.incrementAndGet() == 2, payments::incrementAndGet);
        assertEquals(3, attempts.get());
        assertEquals(1, payments.get());

        BountyKillAuraRequests.roll(requests.consume(player, mob, source, 1_002),
                () -> attempts.incrementAndGet() == 4, payments::incrementAndGet);
        assertEquals(4, attempts.get());
        assertEquals(2, payments.get());
    }
}
