package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Curse's per-wearer cooldown as {@link DebuffCooldown} runs it, with a fake clock. */
class CurseCooldownTest {

    private final AtomicLong clock = new AtomicLong(1_000);
    private final DebuffCooldown<String> cooldown = new DebuffCooldown<>(() -> 0L, this.clock::get);
    private final UUID wearer = UUID.randomUUID();
    private final int window = CurseSettings.DEFAULTS.debuffWindowTicks();

    @Test
    void anAcceptedProcBlocksTheWearerForSixSecondsAndSkipsTheRoll() {
        assertTrue(this.cooldown.tryProc(this.wearer, "Curse", this.window, () -> true));

        final AtomicInteger rolls = new AtomicInteger();

        this.clock.addAndGet(5_999);
        assertFalse(this.cooldown.tryProc(this.wearer, "Curse", this.window, () -> rolls.incrementAndGet() > 0));
        assertEquals(0, rolls.get(), "a cooling-down wearer never rolls, so never gets a proc notification");

        this.clock.addAndGet(1);
        assertTrue(this.cooldown.tryProc(this.wearer, "Curse", this.window, () -> true));
    }

    @Test
    void aMissedRollOrAPointlessHitDoesNotStartTheCooldown() {
        assertFalse(this.cooldown.tryProc(this.wearer, "Curse", this.window, () -> false));
        assertTrue(this.cooldown.tryProc(this.wearer, "Curse", this.window, () -> true), "the miss spent nothing");
    }

    @Test
    void theWindowIsPerWearerAndPerEnchant() {
        assertTrue(this.cooldown.tryProc(this.wearer, "Curse", this.window, () -> true));
        assertTrue(this.cooldown.tryProc(UUID.randomUUID(), "Curse", this.window, () -> true), "another wearer is unaffected");
        assertTrue(this.cooldown.tryProc(this.wearer, "Frozen", 60, () -> true), "Frozen keeps its own window");
    }

    @Test
    void zeroSecondsTurnsTheCooldownOff() {
        final CurseSettings off = new CurseSettings(CurseSettings.DEFAULTS.durationSeconds(),
                CurseSettings.DEFAULTS.amplifier(), 0.0);

        assertTrue(this.cooldown.tryProc(this.wearer, "Curse", off.debuffWindowTicks(), () -> true));
        assertTrue(this.cooldown.tryProc(this.wearer, "Curse", off.debuffWindowTicks(), () -> true));
    }

    @Test
    void theDurationAndAmplifierTablesFollowTheShippedLevels() {
        final CurseSettings curse = CurseSettings.DEFAULTS;

        assertEquals(List.of(3.0, 4.0, 5.0, 6.0, 7.0), curse.durationSeconds());
        assertEquals(60, curse.durationTicks(1), "level I is 3 s = 60 ticks");
        assertEquals(140, curse.durationTicks(5), "level V is 7 s = 140 ticks");
        assertEquals(0, curse.amplifier(3));
        assertEquals(1, curse.amplifier(4));
        assertEquals(1, curse.amplifier(5));
    }
}
