package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.SimMain;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.bow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BowMatchupTest {

    private static final List<String> SAMPLES = List.of("bow-sniper", "bow-poison", "bow-blast", "bow-tank");

    private static Path examples() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }

    private static Setup sample(final String name) throws Exception {
        return ScenarioIO.readSetup(examples().resolve(name + ".yml"), TUNING);
    }

    private static Matchup matchup() {
        return new Matchup(TUNING, DuelPolicy.DEFAULT, new CombatResolver());
    }

    @Test
    void bowDuelsAreDeterministicDecisiveAndSymmetricUnderSwap() {
        final Setup strong = bow(7, Map.of("Piercing", 3, "Overdraw", 3));
        final Setup weak = bow(0, Map.of());
        final WinRate first = matchup().run(strong, weak, 40, 11L);
        assertEquals(first, matchup().run(strong, weak, 40, 11L));
        assertEquals(40, first.winsA() + first.winsB() + first.draws());
        assertTrue(first.winsA() > first.winsB(), first.toString());
        final WinRate swapped = matchup().run(weak, strong, 40, 11L);
        assertEquals(first.winsA(), swapped.winsB());
        assertEquals(first.winsB(), swapped.winsA());
        assertEquals(first.draws(), swapped.draws());
    }

    @Test
    void aMissingMainArrowEndsEveryDuelInADraw() {
        final var policy = BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.MISS);
        final WinRate rate = new Matchup(TUNING, policy, new CombatResolver())
                .run(bow(7, Map.of()), bow(0, Map.of()), 5, 1L);
        assertEquals(5, rate.draws());
    }

    @Test
    void meleeAndBowCanFaceEachOtherInBothOrders() {
        final Setup sword = new Setup(new Setup.Weapon(Setup.WeaponType.NETHERITE_SWORD));
        final Setup bow = bow(0, Map.of());
        final WinRate first = matchup().run(sword, bow, 20, 11L);
        assertEquals(20, first.winsA() + first.winsB() + first.draws());
        final WinRate swapped = matchup().run(bow, sword, 20, 11L);
        assertEquals(first.winsA(), swapped.winsB());
        assertEquals(first.winsB(), swapped.winsA());
        assertEquals(first.draws(), swapped.draws());
        new SetupSpace(TUNING).validateMatchup(bow, new Setup(new Setup.Weapon(Setup.WeaponType.NETHERITE_AXE)));
        new SetupSpace(TUNING).validateMatchup(new Setup(new Setup.Weapon(Setup.WeaponType.NETHERITE_AXE)), bow);
    }

    @Test
    void everyBowSampleLoadsValidatesAndPlaysEveryOtherSample() throws Exception {
        final var space = new SetupSpace(TUNING);
        for (final String a : SAMPLES) {
            final Setup left = sample(a);
            space.validate(left);
            assertTrue(left.bow(), a);
            for (final String b : SAMPLES) {
                final WinRate rate = matchup().run(left, sample(b), 6, 5L);
                assertEquals(6, rate.winsA() + rate.winsB() + rate.draws(), a + " vs " + b);
            }
        }
    }

    @Test
    void theMatchupCommandRunsABowSampleWithBowPolicyFlags() {
        final String sniper = examples().resolve("bow-sniper.yml").toString();
        final String poison = examples().resolve("bow-poison.yml").toString();
        final Result result = run("matchup", "--a", sniper, "--b", poison, "--trials", "6", "--seed", "2",
                "--bow-full-draw-ticks", "16", "--bow-hold-ticks", "4", "--bow-aim", "HEAD");
        assertEquals(0, result.status, result.err);
        assertFalse(result.err.contains("not modeled"), result.err);
        assertTrue(result.out.contains("bow-full-draw-ticks=16"), result.out);
        assertTrue(result.out.contains("bow-hold-ticks=4"), result.out);
        assertTrue(result.out.contains("bow-interval-ticks=20"), result.out);
        assertTrue(result.out.contains("bow-aim=HEAD"), result.out);
        assertTrue(result.out.contains("Wins A: "), result.out);
        assertEquals(result.out, run("matchup", "--a", sniper, "--b", poison, "--trials", "6", "--seed", "2",
                "--bow-full-draw-ticks", "16", "--bow-hold-ticks", "4", "--bow-aim", "HEAD").out);
    }

    @Test
    void theMatchupCommandRunsMixedCategories() {
        final Result result = run("matchup", "--a", examples().resolve("bow-sniper.yml").toString(),
                "--b", examples().resolve("sword-phantom.yml").toString(), "--trials", "2", "--seed", "1");
        assertEquals(0, result.status, result.err);
        assertTrue(result.out.contains("Wins A: "), result.out);
        assertFalse(result.err.contains("melee-vs-bow"), result.err);
        assertFalse(result.err.contains("not modeled"), result.err);
    }

    @Test
    void theSearchCommandAcceptsABowField(@TempDir final Path temp) throws Exception {
        final Path out = temp.resolve("best-bow.yml");
        final Result result = run("search", "--field", examples().resolve("field-bow.yml").toString(),
                "--strategy", "both", "--budget", "2", "--trials", "4", "--seed", "3", "--out", out.toString());
        assertEquals(0, result.status, result.err);
        assertTrue(result.out.contains("vs bow-sniper:"), result.out);
        assertTrue(result.out.contains("bow-full-draw-ticks=20"), result.out);
        final Setup best = ScenarioIO.readSetup(out, TUNING);
        new SetupSpace(TUNING).validate(best);
        assertTrue(best.bow());
        assertEquals(result.out, run("search", "--field", examples().resolve("field-bow.yml").toString(),
                "--strategy", "both", "--budget", "2", "--trials", "4", "--seed", "3", "--out",
                temp.resolve("again.yml").toString()).out);
    }

    @Test
    void releaseCycleDerivesFromDrawAndHoldUnlessTheIntervalIsGiven() {
        final var drawOnly = ScenarioIO.policyPatchFromOptions(null, null, null, null, "16", "4", null, null)
                .apply(DuelPolicy.DEFAULT);
        assertEquals(20, drawOnly.bow().attackIntervalTicks());
        final var explicit = ScenarioIO.policyPatchFromOptions(null, null, null, "30", "16", "4", null, null)
                .apply(DuelPolicy.DEFAULT);
        assertEquals(30, explicit.bow().attackIntervalTicks());
        assertEquals(DuelPolicy.DEFAULT, ScenarioIO.PolicyPatch.EMPTY.apply(DuelPolicy.DEFAULT));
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
