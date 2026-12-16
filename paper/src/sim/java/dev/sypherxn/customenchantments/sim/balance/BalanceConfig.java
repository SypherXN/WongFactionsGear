package dev.sypherxn.customenchantments.sim.balance;

import dev.sypherxn.customenchantments.sim.combat.Parallel;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Inputs of one balance analysis. Everything that changes a number is here, so a run is reproducible from
 * this record alone; {@code threads} changes speed only.
 *
 * @param trials       trials per matchup in the enchant, gear set, weapon and matrix experiments
 * @param seed         master seed
 * @param threads      worker threads (1..256)
 * @param searchBudget evaluations per restart, 0 to skip the setup search
 * @param searchTrials trials per matchup inside the search
 * @param pairTrials   trials per matchup for pairs and armor placements, 0 to skip both
 * @param examples     directory holding the sample builds (sword-*.yml, axe-*.yml, bow-*.yml)
 * @param out          output directory, created if missing
 */
public record BalanceConfig(int trials, long seed, int threads, int searchBudget, int searchTrials, int pairTrials,
                            Path examples, Path out) {

    public static final int DEFAULT_TRIALS = 2000;
    public static final long DEFAULT_SEED = 20260101L;
    public static final int DEFAULT_SEARCH_BUDGET = 200;
    public static final int DEFAULT_SEARCH_TRIALS = 400;
    /** Trials per matchup in the pairwise combination sweep and the piece-count experiment (0 skips both). */
    public static final int DEFAULT_PAIR_TRIALS = 600;

    public BalanceConfig(final int trials, final long seed, final int threads, final int searchBudget,
                         final int searchTrials, final Path examples, final Path out) {
        this(trials, seed, threads, searchBudget, searchTrials, DEFAULT_PAIR_TRIALS, examples, out);
    }

    public BalanceConfig {
        if (pairTrials < 0) throw new IllegalArgumentException("pair trials must not be negative");
        if (trials < 1) throw new IllegalArgumentException("trials must be at least 1");
        Parallel.checkedThreads(threads);
        if (searchBudget < 0) throw new IllegalArgumentException("search budget must not be negative");
        if (searchTrials < 1) throw new IllegalArgumentException("search trials must be at least 1");
        Objects.requireNonNull(examples, "examples");
        Objects.requireNonNull(out, "out");
    }
}
