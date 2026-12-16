package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.ProcMath;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Hooks;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Todo 086a6ab1 (Drunk/Hulk slots) and 1ec5e4fd (Cactus III exact 20%). */
class CactusAndArmorSlotRestrictionTest {

    private static final double EPS = 1e-8;
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void load() throws Exception {
        final Path resources = root().resolve("src/main/resources");
        tuning = SimTuning.load(resources);
        setups = new SetupSpace(tuning);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shippedResourceAndEnumFallbackAgreeOnSlotsAndCactusChance() throws Exception {
        assertEquals("Chestplate", tuning.enchant("Hulk").itemType());
        assertEquals("Helmet", tuning.enchant("Drunk").itemType());
        assertEquals("Armor", tuning.enchant("Cactus").itemType());
        assertTrue(tuning.enchant("Cactus").hasChanceSystem());
        assertEquals(5, tuning.enchant("Cactus").chanceBase());
        assertEquals(7, tuning.enchant("Cactus").chanceIncrease());

        final Path java = root().resolve("src/main/java/dev/sypherxn/customenchantments/paper");
        final String enumSource = Files.readString(java.resolve("api/enums/CEnchantments.java"));
        assertTrue(enumSource.contains("HULK(\"Hulk\", \"Chestplate\")"));
        assertTrue(enumSource.contains("DRUNK(\"Drunk\", \"Helmet\")"));
        assertTrue(enumSource.contains("CACTUS(\"Cactus\", \"Armor\", 5, 7)"));

        final Map<String, Object> yaml = new Yaml().load(Files.readString(root().resolve("src/main/resources/Enchantments.yml")));
        final Map<String, Object> enchants = (Map<String, Object>) yaml.get("Enchantments");

        final Map<String, Object> hulk = (Map<String, Object>) enchants.get("Hulk");
        assertEquals("Chestplate", hulk.get("Enchantment-Type"));
        final Map<String, Object> hulkInfo = (Map<String, Object>) hulk.get("Info");
        assertTrue(((List<String>) hulkInfo.get("Description")).contains("&6Enchantable Items: &aChestplates"));

        final Map<String, Object> drunk = (Map<String, Object>) enchants.get("Drunk");
        assertEquals("Helmet", drunk.get("Enchantment-Type"));
        final Map<String, Object> drunkInfo = (Map<String, Object>) drunk.get("Info");
        assertTrue(((List<String>) drunkInfo.get("Description")).contains("&6Enchantable Items: &aHelmets"));

        final Map<String, Object> cactusChance = (Map<String, Object>) ((Map<String, Object>) enchants.get("Cactus"))
                .get("Chance-System");
        assertEquals(5, cactusChance.get("Base"));
        assertEquals(7, cactusChance.get("Increase"));

        // Live loads Chance-System from YAML with the enum values as fallback and rolls through ProcMath.
        final String customManager = Files.readString(java.resolve("api/CustomManager.java"));
        assertTrue(customManager.contains("enchantment.setChance(enchants.getInt(path + \".Chance-System.Base\"));"));
        assertTrue(customManager.contains("enchantment.setChance(cEnchantment.getChance());"));
        assertTrue(customManager.contains("enchantment.setChanceIncrease(enchants.getInt(path + \".Chance-System.Increase\"));"));
        assertTrue(customManager.contains("enchantment.setChanceIncrease(cEnchantment.getChanceIncrease());"));
        final String cEnchantment = Files.readString(java.resolve("api/objects/CEnchantment.java"));
        assertTrue(cEnchantment.contains("ProcMath.succeeds(rule, this.chance, this.chanceIncrease, enchantmentLevel, multiplier, roll)"));

        // The listener rolls each worn piece and deals the Cactus level as raw HP; no listener change is needed.
        final String armor = Files.readString(java.resolve("enchantments/ArmorEnchantments.java"));
        assertTrue(armor.contains("if (EnchantUtils.isEventActive(CEnchantments.CACTUS, player, armor, enchants))"));
        assertTrue(armor.contains("damager.damage(cactus);"));
    }

    @Test
    void cactusLegacyRuleHitsExactSixThirteenTwentyPercentAtThresholds5_12_19() {
        final int[] expectedThresholds = {5, 12, 19};
        final int[] expectedSuccesses = {6, 13, 20};
        for (int level = 1; level <= 3; level++) {
            final int threshold = tuning.enchant("Cactus").chanceBase()
                    + tuning.enchant("Cactus").chanceIncrease() * (level - 1);
            assertEquals(expectedThresholds[level - 1], threshold, "threshold L" + level);
            final int rollLevel = level;
            final long successes = IntStream.range(0, 100)
                    .filter(roll -> ProcMath.succeeds(ProcMath.Rule.LEGACY, 5, 7, rollLevel, 1.0, roll))
                    .count();
            assertEquals(expectedSuccesses[level - 1], successes, "effective chance L" + level);
            assertTrue(ProcMath.succeeds(ProcMath.Rule.LEGACY, 5, 7, level, 1.0, threshold));
            assertFalse(ProcMath.succeeds(ProcMath.Rule.LEGACY, 5, 7, level, 1.0, threshold + 1));
        }
    }

    @Test
    void validationAndGeneratedNeighborsPlaceHulkAndDrunkOnlyInTheirLegalSlots() {
        Setup blank = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            blank = blank.withPiece(slot, new ArmorPiece(ArmorMaterial.DIAMOND));
        }
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final Setup hulk = blank.withPiece(slot, piece(Map.of("Hulk", 1)));
            if (slot == ArmorSlot.CHEST) setups.validate(hulk);
            else {
                final var error = assertThrows(IllegalArgumentException.class, () -> setups.validate(hulk));
                assertTrue(error.getMessage().contains("illegal item type"), error.getMessage());
            }
            final Setup drunk = blank.withPiece(slot, piece(Map.of("Drunk", 1)));
            if (slot == ArmorSlot.HEAD) setups.validate(drunk);
            else {
                final var error = assertThrows(IllegalArgumentException.class, () -> setups.validate(drunk));
                assertTrue(error.getMessage().contains("illegal item type"), error.getMessage());
            }
            setups.validate(blank.withPiece(slot, piece(Map.of("Cactus", 3))));
        }

        final List<Setup> generated = setups.neighbors(blank);
        for (final Setup next : generated) {
            for (final var entry : next.armor().entrySet()) {
                if (entry.getValue().enchants().containsKey("Hulk")) {
                    assertEquals(ArmorSlot.CHEST, entry.getKey(), "Hulk generated on " + entry.getKey());
                }
                if (entry.getValue().enchants().containsKey("Drunk")) {
                    assertEquals(ArmorSlot.HEAD, entry.getKey(), "Drunk generated on " + entry.getKey());
                }
            }
        }
        assertTrue(generated.stream().anyMatch(s -> has(s, ArmorSlot.CHEST, "Hulk")));
        assertTrue(generated.stream().anyMatch(s -> has(s, ArmorSlot.HEAD, "Drunk")));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            assertTrue(generated.stream().anyMatch(s -> has(s, slot, "Cactus")), "Cactus missing on " + slot);
        }
    }

    @Test
    void fourCactusThreePiecesAveragePointFourEightAgainstProtectionSixWithIndependentRolls() {
        // Four Cactus III pieces (20% each, 3 raw HP) vs Protection VI on all four attacker pieces (80% EPF cap),
        // no Resistance or Absorption: 4 * 0.20 * 3 * 0.20 = 0.48 HP per hit, with armor points/toughness ignored.
        final Setup attacker = protectedSword(6);
        final Setup defender = cactusDefender(3);
        double total = 0.0;
        for (int roll = 0; roll < 100; roll++) {
            final int fixed = roll;
            total += attackerLoss(attacker, defender, 0, ignored -> fixed);
        }
        assertEquals(0.48, total / 100.0, EPS);

        // Cactus III inclusive boundary: 19 procs all four pieces (2.4 HP lost), 20 procs none.
        assertEquals(4 * 0.6, attackerLoss(attacker, defender, 0, ignored -> 19), EPS);
        assertEquals(0.0, attackerLoss(attacker, defender, 0, ignored -> 20), EPS);

        // Independent rolls: feet proc, legs miss, chest proc, head miss -> two 3-HP procs at 0.6 each.
        final int[] rolls = {0, 99, 0, 99};
        final AtomicInteger draws = new AtomicInteger();
        final double independentLoss = attackerLoss(attacker, defender, 0, ignored -> {
            final int index = draws.getAndIncrement();
            return index < rolls.length ? rolls[index] : 99;
        });
        assertEquals(1.2, independentLoss, EPS);
        assertEquals(4, draws.get());

        // Resistance I still applies (3 * 0.8 * 0.2 = 0.48 per proc; four procs = 1.92).
        assertEquals(4 * 0.48, attackerLoss(attacker, defender, 1, ignored -> 19), EPS);
    }

    private static Setup protectedSword(final int protection) {
        Setup setup = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            setup = setup.withPiece(slot, new ArmorPiece(ArmorMaterial.NETHERITE, protection, 0, 0, 0, Map.of()));
        }
        return setup;
    }

    private static Setup cactusDefender(final int level) {
        Setup setup = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            setup = setup.withPiece(slot, new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 0, 0, Map.of("Cactus", level)));
        }
        return setup;
    }

    private static ArmorPiece piece(final Map<String, Integer> enchants) {
        return new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants);
    }

    private static boolean has(final Setup setup, final ArmorSlot slot, final String enchant) {
        final ArmorPiece piece = setup.armor().get(slot);
        return piece != null && piece.enchants().containsKey(enchant);
    }

    private static double attackerLoss(final Setup attackerSetup, final Setup defenderSetup, final int resistanceLevel,
                                       final ToIntFunction<Hit> roll) {
        return 20.0 - attackerHealthAfter(attackerSetup, defenderSetup, resistanceLevel, roll);
    }

    private static double attackerHealthAfter(final Setup attackerSetup, final Setup defenderSetup,
                                              final int resistanceLevel, final ToIntFunction<Hit> roll) {
        final FighterState attacker = new FighterState(setups.validate(attackerSetup), setups.gearEffects(attackerSetup));
        final FighterState defender = new FighterState(setups.validate(defenderSetup), setups.gearEffects(defenderSetup));
        if (resistanceLevel > 0) attacker.applyStatus(Status.RESISTANCE, resistanceLevel, 1000);
        final List<String> effects = new ArrayList<>();
        final Hooks hooks = new Hooks() {
            @Override
            public void retaliation(final Hit hit, final String effect, final VanillaMitigation.Result damage) {
                effects.add(effect);
            }
        };
        final Hit hit = new Hit(1L, 0, new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200), tuning,
                new SplittableRandom(1L), attacker, defender);
        new MeleeResolver(hooks, roll).resolve(hit);
        for (final String effect : effects) assertEquals("Cactus", effect);
        return attacker.health();
    }

    private static Path root() {
        final Path paper = Path.of("paper");
        return Files.isDirectory(paper) ? paper : Path.of(".");
    }
}
