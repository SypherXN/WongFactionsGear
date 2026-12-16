package dev.sypherxn.customenchantments.sim.search;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.Parallel;
import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;
import dev.sypherxn.customenchantments.sim.search.SearchResult.HistoryEntry;
import dev.sypherxn.customenchantments.sim.search.SearchResult.OpponentResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;

/**
 * Random and hill-climb setup search (random candidates and every matchup's trials can use several threads,
 * hill-climb steps stay sequential; results never depend on the thread count). The score is the worst-case
 * {@code pWin = (wins + 0.5*draws)/trials} over the field. Hill-climb accepts
 * equal-score neighbors (plateau traversal) and never accepts a lower score;
 * for deterministic tie-breaking the earliest setup with the best score wins.
 */
public final class SetupSearch {

    private static final WeaponType[] MELEE_TYPES = {
            WeaponType.DIAMOND_SWORD, WeaponType.NETHERITE_SWORD,
            WeaponType.DIAMOND_AXE, WeaponType.NETHERITE_AXE
    };
    private static final int MIN_RANDOM_WALK = 3;
    private static final int RANDOM_WALK_SPAN = 8;
    private static final int MAX_CONSECUTIVE_INVALID = 4096;

    private SetupSearch() {}

    @FunctionalInterface
    public interface Evaluator {
        WinRate run(Setup candidate, Setup opponent, int trials, long seed);
    }

    @FunctionalInterface
    interface MutationSource {
        Setup propose(Setup current, SplittableRandom random);
    }

    /** The production evaluator: the melee or bow resolver under the scenario policy. */
    public static Evaluator matchups(final SimTuning tuning, final DuelPolicy policy) {
        return matchups(tuning, policy, 1);
    }

    /** As above, with each matchup's trials spread over {@code threads} workers (same results). */
    public static Evaluator matchups(final SimTuning tuning, final DuelPolicy policy, final int threads) {
        final Matchup matchup = new Matchup(tuning, policy, new CombatResolver(), threads);
        return matchup::run;
    }

    public static SearchResult run(final SetupSpace space, final SearchConfig config, final Evaluator evaluator) {
        return run(space, config, evaluator, defaultMutations(space));
    }

    /** Hill-climbs from a full loadout. Removal proposals become same-item replacements from the legal roster. */
    public static SearchResult runFull(final SetupSpace space, final SearchConfig config, final Evaluator evaluator,
                                       final java.util.Set<WeaponType> weapons) {
        if (config.strategy() != Strategy.HILL_CLIMB || config.start() == null || !space.fullSlots(config.start())) {
            throw new IllegalArgumentException("full-slot search requires hill-climb and a full starting loadout");
        }
        if (!weapons.contains(config.start().weapon().type())
                || config.field().stream().anyMatch(s -> !weapons.contains(s.weapon().type()))) {
            throw new IllegalArgumentException("full-slot search start and opponents must use the selected weapons");
        }
        return run(space, config, evaluator, (current, random) -> {
            final List<Setup> neighbors = space.neighbors(current).stream()
                    .filter(next -> weapons.contains(next.weapon().type())).toList();
            return neighbors.isEmpty() ? null : space.fitSlots(neighbors.get(random.nextInt(neighbors.size())), true, random);
        });
    }

    static SearchResult run(final SetupSpace space, final SearchConfig config, final Evaluator evaluator,
                            final MutationSource mutations) {
        Objects.requireNonNull(space, "space");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(mutations, "mutations");

        final List<Setup> field = config.field();
        validateField(space, field);
        if (config.start() != null) validateCandidate(space, config.start(), field, "start");

        final RunState run = new RunState(config);
        final boolean needsRandomStart = config.strategy() == Strategy.HILL_CLIMB && config.start() == null;
        final boolean runRandom = config.strategy() == Strategy.RANDOM || config.strategy() == Strategy.BOTH || needsRandomStart;
        RandomBest randomBest = null;
        if (runRandom) {
            randomBest = randomPhase(space, config, evaluator, run, phaseSeed(config.seed(), "random"));
        }
        if (config.strategy() == Strategy.HILL_CLIMB || config.strategy() == Strategy.BOTH) {
            final Setup start = config.start() != null ? config.start() : randomBest.best();
            hillPhase(space, config, evaluator, mutations, run, start, phaseSeed(config.seed(), "hill-climb"));
        }

        final List<OpponentResult> opponents = new ArrayList<>(field.size());
        for (int i = 0; i < field.size(); i++) {
            opponents.add(new OpponentResult(field.get(i), run.bestRates.get(i)));
        }
        return new SearchResult(run.best, run.bestScore, opponents, run.history, run.evaluations, run.steps, config);
    }

    private static void validateField(final SetupSpace space, final List<Setup> field) {
        if (field.isEmpty()) throw new IllegalArgumentException("field: expected at least one setup");
        final boolean bow = field.get(0).bow();
        for (int i = 0; i < field.size(); i++) {
            final Setup setup = field.get(i);
            try {
                space.validate(setup);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("field[" + i + "]: " + ex.getMessage(), ex);
            }
            if (setup.bow() != bow) {
                throw new IllegalArgumentException("field: mixed melee and bow categories are not supported");
            }
        }
    }

    private static void validateCandidate(final SetupSpace space, final Setup candidate,
                                          final List<Setup> field, final String label) {
        try {
            space.validate(candidate);
            for (final Setup opponent : field) space.validateMatchup(candidate, opponent);
        } catch (IllegalArgumentException ex) {
            if (label == null) throw ex;
            throw new IllegalArgumentException(label + ": " + ex.getMessage(), ex);
        }
    }

    private static RandomBest randomPhase(final SetupSpace space, final SearchConfig config, final Evaluator evaluator,
                                          final RunState run, final long seed) {
        final SplittableRandom random = new SplittableRandom(seed);
        Setup phaseBest = null;
        double phaseBestScore = Double.NEGATIVE_INFINITY;
        // Candidates never depend on earlier scores, so draw them all first, score them on the workers, and
        // then fold the scores in generation order: identical results for every thread count.
        final Setup[] candidates = new Setup[config.budget()];
        for (int i = 0; i < candidates.length; i++) {
            candidates[i] = randomSetup(space, config.field().get(0).bow(), random);
        }
        final Evaluation[] evaluations = new Evaluation[candidates.length];
        Parallel.forEach(config.threads(), candidates.length,
                i -> evaluations[i] = evaluateCandidate(candidates[i], config, evaluator));
        for (int i = 0; i < config.budget(); i++) {
            final Setup candidate = candidates[i];
            final Evaluation evaluation = evaluations[i];
            run.evaluations++;
            final boolean newBest = evaluation.score > run.bestScore;
            run.history.add(new HistoryEntry(Strategy.RANDOM, run.evaluations, candidate, evaluation.score, newBest));
            if (newBest) run.updateBest(candidate, evaluation);
            if (evaluation.score > phaseBestScore) {
                phaseBest = candidate;
                phaseBestScore = evaluation.score;
            }
        }
        return new RandomBest(phaseBest, phaseBestScore);
    }

    private static void hillPhase(final SetupSpace space, final SearchConfig config, final Evaluator evaluator,
                                  final MutationSource mutations, final RunState run, final Setup start, final long seed) {
        final SplittableRandom random = new SplittableRandom(seed);
        Setup current = start;
        Evaluation currentEval = evaluateCandidate(current, config, evaluator);
        run.evaluations++;
        run.history.add(new HistoryEntry(Strategy.HILL_CLIMB, run.evaluations, current, currentEval.score, true));
        if (currentEval.score > run.bestScore) run.updateBest(current, currentEval);
        double currentScore = currentEval.score;
        int hillEvaluations = 1;
        int consecutiveInvalid = 0;

        while (hillEvaluations < config.budget()) {
            Setup proposed;
            try {
                proposed = mutations.propose(current, random);
            } catch (RuntimeException ex) {
                proposed = null;
            }
            if (proposed == null) break;
            try {
                validateCandidate(space, proposed, config.field(), null);
            } catch (IllegalArgumentException ex) {
                // A bad proposal is skipped without consuming an evaluation.
                if (++consecutiveInvalid > MAX_CONSECUTIVE_INVALID) break;
                continue;
            }
            consecutiveInvalid = 0;
            final Evaluation next = evaluateCandidate(proposed, config, evaluator);
            run.evaluations++;
            hillEvaluations++;
            run.steps++;
            final boolean accepted = next.score >= currentScore;
            run.history.add(new HistoryEntry(Strategy.HILL_CLIMB, run.evaluations, proposed, next.score, accepted));
            if (accepted) {
                current = proposed;
                currentScore = next.score;
            }
            if (next.score > run.bestScore) run.updateBest(proposed, next);
        }
    }

    private static Evaluation evaluateCandidate(final Setup candidate, final SearchConfig config, final Evaluator evaluator) {
        double worst = Double.POSITIVE_INFINITY;
        final List<WinRate> rates = new ArrayList<>(config.field().size());
        for (final Setup opponent : config.field()) {
            final WinRate rate = Objects.requireNonNull(
                    evaluator.run(candidate, opponent, config.trials(), matchupSeed(config.seed(), candidate, opponent)),
                    "evaluator returned null WinRate");
            rates.add(rate);
            worst = Math.min(worst, rate.scoreA());
        }
        return new Evaluation(worst, rates);
    }

    private static Setup randomSetup(final SetupSpace space, final boolean bow, final SplittableRandom random) {
        final WeaponType type = bow ? WeaponType.BOW : MELEE_TYPES[random.nextInt(MELEE_TYPES.length)];
        Setup current = new Setup(new Setup.Weapon(type));
        space.validate(current);
        final int steps = MIN_RANDOM_WALK + random.nextInt(RANDOM_WALK_SPAN);
        for (int i = 0; i < steps; i++) {
            final List<Setup> neighbors = space.neighbors(current);
            if (neighbors.isEmpty()) break;
            current = neighbors.get(random.nextInt(neighbors.size()));
        }
        return space.validate(current);
    }

    private static MutationSource defaultMutations(final SetupSpace space) {
        return (current, random) -> {
            final List<Setup> neighbors = space.neighbors(current);
            if (neighbors.isEmpty()) return null;
            return neighbors.get(random.nextInt(neighbors.size()));
        };
    }

    /**
     * Per-matchup seed depends only on (master seed, candidate, opponent), never
     * on search strategy, evaluation order, or how many trials are requested.
     */
    public static long matchupSeed(final long seed, final Setup candidate, final Setup opponent) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(opponent, "opponent");
        long hash = 0xcbf29ce484222325L;
        hash = mix(hash, Long.toString(seed));
        hash = mix(hash, canonical(candidate));
        hash = mix(hash, canonical(opponent));
        hash ^= hash >>> 33;
        hash *= 0xff51afd7ed558ccdL;
        hash ^= hash >>> 33;
        hash *= 0xc4ceb9fe1a85ec53L;
        hash ^= hash >>> 33;
        return hash;
    }

    private static long phaseSeed(final long seed, final String label) {
        long hash = 0xcbf29ce484222325L;
        hash = mix(hash, Long.toString(seed));
        hash = mix(hash, label);
        return hash;
    }

    private static long mix(long hash, final String text) {
        for (final byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= b & 0xffL;
            hash *= 0x100000001b3L;
        }
        hash ^= 0xffL;
        hash *= 0x100000001b3L;
        return hash;
    }

    private static String canonical(final Setup setup) {
        final StringBuilder builder = new StringBuilder();
        final Setup.Weapon weapon = setup.weapon();
        builder.append("W:").append(weapon.type().name()).append(':')
                .append(weapon.vanillaLevel()).append(':').append(weapon.fireAspect()).append(";E:");
        appendEnchants(builder, weapon.enchants());
        builder.append(";S:").append(setup.gearSet() == null ? "~" : setup.gearSet()).append(";A:");
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final ArmorPiece piece = setup.armor().get(slot);
            builder.append(slot.name()).append('=');
            if (piece == null) {
                builder.append('~');
            } else {
                builder.append(piece.material().name()).append(':').append(piece.protection()).append(':')
                        .append(piece.projectileProtection()).append(':').append(piece.thorns()).append(":E:");
                // Appended only when set, so every pre-Unbreaking setup keeps its matchup seed.
                if (piece.unbreaking() != 0) builder.append("U").append(piece.unbreaking()).append(':');
                appendEnchants(builder, piece.enchants());
            }
            builder.append(';');
        }
        return builder.toString();
    }

    private static void appendEnchants(final StringBuilder builder, final Map<String, Integer> enchants) {
        for (final Map.Entry<String, Integer> entry : enchants.entrySet()) {
            builder.append(entry.getKey()).append('=').append(entry.getValue()).append(',');
        }
    }

    private record Evaluation(double score, List<WinRate> rates) {}
    private record RandomBest(Setup best, double score) {}

    private static final class RunState {
        final SearchConfig config;
        final List<HistoryEntry> history = new ArrayList<>();
        Setup best;
        double bestScore = Double.NEGATIVE_INFINITY;
        List<WinRate> bestRates = List.of();
        int evaluations;
        int steps;

        RunState(final SearchConfig config) { this.config = config; }

        void updateBest(final Setup setup, final Evaluation evaluation) {
            best = setup;
            bestScore = evaluation.score;
            bestRates = List.copyOf(evaluation.rates);
        }
    }
}
