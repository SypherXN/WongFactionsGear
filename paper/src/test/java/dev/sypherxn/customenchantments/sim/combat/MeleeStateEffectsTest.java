package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Hooks;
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

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeStateEffectsTest {

    private static final double EPS = 1e-8;
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void loadTuning() throws Exception {
        tuning = SimTuning.load(Path.of("src/main/resources"));
        setups = new SetupSpace(tuning);
    }

    @Test
    void doubleStrikeCapturesPreRageBaseAndHonorsTheOneSecondCooldown() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Rage", 6, "Double Strike", 3));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of());
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = tough(defenderSetup);
        final double start = defender.health();
        final Probe probe = new Probe();

        probe.swing(attacker, defender, 0, 0);
        assertEquals(8.0, probe.at(Lane.FINALIZER), EPS);
        assertEquals(8.0, probe.lastCaptured, EPS);
        assertEquals(16.0, probe.at(Lane.MONITOR), EPS);
        assertEquals(start - 16.0, defender.health(), EPS);
        assertEquals(1, probe.draws);

        probe.swing(attacker, defender, 10); // Cooldown suppresses the proc roll.
        assertEquals(12.8, probe.at(Lane.FINALIZER), EPS);
        assertEquals(12.8, probe.at(Lane.MONITOR), EPS);
        assertEquals(start - 16.0 - 12.8, defender.health(), EPS);
        assertEquals(1, probe.draws);

        probe.swing(attacker, defender, 20, 0); // Exactly 20 ticks after the claim.
        assertEquals(17.6, probe.at(Lane.FINALIZER), EPS);
        assertEquals(8.0, probe.lastCaptured, EPS); // Still captured before Rage's 2.2x multiplier.
        assertEquals(25.6, probe.at(Lane.MONITOR), EPS);
        assertEquals(start - 16.0 - 12.8 - 25.6, defender.health(), EPS);
        assertEquals(2, probe.draws);
    }

    @Test
    void doubleStrikeUsesPostSharedBaseAndDoesNotClaimCooldownWhenCancelled() {
        final var armored = armor(ArmorMaterial.DIAMOND, Map.of("Armored", 4));
        final Setup defenderSetup = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of()),
                Map.of(ArmorSlot.HEAD, armored, ArmorSlot.CHEST, armored, ArmorSlot.LEGS, armored, ArmorSlot.FEET, armored), null);
        final Probe shared = new Probe(0);
        shared.swing(fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3))), fighter(defenderSetup), 0);
        assertEquals(5.632, shared.lastCaptured, EPS); // 8 * (1 - 29.6 pp), before Rage and sword bonuses.
        assertEquals(5.63, shared.at(Lane.FINALIZER), EPS);
        assertEquals(11.262, shared.at(Lane.MONITOR), EPS);
        assertEquals(1, shared.draws);

        final Setup dodger = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                armor(ArmorMaterial.DIAMOND, Map.of("Dodge", 1)));
        final FighterState attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3)));
        final FighterState defender = tough(dodger);
        final double before = defender.health();
        final Probe cancelled = new Probe(0, 0); // Double Strike proc, then Dodge cancels at HIGHEST.
        cancelled.swing(attacker, defender, 0);
        assertEquals(before, defender.health(), EPS);
        assertEquals(2, cancelled.draws);
        cancelled.resetTrace();
        cancelled.swing(attacker, defender, 10, 0, 99); // The pending hit never spent the cooldown.
        assertEquals(16.0, cancelled.at(Lane.MONITOR), EPS);
        final double landed = VanillaDamage.mitigate(16.0, defender.setup().armorPoints(),
                defender.setup().toughness(), 0, 0, false, 0, 0).healthLoss();
        assertEquals(before - landed, defender.health(), EPS);
        assertEquals(4, cancelled.draws);
    }

    @Test
    void doubleStrikeFoldsAfterTheFinalizerWithoutScalingOrRetriggeringFastTurn() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Fast Turn", 1, "Double Strike", 3));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of()));
        final Probe probe = new Probe(5, 0); // Fast Turn and Double Strike proc; no other roll.
        probe.swing(attacker, defender, 0);
        final double fast = 8.0 * (1.0 + 1.0 / 2.0); // Fast Turn Bonus-Damage-Divisor 2 -> x1.5 = 12.0
        assertEquals(fast, probe.at(Lane.SWORD_MULTIPLIER), EPS);
        assertEquals(12.0, probe.at(Lane.FINALIZER), EPS);
        assertEquals(20.0, probe.at(Lane.MONITOR), EPS); // Double Strike folds the base 8.0 strike on top
        assertEquals(20.0 - 20.0, defender.health(), EPS);
        assertEquals(2, probe.draws); // No extra roll from the folded strike.
        assertTrue(probe.retaliations.isEmpty());
    }

    @Test
    void berserkUsesLevelDurationAndLaterHitsUseSakuraThenStrengthTrim() {
        for (int level = 1; level <= 3; level++) {
            final Setup attackerSetup = weapon(WeaponType.NETHERITE_AXE, Map.of("Berserk", level));
            final FighterState attacker = fighter(attackerSetup);
            final FighterState defender = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of()));
            final Probe probe = new Probe();
            probe.monitorBase = 0.0;

            probe.swing(attacker, defender, 0, 0); // Proc, but this hit was already computed without it.
            assertEquals(level, attacker.level(Status.STRENGTH));
            assertEquals(10.0, probe.at(Lane.SERVER), EPS);
            assertEquals(10.0, probe.at(Lane.STRENGTH), EPS);

            probe.swing(attacker, defender, 10, 99);
            final double buffed = 10.0 * (1.0 + 0.65 * level);
            assertEquals(level, attacker.level(Status.STRENGTH));
            assertEquals(buffed, probe.at(Lane.SERVER), EPS);
            assertEquals(StrengthDamage.strengthDamage(buffed, level, tuning.strengthDamagePerLevel()),
                    probe.at(Lane.STRENGTH), EPS);

            final int expiresAt = (5 + level) * 20;
            probe.swing(attacker, defender, expiresAt - 10, 99);
            assertEquals(buffed, probe.at(Lane.SERVER), EPS);
            probe.swing(attacker, defender, expiresAt, 99);
            assertEquals(0, attacker.level(Status.STRENGTH));
            assertEquals(10.0, probe.at(Lane.SERVER), EPS);
            assertEquals(10.0, probe.at(Lane.STRENGTH), EPS);
            assertEquals(4, probe.draws);
        }
    }

    @Test
    void wornHulkDrunkAndCyborgPassivesAreStrongestWinsAndFeedStrengthTrim() {
        final Setup stacked = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Drunk", 3)))
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of("Hulk", 2)))
                .withPiece(ArmorSlot.FEET, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)));
        final FighterState stackedFighter = fighter(stacked);
        assertEquals(3, stackedFighter.level(Status.STRENGTH)); // Drunk III beats Hulk II and Cyborg I.
        assertEquals(2, stackedFighter.level(Status.RESISTANCE));
        assertEquals(3, stackedFighter.level(Status.SLOWNESS));

        final Setup repeated = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)))
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)));
        assertEquals(2, fighter(repeated).level(Status.STRENGTH)); // Cyborg II once, not 2+2.

        final Setup cyborg = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)));
        assertEquals(2, fighter(cyborg).level(Status.STRENGTH)); // CustomManager offset 0: amplifier 1.
        final Setup drunk = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Drunk", 1)));
        assertEquals(1, fighter(drunk).level(Status.STRENGTH));
        assertEquals(1, fighter(drunk).level(Status.SLOWNESS));
        assertEquals(0, fighter(drunk).level(Status.RESISTANCE));

        final Setup hulkAxe = weapon(WeaponType.NETHERITE_AXE, Map.of())
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of("Hulk", 2)));
        final Probe probe = new Probe();
        probe.monitorBase = 0.0;
        probe.swing(fighter(hulkAxe), fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of())), 0);
        final double raw = 10.0 * (1.0 + 0.65 * 2);
        assertEquals(raw, probe.at(Lane.SERVER), EPS);
        assertEquals(StrengthDamage.strengthDamage(raw, 2, tuning.strengthDamagePerLevel()), probe.at(Lane.STRENGTH), EPS);
        assertEquals(0, probe.draws);
    }

    @Test
    void paralyzeDealsFiveHpThroughArmorLeavesNoSlownessAndHasSixSecondCooldown() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Paralyze", 3));
        final Setup armoredDefender = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of()))
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of()))
                .withPiece(ArmorSlot.LEGS, armor(ArmorMaterial.DIAMOND, Map.of()))
                .withPiece(ArmorSlot.FEET, armor(ArmorMaterial.DIAMOND, Map.of()));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(armoredDefender);
        final Probe probe = new Probe();
        probe.monitorBase = 0.0;

        probe.swing(attacker, defender, 0, 0);
        assertEquals(15.0, defender.health(), EPS); // 5 generic/magic damage ignores the armor points.
        assertEquals(0, defender.level(Status.SLOWNESS), "Paralyze no longer applies Slowness");
        assertEquals("Paralyze", probe.retaliations.getFirst().effect);
        assertEquals(attackerSetup, probe.retaliations.getFirst().source);
        assertEquals(5.0, probe.retaliations.getFirst().damage.healthLoss(), EPS);
        assertEquals(1, probe.draws);

        probe.swing(attacker, defender, 10);
        assertEquals(15.0, defender.health(), EPS);
        assertEquals(1, probe.draws); // Cooldown check precedes the roll.
        defender.advanceTo(60);
        assertEquals(0, defender.level(Status.SLOWNESS));
        probe.swing(attacker, defender, 119);
        assertEquals(15.0, defender.health(), EPS);
        assertEquals(1, probe.draws);
        probe.swing(attacker, defender, 120, 0); // 60 effect ticks * 100ms = 120 simulated ticks.
        assertEquals(10.0, defender.health(), EPS);
        assertEquals(2, probe.draws);

        final Probe retry = new Probe();
        retry.monitorBase = 0.0;
        final FighterState retryAttacker = fighter(attackerSetup);
        final FighterState retryDefender = fighter(armoredDefender);
        retry.swing(retryAttacker, retryDefender, 0, 99); // Failed roll starts no cooldown.
        assertEquals(20.0, retryDefender.health(), EPS);
        retry.swing(retryAttacker, retryDefender, 10, 0);
        assertEquals(15.0, retryDefender.health(), EPS);
        assertEquals(2, retry.draws);
    }

    @Test
    void cactusStormcallerAndThornsDamageWithExpectedAttribution() {
        final Setup sword = weapon(WeaponType.NETHERITE_SWORD, Map.of());
        final Setup cactusDefender = sword.withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Cactus", 2)));
        final Probe cactus = new Probe();
        cactus.monitorBase = 0.0;
        final FighterState cactusWearer = fighter(cactusDefender);
        final FighterState cactusVictim = fighter(sword);
        cactus.swing(cactusVictim, cactusWearer, 0, 12); // Inclusive legacy roll at Cactus II threshold 12 (13%).
        assertEquals(18.0, cactusVictim.health(), EPS);
        assertEquals("Cactus", cactus.retaliations.getFirst().effect);
        assertEquals(cactusDefender, cactus.retaliations.getFirst().source);
        assertEquals(2.0, cactus.retaliations.getFirst().damage.healthLoss(), EPS);
        final Probe cactusMiss = new Probe();
        cactusMiss.monitorBase = 0.0;
        final FighterState cactusMissVictim = fighter(sword);
        cactusMiss.swing(cactusMissVictim, fighter(cactusDefender), 0, 13);
        assertEquals(20.0, cactusMissVictim.health(), EPS);
        assertTrue(cactusMiss.retaliations.isEmpty());

        final Setup stormDefender = sword.withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Stormcaller", 1)));
        final Probe storm = new Probe();
        storm.monitorBase = 0.0;
        final FighterState stormVictim = fighter(sword);
        storm.swing(stormVictim, fighter(stormDefender), 0, 10);
        assertEquals(15.0, stormVictim.health(), EPS);
        assertEquals("Stormcaller", storm.retaliations.getFirst().effect);
        assertEquals(stormDefender, storm.retaliations.getFirst().source);
        assertEquals(5.0, storm.retaliations.getFirst().damage.healthLoss(), EPS);
        final Probe stormMiss = new Probe();
        stormMiss.monitorBase = 0.0;
        final FighterState stormMissVictim = fighter(sword);
        stormMiss.swing(stormMissVictim, fighter(stormDefender), 0, 11);
        assertEquals(20.0, stormMissVictim.health(), EPS);
        assertTrue(stormMiss.retaliations.isEmpty());

        final ArmorPiece thornsPiece = new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, 3, Map.of());
        final Setup thornsDefender = sword.withPiece(ArmorSlot.CHEST, thornsPiece);
        final Probe min = new Probe(44, 0); // Thorns III is 45%; rolls 44,0 hit for 1.
        final FighterState minAttacker = fighter(sword);
        final FighterState minVictim = fighter(thornsDefender);
        min.swing(minAttacker, minVictim, 0);
        assertEquals(19.0, minAttacker.health(), EPS);
        assertEquals("Thorns", min.retaliations.getFirst().effect);
        assertEquals(thornsDefender, min.retaliations.getFirst().source);
        assertEquals(1.0, min.retaliations.getFirst().damage.healthLoss(), EPS);
        assertTrue(minVictim.health() < 20.0);

        final Probe max = new Probe(0, 3);
        final FighterState maxAttacker = fighter(sword);
        max.swing(maxAttacker, fighter(thornsDefender), 0);
        assertEquals(16.0, maxAttacker.health(), EPS); // 1-4 damage, max roll gives 4.
        final Probe failed = new Probe(45); // Chance roll only; 45 fails and consumes no damage roll.
        final FighterState failedAttacker = fighter(sword);
        failed.swing(failedAttacker, fighter(thornsDefender), 0);
        assertEquals(20.0, failedAttacker.health(), EPS);
        assertTrue(failed.retaliations.isEmpty());
    }

    @Test
    void retaliationAndDoubleStrikeNeverRecurseIntoOnHitProcs() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD,
                Map.of("Double Strike", 3, "Paralyze", 3, "Lifesteal", 5));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 3, Map.of("Cactus", 3, "Stormcaller", 5)));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        final List<String> labels = new ArrayList<>();
        final List<Setup> sources = new ArrayList<>();
        final int[] draws = {0};
        final double[] monitorBase = {Double.NaN};
        final Hooks hooks = new Hooks() {
            @Override public void retaliation(final Hit hit, final String effect, final Result damage) {
                labels.add(effect);
                sources.add(hit.attacker().setup());
            }
            @Override public void trace(final Hit hit, final Lane lane, final double base) {
                if (lane == Lane.MONITOR) monitorBase[0] = base;
            }
        };
        final ToIntFunction<Hit> roll = hit -> {
            draws[0]++;
            return 0;
        };
        new MeleeResolver(hooks, roll).resolve(hit(attacker, defender, 0));

        assertEquals(List.of("Paralyze", "Cactus", "Stormcaller", "Thorns"), labels);
        assertEquals(List.of(attackerSetup, defenderSetup, defenderSetup, defenderSetup), sources);
        // Lifesteal, Paralyze, Double Strike; Cactus, Stormcaller; Thorns chance + damage.
        assertEquals(7, draws[0]);
        assertEquals(16.0, monitorBase[0], EPS); // Double Strike folded exactly once.
        assertEquals(11.0, attacker.health(), EPS); // 1 (Thorns) + 3 (Cactus) + 5 (Stormcaller).
        assertTrue(defender.alive());
    }

    @Test
    void failedRollsLeaveStateAndCooldownsUntouchedAndAForcedProcRunsTheExpectedTrace() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD,
                Map.of("Double Strike", 3, "Paralyze", 3, "Lifesteal", 5));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 3, Map.of("Cactus", 3, "Stormcaller", 5)));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        final int[] failures = {0};
        final Hooks noProcHooks = new Hooks() {
            @Override public double monitor(final Hit hit, final double base, final double captured) { return 0.0; }
        };
        new MeleeResolver(noProcHooks, hit -> {
            failures[0]++;
            return 99;
        }).resolve(hit(attacker, defender, 0));
        assertEquals(5, failures[0]);
        assertEquals(20.0, attacker.health());
        assertEquals(20.0, defender.health());
        assertEquals(0, attacker.level(Status.STRENGTH));
        assertEquals(0, defender.level(Status.SLOWNESS));
        assertEquals(0, attacker.level(Status.SLOWNESS));

        // The failed hit claimed no Double Strike or Paralyze cooldown, so the next hit can still proc both.
        final Probe forced = new Probe(0, 0, 0, 0, 0, 0, 0);
        forced.swing(attacker, defender, 0);
        assertEquals(7, forced.draws);
        assertEquals(List.of("Paralyze", "Cactus", "Stormcaller", "Thorns"),
                forced.retaliations.stream().map(Retaliation::effect).toList());
        assertEquals(16.0, forced.at(Lane.MONITOR), EPS);
        assertEquals(0, defender.level(Status.SLOWNESS));
        assertEquals(0, attacker.level(Status.STRENGTH));
        assertEquals(11.0, attacker.health(), EPS);
    }

    @Test
    void forcedZeroRngProducesTheExpectedStateTraceAndParalyzeLeavesNoSlowness() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3, "Paralyze", 3));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 3, Map.of("Cactus", 1, "Stormcaller", 1)));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        final Probe probe = new Probe(0, 0, 0, 0, 0, 0);
        probe.swing(attacker, defender, 0);
        assertEquals(List.of("Paralyze", "Cactus", "Stormcaller", "Thorns"),
                probe.retaliations.stream().map(Retaliation::effect).toList());
        assertEquals(6, probe.draws);
        assertEquals(16.0, probe.at(Lane.MONITOR), EPS);
        assertEquals(0, defender.level(Status.SLOWNESS));
        assertEquals(13.0, attacker.health(), EPS); // Cactus 1 + Stormcaller 5 + Thorns 1 = 7 lost.
        defender.advanceTo(59);
        assertEquals(0, defender.level(Status.SLOWNESS));
        defender.advanceTo(60);
        assertEquals(0, defender.level(Status.SLOWNESS));
    }

    private static Setup weapon(final WeaponType type, final Map<String, Integer> enchants) {
        return new Setup(new Weapon(type, 0, enchants));
    }

    private static ArmorPiece armor(final ArmorMaterial material, final Map<String, Integer> enchants) {
        return new ArmorPiece(material, 0, 0, 0, enchants);
    }

    private static FighterState fighter(final Setup setup) {
        final Setup validated = setups.validate(setup);
        return new FighterState(validated, setups.gearEffects(validated));
    }

    private static FighterState tough(final Setup setup) {
        final FighterState fighter = fighter(setup);
        fighter.applyStatus(Status.HEALTH_BOOST, 20, 1000);
        fighter.heal(1000.0);
        return fighter;
    }

    private static Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        return new Hit(1L, tick, DuelPolicy.DEFAULT, tuning, new SplittableRandom(1L), attacker, defender);
    }

    private record Retaliation(String effect, Setup source, Result damage) {}

    private static final class Probe implements Hooks {
        final ArrayDeque<Integer> rolls = new ArrayDeque<>();
        final List<Retaliation> retaliations = new ArrayList<>();
        final Map<Lane, Double> trace = new EnumMap<>(Lane.class);
        final List<Lane> order = new ArrayList<>();
        int draws;
        Double monitorBase;
        double lastCaptured = Double.NaN;
        final MeleeResolver resolver = new MeleeResolver(this, ignored -> {
            draws++;
            assertFalse(rolls.isEmpty(), "Unexpected proc roll after " + order);
            return rolls.remove();
        });

        Probe(final int... initial) {
            for (final int roll : initial) rolls.add(roll);
        }

        void swing(final FighterState attacker, final FighterState defender, final int tick, final int... extra) {
            for (final int roll : extra) rolls.add(roll);
            attacker.advanceTo(tick);
            defender.advanceTo(tick);
            order.clear();
            trace.clear();
            lastCaptured = Double.NaN;
            resolver.resolve(hit(attacker, defender, tick));
            assertTrue(rolls.isEmpty(), "Missing proc rolls: " + rolls);
        }

        double at(final Lane lane) { return trace.get(lane); }

        void resetTrace() {
            order.clear();
            trace.clear();
            retaliations.clear();
            lastCaptured = Double.NaN;
        }

        @Override
        public double monitor(final Hit hit, final double base, final double captured) {
            lastCaptured = captured;
            return monitorBase == null ? base : monitorBase;
        }

        @Override
        public void trace(final Hit hit, final Lane lane, final double base) {
            order.add(lane);
            trace.put(lane, base);
        }

        @Override
        public void retaliation(final Hit hit, final String effect, final Result damage) {
            retaliations.add(new Retaliation(effect, hit.attacker().setup(), damage));
        }
    }
}
