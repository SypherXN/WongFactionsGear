package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.util.DoubleSummaryStatistics;
import java.util.Objects;
import java.util.SplittableRandom;

/** Strict 1v1: seeded first mover, fixed per-weapon cadence, no external state. */
public final class Matchup {

    private enum Result { FIRST, SECOND, DOUBLE_KO, TIMEOUT }

    /** An empty sample (e.g. no kills) has NaN for all three statistics. */
    public record Stats(int count, double mean, double min, double max) {}

    public record FighterMetrics(Stats minOpponentHp, Stats damageDealt, Stats timeoutHp, Stats killTicks) {}

    /** The A/B metrics follow caller order, as do wins and losses in rate. */
    public record DetailedResult(WinRate rate, int timeouts, FighterMetrics a, FighterMetrics b) {
        public int doubleKos() { return rate.draws() - timeouts; }
    }

    private record FighterTrial(double minOpponentHp, double damageDealt, double timeoutHp, double killTicks) {
        FighterTrial(final FighterState self, final FighterState opponent, final Result result) {
            this(opponent.minHealthFraction(), opponent.damageTaken(),
                    result == Result.TIMEOUT ? self.healthFraction() : Double.NaN,
                    opponent.alive() ? Double.NaN : opponent.tick());
        }
    }

    private record DuelResult(Result outcome, FighterTrial first, FighterTrial second) {}

    private static final class Metrics {
        private final DoubleSummaryStatistics minOpponentHp = new DoubleSummaryStatistics();
        private final DoubleSummaryStatistics damageDealt = new DoubleSummaryStatistics();
        private final DoubleSummaryStatistics timeoutHp = new DoubleSummaryStatistics();
        private final DoubleSummaryStatistics killTicks = new DoubleSummaryStatistics();

        void add(final FighterTrial trial) {
            minOpponentHp.accept(trial.minOpponentHp());
            damageDealt.accept(trial.damageDealt());
            if (!Double.isNaN(trial.timeoutHp())) timeoutHp.accept(trial.timeoutHp());
            if (!Double.isNaN(trial.killTicks())) killTicks.accept(trial.killTicks());
        }

        FighterMetrics result() {
            return new FighterMetrics(stats(minOpponentHp), stats(damageDealt), stats(timeoutHp), stats(killTicks));
        }

        private static Stats stats(final DoubleSummaryStatistics s) {
            return s.getCount() == 0 ? new Stats(0, Double.NaN, Double.NaN, Double.NaN)
                    : new Stats((int) s.getCount(), s.getAverage(), s.getMin(), s.getMax());
        }
    }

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
        final var outcomes = new DuelResult[chunkSeeds.length];
        final var firstMetrics = new Metrics();
        final var secondMetrics = new Metrics();
        int winsFirst = 0;
        int winsSecond = 0;
        int draws = 0;
        int timeouts = 0;
        for (int base = 0; base < trials;) {
            final int count = Math.min(CHUNK, trials - base);
            for (int i = 0; i < count; i++) chunkSeeds[i] = seeds.nextLong();
            Parallel.forEach(threads, count, i -> {
                final var one = new FighterState(first, firstSet);
                final var two = new FighterState(second, secondSet);
                final Result outcome = duel(one, two, chunkSeeds[i]);
                outcomes[i] = new DuelResult(outcome, new FighterTrial(one, two, outcome), new FighterTrial(two, one, outcome));
            });
            for (int i = 0; i < count; i++) {
                final DuelResult result = outcomes[i];
                switch (result.outcome()) {
                    case FIRST -> winsFirst++;
                    case SECOND -> winsSecond++;
                    case DOUBLE_KO -> draws++;
                    case TIMEOUT -> timeouts++;
                }
                firstMetrics.add(result.first());
                secondMetrics.add(result.second());
            }
            base += count;
        }
        return reversed
                ? new DetailedResult(new WinRate(winsSecond, winsFirst, draws + timeouts), timeouts,
                        secondMetrics.result(), firstMetrics.result())
                : new DetailedResult(new WinRate(winsFirst, winsSecond, draws + timeouts), timeouts,
                        firstMetrics.result(), secondMetrics.result());
    }

    private Result duel(final FighterState one, final FighterState two, final long trialSeed) {
        final var random = new SplittableRandom(trialSeed);
        if (one.setup().bow() != two.setup().bow()) return mixedDuel(one, two, trialSeed, random);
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

    /**
     * Mixed melee-vs-bow duel: each fighter attacks on its own weapon cadence instead of sharing windows.
     * The opening coin still picks the lead/follow processing order; there are no AttackWindows coin draws and
     * {@code maxCombo} does not apply. An attack window is due every 10 ticks for melee and every
     * {@code policy.bow().attackIntervalTicks()} ticks for the bow. When both sides are due on the same tick,
     * the lead resolves first, then the follow side (with a death check between them). An escape pause skips
     * only the paused fighter's own due windows; the opponent keeps acting.
     */
    private Result mixedDuel(final FighterState one, final FighterState two, final long trialSeed,
                             final SplittableRandom random) {
        final boolean firstMovesFirst = random.nextBoolean();
        final var lead = firstMovesFirst ? one : two;
        final var follow = firstMovesFirst ? two : one;
        final int bowInterval = policy.bow().attackIntervalTicks();
        final int meleeInterval = DuelPolicy.MELEE_INTERVAL_TICKS;
        for (int tick = 0; tick < policy.timeLimitTicks(); tick++) {
            one.advanceTo(tick);
            two.advanceTo(tick);
            final var firstHit = new HitResolver.Hit(trialSeed, tick, policy, tuning, random, lead, follow);
            final var secondHit = new HitResolver.Hit(trialSeed, tick, policy, tuning, random, follow, lead);
            resolver.tick(firstHit);
            if (!lead.alive() || !follow.alive()) return outcome(one, two);
            resolver.tick(secondHit);
            if (!lead.alive() || !follow.alive()) return outcome(one, two);
            if (due(lead, tick, meleeInterval, bowInterval) && !lead.escape().paused(tick)) {
                resolver.resolve(firstHit);
                if (!lead.alive() || !follow.alive()) return outcome(one, two);
            }
            if (due(follow, tick, meleeInterval, bowInterval) && !follow.escape().paused(tick)) {
                resolver.resolve(secondHit);
                if (!lead.alive() || !follow.alive()) return outcome(one, two);
            }
        }
        return Result.TIMEOUT;
    }

    private static boolean due(final FighterState fighter, final int tick,
                               final int meleeInterval, final int bowInterval) {
        return tick % (fighter.setup().bow() ? bowInterval : meleeInterval) == 0;
    }

    private static Result outcome(final FighterState one, final FighterState two) {
        if (one.alive()) return Result.FIRST;
        if (two.alive()) return Result.SECOND;
        return Result.DOUBLE_KO;
    }
}
