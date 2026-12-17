package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.compare.CompareLog;
import dev.sypherxn.customenchantments.sim.compare.CompareSpec;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompareCliTest {

    private static SimTuning tuning;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(resourcesDir());
    }

    @Test
    void exampleSpecsParseAndExerciseCompactBuilds() throws Exception {
        final CompareSpec ender = CompareSpec.read(examplesDir().resolve("compare/ender-shift.yml"), tuning, null);
        assertEquals("Ender Shift vs plain, Cactus and Poisoned", ender.name());
        assertEquals(64, ender.trials());
        assertEquals(20261217L, ender.seed());
        assertEquals(1200, ender.policy().timeLimitTicks());
        assertEquals("plain", ender.baseline());
        assertEquals(List.of("ender-shift"), ender.candidates());
        assertEquals(List.of("plain", "cactus", "poisoned"), ender.opponents());
        assertEquals(3, ender.builds().get("ender-shift").armor().get(dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot.HEAD).enchants().get("Ender Shift"));
        assertEquals(3, ender.builds().get("cactus").armor().get(dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot.FEET).enchants().get("Cactus"));
        // Probe trial conventions: ordinary, baseline row/col (4x), baseline mirror (16x).
        assertEquals(64, ender.trialsFor(ender.builds().get("ender-shift"), ender.builds().get("cactus")));
        assertEquals(256, ender.trialsFor(ender.builds().get("plain"), ender.builds().get("cactus")));
        assertEquals(1024, ender.trialsFor(ender.builds().get("plain"), ender.builds().get("plain")));

        final CompareSpec pair = CompareSpec.read(examplesDir().resolve("compare/bleed-devour.yml"), tuning, null);
        assertEquals(2, pair.builds().get("bleed-devour").weapon().enchants().size());
        assertEquals(6, pair.builds().get("bleed-devour").weapon().enchants().get("Bleed"));
        assertEquals(4, pair.builds().get("bleed-devour").weapon().enchants().get("Devour"));
        assertEquals(List.of("bleed", "devour", "bleed-devour"), pair.candidates());
    }

    @Test
    void matrixAllAndFullSetupFormParse(@TempDir final Path temp) throws Exception {
        final Path spec = temp.resolve("matrix.yml");
        Files.writeString(spec, """
                name: matrix all
                trials: 4
                policy: { time-limit: 20, max-combo: 1, stance: STANDING }
                ce-slot-cap: 3
                matrix: all
                builds:
                  a:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7 }
                  b:
                    weapon: { type: NETHERITE_AXE, sharpness: 7 }
                  c:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7, enchants: { Poison: 3 } }
                """);
        final CompareSpec parsed = CompareSpec.read(spec, tuning, null);
        assertEquals(List.of("a", "b", "c"), parsed.candidates());
        assertEquals(List.of("a", "b", "c"), parsed.opponents());
        assertEquals(3, parsed.ceSlotCap());
        assertEquals(1, parsed.policy().maxCombo());
        assertEquals(20, parsed.policy().timeLimitTicks());
        assertEquals(4, parsed.trials());
        assertEquals(16, parsed.baselineTrials());
        assertEquals(64, parsed.mirrorTrials());
        assertEquals(CompareSpec.DEFAULT_SEED, parsed.seed());
    }

    @Test
    void invalidSpecsFailWithClearErrorsBeforeRunning(@TempDir final Path temp) throws Exception {
        final String base = """
                name: bad
                templates:
                  base:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7 }
                    armor:
                      head: { material: NETHERITE, protection: 6, unbreaking: 5 }
                      chest: { material: NETHERITE, protection: 6, unbreaking: 5 }
                      legs: { material: NETHERITE, protection: 6, unbreaking: 5 }
                      feet: { material: NETHERITE, protection: 6, unbreaking: 5 }
                """;
        assertError(temp, "unknown-key.yml", base + """
                builds:
                  a: { template: base }
                candidates: [a]
                opponents: [a]
                nope: 1
                """, "unknown key 'nope'");
        assertError(temp, "maxpower.yml", base + """
                builds:
                  a:
                    template: base
                    add:
                      feet: { Ender Shift: 4 }
                candidates: [a]
                opponents: [a]
                """, "level must be in [1, 3]");
        assertError(temp, "item-type.yml", base + """
                builds:
                  a:
                    template: base
                    add:
                      chest: { Ender Shift: 3 }
                candidates: [a]
                opponents: [a]
                """, "illegal item type");
        assertError(temp, "slot-cap.yml", """
                trials: 1
                ce-slot-cap: 1
                builds:
                  a:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7, enchants: { Rage: 6, Poison: 3 } }
                candidates: [a]
                opponents: [a]
                """, "exceeds configured CE slot cap 1");
        assertError(temp, "unknown-build.yml", base + """
                builds:
                  a: { template: base }
                candidates: [a]
                opponents: [missing]
                """, "unknown build 'missing'");
        assertError(temp, "unknown-template.yml", base + """
                builds:
                  a: { template: nope }
                candidates: [a]
                opponents: [a]
                """, "unknown template 'nope'");
        assertError(temp, "add-no-piece.yml", """
                templates:
                  sword:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7 }
                builds:
                  a:
                    template: sword
                    add:
                      feet: { Ender Shift: 3 }
                candidates: [a]
                opponents: [a]
                """, "has no armor.feet piece");
        assertError(temp, "matrix-and-lists.yml", base + """
                matrix: all
                builds:
                  a: { template: base }
                candidates: [a]
                """, "not both");
        assertError(temp, "add-without-template.yml", """
                templates:
                  sword:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7 }
                builds:
                  a:
                    add:
                      weapon: { Poison: 3 }
                candidates: [a]
                opponents: [a]
                """, "add requires a template");

        // CLI reports the error with status 2 and does not create the comparison root.
        final Path bad = temp.resolve("cli-bad.yml");
        Files.writeString(bad, base + """
                builds:
                  a:
                    template: base
                    add:
                      feet: { Ender Shift: 4 }
                candidates: [a]
                opponents: [a]
                """);
        final Path root = temp.resolve("out");
        final Result result = run(resourcesDir(), "compare", "--spec", bad.toString(), "--root", root.toString());
        assertEquals(2, result.status, result.err);
        assertTrue(result.err.contains("Ender Shift") && result.err.contains("level must be in [1, 3]"), result.err);
        assertFalse(Files.exists(root));
    }

    @Test
    void mixedMeleeBowSpecsParseAndRun(@TempDir final Path temp) throws Exception {
        final Path spec = temp.resolve("mixed.yml");
        Files.writeString(spec, """
                name: mixed melee bow
                trials: 2
                policy: { time-limit: 60 }
                builds:
                  sword: { weapon: { type: NETHERITE_SWORD, sharpness: 7 } }
                  axe: { weapon: { type: NETHERITE_AXE, sharpness: 7 } }
                  bow: { weapon: { type: BOW, power: 5 } }
                candidates: [sword, axe, bow]
                opponents: [bow, sword]
                """);
        final CompareSpec parsed = CompareSpec.read(spec, tuning, null);
        assertEquals(List.of("sword", "axe", "bow"), parsed.candidates());
        assertEquals(List.of("bow", "sword"), parsed.opponents());
        final Result result = run(resourcesDir(), "compare", "--spec", spec.toString(),
                "--root", temp.resolve("out").toString());
        assertEquals(0, result.status, result.err);
    }

    @Test
    void compareWritesReportsIsThreadInvariantAndReusesLoggedRuns(@TempDir final Path temp) throws Exception {
        final Path spec = writeSmallSpec(temp);
        final Path rootOne = temp.resolve("root1");
        final Path rootTwo = temp.resolve("root2");
        final Result first = run(resourcesDir(), "compare", "--spec", spec.toString(), "--root", rootOne.toString(),
                "--id", "one", "--threads", "1");
        assertEquals(0, first.status, first.err);
        assertEquals("", first.err);
        final Result second = run(resourcesDir(), "compare", "--spec", spec.toString(), "--root", rootTwo.toString(),
                "--id", "two", "--threads", "4");
        assertEquals(0, second.status, second.err);

        final Path dirOne = rootOne.resolve("one");
        assertEquals(Files.readString(dirOne.resolve("cells.tsv")), Files.readString(rootTwo.resolve("two/cells.tsv")));
        assertEquals(Files.readString(dirOne.resolve("summary.tsv")), Files.readString(rootTwo.resolve("two/summary.tsv")));
        assertTrue(Files.readString(dirOne.resolve("README.md")).contains("# Comparison: Small compare"));
        assertTrue(Files.readString(dirOne.resolve("README.md")).contains("baseline: plain"));

        final List<String> cellLines = Files.readAllLines(dirOne.resolve("cells.tsv"));
        assertTrue(cellLines.get(0).startsWith("candidate\topponent\ttrials\twins\tlosses\tdraws\tpWin\tpDraw\tscore"
                + "\ttimeouts\tdouble_kos\tcandidate_min_opponent_hp_mean\t"));
        assertEquals(3, cellLines.size());
        // plain vs plain is the baseline mirror (16 trials); ender vs plain is a baseline row/col cell (8).
        final String[] plainRow = cellLines.get(1).split("\t", -1);
        assertEquals("plain", plainRow[0]);
        assertEquals("16", plainRow[2]);
        assertEquals("16", plainRow[9]);
        assertEquals("0", plainRow[10]);
        assertEquals("", plainRow[20]); // no candidate kills
        assertEquals(35, plainRow.length);
        final String[] enderRow = cellLines.get(2).split("\t");
        assertEquals("ender", enderRow[0]);
        assertEquals("8", enderRow[2]);

        final List<String> summary = Files.readAllLines(dirOne.resolve("summary.tsv"));
        assertTrue(summary.get(0).startsWith("candidate\topponents\tmean_score\tworst_score\tdelta_vs_baseline"
                + "\tmean_min_opponent_hp\t"));
        final String[] plainSummary = summary.get(1).split("\t", -1);
        assertEquals("plain", plainSummary[0]);
        assertEquals("0.000000", plainSummary[4]);

        final List<CompareLog.Entry> entries = CompareLog.read(rootOne);
        assertEquals(1, entries.size());
        assertEquals("one", entries.get(0).id());
        assertEquals("run", entries.get(0).status());
        assertTrue(entries.get(0).fingerprintKnown());
        assertTrue(Files.readString(rootOne.resolve("LOG.md")).contains("## one"));

        // Same spec, seed and fingerprint: reuse the logged output instead of rerunning.
        final Result reused = run(resourcesDir(), "compare", "--spec", spec.toString(), "--root", rootOne.toString());
        assertEquals(0, reused.status, reused.err);
        assertTrue(reused.out.contains("Already compared"), reused.out);
        assertTrue(reused.out.contains("Reusing"), reused.out);
        assertEquals(1, CompareLog.read(rootOne).size());

        // Reusing an existing --id for a different spec is an error unless --force is given.
        final Path otherSpec = temp.resolve("other.yml");
        Files.writeString(otherSpec, Files.readString(spec).replace("Small compare", "Other compare"));
        final Result collision = run(resourcesDir(), "compare", "--spec", otherSpec.toString(), "--root", rootOne.toString(),
                "--id", "one");
        assertEquals(2, collision.status, collision.err);
        assertTrue(collision.err.contains("already exists"), collision.err);

        // --force reruns and appends a new entry.
        final Result forced = run(resourcesDir(), "compare", "--spec", spec.toString(), "--root", rootOne.toString(),
                "--id", "one", "--force");
        assertEquals(0, forced.status, forced.err);
        assertEquals(2, CompareLog.read(rootOne).size());

        // An otherwise matching historical run without metrics is left intact, not reused.
        final Path legacyCells = dirOne.resolve("cells.tsv");
        final String legacyHeader = "candidate\topponent\ttrials\twins\tlosses\tdraws\tpWin\tpDraw\tscore\n";
        Files.writeString(legacyCells, legacyHeader);
        final Result upgraded = run(resourcesDir(), "compare", "--spec", otherSpec.toString(), "--root", rootOne.toString());
        assertEquals(0, upgraded.status, upgraded.err);
        assertFalse(upgraded.out.contains("Reusing"), upgraded.out);
        assertEquals(legacyHeader, Files.readString(legacyCells));
        assertEquals(3, CompareLog.read(rootOne).size());
    }

    @Test
    void logRecordsBackfillAndFlagsStaleFingerprints(@TempDir final Path temp) throws Exception {
        final Path resources = temp.resolve("resources");
        copyResources(resources);
        final Path spec = writeSmallSpec(temp);
        final Path root = temp.resolve("root");
        final Result ran = run(resources, "compare", "--spec", spec.toString(), "--root", root.toString(), "--id", "fresh");
        assertEquals(0, ran.status, ran.err);

        CompareLog.append(root, new CompareLog.Entry("old", "2026-01-01", "backfilled", "reports/x", "n/a",
                "backfilled study", "n/a", "n/a", "n/a", "n/a", "n/a", "9", "n/a", "n/a", "n/a",
                "reports/x", "Backfilled headline"));
        assertEquals(2, CompareLog.read(root).size());

        final Result ok = run(resources, "compare-log", "--root", root.toString());
        assertEquals(0, ok.status, ok.err);
        assertTrue(ok.out.contains("[ok] id=fresh"), ok.out);
        assertTrue(ok.out.contains("[n/a] id=old"), ok.out);
        assertTrue(ok.out.contains("Closeness") && ok.out.contains("24 timeouts, 0 double KOs, 0 kills"), ok.out);
        assertTrue(ok.out.contains("stale: 0"), ok.out);

        // Any change to sets.yml (or Enchantments.yml) changes the fingerprint; the run is now stale.
        Files.writeString(resources.resolve("sets.yml"), Files.readString(resources.resolve("sets.yml")) + "\n# touched\n");
        final Result stale = run(resources, "compare-log", "--root", root.toString());
        assertEquals(0, stale.status, stale.err);
        assertTrue(stale.out.contains("[STALE] id=fresh"), stale.out);
        assertTrue(stale.out.contains("[n/a] id=old"), stale.out);
        assertTrue(stale.out.contains("stale: 1"), stale.out);
        assertEquals(2, CompareLog.read(root).size());
        assertNotNull(CompareLog.gitInfo()[0]);
    }

    private static Path writeSmallSpec(final Path dir) throws IOException {
        final Path spec = dir.resolve("small.yml");
        Files.writeString(spec, """
                name: Small compare
                trials: 8
                baseline-trials: 8
                mirror-trials: 16
                seed: 42
                policy:
                  time-limit: 40
                baseline: plain
                templates:
                  base:
                    weapon: { type: NETHERITE_SWORD, sharpness: 7, fire-aspect: 4 }
                    armor:
                      head: { material: NETHERITE, protection: 6, unbreaking: 5 }
                      chest: { material: NETHERITE, protection: 6, unbreaking: 5 }
                      legs: { material: NETHERITE, protection: 6, unbreaking: 5 }
                      feet: { material: NETHERITE, protection: 6, unbreaking: 5 }
                builds:
                  plain:
                    template: base
                  ender:
                    template: base
                    add:
                      feet: { Ender Shift: 3 }
                candidates: [plain, ender]
                opponents: [plain]
                """);
        return spec;
    }

    private static void assertError(final Path dir, final String name, final String yaml, final String expected) throws Exception {
        final Path spec = dir.resolve(name);
        Files.writeString(spec, yaml);
        final IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> CompareSpec.read(spec, tuning, null), name);
        assertTrue(error.getMessage().contains(expected), name + " -> " + error.getMessage());
    }

    private static void copyResources(final Path target) throws IOException {
        Files.createDirectories(target);
        for (final String file : List.of("Enchantments.yml", "config.yml", "strength.yml", "sets.yml")) {
            Files.copy(resourcesDir().resolve(file), target.resolve(file));
        }
    }

    private static Result run(final Path resources, final String... args) {
        final var out = new ByteArrayOutputStream();
        final var err = new ByteArrayOutputStream();
        final int status;
        try (var outStream = new PrintStream(out, true, StandardCharsets.UTF_8);
             var errStream = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            status = SimMain.run(args, outStream, errStream, resources);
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
