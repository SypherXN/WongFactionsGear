package dev.sypherxn.customenchantments.sim.balance;

import dev.sypherxn.customenchantments.sim.SimMain;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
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
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tiny balance run: every experiment present, covering the whole roster, identical for any thread count. */
class BalanceAnalysisTest {

    private static final List<String> FILES = List.of("roster-audit.tsv", "field.tsv", "baselines.tsv",
            "enchant-impact-weapon.tsv", "enchant-impact-armor.tsv", "defensive-threats.tsv", "defensive-impact.tsv",
            "enchant-ablation.tsv", "enchant-ablation-summary.tsv", "gearsets.tsv", "gearset-matrix-sword.tsv",
             "gearset-matrix-axe.tsv", "gearset-matrix-bow.tsv", "weapons.tsv", "weapon-matrix.tsv",
            "weapon-matrix-by-set.tsv", "matrix-melee.tsv", "matrix-bow.tsv", "search.tsv",
            "max-vanilla.tsv", "durability.tsv", "gearsets-max.tsv", "fire-resistance.tsv", "piece-counts.tsv",
            "restricted-placements.tsv",
            "full-cap-loadouts.tsv", "matrix-full-cap-melee.tsv", "matrix-full-cap-bow.tsv", "timeouts.tsv",
            "pair-synergy-sword-weapon.tsv", "pair-synergy-axe-weapon.tsv", "pair-synergy-bow-weapon.tsv",
            "pair-synergy-sword-armor.tsv", "pair-synergy-axe-armor.tsv", "pair-synergy-bow-armor.tsv",
            "report.md");
    private static SimTuning tuning;

    @BeforeAll
    static void load() throws Exception {
        final SimTuning defaults = SimTuning.load(Path.of("src", "main", "resources"));
        tuning = defaults.withCeSlotCap(defaults.ceBaseSlotCap());
    }

    private static Path examples() {
        return Files.isDirectory(Path.of("paper", "sim-examples")) ? Path.of("paper", "sim-examples") : Path.of("sim-examples");
    }

    private static Path run(final Path dir, final int threads, final long seed) throws Exception {
        final var config = new BalanceConfig(12, seed, threads, 2, 8, 3, examples(), dir);
        final var sink = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        return BalanceAnalysis.run(tuning, config, sink);
    }

    private static List<String> lines(final Path file) throws Exception {
        return Files.readAllLines(file);
    }

    @Test
    void aSmallRunWritesEveryExperimentAndCoversTheWholeRoster(@TempDir final Path temp) throws Exception {
        final Path dir = run(temp.resolve("out"), 2, 5L);
        for (final String file : FILES) assertTrue(Files.isRegularFile(dir.resolve(file)), file);
        assertTrue(Files.isRegularFile(dir.resolve("search-melee-best.yml")));
        assertTrue(Files.isRegularFile(dir.resolve("search-bow-best.yml")));
        assertTrue(Files.isRegularFile(dir.resolve("timings.tsv")));
        final var space = new SetupSpace(tuning);
        for (final String category : List.of("melee", "bow")) {
            assertTrue(space.fullSlots(ScenarioIO.readSetup(dir.resolve("search-" + category + "-best.yml"), tuning)));
        }
        assertEquals(9, lines(dir.resolve("full-cap-loadouts.tsv")).size());
        assertTrue(lines(dir.resolve("full-cap-loadouts.tsv")).stream().skip(1).allMatch(s -> s.split("\t")[2].equals("9")));
        final List<String> timeouts = lines(dir.resolve("timeouts.tsv"));
        assertTrue(timeouts.size() > 1);
        for (final String row : timeouts.subList(1, timeouts.size())) {
            final String[] cells = row.split("\t");
            assertEquals(Integer.parseInt(cells[4]), Integer.parseInt(cells[5]) + Integer.parseInt(cells[6]), row);
        }

        final List<String> roster = lines(dir.resolve("roster-audit.tsv"));
        assertEquals(tuning.enchantNames().size() + 1, roster.size());
        final Set<String> inert = new TreeSet<>();
        final Set<String> excluded = new TreeSet<>();
        for (final String row : roster.subList(1, roster.size())) {
            final String[] cells = row.split("\t", -1);
            if (cells[3].equals("naturally-inert")) {
                inert.add(cells[0]);
                assertTrue(!cells[5].isBlank(), row);
            }
            if (cells[3].equals("out-of-model")) {
                excluded.add(cells[0]);
                assertTrue(!cells[5].isBlank(), row);
            }
            if (cells[0].equals("Voodoo")) assertEquals("LOW", cells[4]);
        }
        assertEquals(EnchantAudit.INERT.keySet(), inert);
        assertTrue(inert.containsAll(Set.of("Clarity", "Gears")));
        assertEquals(EnchantAudit.EXCLUDED.keySet(), excluded);

        // Every roster enchant appears in the isolated impact tables at least once, split by placement type.
        final Set<String> measured = new TreeSet<>();
        for (final String file : List.of("enchant-impact-weapon.tsv", "enchant-impact-armor.tsv")) {
            final List<String> impactLines = lines(dir.resolve(file));
            for (final String row : impactLines.subList(1, impactLines.size())) {
                final String[] cells = row.split("\t", -1);
                measured.add(cells[0]);
                if (file.contains("weapon")) assertEquals("weapon", cells[4], row);
                else assertTrue(cells[4].startsWith("armor:"), row);
            }
        }
        assertEquals(new TreeSet<>(SetupSpace.roster()), measured);

        // Gear sets: none plus six sets, for sword, axe and bow; matrices are square and hold the weapon constant.
        assertEquals(1 + 3 * 7, lines(dir.resolve("gearsets.tsv")).size());
        assertEquals(1 + 7, lines(dir.resolve("gearset-matrix-sword.tsv")).size());
        assertEquals(1 + 7, lines(dir.resolve("gearset-matrix-axe.tsv")).size());
        assertEquals(1 + 7, lines(dir.resolve("gearset-matrix-bow.tsv")).size());
        assertEquals(1 + 4, lines(dir.resolve("matrix-melee.tsv")).size());
        assertEquals(1 + 4, lines(dir.resolve("matrix-bow.tsv")).size());
        assertEquals(List.of("NETHERITE_SWORD", "NETHERITE_AXE", "BOW"), lines(dir.resolve("weapons.tsv")).stream()
                .skip(1).map(row -> row.split("\t")[0]).toList());
        assertEquals(3, lines(dir.resolve("weapon-matrix.tsv")).size());
        final List<String> weaponBySet = lines(dir.resolve("weapon-matrix-by-set.tsv"));
        assertEquals(1 + 7, weaponBySet.size());
        for (final String row : weaponBySet.subList(1, weaponBySet.size())) {
            final String[] cells = row.split("\t", -1);
            assertEquals("NETHERITE_SWORD", cells[1], row);
            assertEquals("NETHERITE_AXE", cells[2], row);
        }
        final List<String> threats = lines(dir.resolve("defensive-threats.tsv"));
        assertEquals(1 + 10, threats.size());
        for (final String row : threats.subList(1, threats.size())) {
            final String[] cells = row.split("\t", -1);
            assertEquals("none", cells[2], row);
            assertTrue(cells[1].endsWith("_SWORD") || cells[1].endsWith("_AXE") || cells[1].equals("BOW"), row);
        }
        assertTrue(lines(dir.resolve("defensive-impact.tsv")).size() > 100);
        for (final String file : FILES) {
            final String output = Files.readString(dir.resolve(file));
            assertTrue(!output.contains("DIAMOND_SWORD") && !output.contains("DIAMOND_AXE"), file);
        }
        assertTrue(lines(dir.resolve("enchant-impact-weapon.tsv")).stream()
                .noneMatch(row -> row.startsWith("Rage\tSword\t6\tAXE\t")));
        assertTrue(lines(dir.resolve("pair-synergy-axe-weapon.tsv")).stream().noneMatch(row -> row.contains("Rage\t")));
        assertEquals(1 + 3, lines(dir.resolve("baselines.tsv")).size());
        final List<String> search = lines(dir.resolve("search.tsv"));
        assertEquals(1 + 6, search.size());
        for (final String category : List.of("melee", "bow")) {
            assertEquals(1, search.stream().filter(s -> s.startsWith(category + "\t"))
                    .filter(s -> s.split("\t")[8].equals("yes")).count());
        }
        assertEquals(97, lines(dir.resolve("durability.tsv")).size());
        assertTrue(lines(dir.resolve("max-vanilla.tsv")).stream().anyMatch(s -> s.startsWith("BOW\tUnbreaking V\t")));
        assertTrue(lines(dir.resolve("pair-synergy-axe-armor.tsv")).stream()
                .anyMatch(s -> s.contains("Molten\t") && s.contains("Obsidianshield\t")));

        final String report = Files.readString(dir.resolve("report.md"));
        assertTrue(report.contains("Key findings"));
        assertTrue(report.contains("Voodoo"));
        assertTrue(report.contains("Aegis"));
        assertTrue(report.contains("**Weapon enchants: sword**"));
        assertTrue(report.contains("**Armor enchants: bow**"));
        assertTrue(report.contains("**Defensive enchants**"));
        assertTrue(report.contains("hold the weapon constant"));
        assertTrue(report.contains("same-set sword vs axe"));
        assertTrue(report.contains("| modeled |"));
        assertTrue(report.contains("| naturally-inert |"));
        assertTrue(report.contains("| out-of-model |"));
        assertFalse(report.contains("more rows in `"));
        for (final String name : tuning.enchantNames()) {
            final var enchant = tuning.enchant(name);
            final String status = EnchantAudit.EXCLUDED.containsKey(name) ? "out-of-model"
                    : EnchantAudit.INERT.containsKey(name) ? "naturally-inert" : "modeled";
            assertTrue(report.contains("| " + name + " | " + enchant.itemType() + " | " + enchant.maxLevel()
                    + " | " + status + " |"), name);
        }
        for (final String file : List.of("roster-audit.tsv", "enchant-impact-weapon.tsv",
                "enchant-impact-armor.tsv", "defensive-impact.tsv")) {
            for (final String row : lines(dir.resolve(file))) {
                final String markdownRow = "| " + String.join(" | ", row.split("\t", -1)) + " |";
                assertTrue(report.contains(markdownRow), file + ": " + row);
            }
        }
    }

    @Test
    void resultsDoNotDependOnTheThreadCountAndDoDependOnTheSeed(@TempDir final Path temp) throws Exception {
        final Path one = run(temp.resolve("one"), 1, 9L);
        final Path four = run(temp.resolve("four"), 4, 9L);
        for (final String file : FILES) {
            assertEquals(Files.readString(one.resolve(file)), Files.readString(four.resolve(file)), file);
        }
        assertEquals(Files.readString(one.resolve("search-bow-best.yml")), Files.readString(four.resolve("search-bow-best.yml")));
        final Path other = run(temp.resolve("other"), 4, 10L);
        assertNotEquals(Files.readString(one.resolve("enchant-impact-weapon.tsv")),
                Files.readString(other.resolve("enchant-impact-weapon.tsv")));
    }

    @Test
    void theBalanceCommandRunsParsesItsFlagsAndRejectsBadOnes(@TempDir final Path temp) throws Exception {
        final var out = new ByteArrayOutputStream();
        final var err = new ByteArrayOutputStream();
        final int status;
        try (var o = new PrintStream(out, true, StandardCharsets.UTF_8); var e = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            status = SimMain.run(new String[]{"balance", "--out", temp.resolve("cli").toString(), "--trials", "10", "--seed", "3",
                    "--threads", "2", "--search-budget", "0", "--pair-trials", "0", "--examples", examples().toString()}, o, e,
                    Path.of("src", "main", "resources"));
        }
        assertEquals(0, status, err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("Report written to"));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("CE slots per item: 9 (base 9, Slot Crystal max 12)"));
        assertTrue(Files.isRegularFile(temp.resolve("cli").resolve("report.md")));
        assertTrue(Files.notExists(temp.resolve("cli").resolve("search.tsv"))); // budget 0 skips the search
        assertTrue(Files.notExists(temp.resolve("cli").resolve("pair-synergy-sword-weapon.tsv")));

        for (final String[] bad : new String[][]{{"--trials", "0"}, {"--threads", "0"}, {"--seed", "x"},
                {"--search-trials", "0"}, {"--search-budget", "-1"}, {"--pair-trials", "-1"}, {"--ce-slot-cap", "13"}}) {
            final var errBad = new ByteArrayOutputStream();
            final int failed;
            try (var o = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
                 var e = new PrintStream(errBad, true, StandardCharsets.UTF_8)) {
                final String[] args = new String[bad.length + 3];
                args[0] = "balance";
                args[1] = "--out";
                args[2] = temp.resolve("bad").toString();
                System.arraycopy(bad, 0, args, 3, bad.length);
                failed = SimMain.run(args, o, e, Path.of("src", "main", "resources"));
            }
            assertEquals(2, failed, String.join(" ", bad));
            assertTrue(errBad.toString(StandardCharsets.UTF_8).contains(bad[0]), errBad.toString(StandardCharsets.UTF_8));
        }
        assertThrows(IllegalArgumentException.class,
                () -> new BalanceConfig(0, 1L, 1, 1, 1, examples(), temp));
    }
}
