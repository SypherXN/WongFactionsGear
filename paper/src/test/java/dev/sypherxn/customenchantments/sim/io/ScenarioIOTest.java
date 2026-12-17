package dev.sypherxn.customenchantments.sim.io;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.Field;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.FieldEntry;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.Scenario;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScenarioIOTest {

    private static SimTuning tuning;
    private static Path examples;

    @BeforeAll
    static void locate() throws Exception {
        tuning = SimTuning.load(resourcesDir());
        examples = examplesDir();
    }

    @Test
    void allSampleSetupsLoadValidateAndRunAtLeastTwoHundredTrials() throws Exception {
        final List<String> samples = List.of("sword-phantom.yml", "axe-yeti.yml", "sword-yijki.yml", "axe-traveller.yml");
        final SetupSpace space = new SetupSpace(tuning);
        final Setup first = ScenarioIO.readSetup(examples.resolve(samples.get(0)), tuning);
        space.validate(first);
        for (final String sample : samples) {
            final Path file = examples.resolve(sample);
            assertTrue(Files.isRegularFile(file), "missing sample " + file);
            final Scenario scenario = ScenarioIO.readScenario(file, tuning);
            assertFalse(scenario.name().isBlank());
            space.validate(scenario.setup());
            final WinRate rate = new Matchup(tuning, DuelPolicy.DEFAULT, new MeleeResolver())
                    .run(scenario.setup(), first, 200, 7L);
            assertEquals(200, rate.trials());
            assertTrue(Double.isFinite(rate.pWinA()) && Double.isFinite(rate.pWinB()) && Double.isFinite(rate.pDraw()));
        }
        assertTrue(samples.size() >= 4);
    }

    @Test
    void fieldExampleLoadsValidSetsAndDefaultCrouchingPolicy() throws Exception {
        final Field field = ScenarioIO.readField(examples.resolve("field-melee.yml"), tuning);
        assertEquals("field-melee", field.name());
        assertTrue(field.entries().size() >= 2);
        final SetupSpace space = new SetupSpace(tuning);
        for (final FieldEntry entry : field.entries()) {
            space.validate(entry.setup());
            assertFalse(entry.setup().bow());
        }
        assertEquals(Stance.CROUCHING, field.policy().stance());
        assertEquals(1200, field.policy().timeLimitTicks());
        assertTrue(ScenarioIO.conditionalSummary(field.policy()).contains("Rogue=inactive"));
        assertTrue(ScenarioIO.conditionalSummary(field.policy()).contains("Crouch=eligible"));
    }

    @Test
    void policyOverridesParseAndShowConditionalChanges(@TempDir final Path temp) throws Exception {
        final Path scenario = temp.resolve("crouch.yml");
        Files.writeString(scenario, """
                name: Crouch Test
                policy:
                  stance: CROUCHING
                  time-limit: 250
                  bow-range: 15.5
                  bow-interval-ticks: 30
                weapon:
                  type: NETHERITE_SWORD
                """);
        final Scenario read = ScenarioIO.readScenario(scenario, tuning);
        assertEquals(Stance.CROUCHING, read.policy().stance());
        assertEquals(250, read.policy().timeLimitTicks());
        assertEquals(15.5, read.policy().bow().rangeBlocks());
        assertEquals(30, read.policy().bow().attackIntervalTicks());
        assertTrue(ScenarioIO.conditionalSummary(read.policy()).contains("Rogue=inactive"));
        assertTrue(ScenarioIO.conditionalSummary(read.policy()).contains("Crouch=eligible"));
        assertTrue(ScenarioIO.policySummary(read.policy()).contains("stance=CROUCHING"));
        assertTrue(ScenarioIO.policySummary(read.policy()).contains("melee-cadence=10 ticks (0.5s)"));
        assertTrue(ScenarioIO.conditionalSummary(DuelPolicy.DEFAULT).contains("Crouch=eligible"));
    }

    @Test
    void writerRoundTripsSetupAndEffectivePolicy(@TempDir final Path temp) throws Exception {
        final Scenario original = ScenarioIO.readScenario(examples.resolve("sword-phantom.yml"), tuning);
        final DuelPolicy policy = new DuelPolicy(Stance.CROUCHING, new DuelPolicy.BowPolicy(7.5, 15), 333);
        final Path out = temp.resolve("roundtrip.yml");
        ScenarioIO.writeSetup(out, "roundtrip", original.setup(), policy);
        final Scenario reloaded = ScenarioIO.readScenario(out, tuning);
        assertEquals(original.setup(), reloaded.setup());
        assertEquals(policy, reloaded.policy());
        new SetupSpace(tuning).validate(reloaded.setup());

        final Field field = ScenarioIO.readField(examples.resolve("field-melee.yml"), tuning);
        final Path fieldOut = temp.resolve("field-roundtrip.yml");
        ScenarioIO.writeField(fieldOut, "field-copy", field.entries(), policy);
        final Field fieldReloaded = ScenarioIO.readField(fieldOut, tuning);
        assertEquals(field.entries(), fieldReloaded.entries());
        assertEquals(policy, fieldReloaded.policy());
    }

    @Test
    void missingMalformedUnsupportedInputsFailClearlyAndMixedFieldsLoad(@TempDir final Path temp) throws Exception {
        final Path missing = temp.resolve("does-not-exist.yml");
        final IOException missingError = assertThrows(IOException.class, () -> ScenarioIO.readSetup(missing, tuning));
        assertTrue(missingError.getMessage().contains("file not found"));

        final Path malformed = temp.resolve("malformed.yml");
        Files.writeString(malformed, "weapon: [unclosed\n");
        final IllegalArgumentException malformedError = assertThrows(IllegalArgumentException.class,
                () -> ScenarioIO.readSetup(malformed, tuning));
        assertTrue(malformedError.getMessage().contains("malformed YAML"), malformedError.getMessage());

        final Path unsupported = temp.resolve("unsupported.yml");
        Files.writeString(unsupported, """
                weapon:
                  type: NETHERITE_SWORD
                  enchants:
                    Vein Miner: 1
                """);
        final IllegalArgumentException unsupportedError = assertThrows(IllegalArgumentException.class,
                () -> ScenarioIO.readSetup(unsupported, tuning));
        assertTrue(unsupportedError.getMessage().contains("Vein Miner"), unsupportedError.getMessage());
        assertTrue(unsupportedError.getMessage().contains("unmodeled"), unsupportedError.getMessage());

        final Path unknownKey = temp.resolve("unknown.yml");
        Files.writeString(unknownKey, """
                weapon:
                  type: NETHERITE_SWORD
                  made-up: 1
                """);
        final IllegalArgumentException unknownError = assertThrows(IllegalArgumentException.class,
                () -> ScenarioIO.readSetup(unknownKey, tuning));
        assertTrue(unknownError.getMessage().contains("unknown key"), unknownError.getMessage());

        final Path badStance = temp.resolve("bad-stance.yml");
        Files.writeString(badStance, """
                policy:
                  stance: SITTING
                weapon:
                  type: NETHERITE_SWORD
                """);
        final IllegalArgumentException stanceError = assertThrows(IllegalArgumentException.class,
                () -> ScenarioIO.readScenario(badStance, tuning));
        assertTrue(stanceError.getMessage().contains("unknown stance"), stanceError.getMessage());

        final Path mixedField = temp.resolve("mixed-field.yml");
        Files.writeString(mixedField, """
                setups:
                  - name: sword
                    weapon:
                      type: NETHERITE_SWORD
                  - name: bow
                    weapon:
                      type: BOW
                """);
        final Field loaded = ScenarioIO.readField(mixedField, tuning);
        assertEquals(2, loaded.entries().size());
        assertEquals("sword", loaded.entries().get(0).name());
        assertEquals("bow", loaded.entries().get(1).name());
        assertFalse(loaded.entries().get(0).setup().bow());
        assertTrue(loaded.entries().get(1).setup().bow());
    }

    static Path resourcesDir() {
        final Path root = Path.of("paper", "src", "main", "resources");
        return Files.isRegularFile(root.resolve("Enchantments.yml")) ? root : Path.of("src", "main", "resources");
    }

    static Path examplesDir() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }
}
