package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The durability policy keys, the Unbreaking schema field and the matching CLI flags. */
class DurabilityPolicyTest {

    private static SimTuning tuning;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(Path.of("src", "main", "resources"));
    }

    private static Path scenario(final Path dir, final String name, final String body) throws Exception {
        final Path file = dir.resolve(name);
        Files.writeString(file, body);
        return file;
    }

    @Test
    void thePolicyDefaultsAndKeysRoundTrip(@TempDir final Path dir) throws Exception {
        final DuelPolicy defaults = DuelPolicy.DEFAULT;
        assertTrue(defaults.durability());
        assertEquals(20, defaults.armorImpactRank());
        assertEquals(25, defaults.armorImpactChance());
        final var file = scenario(dir, "a.yml", "policy:\n  durability: false\n  armor-impact-rank: 5\n"
                + "  armor-impact-chance: 10\nweapon:\n  type: NETHERITE_AXE\n");
        final DuelPolicy read = ScenarioIO.readScenario(file, tuning).policy();
        assertFalse(read.durability());
        assertEquals(5, read.armorImpactRank());
        assertEquals(10, read.armorImpactChance());
        final Path out = dir.resolve("out.yml");
        ScenarioIO.writeSetup(out, "round", ScenarioIO.readSetup(file, tuning), read);
        assertEquals(read, ScenarioIO.readScenario(out, tuning).policy());
        final String summary = ScenarioIO.policySummary(read);
        assertTrue(summary.contains("durability=off") && summary.contains("armor-impact=rank 5 @10%"), summary);
        assertTrue(ScenarioIO.policySummary(defaults).contains("durability=on"));
    }

    @Test
    void invalidValuesNameTheirKey(@TempDir final Path dir) throws Exception {
        for (final String bad : new String[]{"durability: maybe", "armor-impact-rank: 21", "armor-impact-rank: -1",
                "armor-impact-chance: 101", "armor-impact-chance: 2.5"}) {
            final Path file = scenario(dir, "b" + Math.abs(bad.hashCode()) + ".yml",
                    "policy:\n  " + bad + "\nweapon:\n  type: NETHERITE_SWORD\n");
            final var ex = assertThrows(IllegalArgumentException.class, () -> ScenarioIO.readScenario(file, tuning), bad);
            assertTrue(ex.getMessage().contains(bad.substring(0, bad.indexOf(':'))), ex.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> new DuelPolicy(DuelPolicy.Stance.STANDING,
                DuelPolicy.DEFAULT.bow(), 100, 4, true, 21, 25));
        assertThrows(IllegalArgumentException.class, () -> new DuelPolicy(DuelPolicy.Stance.STANDING,
                DuelPolicy.DEFAULT.bow(), 100, 4, true, 20, 101));
    }

    @Test
    void patchesMergeAndOptionsParse() {
        final PolicyPatch rank = ScenarioIO.policyPatchFromOptions(null, null, null, null, null, null, null, null, null,
                "off", "7", "30");
        final DuelPolicy applied = rank.apply(DuelPolicy.DEFAULT);
        assertFalse(applied.durability());
        assertEquals(7, applied.armorImpactRank());
        assertEquals(30, applied.armorImpactChance());
        assertEquals(DuelPolicy.DEFAULT, PolicyPatch.EMPTY.apply(DuelPolicy.DEFAULT));
        final PolicyPatch other = ScenarioIO.policyPatchFromOptions(null, null, null, null, null, null, null, null, null,
                null, "8", null);
        assertThrows(IllegalArgumentException.class, () -> rank.merge(other));
        assertThrows(IllegalArgumentException.class, () -> ScenarioIO.policyPatchFromOptions(null, null, null, null, null,
                null, null, null, null, "perhaps", null, null));
    }

    @Test
    void unbreakingIsASchemaFieldUpToFive(@TempDir final Path dir) throws Exception {
        final String yaml = "weapon:\n  type: NETHERITE_SWORD\narmor:\n  chest:\n    protection: 6\n    unbreaking: 5\n";
        final Setup setup = ScenarioIO.readSetup(scenario(dir, "u.yml", yaml), tuning);
        assertEquals(5, setup.armor().get(Setup.ArmorSlot.CHEST).unbreaking());
        assertEquals(6, setup.armor().get(Setup.ArmorSlot.CHEST).protection());
        final Path out = dir.resolve("u-out.yml");
        ScenarioIO.writeSetup(out, setup);
        assertTrue(Files.readString(out).contains("unbreaking: 5"));
        assertEquals(setup, ScenarioIO.readSetup(out, tuning));
        assertThrows(IllegalArgumentException.class, () -> ScenarioIO.readSetup(
                scenario(dir, "u6.yml", yaml.replace("unbreaking: 5", "unbreaking: 6")), tuning));
        final var space = new SetupSpace(tuning);
        assertTrue(space.neighbors(setup).stream().anyMatch(s -> s.armor().get(Setup.ArmorSlot.CHEST).unbreaking() == 4));
        assertFalse(space.neighbors(setup).stream().anyMatch(s -> s.armor().get(Setup.ArmorSlot.CHEST).unbreaking() == 6));
        assertNotEquals(setup, setup.withPiece(Setup.ArmorSlot.CHEST, setup.armor().get(Setup.ArmorSlot.CHEST).withUnbreaking(2)));
    }

    private record Result(int status, String out, String err) {}

    private static Result run(final String... args) {
        final var out = new ByteArrayOutputStream();
        final var err = new ByteArrayOutputStream();
        final int status;
        try (var o = new PrintStream(out, true, StandardCharsets.UTF_8); var e = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            status = SimMain.run(args, o, e, Path.of("src", "main", "resources"));
        }
        return new Result(status, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void theMatchupFlagsChangeTheDurabilityModelAndShowInTheSummary() {
        final Path examples = Files.isDirectory(Path.of("paper", "sim-examples")) ? Path.of("paper", "sim-examples") : Path.of("sim-examples");
        final String axe = examples.resolve("axe-yeti.yml").toString();
        final String sword = examples.resolve("sword-phantom.yml").toString();
        final Result byDefault = run("matchup", "--a", axe, "--b", sword, "--trials", "400", "--seed", "3");
        final Result off = run("matchup", "--a", axe, "--b", sword, "--trials", "400", "--seed", "3", "--durability", "off");
        final Result rankZero = run("matchup", "--a", axe, "--b", sword, "--trials", "400", "--seed", "3", "--armor-impact-rank", "0");
        assertEquals(0, byDefault.status, byDefault.err);
        assertTrue(byDefault.out.contains("durability=on") && byDefault.out.contains("armor-impact=rank 20 @25%"), byDefault.out);
        assertTrue(off.out.contains("durability=off"), off.out);
        assertTrue(rankZero.out.contains("rank 0"), rankZero.out);
        final String winsDefault = winsLine(byDefault);
        assertNotEquals(winsDefault, winsLine(off));
        for (final String[] bad : new String[][]{{"--durability", "sometimes"}, {"--armor-impact-rank", "21"},
                {"--armor-impact-chance", "101"}}) {
            final Result failed = run("matchup", "--a", axe, "--b", sword, "--trials", "5", "--seed", "1", bad[0], bad[1]);
            assertEquals(2, failed.status, bad[0]);
            assertTrue(failed.err.contains(bad[0].substring(2)), failed.err);
        }
    }

    private static String winsLine(final Result result) {
        return result.out.lines().filter(line -> line.startsWith("Wins A:")).findFirst().orElseThrow();
    }
}
