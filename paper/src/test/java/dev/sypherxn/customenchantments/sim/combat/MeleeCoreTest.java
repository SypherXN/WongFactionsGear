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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeCoreTest {
    private static final double EPS = 1e-9;
    private static final WeaponType SWORD = WeaponType.NETHERITE_SWORD;
    private static final WeaponType AXE = WeaponType.NETHERITE_AXE;
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void loadTuning() throws Exception {
        tuning = SimTuning.load(RESOURCES);
        setups = new SetupSpace(tuning);
    }

    @Test
    void workedExampleFoldsTo1437AndRollsEveryDeathbringerPiece() {
        final var attacker = equipSet(weapon(SWORD, Map.of("Assassin", 5)), "phantom", Map.of("Deathbringer", 3));
        final var defender = equipSet(weapon(SWORD, Map.of()), "yijki", Map.of("Armored", 4, "Valor", 5));
        final Probe probe = new Probe(6, 7, 0, 99);
        final var hit = hit(fighter(attacker), fighter(defender), 0, Stance.STANDING);

        final var fold = probe.resolver().highest(hit, 16.0);

        assertEquals(7.664, probe.at(Lane.INCOMING), EPS);
        assertEquals(11.496, probe.at(Lane.DEATHBRINGER), EPS);
        assertEquals(11.496, fold.doubleStrikeBase(), EPS);
        assertEquals(14.37, probe.at(Lane.SWORD_MULTIPLIER), EPS);
        assertEquals(14.37, probe.at(Lane.GEAR_SET), EPS);
        assertEquals(14.37, fold.preArmor(), EPS);
        assertEquals(4, probe.draws);
        assertEquals(MeleeResolver.ORDER.subList(4, MeleeResolver.ORDER.size() - 1), probe.order);

        final Probe exactFailure = new Probe(7, 7, 7, 7);
        exactFailure.resolver().highest(hit, 16.0);
        assertEquals(7.664, exactFailure.at(Lane.DEATHBRINGER), EPS);
    }

    @Test
    void tenacityRetargetsFinalDamageBeforeStrengthTrimAndBulwark() {
        final Setup attacker = new Setup(new Weapon(SWORD, 5, Map.of()));
        final Setup defender = weapon(SWORD, Map.of()).withGearSet("phantom")
                .withPiece(ArmorSlot.CHEST, piece(ArmorMaterial.GEAR_SET, Map.of("Tenacity", 3)));
        final FighterState a = fighter(attacker);
        final FighterState b = fighter(defender);
        a.applyStatus(FighterState.Status.STRENGTH, 2, 10);
        b.damage(14.0); // 30% HP: full 30% final damage reduction at level III.
        final Hit hit = hit(a, b, 0, Stance.STANDING);
        final Probe probe = new Probe();
        probe.critical = true;
        probe.bulwarkCut = 0.25;

        probe.resolver().resolve(hit);

        final double raw = (8.0 * (1.0 + 0.65 * 2)) * 1.5 + 3.0;
        assertEquals(raw, probe.at(Lane.SERVER), EPS);
        final double low = probe.at(Lane.TENACITY);
        assertNotEquals(raw * 0.70, low, 1e-3);
        assertEquals(CombatMath.mitigateMelee(hit, raw).healthLoss() * 0.70,
                CombatMath.mitigateMelee(hit, low).healthLoss(), EPS);
        final double normal = StrengthDamage.strengthDamage(low, 2, 1.0);
        assertEquals(normal, probe.at(Lane.STRENGTH), EPS);
        assertEquals(normal, probe.bulwarkInput, EPS);
        assertEquals(normal - 0.25, probe.at(Lane.PRE_HIGHEST), EPS);
        assertEquals(MeleeResolver.ORDER, probe.order);
        assertEquals(0, probe.draws);

        final FighterState atThreshold = fighter(defender);
        atThreshold.damage(10.0); // exactly 50%: not eligible.
        final Probe healthy = new Probe();
        healthy.resolver().resolve(hit(fighter(attacker), atThreshold, 0, Stance.STANDING));
        assertEquals(11.0, healthy.at(Lane.SERVER));
        assertEquals(11.0, healthy.at(Lane.TENACITY));
        assertEquals(11.0, healthy.at(Lane.STRENGTH));
    }

    @Test
    void incomingClassIsExclusiveAndTheSharedReductionCapsAt80Points() {
        final Setup defender = weapon(AXE, Map.of()).withPiece(ArmorSlot.HEAD,
                piece(ArmorMaterial.NETHERITE, Map.of("Tank", 4, "Armored", 4, "Heavy", 5, "Valor", 5)));
        final Probe tank = new Probe();
        tank.resolver().highest(hit(fighter(weapon(AXE, Map.of())), fighter(defender), 0, Stance.STANDING), 20.0);
        assertEquals(18.52, tank.at(Lane.INCOMING), EPS); // Tank only; Valor needs a sword.
        assertEquals(0, tank.draws);

        // Synthetic levels reach the cap, which the legal shipped levels cannot reach via melee armor alone.
        final var capped = equipSet(weapon(SWORD, Map.of()), "yijki", Map.of("Armored", 20, "Valor", 5));
        final Probe limit = new Probe();
        limit.resolver().highest(hit(fighter(weapon(SWORD, Map.of())), fighter(capped), 0, Stance.STANDING), 20.0);
        assertEquals(4.0, limit.at(Lane.INCOMING), EPS);
    }

    @Test
    void armorRollsCrouchThenDiminishPerPieceOnlyWhenEligible() {
        final var armored = piece(ArmorMaterial.DIAMOND, Map.of("Crouch", 3, "Diminish", 1));
        final var defender = weapon(SWORD, Map.of()).withPiece(ArmorSlot.HEAD, armored).withPiece(ArmorSlot.FEET, armored);
        final var sword = fighter(weapon(SWORD, Map.of()));
        final Probe crouching = new Probe(20, 15, 20, 15);
        crouching.resolver().highest(hit(sword, fighter(defender), 0, Stance.CROUCHING), 16.0);
        assertEquals(2.25, crouching.at(Lane.ARMOR), EPS);
        assertEquals(4, crouching.draws);
        assertTrue(crouching.inactive.isEmpty());

        final Probe standing = new Probe(15, 16);
        standing.resolver().highest(hit(sword, fighter(defender), 0, Stance.STANDING), 16.0);
        assertEquals(8.0, standing.at(Lane.ARMOR), EPS);
        assertEquals(2, standing.draws);
        assertEquals(List.of("Crouch"), standing.inactive);
    }

    @Test
    void swordUsesCloseAssassinMissingHealthExecuteAndFlatBonusBeforeGearAndRounding() {
        final Setup weapon = weapon(SWORD, Map.of("Fast Turn", 1, "Assassin", 5, "Enrage", 3,
                "Execute", 7, "Thundering Blow", 3, "Greatsword", 5, "Double Strike", 3)).withGearSet("phantom");
        final FighterState attacker = fighter(weapon);
        attacker.damage(10.0);
        final FighterState defender = fighter(weapon(SWORD, Map.of()));
        defender.damage(14.0); // exact inclusive Execute cutoff
        final Probe probe = new Probe(5, 0, 99); // Fast Turn and Thundering Blow proc; Double Strike roll fails.
        final double raw = 10.017;
        final var fold = probe.resolver().highest(hit(attacker, defender, 0, Stance.CROUCHING), raw);
        final double fast = raw * (1.0 + 1.0 / 2.0); // Fast Turn Bonus-Damage-Divisor 2 -> x1.5
        final double sword = fast * 1.25 * 1.15;
        final double execute = sword * 1.21;
        final double geared = (execute + 3.0) * 1.25;
        assertEquals(fast, probe.at(Lane.FAST_TURN), EPS);
        assertEquals(sword, probe.at(Lane.SWORD_MULTIPLIER), EPS);
        assertEquals(execute, probe.at(Lane.EXECUTE), EPS);
        assertEquals(execute + 3.0, probe.at(Lane.THUNDERING_BLOW), EPS);
        assertEquals(geared, probe.at(Lane.GEAR_SET), EPS);
        assertEquals(Math.round(geared * 100.0) / 100.0, fold.preArmor());
        assertEquals(3, probe.draws); // Fast Turn, Thundering Blow, and the failed Double Strike roll.

        final FighterState above = fighter(weapon(SWORD, Map.of()));
        above.damage(13.99);
        final Probe missed = new Probe(25, 99, 99); // Fast Turn chance is 20% at I (10 + 10/lvl); 25 misses
        missed.resolver().highest(hit(fighter(weapon), above, 0, Stance.STANDING), raw);
        assertEquals(raw, missed.at(Lane.FAST_TURN), EPS);
        assertEquals(raw * 1.25, missed.at(Lane.SWORD_MULTIPLIER), EPS);
        assertEquals(missed.at(Lane.SWORD_MULTIPLIER), missed.at(Lane.EXECUTE));
        assertEquals(missed.at(Lane.EXECUTE), missed.at(Lane.THUNDERING_BLOW));
    }

    @Test
    void axeAppliesRektBeforeWeaponMatchupAndBleedingDevourAndBlacksmithKeepsTheHit() {
        final Setup axe = weapon(AXE, Map.of("Rekt", 3, "Blacksmith", 1, "Barbarian", 4, "Insanity", 8,
                "Devour", 4, "Rogue", 3, "Anti Gank", 4));
        final FighterState attacker = fighter(axe);
        final FighterState axeman = fighter(weapon(AXE, Map.of()));
        axeman.applyStatus(FighterState.Status.BLEED, 5, 10);
        final Probe versusAxe = new Probe(19, 0);
        versusAxe.resolver().highest(hit(attacker, axeman, 0, Stance.STANDING), 10.0);
        assertEquals(20.0, versusAxe.at(Lane.REKT), EPS);
        // Blacksmith procs here but never touches the hit's damage.
        assertEquals(20.0, versusAxe.at(Lane.AXE_MULTIPLIER), EPS);
        assertEquals(28.0, versusAxe.at(Lane.AXE_MATCHUP), EPS);
        assertEquals(35.0, versusAxe.at(Lane.DEVOUR), EPS);
        assertEquals(List.of("Rogue"), versusAxe.inactive);
        assertEquals(2, versusAxe.draws);

        final Probe versusSword = new Probe(20, 99);
        final FighterState swordsman = fighter(weapon(SWORD, Map.of()));
        versusSword.resolver().highest(hit(attacker, swordsman, 0, Stance.CROUCHING), 10.0);
        assertEquals(10.0, versusSword.at(Lane.REKT), EPS);
        assertEquals(10.0, versusSword.at(Lane.AXE_MULTIPLIER), EPS);
        assertEquals(14.0, versusSword.at(Lane.AXE_MATCHUP), EPS);
        assertEquals(14.0, versusSword.at(Lane.DEVOUR), EPS);
        assertEquals(List.of("Rogue"), versusSword.inactive);
        assertEquals(2, versusSword.draws);
    }

    @Test
    void rageCapsAtFourAndResetsAfterFortyTicksOrAFreshFighter() {
        final Setup rager = weapon(SWORD, Map.of("Rage", 6));
        final FighterState attacker = fighter(rager);
        final FighterState defender = fighter(weapon(SWORD, Map.of()));
        final Probe probe = new Probe();
        final var resolver = probe.resolver();
        int tick = 0;
        for (final double expected : new double[]{1.0, 1.6, 2.2, 2.8, 3.4, 4.0, 4.0}) {
            final var fold = resolver.highest(hit(attacker, defender, tick, Stance.STANDING), 10.0);
            assertEquals(expected * 10.0, probe.at(Lane.RAGE), EPS);
            assertEquals(10.0, fold.doubleStrikeBase(), EPS);
            tick += 10;
        }
        resolver.highest(hit(attacker, defender, 99, Stance.STANDING), 10.0);
        assertEquals(40.0, probe.at(Lane.RAGE), EPS);
        resolver.highest(hit(attacker, defender, 139, Stance.STANDING), 10.0);
        assertEquals(10.0, probe.at(Lane.RAGE), EPS);
        resolver.highest(hit(fighter(rager), defender, 0, Stance.STANDING), 10.0);
        assertEquals(10.0, probe.at(Lane.RAGE), EPS);
        assertEquals(0, probe.draws);
    }

    @Test
    void deathbringerAndSwordBonusesShareTheOneConfiguredBudget(@TempDir final Path dir) throws Exception {
        for (final String name : List.of("Enchantments.yml", "sets.yml", "strength.yml")) {
            Files.copy(RESOURCES.resolve(name), dir.resolve(name));
        }
        final String config = Files.readString(RESOURCES.resolve("config.yml"));
        Files.writeString(dir.resolve("config.yml"), config.replace("Bonus-Damage-Cap-HP: 0.0", "Bonus-Damage-Cap-HP: 5.0"));
        final SimTuning capped = SimTuning.load(dir);
        assertEquals(5.0, capped.damageModifiers().bonusDamageCapHp());
        final Setup sword = weapon(SWORD, Map.of("Assassin", 5, "Thundering Blow", 3))
                .withPiece(ArmorSlot.CHEST, piece(ArmorMaterial.DIAMOND, Map.of("Deathbringer", 3)));
        final var a = fighter(sword);
        final var b = fighter(weapon(SWORD, Map.of()));
        final Probe probe = new Probe(0, 0);
        final Hit hit = new Hit(1L, 0, DuelPolicy.DEFAULT, capped, new SplittableRandom(1L), a, b);
        assertEquals(21.0, probe.resolver().highest(hit, 16.0).preArmor());
        assertEquals(21.0, probe.at(Lane.DEATHBRINGER));
        assertEquals(21.0, probe.at(Lane.SWORD_MULTIPLIER));
        assertEquals(21.0, probe.at(Lane.THUNDERING_BLOW));
        assertEquals(2, probe.draws);
    }

    @Test
    void nonMeleeAttackersAndUnsupportedWeaponLanesDoNotDrawRng() {
        final FighterState sword = fighter(weapon(SWORD, Map.of("Rekt", 1, "Blacksmith", 1, "Devour", 4,
                "Greatsword", 5)));
        final FighterState axe = fighter(weapon(AXE, Map.of("Fast Turn", 1, "Thundering Blow", 1, "Rogue", 1)));
        final FighterState bow = fighter(weapon(WeaponType.BOW, Map.of("Piercing", 1)));
        final Probe probe = new Probe();
        final var resolver = probe.resolver();
        resolver.resolve(hit(sword, axe, 0, Stance.STANDING));
        resolver.resolve(hit(axe, sword, 0, Stance.STANDING));
        final int traced = probe.order.size();
        resolver.resolve(hit(bow, sword, 0, Stance.STANDING));
        assertEquals(traced, probe.order.size());
        assertEquals(List.of("Rogue"), probe.inactive);
        assertEquals(0, probe.draws);
    }

    @Test
    void realMatchupUsesTenTickCadenceAndSeededMeleeHitsEndTheDuel() {
        final var ticks = new EnumMap<WeaponType, List<Integer>>(WeaponType.class);
        final var noDamage = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override
            public double monitor(final Hit hit, final double base, final double captured) {
                final var type = hit.attacker().setup().weapon().type();
                ticks.computeIfAbsent(type, ignored -> new ArrayList<>()).add(hit.tick());
                assertEquals(type.damage(), base); // no progressive attack-speed or cooldown damage scaling
                return 0.0;
            }
        });
        final var policy = new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 31);
        assertEquals(new WinRate(0, 0, 1), new Matchup(tuning, policy, noDamage)
                .run(weapon(SWORD, Map.of()), weapon(AXE, Map.of()), 1, 101L));
        // One randomly chosen side attacks each ten-tick window, never both.
        final var all = new ArrayList<Integer>();
        ticks.values().forEach(all::addAll);
        java.util.Collections.sort(all);
        assertEquals(List.of(0, 10, 20, 30), all);

        final var a = weapon(SWORD, Map.of("Rage", 6, "Thundering Blow", 3));
        final var b = weapon(SWORD, Map.of("Assassin", 5));
        final var melee = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override
            public void trace(final Hit hit, final Lane lane, final double base) {
                assertTrue(Double.isFinite(base) && base >= 0.0);
                assertTrue(hit.tick() <= 20);
                assertTrue(hit.defender().health() <= hit.defender().maxHealth());
            }
        });
        final var match = new Matchup(tuning, DuelPolicy.DEFAULT, melee);
        final WinRate results = match.run(a, b, 100, 38L);
        assertEquals(0, results.draws());
        assertEquals(results, match.run(a, b, 100, 38L));
    }

    private static Setup weapon(final WeaponType type, final Map<String, Integer> levels) {
        return new Setup(new Weapon(type, 0, levels));
    }

    private static ArmorPiece piece(final ArmorMaterial material, final Map<String, Integer> levels) {
        return new ArmorPiece(material, 0, 0, levels);
    }

    private static Setup equipSet(final Setup setup, final String set, final Map<String, Integer> levels) {
        var result = setup.withGearSet(set);
        for (final var slot : ArmorSlot.values()) result = result.withPiece(slot, piece(ArmorMaterial.GEAR_SET, levels));
        return result;
    }

    private static FighterState fighter(final Setup setup) { return new FighterState(setup, setups.gearEffects(setup)); }

    private static Hit hit(final FighterState a, final FighterState b, final int tick, final Stance stance) {
        return new Hit(1L, tick, new DuelPolicy(stance, DuelPolicy.DEFAULT.bow(), 1200),
                tuning, new SplittableRandom(1L), a, b);
    }

    private static final class Probe implements MeleeResolver.Hooks, ToIntFunction<Hit> {
        private final int[] rolls;
        private final Map<Lane, Double> trace = new EnumMap<>(Lane.class);
        private final List<Lane> order = new ArrayList<>();
        private final List<String> inactive = new ArrayList<>();
        private int draws;
        private boolean critical;
        private double bulwarkCut;
        private double bulwarkInput;

        Probe(final int... rolls) { this.rolls = rolls; }
        MeleeResolver resolver() { return new MeleeResolver(this, this); }
        double at(final Lane lane) { return trace.get(lane); }

        @Override
        public int applyAsInt(final Hit hit) {
            assertTrue(draws < rolls.length, "Unexpected proc roll after " + order);
            return rolls[draws++];
        }

        @Override public boolean critical(final Hit hit) { return critical; }

        @Override
        public double bulwark(final Hit hit, final double base) {
            bulwarkInput = base;
            return base - bulwarkCut;
        }

        @Override
        public void trace(final Hit hit, final Lane lane, final double base) {
            trace.put(lane, base);
            order.add(lane);
        }

        @Override public void inactive(final Hit hit, final String enchant) { inactive.add(enchant); }
    }
}
