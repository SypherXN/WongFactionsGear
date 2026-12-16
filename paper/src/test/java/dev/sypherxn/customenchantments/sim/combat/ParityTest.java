package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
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
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Parity of the simulator with docs/damage-calculations.md, the StrengthModifier module and sets.yml. */
class ParityTest {

    private static final double EPS = 1e-9;
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void load() throws Exception {
        tuning = SimTuning.load(RESOURCES);
        setups = new SetupSpace(tuning);
    }

    // ---- docs/damage-calculations.md, "Worked Example (Sword vs. Armored Player)" ----

    @Test
    void workedExampleReproducesFourteenThirtySevenThroughTheFullResolver() {
        // Sharpness VII on a crit with no Strength gives the doc's assumed raw 16.0 entering HIGHEST.
        final Setup attackerSetup = piecesOf(sword(7, Map.of("Assassin", 5)).withGearSet("phantom"),
                0, 0, Map.of("Deathbringer", 3));
        final Setup defenderSetup = piecesOf(sword(0, Map.of()).withGearSet("yijki"), 6, 0,
                Map.of("Armored", 4, "Valor", 5));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        assertEquals(24.0, defenderSetup.armorPoints(), EPS);
        assertEquals(16.0, defenderSetup.toughness(), EPS);
        assertEquals(24, defenderSetup.protection());

        final Probe probe = new Probe(6, 7, 0, 99); // exact-percent Deathbringer III is 7%: 6 and 0 proc
        probe.critical = true;
        final Hit hit = hit(tuning, attacker, defender, 0, Stance.STANDING);
        final double armorPp = 4 * 4 * 1.85 + 4 * 5 * 1.125;
        assertEquals(52.1, armorPp, EPS);
        final double expectedLoss = expectedVanillaLoss(13.22, 24.0, 16.0, 24);
        assertEquals(CombatMath.mitigate(hit, 13.22).healthLoss(), expectedLoss, EPS);

        probe.resolver().resolve(hit);

        assertEquals(16.0, probe.at(Lane.SERVER), EPS);
        assertEquals(16.0, probe.at(Lane.STRENGTH), EPS);
        assertEquals(16.0 * (1.0 - 0.521), probe.at(Lane.INCOMING), EPS);
        assertEquals(7.664, probe.at(Lane.INCOMING), EPS);
        assertEquals(11.496, probe.at(Lane.DEATHBRINGER), EPS);
        assertEquals(14.37, probe.at(Lane.SWORD_MULTIPLIER), EPS);
        assertEquals(13.2204, probe.at(Lane.GEAR_SET), EPS); // Phantom 1.15x * Yijki 0.80x
        assertEquals(13.22, probe.at(Lane.FINALIZER), EPS);
        assertEquals(13.22, probe.at(Lane.MONITOR), EPS);
        assertEquals(4, probe.draws);
        assertEquals(20.0 - expectedLoss, defender.health(), EPS);
    }

    /** Vanilla armor/toughness then the EPF stage, written out independently of the simulator. */
    private static double expectedVanillaLoss(final double damage, final double armor, final double toughness,
                                              final int protectionLevels) {
        final double points = Math.min(20.0, Math.max(armor / 5.0, armor - 4.0 * damage / (toughness + 8.0)));
        final double afterArmor = damage * (1.0 - points / 25.0);
        return afterArmor * (1.0 - Math.min(20, protectionLevels) / 25.0);
    }

    // ---- StrengthModifier parity ----

    @Test
    void shippedStrengthYmlIsWhatTheSimulatorReads() throws Exception {
        final String text = Files.readString(RESOURCES.resolve("strength.yml"));
        final var matcher = Pattern.compile("(?m)^strength-damage-per-level:\\s*([0-9.]+)").matcher(text);
        assertTrue(matcher.find());
        assertEquals(Double.parseDouble(matcher.group(1)), tuning.strengthDamagePerLevel(), EPS);
        assertEquals(1.0, tuning.strengthDamagePerLevel(), EPS);
    }

    @Test
    void strengthIsSakuraFirstThenTheStrengthDamageTrimForEveryLevel() {
        for (int level = 0; level <= 6; level++) {
            for (final boolean crit : new boolean[]{false, true}) {
                for (final int sharpness : new int[]{0, 5}) {
                    assertStrengthParity(tuning, level, crit, sharpness, tuning.strengthDamagePerLevel());
                }
            }
        }
    }

    @Test
    void strengthTrimFollowsEveryConfiguredPerLevelValueAndFallsBackWhenInvalid(@TempDir final Path dir) throws Exception {
        final Map<String, Double> cases = Map.of("0.0", 0.0, "0.5", 0.5, "2.5", 2.5, "3.0", 3.0,
                "4.0", 1.0, "-1.0", 1.0, "abc", 1.0);
        for (final var entry : cases.entrySet()) {
            final Path sub = Files.createDirectory(dir.resolve("v" + Math.abs(entry.getKey().hashCode())));
            final SimTuning changed = BowKit.withConfig(sub, "strength.yml", "strength-damage-per-level: 1.0",
                    "strength-damage-per-level: " + entry.getKey());
            assertEquals(entry.getValue(), changed.strengthDamagePerLevel(), EPS, entry.getKey());
            for (int level = 1; level <= 4; level++) assertStrengthParity(changed, level, true, 5, entry.getValue());
        }
    }

    private static void assertStrengthParity(final SimTuning tune, final int level, final boolean crit,
                                             final int sharpness, final double perLevel) {
        final Probe probe = new Probe();
        probe.critical = crit;
        final FighterState attacker = fighter(sword(sharpness, Map.of()));
        if (level > 0) attacker.applyStatus(FighterState.Status.STRENGTH, level, 1000);
        probe.resolver().resolve(hit(tune, attacker, fighter(sword(0, Map.of())), 0, Stance.STANDING));

        // Sakura multiplier first (8 * (1 + 0.65 L)), then crit, then flat Sharpness: no trim yet.
        final double flat = sharpness > 0 ? 0.5 * sharpness + 0.5 : 0.0;
        final double server = 8.0 * (1.0 + 0.65 * level) * (crit ? 1.5 : 1.0) + flat;
        assertEquals(server, probe.at(Lane.SERVER), EPS, "server L" + level);
        assertEquals(StrengthDamage.strengthDamage(server, level, perLevel), probe.at(Lane.STRENGTH), EPS,
                "trim L" + level + " crit=" + crit + " sharp=" + sharpness);
        if (level > 0 && perLevel < 3.0) assertTrue(probe.at(Lane.STRENGTH) < probe.at(Lane.SERVER));
        if (level == 0) assertEquals(probe.at(Lane.SERVER), probe.at(Lane.STRENGTH), EPS);
    }

    @Test
    void theTrimClampsAtZeroAndIgnoresNonPositiveInputs() {
        assertEquals(0.0, StrengthDamage.strengthDamage(1.0, 5, 0.0));
        assertEquals(7.0, StrengthDamage.strengthDamage(7.0, 0, 1.0));
        assertEquals(0.0, StrengthDamage.strengthDamage(0.0, 2, 1.0));
        assertEquals(StrengthDamage.strengthDamage(20.0, 2, 1.0), StrengthDamage.strengthDamage(20.0, 2, 9.0));
    }

    // ---- sets.yml parity ----

    private static final Set<String> MODELED_EFFECTS = Set.of("damage-dealt", "damage-taken", "knockback",
            "bow-damage-dealt", "potion-effects");
    /** PvE or economy effects; a duel against another player never reads them. */
    private static final Set<String> UNMODELED_EFFECTS = Set.of("mob-damage-dealt", "mob-xp-multiplier",
            "mob-drops-multiplier");
    /** Movement or other non-damage potions, outside a static straight-on duel. */
    private static final Set<String> UNMODELED_POTIONS = Set.of("SPEED");

    @Test
    @SuppressWarnings("unchecked")
    void everyGearSetEffectIsModeledOrExplicitlyListedAsUnmodeled() throws Exception {
        final Map<String, Object> root;
        try (var reader = Files.newBufferedReader(RESOURCES.resolve("sets.yml"))) {
            root = new Yaml().load(reader);
        }
        final Map<String, Map<String, Object>> sets = (Map<String, Map<String, Object>>) root.get("sets");
        assertEquals(sets.keySet(), tuning.gearSetIds());
        assertEquals(Set.of("yeti", "phantom", "yijki", "traveller", "grinder", "ranger"), sets.keySet());
        final Set<String> unmodeledSeen = new java.util.TreeSet<>();
        for (final var set : sets.entrySet()) {
            final Map<String, Object> effects = (Map<String, Object>) set.getValue().get("effects");
            final var modeled = tuning.gearSet(set.getKey());
            for (final String key : effects.keySet()) {
                assertTrue(MODELED_EFFECTS.contains(key) || UNMODELED_EFFECTS.contains(key),
                        set.getKey() + " has an effect nobody has classified: " + key);
                if (UNMODELED_EFFECTS.contains(key)) unmodeledSeen.add(set.getKey() + "." + key);
            }
            assertEquals(number(effects, "damage-dealt"), modeled.damageDealtPp(), EPS, set.getKey());
            assertEquals(number(effects, "damage-taken"), modeled.damageTakenPp(), EPS, set.getKey());
            assertEquals(number(effects, "knockback"), modeled.knockbackPp(), EPS, set.getKey());
            assertEquals(number(effects, "bow-damage-dealt"), modeled.bowDamageDealtPp(), EPS, set.getKey());
            final List<String> yamlPotions = effects.containsKey("potion-effects")
                    ? ((List<Object>) effects.get("potion-effects")).stream().map(Object::toString).toList() : List.of();
            assertEquals(yamlPotions.size(), modeled.potions().size(), set.getKey());
            for (final var potion : modeled.potions()) {
                final String type = potion.type().toUpperCase(java.util.Locale.ROOT);
                final boolean status = java.util.Arrays.stream(FighterState.Status.values())
                        .anyMatch(s -> s.name().equals(type));
                assertTrue(status || UNMODELED_POTIONS.contains(type), set.getKey() + " potion " + type);
                if (!status) unmodeledSeen.add(set.getKey() + ".potion." + type);
            }
        }
        // Unmodeled and therefore inert in the simulator: Grinder's mob/XP/drops effects, Phantom/Ranger SPEED.
        assertEquals(Set.of("grinder.mob-damage-dealt", "grinder.mob-xp-multiplier", "grinder.mob-drops-multiplier",
                "phantom.potion.SPEED", "ranger.potion.SPEED"), unmodeledSeen);
    }

    @Test
    void gearSetNumbersMatchTheDocumentedTable() {
        // docs/damage-calculations.md section 5: dealt, taken, bow-dealt per set.
        final Object[][] table = {
                {"yeti", 10.0, 7.5, 0.0}, {"phantom", 15.0, 0.0, 0.0}, {"yijki", 0.0, 20.0, 0.0},
                {"traveller", 20.0, 0.0, 0.0}, {"grinder", 0.0, 0.0, 0.0}, {"ranger", 0.0, 5.0, 30.0}};
        for (final Object[] row : table) {
            final var set = tuning.gearSet((String) row[0]);
            assertEquals((double) row[1], set.damageDealtPp(), EPS, (String) row[0]);
            assertEquals((double) row[2], set.damageTakenPp(), EPS, (String) row[0]);
            assertEquals((double) row[3], set.bowDamageDealtPp(), EPS, (String) row[0]);
        }
    }

    @Test
    void inertSetEffectsNeverChangeADuelHit() {
        final Probe plain = new Probe();
        plain.resolver().resolve(hit(tuning, fighter(sword(0, Map.of())), fighter(sword(0, Map.of())), 0, Stance.STANDING));
        final Probe grinder = new Probe();
        final var geared = piecesOf(sword(0, Map.of()).withGearSet("grinder"), 0, 0, Map.of());
        final var target = fighter(sword(0, Map.of()));
        grinder.resolver().resolve(hit(tuning, fighter(geared), target, 0, Stance.STANDING));
        assertEquals(plain.at(Lane.FINALIZER), grinder.at(Lane.FINALIZER), EPS);
        assertFalse(geared.armor().isEmpty());
        assertNotEquals(0.0, plain.at(Lane.FINALIZER));
    }

    // ---- helpers ----

    private static double number(final Map<String, Object> effects, final String key) {
        final Object value = effects.get(key);
        return value == null ? 0.0 : ((Number) value).doubleValue();
    }

    private static Setup sword(final int sharpness, final Map<String, Integer> enchants) {
        return new Setup(new Weapon(WeaponType.NETHERITE_SWORD, sharpness, enchants));
    }

    private static Setup piecesOf(final Setup base, final int protection, final int projectile,
                                  final Map<String, Integer> enchants) {
        Setup result = base;
        final ArmorMaterial material = base.gearSet() == null ? ArmorMaterial.DIAMOND : ArmorMaterial.GEAR_SET;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(material, protection, projectile, enchants));
        }
        return result;
    }

    private static FighterState fighter(final Setup setup) {
        return new FighterState(setup, setups.gearEffects(setup));
    }

    private static Hit hit(final SimTuning tune, final FighterState attacker, final FighterState defender,
                           final int tick, final Stance stance) {
        return new Hit(1L, tick, new DuelPolicy(stance, DuelPolicy.DEFAULT.bow(), 1200), tune,
                new SplittableRandom(1L), attacker, defender);
    }

    private static final class Probe implements MeleeResolver.Hooks, ToIntFunction<Hit> {
        private final int[] rolls;
        private final Map<Lane, Double> trace = new EnumMap<>(Lane.class);
        private int draws;
        private boolean critical;

        Probe(final int... rolls) { this.rolls = rolls; }

        MeleeResolver resolver() { return new MeleeResolver(this, this); }

        double at(final Lane lane) { return trace.get(lane); }

        @Override public int applyAsInt(final Hit hit) {
            assertTrue(draws < rolls.length, "Unexpected proc roll");
            return rolls[draws++];
        }

        @Override public boolean critical(final Hit hit) { return critical; }

        @Override public void trace(final Hit hit, final Lane lane, final double base) { trace.put(lane, base); }
    }
}
