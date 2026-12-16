package dev.sypherxn.customenchantments.sim.search;

import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;

import java.util.List;
import java.util.Objects;

/** Complete deterministic result of a setup search, including the per-opponent best breakdown. */
public record SearchResult(
        Setup best,
        double score,
        List<OpponentResult> opponents,
        List<HistoryEntry> history,
        int evaluations,
        int steps,
        SearchConfig config
) {
    public record OpponentResult(Setup opponent, WinRate rate) {
        public OpponentResult {
            Objects.requireNonNull(opponent, "opponent");
            Objects.requireNonNull(rate, "rate");
        }
    }

    public record HistoryEntry(Strategy strategy, int evaluation, Setup setup, double score, boolean accepted) {
        public HistoryEntry {
            Objects.requireNonNull(strategy, "strategy");
            Objects.requireNonNull(setup, "setup");
        }
    }

    public SearchResult {
        Objects.requireNonNull(best, "best");
        opponents = List.copyOf(opponents);
        history = List.copyOf(history);
        Objects.requireNonNull(config, "config");
    }
}
