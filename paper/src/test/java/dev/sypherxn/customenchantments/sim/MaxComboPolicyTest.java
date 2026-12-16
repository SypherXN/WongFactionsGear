package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.PolicyPatch;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The {@code max-combo} policy key: YAML, writer, merge, summary, and both CLI commands. */
class MaxComboPolicyTest {

    private static SimTuning tuning;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(Path.of("src", "main", "resources"));
    }

    private static Path examples() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }

    private static Path scenario(final Path dir, final String policyBlock) throws Exception {
        final Path file = dir.resolve("s" + Math.abs(policyBlock.hashCode()) + ".yml");
        Files.writeString(file, "name: probe\n" + policyBlock + "weapon:\n  type: NETHERITE_SWORD\n");
        return file;
    }

    @Test
    void theDefaultIsFourAndTheKeyIsReadFromSetupAndFieldPolicies(@TempDir final Path dir) throws Exception {
        assertEquals(4, ScenarioIO.readScenario(scenario(dir, ""), tuning).policy().maxCombo());
        assertEquals(2, ScenarioIO.readScenario(scenario(dir, "policy:\n  max-combo: 2\n"), tuning).policy().maxCombo());
        final Path field = dir.resolve("field.yml");
        Files.writeString(field, """
                name: f
                policy:
                  max-combo: 3
                setups:
                  - name: one
                    weapon:
                      type: NETHERITE_AXE
                """);
        assertEquals(3, ScenarioIO.readField(field, tuning).policy().maxCombo());
    }

    @Test
    void outOfRangeAndMalformedValuesFailWithTheKeyName(@TempDir final Path dir) throws Exception {
        for (final String bad : new String[]{"0", "5", "-1", "2.5", "many", "true", "[2]"}) {
            final Path file = scenario(dir, "policy:\n  max-combo: " + bad + "\n");
            final var ex = assertThrows(IllegalArgumentException.class, () -> ScenarioIO.readScenario(file, tuning), bad);
            assertTrue(ex.getMessage().contains("max-combo"), ex.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> ScenarioIO.policyPatchFromOptions(
                null, null, null, null, null, null, null, null, "0"));
        assertThrows(IllegalArgumentException.class, () -> ScenarioIO.policyPatchFromOptions(
                null, null, null, null, null, null, null, null, "5"));
        assertThrows(IllegalArgumentException.class, () -> ScenarioIO.policyPatchFromOptions(
                null, null, null, null, null, null, null, null, "x"));
        assertEquals(1, ScenarioIO.policyPatchFromOptions(null, null, null, null, null, null, null, null, "1")
                .apply(DuelPolicy.DEFAULT).maxCombo());
    }

    @Test
    void theWriterEmitsTheKeyAndTheRoundTripPreservesIt(@TempDir final Path dir) throws Exception {
        final var policy = new DuelPolicy(DuelPolicy.Stance.CROUCHING, DuelPolicy.DEFAULT.bow(), 333, 3);
        final Path out = dir.resolve("out.yml");
        ScenarioIO.writeSetup(out, "round", ScenarioIO.readSetup(examples().resolve("sword-phantom.yml"), tuning), policy);
        assertTrue(Files.readString(out).contains("max-combo: 3"));
        assertEquals(policy, ScenarioIO.readScenario(out, tuning).policy());
    }

    @Test
    void mergeKeepsAgreeingValuesRejectsConflictsAndTheSummaryShowsTheCap() {
        final PolicyPatch two = ScenarioIO.policyPatchFromOptions(null, null, null, null, null, null, null, null, "2");
        final PolicyPatch three = ScenarioIO.policyPatchFromOptions(null, null, null, null, null, null, null, null, "3");
        assertEquals(2, two.merge(PolicyPatch.EMPTY).maxCombo());
        assertEquals(2, PolicyPatch.EMPTY.merge(two).maxCombo());
        assertEquals(2, two.merge(two).maxCombo());
        final var ex = assertThrows(IllegalArgumentException.class, () -> two.merge(three));
        assertTrue(ex.getMessage().contains("max-combo"), ex.getMessage());
        assertEquals(DuelPolicy.DEFAULT, PolicyPatch.EMPTY.apply(DuelPolicy.DEFAULT));
        assertEquals(2, two.apply(DuelPolicy.DEFAULT).maxCombo());
        assertTrue(ScenarioIO.policySummary(DuelPolicy.DEFAULT).contains("max-combo=4"));
        assertTrue(ScenarioIO.policySummary(two.apply(DuelPolicy.DEFAULT)).contains("max-combo=2"));
    }

    @Test
    void theMatchupCommandAcceptsTheFlagShowsItAndLetsItOverrideTheFiles() {
        final String a = examples().resolve("sword-phantom.yml").toString();
        final String b = examples().resolve("axe-yeti.yml").toString();
        final Result byDefault = run("matchup", "--a", a, "--b", b, "--trials", "200", "--seed", "1");
        final Result single = run("matchup", "--a", a, "--b", b, "--trials", "200", "--seed", "1", "--max-combo", "1");
        assertEquals(0, byDefault.status, byDefault.err);
        assertEquals(0, single.status, single.err);
        assertTrue(byDefault.out.contains("max-combo=4"), byDefault.out);
        assertTrue(single.out.contains("max-combo=1"), single.out);
        assertNotEquals(winsLine(byDefault), winsLine(single));
        assertEquals(winsLine(single), winsLine(run("matchup", "--a", a, "--b", b, "--trials", "200", "--seed", "1",
                "--max-combo", "1")));

        for (final String bad : new String[]{"0", "5", "abc"}) {
            final Result failed = run("matchup", "--a", a, "--b", b, "--trials", "5", "--seed", "1", "--max-combo", bad);
            assertEquals(2, failed.status, bad);
            assertTrue(failed.err.contains("max-combo"), failed.err);
        }
    }

    @Test
    void aSetupFilesCapIsUsedAndTheCommandLineWins(@TempDir final Path dir) throws Exception {
        final Path capped = scenario(dir, "policy:\n  max-combo: 2\n");
        final String other = examples().resolve("axe-yeti.yml").toString();
        final Result fromFile = run("matchup", "--a", capped.toString(), "--b", other, "--trials", "10", "--seed", "1");
        assertTrue(fromFile.out.contains("max-combo=2"), fromFile.out);
        final Result overridden = run("matchup", "--a", capped.toString(), "--b", other, "--trials", "10", "--seed", "1",
                "--max-combo", "3");
        assertTrue(overridden.out.contains("max-combo=3"), overridden.out);
    }

    @Test
    void theSearchCommandReadsTheCapFromTheFieldPolicy(@TempDir final Path dir) throws Exception {
        final Path field = dir.resolve("field.yml");
        Files.writeString(field, """
                name: capped
                policy:
                  max-combo: 2
                setups:
                  - name: phantom
                    weapon:
                      type: NETHERITE_SWORD
                      sharpness: 5
                """);
        final Path out = dir.resolve("best.yml");
        final Result result = run("search", "--field", field.toString(), "--strategy", "random", "--budget", "2",
                "--trials", "6", "--seed", "4", "--out", out.toString());
        assertEquals(0, result.status, result.err);
        assertTrue(result.out.contains("max-combo=2"), result.out);
        assertTrue(Files.readString(out).contains("max-combo: 2"));
        assertEquals(2, ScenarioIO.readScenario(out, tuning).policy().maxCombo());
    }

    private static String winsLine(final Result result) {
        return result.out.lines().filter(line -> line.startsWith("Wins A:")).findFirst().orElseThrow();
    }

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

    private record Result(int status, String out, String err) {}
}
