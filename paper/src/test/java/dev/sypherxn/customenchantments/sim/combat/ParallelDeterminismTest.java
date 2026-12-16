package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.SimMain;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.FieldEntry;
import dev.sypherxn.customenchantments.sim.search.SearchConfig;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;
import dev.sypherxn.customenchantments.sim.search.SearchResult;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** More threads only make runs faster: results, histories and CLI output never change. */
class ParallelDeterminismTest {

    private static final int[] THREADS = {1, 2, 3, 8};

    private static Path examples() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }

    private static Setup sample(final String name) throws Exception {
        return ScenarioIO.readSetup(examples().resolve(name + ".yml"), TUNING);
    }

    private static Matchup matchup(final int threads) {
        return new Matchup(TUNING, DuelPolicy.DEFAULT, new CombatResolver(), threads);
    }

    // ---- Matchup ----

    @Test
    void meleeAndBowMatchupsGiveIdenticalResultsForEveryThreadCount() throws Exception {
        final Setup[][] pairs = {
                {sample("sword-phantom"), sample("axe-yeti")},
                {sample("bow-sniper"), sample("bow-poison")},
                {sample("bow-blast"), sample("bow-tank")}};
        for (final Setup[] pair : pairs) {
            final WinRate sequential = new Matchup(TUNING, DuelPolicy.DEFAULT, new CombatResolver())
                    .run(pair[0], pair[1], 600, 20260101L);
            assertEquals(600, sequential.winsA() + sequential.winsB() + sequential.draws());
            for (final int threads : THREADS) {
                assertEquals(sequential, matchup(threads).run(pair[0], pair[1], 600, 20260101L),
                        pair[0].weapon().type() + " threads=" + threads);
            }
            assertEquals(sequential, matchup(Runtime.getRuntime().availableProcessors())
                    .run(pair[0], pair[1], 600, 20260101L));
            // Swapping the sides still mirrors the counts under parallelism.
            final WinRate swapped = matchup(4).run(pair[1], pair[0], 600, 20260101L);
            assertEquals(sequential.winsA(), swapped.winsB());
            assertEquals(sequential.winsB(), swapped.winsA());
        }
    }

    @Test
    void theDocumentedFixedSeedResultHoldsAcrossThreadCounts() throws Exception {
        // The numbers pinned in docs/combat-sim.md (seed 1, 200 trials), reproduced on 1 and on 4 threads.
        for (final int threads : new int[]{1, 4}) {
            assertEquals(new WinRate(103, 95, 2),
                    matchup(threads).run(sample("sword-phantom"), sample("axe-yeti"), 200, 1L));
        }
    }

    @Test
    void trialCountsAcrossTheChunkBoundaryAndRepeatedParallelRunsAreStable() {
        final Setup sword = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 3, java.util.Map.of()));
        final Setup axe = new Setup(new Weapon(WeaponType.DIAMOND_AXE));
        for (final int trials : new int[]{1, 2, 16_383, 16_384, 16_385, 40_000}) {
            final WinRate one = matchup(1).run(sword, axe, trials, 7L);
            assertEquals(one, matchup(4).run(sword, axe, trials, 7L), "trials=" + trials);
            assertEquals(trials, one.winsA() + one.winsB() + one.draws());
        }
        final Matchup parallel = matchup(6);
        final WinRate first = parallel.run(sword, axe, 5_000, 99L);
        for (int run = 0; run < 5; run++) assertEquals(first, parallel.run(sword, axe, 5_000, 99L));
        assertNotEquals(first, parallel.run(sword, axe, 5_000, 100L));
    }

    @Test
    void threadCountsAreValidatedAndWithThreadsKeepsTheModel() {
        assertEquals(1, new Matchup(TUNING).threads());
        assertEquals(1, new Matchup(TUNING, DuelPolicy.DEFAULT, new CombatResolver()).threads());
        for (final int bad : new int[]{0, -1, Parallel.MAX_THREADS + 1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Matchup(TUNING, DuelPolicy.DEFAULT, new CombatResolver(), bad));
        }
        assertEquals(4, new Matchup(TUNING).withThreads(4).threads());
        final Setup sword = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
        final Setup axe = new Setup(new Weapon(WeaponType.NETHERITE_AXE));
        assertEquals(new Matchup(TUNING).run(sword, axe, 300, 3L), new Matchup(TUNING).withThreads(4).run(sword, axe, 300, 3L));
        assertTrue(Parallel.defaultThreads() >= 1 && Parallel.defaultThreads() <= Parallel.MAX_THREADS);
    }

    // ---- the loop helper ----

    @Test
    void forEachVisitsEveryIndexOnceRunsOneThreadInlineAndSurvivesNesting() {
        final Thread caller = Thread.currentThread();
        final var inline = new AtomicIntegerArray(10);
        Parallel.forEach(1, 10, i -> {
            assertEquals(caller, Thread.currentThread());
            inline.incrementAndGet(i);
        });
        for (int i = 0; i < 10; i++) assertEquals(1, inline.get(i));

        final var visits = new AtomicIntegerArray(1_000);
        Parallel.forEach(4, 1_000, visits::incrementAndGet);
        for (int i = 0; i < 1_000; i++) assertEquals(1, visits.get(i), "index " + i);

        final var nested = new AtomicIntegerArray(50 * 50);
        Parallel.forEach(4, 50, outer -> Parallel.forEach(4, 50, inner -> nested.incrementAndGet(outer * 50 + inner)));
        for (int i = 0; i < nested.length(); i++) assertEquals(1, nested.get(i));

        Parallel.forEach(4, 0, i -> { throw new AssertionError("no indices"); });
        assertThrows(IllegalArgumentException.class, () -> Parallel.forEach(0, 5, i -> {}));
        assertThrows(IllegalStateException.class, () -> Parallel.forEach(4, 100, i -> {
            if (i == 37) throw new IllegalStateException("boom");
        }));
    }

    // ---- search ----

    private static void assertSameSearch(final SearchResult expected, final SearchResult actual, final String label) {
        assertEquals(expected.best(), actual.best(), label);
        assertEquals(expected.score(), actual.score(), label);
        assertEquals(expected.opponents(), actual.opponents(), label);
        assertEquals(expected.history(), actual.history(), label);
        assertEquals(expected.evaluations(), actual.evaluations(), label);
        assertEquals(expected.steps(), actual.steps(), label);
    }

    private static SearchResult search(final List<Setup> field, final DuelPolicy policy, final Strategy strategy,
                                       final int budget, final int threads) {
        final var config = new SearchConfig(strategy, budget, 12, 5L, field, null, policy, threads);
        return SetupSearch.run(new SetupSpace(TUNING), config, SetupSearch.matchups(TUNING, policy, threads));
    }

    @Test
    void searchIsIdenticalForEveryThreadCountInEveryStrategyMeleeAndBow() throws Exception {
        final var melee = ScenarioIO.readField(examples().resolve("field-melee.yml"), TUNING);
        final var bow = ScenarioIO.readField(examples().resolve("field-bow.yml"), TUNING);
        for (final var field : List.of(melee, bow)) {
            final List<Setup> setups = field.entries().stream().map(FieldEntry::setup).toList();
            for (final Strategy strategy : Strategy.values()) {
                final SearchResult sequential = search(setups, field.policy(), strategy, 6, 1);
                assertEquals(1, sequential.config().threads());
                for (final int threads : new int[]{2, 5}) {
                    final SearchResult parallel = search(setups, field.policy(), strategy, 6, threads);
                    assertEquals(threads, parallel.config().threads());
                    assertSameSearch(sequential, parallel, field.name() + " " + strategy + " threads=" + threads);
                }
                assertSameSearch(sequential, search(setups, field.policy(), strategy, 6, 5), "repeat");
            }
        }
    }

    @Test
    void theSevenArgumentConfigStaysSequential() throws Exception {
        final var field = ScenarioIO.readField(examples().resolve("field-melee.yml"), TUNING);
        final List<Setup> setups = field.entries().stream().map(FieldEntry::setup).toList();
        final var config = new SearchConfig(Strategy.RANDOM, 3, 8, 1L, setups, null, field.policy());
        assertEquals(1, config.threads());
        assertThrows(IllegalArgumentException.class,
                () -> new SearchConfig(Strategy.RANDOM, 3, 8, 1L, setups, null, field.policy(), 0));
        final SearchResult result = SetupSearch.run(new SetupSpace(TUNING), config,
                SetupSearch.matchups(TUNING, field.policy()));
        assertEquals(3, result.evaluations());
        final var parallelConfig = new SearchConfig(Strategy.RANDOM, 3, 8, 1L, setups, null, field.policy(), 4);
        assertSameSearch(result, SetupSearch.run(new SetupSpace(TUNING), parallelConfig,
                SetupSearch.matchups(TUNING, field.policy(), 4)), "seven-arg vs four threads");
    }

    // ---- CLI ----

    private record Result(int status, String out, String err) {}

    private static Result run(final String... args) {
        final var out = new ByteArrayOutputStream();
        final var err = new ByteArrayOutputStream();
        final int status;
        try (var outStream = new PrintStream(out, true, StandardCharsets.UTF_8);
             var errStream = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            status = SimMain.run(args, outStream, errStream, Path.of("src", "main", "resources"));
        }
        return new Result(status, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void theThreadsFlagIsParsedValidatedAndNeverChangesTheOutput(@TempDir final Path dir) throws Exception {
        final String a = examples().resolve("sword-phantom.yml").toString();
        final String b = examples().resolve("axe-yeti.yml").toString();
        final Result byDefault = run("matchup", "--a", a, "--b", b, "--trials", "300", "--seed", "2");
        final Result one = run("matchup", "--a", a, "--b", b, "--trials", "300", "--seed", "2", "--threads", "1");
        final Result four = run("matchup", "--a", a, "--b", b, "--trials", "300", "--seed", "2", "--threads", "4");
        assertEquals(0, byDefault.status, byDefault.err);
        assertEquals(0, one.status, one.err);
        assertEquals(0, four.status, four.err);
        assertEquals(one.out, four.out);
        assertEquals(one.out, byDefault.out);

        for (final String bad : new String[]{"0", "-2", "257", "many", "2.5"}) {
            final Result failed = run("matchup", "--a", a, "--b", b, "--trials", "5", "--seed", "1", "--threads", bad);
            assertEquals(2, failed.status, bad);
            assertTrue(failed.err.contains("--threads"), failed.err);
        }
        final Result failedSearch = run("search", "--field", examples().resolve("field-melee.yml").toString(),
                "--budget", "1", "--trials", "2", "--seed", "1", "--out", dir.resolve("x.yml").toString(),
                "--threads", "0");
        assertEquals(2, failedSearch.status);
        assertTrue(failedSearch.err.contains("--threads"), failedSearch.err);
        assertTrue(Files.notExists(dir.resolve("x.yml")));

        final String field = examples().resolve("field-bow.yml").toString();
        final Result s1 = run("search", "--field", field, "--strategy", "both", "--budget", "3", "--trials", "10",
                "--seed", "3", "--out", dir.resolve("a.yml").toString(), "--threads", "1");
        final Result s4 = run("search", "--field", field, "--strategy", "both", "--budget", "3", "--trials", "10",
                "--seed", "3", "--out", dir.resolve("b.yml").toString(), "--threads", "4");
        assertEquals(0, s1.status, s1.err);
        assertEquals(0, s4.status, s4.err);
        assertEquals(s1.out, s4.out);
        assertEquals(Files.readString(dir.resolve("a.yml")), Files.readString(dir.resolve("b.yml")));
    }
}
