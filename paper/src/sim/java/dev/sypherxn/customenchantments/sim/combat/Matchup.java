package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.util.Objects;
import java.util.SplittableRandom;

/** Strict 1v1: seeded first mover, fixed cadence, no external state. */
public final class Matchup {

    private enum Result { FIRST, SECOND, DOUBLE_KO, TIMEOUT }

    /** Timeouts are a subset of draws; the remaining draws are double KOs. */
    public record DetailedResult(WinRate rate, int timeouts) {}

    private final SimTuning tuning;
    private final SetupSpace setups;
    private final DuelPolicy policy;
    private final HitResolver resolver;
    private final int threads;

    /** Trials are seeded and reduced in chunks of this size, so memory stays flat for huge runs. */
    private static final int CHUNK = 1 << 14;

    public Matchup(final SimTuning tuning) { this(tuning, DuelPolicy.DEFAULT, new CombatResolver()); }

    /** Sequential (one thread): the resolver and any hooks never see concurrent trials. */
    public Matchup(final SimTuning tuning, final DuelPolicy policy, final HitResolver resolver) {
        this(tuning, policy, resolver, 1);
    }

    /**
     * Runs trials on up to {@code threads} workers. Results are identical for every thread count because each
     * trial's seed is the next value of the seed's stream (drawn in trial order, before any trial runs) and
     * outcomes are reduced in trial order. With more than one thread the resolver (and its hooks) must tolerate
     * concurrent trials; the built-in resolvers keep all trial state per fighter and do.
     */
    public Matchup(final SimTuning tuning, final DuelPolicy policy, final HitResolver resolver, final int threads) {
        this.tuning = Objects.requireNonNull(tuning, "tuning");
        this.setups = new SetupSpace(tuning);
        this.policy = Objects.requireNonNull(policy, "policy");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.threads = Parallel.checkedThreads(threads);
    }

    public int threads() { return threads; }

    /** The same matchup model on a different number of workers. */
    public Matchup withThreads(final int threads) { return new Matchup(tuning, policy, resolver, threads); }

    public WinRate run(final Setup a, final Setup b, final int trials, final long seed) {
        return runDetailed(a, b, trials, seed).rate();
    }

    public DetailedResult runDetailed(final Setup a, final Setup b, final int trials, final long seed) {
        if (trials <= 0) throw new IllegalArgumentException("trials must be positive");
        setups.validateMatchup(a, b);

        // Canonical fighter identities preserve every trial's physical order when callers swap A/B.
        final boolean reversed = a.compareTo(b) > 0;
        final Setup first = reversed ? b : a;
        final Setup second = reversed ? a : b;
        final var firstSet = setups.gearEffects(first);
        final var secondSet = setups.gearEffects(second);
        final var seeds = new SplittableRandom(seed);
        final var chunkSeeds = new long[Math.min(trials, CHUNK)];
        final var outcomes = new byte[chunkSeeds.length];
        final Result[] results = Result.values();
        int winsFirst = 0;
        int winsSecond = 0;
        int draws = 0;
        int timeouts = 0;
        for (int base = 0; base < trials; base += CHUNK) {
            final int count = Math.min(CHUNK, trials - base);
            for (int i = 0; i < count; i++) chunkSeeds[i] = seeds.nextLong();
            Parallel.forEach(threads, count, i -> outcomes[i] = (byte) duel(
                    new FighterState(first, firstSet), new FighterState(second, secondSet), chunkSeeds[i]).ordinal());
            for (int i = 0; i < count; i++) {
                switch (results[outcomes[i]]) {
                    case FIRST -> winsFirst++;
                    case SECOND -> winsSecond++;
                    case DOUBLE_KO -> draws++;
                    case TIMEOUT -> timeouts++;
                }
            }
        }
        return new DetailedResult(reversed ? new WinRate(winsSecond, winsFirst, draws + timeouts)
                : new WinRate(winsFirst, winsSecond, draws + timeouts), timeouts);
    }

    private Result duel(final FighterState one, final FighterState two, final long trialSeed) {
        final var random = new SplittableRandom(trialSeed);
        final boolean firstMovesFirst = random.nextBoolean();
        final var lead = firstMovesFirst ? one : two;
        final var follow = firstMovesFirst ? two : one;
        final int interval = one.setup().bow() ? policy.bow().attackIntervalTicks() : DuelPolicy.MELEE_INTERVAL_TICKS;
        final var windows = new AttackWindows(policy.maxCombo());

        // Tick 0 is an attack window; expiration at tick t precedes any action at t. The deadline is exclusive.
        // Per-tick processing (DoTs, cooldowns, scheduled arrows) runs for both fighters; at each window only
        // one randomly chosen side attacks, with at most maxCombo consecutive windows for the same side.
        for (int tick = 0; tick < policy.timeLimitTicks(); tick++) {
            one.advanceTo(tick);
            two.advanceTo(tick);
            final var firstHit = new HitResolver.Hit(trialSeed, tick, policy, tuning, random, lead, follow);
            final var secondHit = new HitResolver.Hit(trialSeed, tick, policy, tuning, random, follow, lead);
            resolver.tick(firstHit);
            if (!lead.alive() || !follow.alive()) return outcome(one, two);
            resolver.tick(secondHit);
            if (!lead.alive() || !follow.alive()) return outcome(one, two);
            if (tick % interval != 0) continue;
            // A Rocket Escape or Feign Death proc pauses new attack windows in both directions; the paused
            // window consumes no draw, so duels where nobody escapes are unchanged.
            if (one.escape().paused(tick) || two.escape().paused(tick)) continue;
            resolver.resolve(windows.leadAttacks(random) ? firstHit : secondHit);
            if (!lead.alive() || !follow.alive()) return outcome(one, two);
        }
        return Result.TIMEOUT;
    }

    private static Result outcome(final FighterState one, final FighterState two) {
        if (one.alive()) return Result.FIRST;
        if (two.alive()) return Result.SECOND;
        return Result.DOUBLE_KO;
    }
}
