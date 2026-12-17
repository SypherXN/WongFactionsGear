package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.Field;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.FieldEntry;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimSearchCliTest {

    private static SimTuning tuning;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(resourcesDir());
    }

    @Test
    void searchCommandWritesReloadableBestSetupReproducesRatesAndIsDeterministic(@TempDir final Path temp) throws Exception {
        final Path fieldPath = examplesDir().resolve("field-melee.yml");
        final Path outPath = temp.resolve("best.yml");
        final String[] args = {"search", "--field", fieldPath.toString(), "--strategy", "both",
                "--budget", "2", "--trials", "8", "--seed", "3", "--out", outPath.toString()};
        final Result first = run(args);
        assertEquals(0, first.status, first.err);
        assertEquals("", first.err);
        assertTrue(first.out.contains("Strategy: BOTH"), first.out);
        assertTrue(first.out.contains("Budget: 2"), first.out);
        assertTrue(first.out.contains("Seed: 3"), first.out);
        assertTrue(first.out.contains("Worst-case score: "), first.out);
        assertTrue(first.out.contains("Evaluations: 4"), first.out);
        assertTrue(first.out.contains("Steps: 1"), first.out);
        assertTrue(first.out.contains("Policy: stance=CROUCHING"), first.out);
        assertTrue(first.out.contains("melee-cadence=10 ticks (0.5s)"), first.out);
        assertTrue(first.out.contains("Inactive conditional effects: Rogue=inactive"), first.out);
        assertTrue(first.out.contains("Crouch=eligible"), first.out);
        assertTrue(first.out.contains("vs sword-phantom:"), first.out);
        assertTrue(first.out.contains("vs axe-yeti:"), first.out);
        assertTrue(first.out.contains("Best setup written."), first.out);

        final Result second = run(args);
        assertEquals(0, second.status, second.err);
        assertEquals(first.out, second.out);

        final Field field = ScenarioIO.readField(fieldPath, tuning);
        final ScenarioIO.Scenario best = ScenarioIO.readScenario(outPath, tuning);
        new SetupSpace(tuning).validate(best.setup());
        assertEquals(field.policy(), best.policy());
        final var match = new Matchup(tuning, field.policy(), new MeleeResolver());
        for (final FieldEntry entry : field.entries()) {
            final long seed = SetupSearch.matchupSeed(3L, best.setup(), entry.setup());
            final WinRate rate = match.run(best.setup(), entry.setup(), 8, seed);
            final String expected = String.format(Locale.ROOT,
                    "vs %s: winsA=%d lossesA=%d draws=%d winsB=%d lossesB=%d pWinA=%.6f pWinB=%.6f pDraw=%.6f scoreA=%.6f",
                    entry.name(), rate.winsA(), rate.winsB(), rate.draws(), rate.winsB(), rate.winsA(),
                    rate.pWinA(), rate.pWinB(), rate.pDraw(), rate.scoreA());
            assertTrue(first.out.contains(expected), "missing " + expected + " in:\n" + first.out);
        }
    }

    @Test
    void hillClimbStrategyAcceptsAProvidedStart(@TempDir final Path temp) throws Exception {
        final Path fieldPath = examplesDir().resolve("field-melee.yml");
        final Path startPath = examplesDir().resolve("sword-phantom.yml");
        final Path outPath = temp.resolve("hill-best.yml");
        final Result result = run("search", "--field", fieldPath.toString(), "--strategy", "hill-climb",
                "--budget", "1", "--trials", "5", "--seed", "1", "--start", startPath.toString(),
                "--out", outPath.toString());
        assertEquals(0, result.status, result.err);
        assertTrue(result.out.contains("Strategy: HILL_CLIMB"), result.out);
        assertTrue(result.out.contains("Evaluations: 1"), result.out);
        assertTrue(Files.isRegularFile(outPath));
        new SetupSpace(tuning).validate(ScenarioIO.readSetup(outPath, tuning));
    }

    @Test
    void invalidStrategyFieldAndStartFailNonZero(@TempDir final Path temp) throws Exception {
        final Path fieldPath = examplesDir().resolve("field-melee.yml");
        final Path outPath = temp.resolve("unused.yml");

        final Result badStrategy = run("search", "--field", fieldPath.toString(), "--strategy", "nonsense",
                "--budget", "1", "--trials", "2", "--seed", "1", "--out", outPath.toString());
        assertNotEquals(0, badStrategy.status);
        assertTrue(badStrategy.err.contains("invalid --strategy"), badStrategy.err);

        final Path missingField = temp.resolve("missing-field.yml");
        final Result missing = run("search", "--field", missingField.toString(), "--strategy", "both",
                "--budget", "1", "--trials", "2", "--seed", "1", "--out", outPath.toString());
        assertNotEquals(0, missing.status);
        assertTrue(missing.err.contains("file not found"), missing.err);

        final Path malformedField = temp.resolve("bad-field.yml");
        Files.writeString(malformedField, "setups: [nope\n");
        final Result malformed = run("search", "--field", malformedField.toString(), "--strategy", "both",
                "--budget", "1", "--trials", "2", "--seed", "1", "--out", outPath.toString());
        assertNotEquals(0, malformed.status);
        assertTrue(malformed.err.contains("malformed YAML"), malformed.err);

        final Path badStart = temp.resolve("bad-start.yml");
        Files.writeString(badStart, """
                weapon:
                  type: BOW
                  enchants:
                    Vein Miner: 1
                """);
        final Result illegalStart = run("search", "--field", fieldPath.toString(), "--strategy", "hill-climb",
                "--budget", "1", "--trials", "2", "--seed", "1", "--start", badStart.toString(),
                "--out", outPath.toString());
        assertNotEquals(0, illegalStart.status);
        assertTrue(illegalStart.err.contains("start"), illegalStart.err);
        assertTrue(illegalStart.err.contains("Vein Miner"), illegalStart.err);
        assertTrue(!Files.exists(outPath));
    }

    @Test
    void mixedFieldAndBowStartRunSearch(@TempDir final Path temp) throws Exception {
        final Path field = temp.resolve("mixed-field.yml");
        Files.writeString(field, """
                name: mixed
                policy:
                  time-limit: 80
                setups:
                  - name: sword
                    weapon:
                      type: NETHERITE_SWORD
                  - name: bow
                    weapon:
                      type: BOW
                """);
        final Path start = temp.resolve("bow-start.yml");
        ScenarioIO.writeSetup(start, "bow-start", new Setup(new Weapon(WeaponType.BOW)), DuelPolicy.DEFAULT);
        final Path out = temp.resolve("best.yml");
        final Result result = run("search", "--field", field.toString(), "--strategy", "hill-climb",
                "--budget", "2", "--trials", "4", "--seed", "1", "--start", start.toString(), "--out", out.toString());
        assertEquals(0, result.status, result.err);
        assertTrue(result.out.contains("vs sword:"), result.out);
        assertTrue(result.out.contains("vs bow:"), result.out);
        assertTrue(ScenarioIO.readSetup(out, tuning).bow());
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
