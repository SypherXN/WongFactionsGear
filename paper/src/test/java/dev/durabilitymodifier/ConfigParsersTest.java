package dev.durabilitymodifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConfigParsersTest {

    @Test
    void parseFiniteDoubleAcceptsValidNumbersAndMissingKeys() {
        List<String> warnings = new ArrayList<>();
        assertEquals(0.25, ConfigParsers.parseFiniteDouble(0.25, 0.5, "multiplier", warnings::add));
        assertEquals(2.0, ConfigParsers.parseFiniteDouble(2, 0.5, "multiplier", warnings::add));
        assertEquals(0.5, ConfigParsers.parseFiniteDouble(null, 0.5, "multiplier", warnings::add));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void parseFiniteDoubleRejectsNonNumericNanAndInfinity() {
        for (Object bad : List.of("not-a-number", Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            List<String> warnings = new ArrayList<>();
            assertEquals(0.5, ConfigParsers.parseFiniteDouble(bad, 0.5, "multiplier", warnings::add));
            assertEquals(1, warnings.size());
            assertTrue(warnings.get(0).contains("multiplier"));
        }
    }

    @Test
    void parseFiniteIntRejectsInvalidValuesAndFallsBack() {
        List<String> warnings = new ArrayList<>();
        assertEquals(3, ConfigParsers.parseFiniteInt(3, 1, "max-loss-per-hit", warnings::add));
        assertEquals(2, ConfigParsers.parseFiniteInt(2.0, 1, "max-loss-per-hit", warnings::add));
        assertEquals(-1, ConfigParsers.parseFiniteInt(-1, 1, "max-loss-per-hit", warnings::add));
        assertEquals(1, ConfigParsers.parseFiniteInt(null, 1, "max-loss-per-hit", warnings::add));
        assertTrue(warnings.isEmpty());

        for (Object bad : List.of("oops", Double.NaN, Double.POSITIVE_INFINITY, 0.5, 1.5, 999999999999L)) {
            warnings.clear();
            assertEquals(1, ConfigParsers.parseFiniteInt(bad, 1, "max-loss-per-hit", warnings::add));
            assertEquals(1, warnings.size());
            assertTrue(warnings.get(0).contains("max-loss-per-hit"));
        }
    }

    @Test
    void parseSkipChanceClampsAndValidates() {
        List<String> warnings = new ArrayList<>();
        assertEquals(0.0, ConfigParsers.parseSkipChance(-0.5, 0.0, "skip-chance", warnings::add));
        assertEquals(1.0, ConfigParsers.parseSkipChance(1.5, 0.0, "skip-chance", warnings::add));
        assertEquals(0.3, ConfigParsers.parseSkipChance(0.3, 0.0, "skip-chance", warnings::add));
        assertTrue(warnings.isEmpty());

        assertEquals(0.2, ConfigParsers.parseSkipChance(Double.NaN, 0.2, "skip-chance", warnings::add));
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("skip-chance"));
    }

    @Test
    void parseRuleHelpersHandleRequiredAndOptionalValues() {
        List<String> warnings = new ArrayList<>();
        assertEquals(0.75, ConfigParsers.parseRequiredFiniteDouble(0.75, "rules[0].multiplier", warnings::add));
        assertNull(ConfigParsers.parseOptionalFiniteInt(null, "rules[0].max-loss", warnings::add));
        assertEquals(2, ConfigParsers.parseOptionalFiniteInt(2, "rules[0].max-loss", warnings::add));
        assertEquals(2, ConfigParsers.parseOptionalFiniteInt(2.0, "rules[0].max-loss", warnings::add));
        assertEquals(-1, ConfigParsers.parseOptionalFiniteInt(-1, "rules[0].max-loss", warnings::add));
        assertEquals(1042, ConfigParsers.parseRequiredFiniteInt(1042, "rules[0].custom-model-data", warnings::add));
        assertEquals(2, ConfigParsers.parseRequiredFiniteInt(2.0, "rules[0].custom-model-data", warnings::add));
        assertEquals("Guardian Set", ConfigParsers.parseNonBlankString("Guardian Set", "rules[0].lore-contains", warnings::add));
        assertTrue(warnings.isEmpty());

        assertNull(ConfigParsers.parseRequiredFiniteDouble("bad", "rules[0].multiplier", warnings::add));
        assertNull(ConfigParsers.parseRequiredFiniteDouble(Double.POSITIVE_INFINITY, "rules[1].multiplier", warnings::add));
        for (Object badInt : List.of(Double.NaN, 0.5, 1.5, 999999999999L)) {
            assertNull(ConfigParsers.parseOptionalFiniteInt(badInt, "rules[2].max-loss", warnings::add));
        }
        for (Object badModel : List.of("1042", 1.5, Double.NaN, 999999999999L)) {
            assertNull(ConfigParsers.parseRequiredFiniteInt(badModel, "rules[3].custom-model-data", warnings::add));
        }
        for (Object badText : List.of(123, "", "   ")) {
            assertNull(ConfigParsers.parseNonBlankString(badText, "rules[4].name-contains", warnings::add));
        }
        assertEquals(13, warnings.size());
        assertTrue(warnings.get(0).contains("rules[0].multiplier"));
        assertTrue(warnings.get(1).contains("rules[1].multiplier"));
        assertTrue(warnings.get(2).contains("rules[2].max-loss"));
        assertTrue(warnings.get(6).contains("rules[3].custom-model-data"));
        assertTrue(warnings.get(10).contains("rules[4].name-contains"));
    }
}
