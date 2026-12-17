package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.RocketEscapeSettings;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

/**
 * One fighter's escape state, shared by the melee and bow resolvers: the pause that Rocket Escape or
 * Feign Death starts, the healing the escaper gets while it lasts, and Rocket Escape's own cooldown.
 *
 * <p>A proc at tick {@code T} pauses new attack windows for ticks {@code T} to
 * {@code T + PAUSE_TICKS - 1}. In a same-weapon duel the shared window is paused for both sides; in a
 * mixed melee-vs-bow duel only this fighter's own windows are paused, while the opponent keeps acting.
 * The escaper heals {@link #HEAL_PER_TICK} on ticks {@code T + 1} to
 * {@code T + PAUSE_TICKS} (10 HP in total), capped by {@link FighterState#heal}. A second proc inside the
 * window keeps the original heal start and extends the end to the later of the two. Nothing else is
 * paused: DoTs, cooldowns and arrows in flight keep ticking. Owned by one {@link FighterState}, so it
 * never leaks between trials.</p>
 */
final class EscapeWindow {

    /** 2.5 s of no new attack windows after a Rocket Escape or Feign Death proc. */
    static final int PAUSE_TICKS = 50;
    /** 4 HP per second while the window lasts. */
    static final double HEAL_PER_TICK = 4.0 / 20.0;
    private static final int TICKS_PER_SECOND = 20;

    private long healAfter = Long.MIN_VALUE;
    private long pausedUntil = Long.MIN_VALUE;
    private long lastRocketTick = Long.MIN_VALUE;

    /** True while new attack windows are paused at {@code tick}. */
    boolean paused(final int tick) {
        return tick >= healAfter && tick < pausedUntil;
    }

    long pausedUntil() {
        return pausedUntil;
    }

    /** Starts, or extends to the later end, the pause and heal window for a proc at {@code tick}. */
    void start(final int tick) {
        if (!paused(tick)) healAfter = tick;
        pausedUntil = Math.max(pausedUntil, (long) tick + PAUSE_TICKS);
    }

    /** Heals the escaper for the tick being entered. Dead or non-finite results are ignored by heal(). */
    void heal(final FighterState fighter, final int tick) {
        if (tick > healAfter && tick <= pausedUntil) fighter.heal(HEAL_PER_TICK);
    }

    // ---- Rocket Escape ----

    static RocketEscapeSettings rocketSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Rocket Escape").tuning();
        return new RocketEscapeSettings(t.number("Trigger-PP"), t.numbers("Velocity"), t.numbers("Cooldown-Seconds"));
    }

    /**
     * The plugin's pre-hit check: health at or below the trigger cut (a dead wearer never triggers) and the
     * per-level cooldown over. On success the cooldown is claimed and the escape window starts.
     */
    boolean rocket(final SimTuning tuning, final FighterState wearer, final int level, final int tick) {
        if (level < 1) return false;
        final RocketEscapeSettings settings = rocketSettings(tuning);
        if (!settings.triggers(wearer.health(), wearer.maxHealth())) return false;
        final long cooldownTicks = Math.round(settings.cooldownSeconds().get(Math.min(level, RocketEscapeSettings.MAX_LEVEL) - 1)
                * TICKS_PER_SECOND);
        if (lastRocketTick != Long.MIN_VALUE && tick - lastRocketTick < cooldownTicks) return false;
        lastRocketTick = tick;
        start(tick);
        return true;
    }
}
