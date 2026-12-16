package dev.sypherxn.customenchantments.sim.search;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.data.Setup;

import java.util.List;
import java.util.Objects;

/** Immutable inputs for one sequential setup search run. */
public record SearchConfig(
        Strategy strategy,
        int budget,
        int trials,
        long seed,
        List<Setup> field,
        Setup start,
        DuelPolicy policy,
        int threads
) {
    public enum Strategy { RANDOM, HILL_CLIMB, BOTH }

    /** Sequential search; the evaluator never runs concurrently. */
    public SearchConfig(final Strategy strategy, final int budget, final int trials, final long seed,
                        final List<Setup> field, final Setup start, final DuelPolicy policy) {
        this(strategy, budget, trials, seed, field, start, policy, 1);
    }

    /**
     * {@code threads} only changes speed: random-phase candidates are evaluated in parallel and reduced in
     * generation order, hill-climb stays sequential, and the result is identical for every thread count. With
     * more than one thread the {@link SetupSearch.Evaluator} must be safe to call concurrently.
     */
    public SearchConfig {
        if (threads < 1 || threads > 256) throw new IllegalArgumentException("threads must be in [1, 256]");
        Objects.requireNonNull(strategy, "strategy");
        if (budget < 1) throw new IllegalArgumentException("budget must be at least 1");
        if (trials < 1) throw new IllegalArgumentException("trials must be at least 1");
        Objects.requireNonNull(field, "field");
        if (field.isEmpty()) throw new IllegalArgumentException("field must contain at least one setup");
        field = List.copyOf(field);
        if (field.stream().anyMatch(Objects::isNull)) throw new IllegalArgumentException("field setups cannot be null");
        Objects.requireNonNull(policy, "policy");
    }
}
