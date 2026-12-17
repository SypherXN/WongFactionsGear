package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.Field;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.FieldEntry;
import dev.sypherxn.customenchantments.sim.search.SearchConfig;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;
import dev.sypherxn.customenchantments.sim.search.SearchResult;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compile-and-run check for the snippets in docs/combat-sim.md. If a signature changes, update the
 * doc and this test together. The asserted numbers are the ones the CLI examples in the doc print.
 */
class CombatSimDocSnippetsTest {

    private static Path root() {
        return Files.isDirectory(Path.of("paper", "sim-examples")) ? Path.of("paper") : Path.of(".");
    }

    @Test
    void matchupSnippetMatchesTheDocumentedCliRun() throws Exception {
        // --- snippet: melee matchup -------------------------------------------------------------
        final SimTuning tuning = SimTuning.load(root().resolve("src/main/resources"));
        final Setup a = ScenarioIO.readSetup(root().resolve("sim-examples/sword-phantom.yml"), tuning);
        final Setup b = ScenarioIO.readSetup(root().resolve("sim-examples/axe-yeti.yml"), tuning);

        final Matchup matchup = new Matchup(tuning, DuelPolicy.DEFAULT, new CombatResolver());
        final WinRate rate = matchup.run(a, b, 200, 1L);
        final double scoreA = rate.scoreA(); // (winsA + 0.5 * draws) / trials
        // ----------------------------------------------------------------------------------------
        assertEquals(new WinRate(116, 84, 0), rate);
        assertEquals(0.58, scoreA, 1e-12);

        // --- snippet: custom policy (crouching duel, combos capped at one attack in a row) --------
        final DuelPolicy crouching = new DuelPolicy(Stance.CROUCHING, DuelPolicy.DEFAULT.bow(), 1200, 4);
        final WinRate crouched = new Matchup(tuning, crouching, new CombatResolver()).run(a, b, 200, 1L);
        final DuelPolicy alternating = new DuelPolicy(Stance.CROUCHING, DuelPolicy.DEFAULT.bow(), 1200, 1);
        final WinRate noCombos = new Matchup(tuning, alternating, new CombatResolver()).run(a, b, 200, 1L);
        // ----------------------------------------------------------------------------------------
        assertEquals(new WinRate(116, 84, 0), crouched);

        // --- snippet: the same matchup on 8 threads (identical result) ---------------------------
        final WinRate parallel = new Matchup(tuning, DuelPolicy.DEFAULT, new CombatResolver(), 8).run(a, b, 200, 1L);
        // ----------------------------------------------------------------------------------------
        assertEquals(rate, parallel);
        assertEquals(new WinRate(84, 113, 3), noCombos);

        // --- snippet: bow policy -----------------------------------------------------------------
        final Setup sniper = ScenarioIO.readSetup(root().resolve("sim-examples/bow-sniper.yml"), tuning);
        final Setup tank = ScenarioIO.readSetup(root().resolve("sim-examples/bow-tank.yml"), tuning);
        final DuelPolicy headshots = new DuelPolicy(Stance.STANDING,
                new BowPolicy(10.0, 25, 20, 5, AimMode.HEAD, MainArrowHit.ALWAYS_HIT), 1200, 4);
        final WinRate bowRate = new Matchup(tuning, headshots, new CombatResolver()).run(sniper, tank, 200, 1L);
        // ----------------------------------------------------------------------------------------
        assertEquals(new WinRate(196, 4, 0), bowRate);
    }

    @Test
    void searchSnippetMatchesTheDocumentedCliRun(@TempDir final Path temp) throws Exception {
        // --- snippet: hill-climb search over a bow field -----------------------------------------
        final SimTuning tuning = SimTuning.load(root().resolve("src/main/resources"));
        final Field field = ScenarioIO.readField(root().resolve("sim-examples/field-bow.yml"), tuning);
        final Setup start = ScenarioIO.readSetup(root().resolve("sim-examples/bow-sniper.yml"), tuning);

        final SearchConfig config = new SearchConfig(Strategy.HILL_CLIMB, 3, 20, 1L,
                field.entries().stream().map(FieldEntry::setup).toList(), start, field.policy());
        final SearchResult result = SetupSearch.run(new SetupSpace(tuning), config,
                SetupSearch.matchups(tuning, field.policy()));
        ScenarioIO.writeSetup(temp.resolve("best.yml"), "best", result.best(), field.policy());
        // ----------------------------------------------------------------------------------------
        assertEquals(0.8, result.score(), 1e-12);
        assertEquals(3, result.evaluations());
        assertEquals(field.entries().size(), result.opponents().size());
        final Setup reloaded = ScenarioIO.readSetup(temp.resolve("best.yml"), tuning);
        assertEquals(result.best(), reloaded);
        assertTrue(reloaded.bow());
    }
}
