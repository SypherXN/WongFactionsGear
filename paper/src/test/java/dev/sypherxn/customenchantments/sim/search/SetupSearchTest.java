package dev.sypherxn.customenchantments.sim.search;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;
import dev.sypherxn.customenchantments.sim.search.SearchResult.HistoryEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupSearchTest {

    private static SimTuning tuning;
    private static SetupSpace space;
    private static Setup opponent;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(resourcesDir());
        space = new SetupSpace(tuning);
        opponent = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD)));
    }

    @Test
    void randomSearchSamplesLegalSetupsHonorsBudgetAndReproduces() {
        final Setup secondOpponent = space.validate(new Setup(new Weapon(WeaponType.DIAMOND_AXE)));
        final List<Setup> evaluated = new ArrayList<>();
        final SetupSearch.Evaluator evaluator = (candidate, opp, trials, seed) -> {
            space.validateMatchup(candidate, opp);
            evaluated.add(candidate);
            final int wins = 5;
            return new WinRate(wins, 5, 0);
        };
        final SearchConfig config = new SearchConfig(Strategy.RANDOM, 5, 10, 42L,
                List.of(opponent, secondOpponent), null, DuelPolicy.DEFAULT);
        final SearchResult first = SetupSearch.run(space, config, evaluator);
        assertEquals(5, first.evaluations());
        assertEquals(5, first.history().size());
        assertTrue(first.history().stream().allMatch(entry -> entry.strategy() == Strategy.RANDOM));
        assertEquals(5 * 2, evaluated.size());
        evaluated.forEach(space::validate);

        final List<Setup> secondEvaluated = new ArrayList<>();
        final SearchResult second = SetupSearch.run(space, config, (candidate, opp, trials, seed) -> {
            space.validateMatchup(candidate, opp);
            secondEvaluated.add(candidate);
            return new WinRate(5, 5, 0);
        });
        assertEquals(first, second);
        assertEquals(evaluated, secondEvaluated);
        assertEquals(0.5, first.score());
        assertEquals(2, first.opponents().size());
        assertEquals(10, first.opponents().get(0).rate().trials());
    }

    @Test
    void scoreIsMinimumPWinAndDrawsCountHalfCredit() {
        final Setup other = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_AXE)));
        final Setup candidate = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD)));
        final SetupSearch.Evaluator losingOne = (cand, opp, trials, seed) ->
                opp.equals(opponent) ? new WinRate(9, 1, 0) : new WinRate(2, 8, 0);
        final SearchConfig config = new SearchConfig(Strategy.RANDOM, 1, 10, 3L,
                List.of(opponent, other), null, DuelPolicy.DEFAULT);
        final SearchResult result = SetupSearch.run(space, config, losingOne);
        assertEquals(0.2, result.score(), 1e-12);
        assertEquals(0.9, result.opponents().get(0).rate().scoreA(), 1e-12);
        assertEquals(0.2, result.opponents().get(1).rate().scoreA(), 1e-12);

        final SetupSearch.Evaluator drawHalf = (cand, opp, trials, seed) ->
                opp.equals(opponent) ? new WinRate(0, 0, 10) : new WinRate(5, 5, 0);
        final SearchResult drawResult = SetupSearch.run(space, config, drawHalf);
        assertEquals(0.5, drawResult.opponents().get(0).rate().scoreA(), 1e-12);
        assertEquals(0.5, drawResult.score(), 1e-12);
    }

    @Test
    void hillClimbNeverAcceptsLowerScoreAndBestIsAtLeastStart() {
        final Setup start = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD)));
        final SetupSearch.Evaluator evaluator = (candidate, opp, trials, seed) -> {
            final int enchants = totalEnchants(candidate);
            final int wins = Math.min(trials, enchants);
            return new WinRate(wins, trials - wins, 0);
        };
        final SearchConfig config = new SearchConfig(Strategy.HILL_CLIMB, 7, 10, 55L,
                List.of(opponent), start, DuelPolicy.DEFAULT);
        final SearchResult result = SetupSearch.run(space, config, evaluator);
        assertEquals(7, result.evaluations());
        assertEquals(6, result.steps());
        assertEquals(7, result.history().size());
        assertTrue(result.history().stream().allMatch(entry -> entry.strategy() == Strategy.HILL_CLIMB));
        double current = result.history().getFirst().score();
        for (int i = 1; i < result.history().size(); i++) {
            final HistoryEntry entry = result.history().get(i);
            if (entry.accepted()) {
                assertTrue(entry.score() >= current, "hill-climb accepted a lower score");
                current = entry.score();
            } else {
                assertTrue(entry.score() < current, "lower score must be the only rejection reason");
            }
        }
        assertTrue(result.score() >= result.history().getFirst().score());
        assertTrue(totalEnchants(result.best()) >= totalEnchants(start));
        space.validate(result.best());
        final SearchResult repeat = SetupSearch.run(space, config, evaluator);
        assertEquals(result, repeat);
    }

    @Test
    void equalScoresFollowTheDocumentedPlateauAcceptanceRule() {
        final Setup start = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD)));
        final Setup neighbor = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 1, Map.of())));
        final Setup second = space.validate(new Setup(new Weapon(WeaponType.DIAMOND_SWORD, 2, Map.of())));
        final ArrayDeque<Setup> proposals = new ArrayDeque<>(List.of(neighbor, second));
        final SetupSearch.Evaluator constant = (candidate, opp, trials, seed) -> new WinRate(0, 0, trials);
        final SearchConfig config = new SearchConfig(Strategy.HILL_CLIMB, 3, 5, 9L,
                List.of(opponent), start, DuelPolicy.DEFAULT);
        final SearchResult result = SetupSearch.run(space, config, constant, (current, random) -> proposals.poll());
        assertEquals(3, result.evaluations());
        assertEquals(2, result.steps());
        assertTrue(result.history().get(1).accepted(), "equal score is accepted for plateau traversal");
        assertTrue(result.history().get(2).accepted(), "equal score is accepted for plateau traversal");
        assertEquals(0.5, result.score(), 1e-12);
        assertEquals(start, result.best(), "equal scores keep the earliest best setup");
    }

    @Test
    void invalidMutationsAreSkippedWithoutConsumingAnEvaluation() {
        final Setup start = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD)));
        final Setup invalid = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Vein Miner", 1)));
        final Setup valid1 = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 1, Map.of())));
        final Setup valid2 = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 2, Map.of())));
        final ArrayDeque<Setup> proposals = new ArrayDeque<>(List.of(invalid, valid1, valid2));
        final SetupSearch.Evaluator constant = (candidate, opp, trials, seed) -> new WinRate(5, 5, 0);
        final SearchConfig config = new SearchConfig(Strategy.HILL_CLIMB, 3, 10, 17L,
                List.of(opponent), start, DuelPolicy.DEFAULT);
        final SearchResult result = SetupSearch.run(space, config, constant, (current, random) -> proposals.poll());
        assertEquals(3, result.evaluations(), "the invalid proposal must not consume an evaluation");
        assertEquals(2, result.steps());
        assertEquals(3, result.history().size());
        assertTrue(result.history().stream().noneMatch(entry -> entry.setup().equals(invalid)));
        assertTrue(result.history().stream().anyMatch(entry -> entry.setup().equals(valid2)));
    }

    @Test
    void matchupSeedsDependOnlyOnSeedCandidateAndOpponentAndRepeatedEvaluationIsStable() {
        final Setup candidate = space.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 1, Map.of("Rage", 1))));
        final Setup otherOpponent = space.validate(new Setup(new Weapon(WeaponType.DIAMOND_AXE)));
        final long seed = SetupSearch.matchupSeed(1234L, candidate, opponent);
        assertEquals(seed, SetupSearch.matchupSeed(1234L, candidate, opponent));
        assertNotEquals(seed, SetupSearch.matchupSeed(1235L, candidate, opponent));
        assertNotEquals(seed, SetupSearch.matchupSeed(1234L, candidate, otherOpponent));
        assertNotEquals(seed, SetupSearch.matchupSeed(1234L, otherOpponent, opponent));

        final List<Call> calls = new ArrayList<>();
        final SetupSearch.Evaluator evaluator = (cand, opp, trials, callSeed) -> {
            calls.add(new Call(cand, opp, callSeed));
            final int a = Math.floorMod(callSeed, trials + 1);
            final int b = Math.floorMod(callSeed >>> 8, trials + 1);
            final int draws = Math.max(0, trials - a - b);
            return new WinRate(a, b, draws);
        };
        final SearchConfig config = new SearchConfig(Strategy.BOTH, 2, 10, 88L,
                List.of(opponent, otherOpponent), null, DuelPolicy.DEFAULT);
        final SearchResult result = SetupSearch.run(space, config, evaluator);
        assertTrue(result.history().stream().filter(entry -> entry.strategy() == Strategy.RANDOM).count() == 2);
        Setup randomBest = null;
        double randomBestScore = Double.NEGATIVE_INFINITY;
        for (final HistoryEntry entry : result.history()) {
            if (entry.strategy() == Strategy.RANDOM && entry.score() > randomBestScore) {
                randomBest = entry.setup();
                randomBestScore = entry.score();
            }
        }
        assertTrue(randomBest != null);
        final Setup chosenRandomBest = randomBest;
        final List<HistoryEntry> repeats = result.history().stream()
                .filter(entry -> entry.setup().equals(chosenRandomBest)).toList();
        assertTrue(repeats.size() >= 2, "hill-climb re-evaluates the best random start");
        assertEquals(repeats.get(0).score(), repeats.get(1).score());
        final Map<CallKey, Set<Long>> seedsByPair = calls.stream().collect(Collectors.groupingBy(
                call -> new CallKey(call.candidate(), call.opponent()),
                Collectors.mapping(Call::seed, Collectors.toSet())));
        assertTrue(seedsByPair.values().stream().allMatch(seeds -> seeds.size() == 1));
        for (final Call call : calls) {
            assertEquals(SetupSearch.matchupSeed(88L, call.candidate(), call.opponent()), call.seed());
        }

        final List<Long> trialSeeds = new ArrayList<>();
        final SetupSearch.Evaluator trialEvaluator = (cand, opp, trials, callSeed) -> {
            trialSeeds.add(callSeed);
            return new WinRate(trials, 0, 0);
        };
        final SearchConfig sameCandidatesMoreTrials = new SearchConfig(Strategy.RANDOM, 2, 20, 88L,
                List.of(opponent, otherOpponent), null, DuelPolicy.DEFAULT);
        SetupSearch.run(space, sameCandidatesMoreTrials, trialEvaluator);
        final List<Long> firstSeeds = calls.stream().filter(call -> call.candidate().equals(chosenRandomBest)).map(Call::seed).toList();
        assertTrue(firstSeeds.stream().allMatch(trialSeeds::contains));
    }

    @Test
    void smallRealMeleeFieldSearchReturnsALegalBestSetupWithBreakdown() throws Exception {
        final Path examples = examplesDir();
        final Setup sword = ScenarioIO.readSetup(examples.resolve("sword-phantom.yml"), tuning);
        final Setup axe = ScenarioIO.readSetup(examples.resolve("axe-yeti.yml"), tuning);
        final SearchConfig config = new SearchConfig(Strategy.RANDOM, 2, 5, 11L,
                List.of(sword, axe), null, DuelPolicy.DEFAULT);
        final SearchResult result = SetupSearch.run(space, config, SetupSearch.matchups(tuning, DuelPolicy.DEFAULT));
        space.validate(result.best());
        assertEquals(2, result.evaluations());
        assertEquals(2, result.opponents().size());
        double min = 1.0;
        for (final var opponentResult : result.opponents()) {
            assertEquals(5, opponentResult.rate().trials());
            min = Math.min(min, opponentResult.rate().scoreA());
        }
        assertEquals(min, result.score(), 1e-12);
        assertFalse(result.history().isEmpty());
    }

    private static int totalEnchants(final Setup setup) {
        int total = setup.weapon().enchants().size();
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var piece = setup.armor().get(slot);
            if (piece != null) total += piece.enchants().size();
        }
        return total;
    }

    private record Call(Setup candidate, Setup opponent, long seed) {}
    private record CallKey(Setup candidate, Setup opponent) {}

    private static Path resourcesDir() {
        final Path root = Path.of("paper", "src", "main", "resources");
        return Files.isRegularFile(root.resolve("Enchantments.yml")) ? root : Path.of("src", "main", "resources");
    }

    private static Path examplesDir() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }
}
