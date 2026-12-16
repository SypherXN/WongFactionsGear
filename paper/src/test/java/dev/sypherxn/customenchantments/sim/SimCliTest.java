package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimCliTest {

    private static SimTuning tuning;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(resourcesDir());
    }

    @Test
    void matchupMatchesTheApiAndIsDeterministic() throws Exception {
        final String aPath = examplesDir().resolve("sword-phantom.yml").toString();
        final String bPath = examplesDir().resolve("axe-yeti.yml").toString();
        final String[] args = {"matchup", "--a", aPath, "--b", bPath, "--trials", "200", "--seed", "7"};
        final Result first = run(args);
        assertEquals(0, first.status, first.err);
        assertEquals("", first.err);
        final Result second = run(args);
        assertEquals(0, second.status);
        assertEquals(first.out, second.out);

        final var a = ScenarioIO.readScenario(Path.of(aPath), tuning);
        final var b = ScenarioIO.readScenario(Path.of(bPath), tuning);
        final WinRate expected = new Matchup(tuning, DuelPolicy.DEFAULT, new MeleeResolver())
                .run(a.setup(), b.setup(), 200, 7L);
        final String expectedResult = String.format(Locale.ROOT,
                "Result: winsA=%d lossesA=%d draws=%d winsB=%d lossesB=%d pWinA=%.6f pWinB=%.6f pDraw=%.6f scoreA=%.6f scoreB=%.6f",
                expected.winsA(), expected.winsB(), expected.draws(), expected.winsB(), expected.winsA(),
                expected.pWinA(), expected.pWinB(), expected.pDraw(), expected.scoreA(), expected.scoreB());
        assertTrue(first.out.contains(expectedResult), first.out);
        assertTrue(first.out.contains("Trials: 200"));
        assertTrue(first.out.contains("Seed: 7"));
        assertTrue(first.out.contains("Time cap: 1200 ticks"));
        assertTrue(first.out.contains("Policy: stance=CROUCHING"));
        assertTrue(first.out.contains("melee-cadence=10 ticks (0.5s)"));
        assertTrue(first.out.contains("Inactive conditional effects: Rogue=inactive"));
        assertTrue(first.out.contains("Crouch=eligible"));
        assertTrue(first.out.contains("Model: " + ScenarioIO.MODEL_VERSION));
        assertTrue(first.out.contains("Roster: Rage"));
    }

    @Test
    void policyOverridesShowStanceAndTimeLimitChanges(@TempDir final Path temp) throws Exception {
        final Path aPath = examplesDir().resolve("sword-phantom.yml");
        final Path bPath = examplesDir().resolve("axe-yeti.yml");
        final Path crouch = temp.resolve("crouch.yml");
        Files.writeString(crouch, Files.readString(aPath) + """
                policy:
                  stance: CROUCHING
                  time-limit: 300
                """);
        final Result fromFile = run("matchup", "--a", crouch.toString(), "--b", bPath.toString(),
                "--trials", "20", "--seed", "2");
        assertEquals(0, fromFile.status, fromFile.err);
        assertTrue(fromFile.out.contains("Time cap: 300 ticks"), fromFile.out);
        assertTrue(fromFile.out.contains("stance=CROUCHING"), fromFile.out);
        assertTrue(fromFile.out.contains("Crouch=eligible"), fromFile.out);
        assertTrue(fromFile.out.contains("Rogue=inactive"), fromFile.out);

        final Result cliStanding = run("matchup", "--a", crouch.toString(), "--b", bPath.toString(),
                "--trials", "20", "--seed", "2", "--stance", "STANDING", "--time-limit", "400",
                "--bow-range", "12.5", "--bow-interval-ticks", "25");
        assertEquals(0, cliStanding.status, cliStanding.err);
        assertTrue(cliStanding.out.contains("Time cap: 400 ticks"));
        assertTrue(cliStanding.out.contains("stance=STANDING"));
        assertTrue(cliStanding.out.contains("Crouch=inactive"));
        assertTrue(cliStanding.out.contains("bow-range=12.5"));
        assertTrue(cliStanding.out.contains("bow-interval-ticks=25"));

        final Result cap = run("matchup", "--a", aPath.toString(), "--b", bPath.toString(),
                "--trials", "30", "--seed", "2", "--time-limit", "1");
        assertEquals(0, cap.status, cap.err);
        assertTrue(cap.out.contains("pDraw=1.000000"), cap.out);
        assertTrue(cap.out.contains("pWinA=0.000000"), cap.out);
        assertNotEquals(cap.out, fromFile.out);
    }

    @Test
    void slotCapRejectsAnOverCapMatchupOrSearchStartButAllowsCrystalLimit(@TempDir final Path temp) throws Exception {
        final String sword = examplesDir().resolve("sword-phantom.yml").toString();
        final Result baseMatch = run("matchup", "--a", sword, "--b", sword, "--trials", "1", "--seed", "1",
                "--ce-slot-cap", "9");
        assertEquals(2, baseMatch.status, baseMatch.err);
        assertTrue(baseMatch.err.contains("CE slot cap 9"), baseMatch.err);
        final String field = examplesDir().resolve("field-melee.yml").toString();
        final Path output = temp.resolve("best.yml");
        final Result baseSearch = run("search", "--field", field, "--start", sword, "--strategy", "hill-climb",
                "--budget", "1", "--trials", "1", "--seed", "1", "--out", output.toString(), "--ce-slot-cap", "9");
        assertEquals(2, baseSearch.status, baseSearch.err);
        assertTrue(baseSearch.err.contains("CE slot cap 9"), baseSearch.err);
        assertTrue(Files.notExists(output));
        final Result maxSearch = run("search", "--field", field, "--start", sword, "--strategy", "hill-climb",
                "--budget", "1", "--trials", "1", "--seed", "1", "--out", output.toString(), "--ce-slot-cap", "12");
        assertEquals(0, maxSearch.status, maxSearch.err);
        assertTrue(maxSearch.out.contains("CE slots per item: 12 (base 9, Slot Crystal max 12)"), maxSearch.out);
        assertEquals(12, ScenarioIO.readSetup(output, tuning).weapon().enchants().size());
    }

    @Test
    void invalidInputsFailNonZeroBeforeRunningTrials(@TempDir final Path temp) throws Exception {
        final Path missing = temp.resolve("missing.yml");
        final Result missingResult = run("matchup", "--a", missing.toString(), "--b",
                examplesDir().resolve("axe-yeti.yml").toString(), "--trials", "10", "--seed", "1");
        assertNotEquals(0, missingResult.status);
        assertTrue(missingResult.err.contains("file not found"), missingResult.err);

        final Path malformed = temp.resolve("malformed.yml");
        Files.writeString(malformed, "weapon: [broken\n");
        final Result malformedResult = run("matchup", "--a", malformed.toString(), "--b",
                examplesDir().resolve("axe-yeti.yml").toString(), "--trials", "10", "--seed", "1");
        assertNotEquals(0, malformedResult.status);
        assertTrue(malformedResult.err.contains("malformed YAML"), malformedResult.err);

        final Path unsupported = temp.resolve("unsupported.yml");
        Files.writeString(unsupported, "weapon:\n  type: NETHERITE_SWORD\n  enchants:\n    Vein Miner: 1\n");
        final Result unsupportedResult = run("matchup", "--a", unsupported.toString(), "--b",
                examplesDir().resolve("axe-yeti.yml").toString(), "--trials", "10", "--seed", "1");
        assertNotEquals(0, unsupportedResult.status);
        assertTrue(unsupportedResult.err.contains("Vein Miner"), unsupportedResult.err);

        final Path bow = temp.resolve("bow.yml");
        Files.writeString(bow, "weapon:\n  type: BOW\n");
        final Result mixed = run("matchup", "--a", bow.toString(), "--b",
                examplesDir().resolve("sword-phantom.yml").toString(), "--trials", "10", "--seed", "1");
        assertNotEquals(0, mixed.status);
        assertTrue(mixed.err.contains("melee-vs-bow"), mixed.err);

        final Result unknownOption = run("matchup", "--a", "x", "--nope", "1");
        assertNotEquals(0, unknownOption.status);
        assertTrue(unknownOption.err.contains("unknown option"), unknownOption.err);
    }

    private static Result run(final String... args) {
        final var out = new ByteArrayOutputStream();
        final var err = new ByteArrayOutputStream();
        final int status;
        try (var outStream = new PrintStream(out, true, StandardCharsets.UTF_8);
             var errStream = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            status = SimMain.run(args, outStream, errStream, resourcesDir());
        }
        return new Result(status, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private static Path resourcesDir() {
        final Path root = Path.of("paper", "src", "main", "resources");
        return Files.isRegularFile(root.resolve("Enchantments.yml")) ? root : Path.of("src", "main", "resources");
    }

    private static Path examplesDir() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }

    private record Result(int status, String out, String err) {}
}
