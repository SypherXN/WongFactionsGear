package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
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

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeSavesTest {

    private static final double EPS = 1e-8;
    private static final Setup SWORD = sword(Map.of());
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void loadTuning() throws Exception {
        tuning = SimTuning.load(Path.of("src/main/resources"));
        setups = new SetupSpace(tuning);
    }

    @Test
    void blockPrecedesInversionAndReflectionDoesNotReenterTheSaves() {
        final var attacker = fighter(sword(Map.of("Fast Turn", 1, "Block", 3)));
        final var defender = fighter(sword(Map.of("Block", 3, "Inversion", 4))
                .withPiece(ArmorSlot.HEAD, armor(Map.of("Dodge", 3))));
        health(defender, 15.0);
        final var probe = new Probe();
        probe.ints(12); // exact legacy boundary for Block III
        probe.hit(attacker, defender, 0);
        assertEquals(15.0, defender.health());
        assertEquals(16.4, attacker.health(), EPS);
        assertEquals(List.of(Lane.SERVER, Lane.TENACITY, Lane.STRENGTH, Lane.BULWARK, Lane.PRE_HIGHEST), probe.order);
        assertEquals(1, probe.intDraws); // no Inversion, Fast Turn, reflected Block, or armor roll

        probe.ints(13, 10); // Block fails, Inversion IV passes at its inclusive boundary
        probe.hit(attacker, defender, 10);
        assertEquals(18.0, defender.health());
        assertEquals(16.4, attacker.health(), EPS);
        assertEquals(3, probe.intDraws);
    }

    @Test
    void inversionCooldownSkipsRollAndHealsOnlyUpToMax() {
        final var attacker = fighter(SWORD);
        final Setup wearer = sword(Map.of("Inversion", 4));
        final var defender = fighter(wearer);
        final var probe = new Probe();
        health(defender, 19.0);
        probe.ints(10);
        probe.hit(attacker, defender, 0);
        assertEquals(20.0, defender.health());
        probe.hit(attacker, defender, 39);
        assertEquals(12.0, defender.health());
        assertEquals(1, probe.intDraws);
        probe.ints(10);
        probe.hit(attacker, defender, 40);
        assertEquals(15.0, defender.health());

        final var freshTrial = fighter(wearer);
        probe.ints(10);
        probe.hit(attacker, freshTrial, 0);
        assertEquals(20.0, freshTrial.health());
        assertEquals(3, probe.intDraws);
    }

    @Test
    void dodgeIsInclusiveAndStopsAtTheFirstSuccessfulPiece() {
        final var outfit = SWORD.withPiece(ArmorSlot.FEET, armor(Map.of("Dodge", 1)))
                .withPiece(ArmorSlot.HEAD, armor(Map.of("Dodge", 3, "Diminish", 1)));
        final var attacker = fighter(SWORD);
        final var wearer = fighter(outfit);
        final var probe = new Probe();
        probe.ints(5); // 6 outcomes (0–5), not 5.
        probe.hit(attacker, wearer, 0);
        assertEquals(20.0, wearer.health());
        assertEquals(1, probe.intDraws);
        probe.ints(6, 9); // first fails, Dodge III passes at 9 (10 outcomes), Diminish not rolled.
        probe.hit(attacker, wearer, 10);
        assertEquals(20.0, wearer.health());
        assertEquals(3, probe.intDraws);
        assertFalse(probe.order.contains(Lane.MONITOR));
    }

    @Test
    void deathGodRollsOnlyOnTheLethalProbeAndRefillsHealth() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.HEAD, armor(Map.of("Death God", 3))));
        final var probe = new Probe();
        probe.hit(attacker, wearer, 0);
        assertTrue(wearer.health() < 20.0);
        assertEquals(0, probe.intDraws);
        health(wearer, 2.0);
        probe.ints(20);
        probe.hit(attacker, wearer, 10);
        assertEquals(20.0, wearer.health());
        health(wearer, 2.0);
        probe.ints(21);
        probe.hit(attacker, wearer, 20);
        assertEquals(0.0, wearer.health());
    }

    @Test
    void feignUsesOneCombinedRollAtTheProjectedCutAndPreservesPreHitHp() {
        final var attacker = fighter(SWORD);
        final var outfit = SWORD.withPiece(ArmorSlot.FEET, armor(Map.of("Feign Death", 1)))
                .withPiece(ArmorSlot.HEAD, armor(Map.of("Feign Death", 4)));
        final var wearer = fighter(outfit);
        final var probe = new Probe();
        final double damage = CombatMath.mitigateMelee(hit(attacker, wearer, 0), 8.0).healthLoss();
        final double nearCut = 5.0 + damage - EPS;
        health(wearer, nearCut + 0.01);
        probe.hit(attacker, wearer, 0);
        assertEquals(0, probe.doubleDraws);
        health(wearer, nearCut);

        probe.doubles(0.239); // 1 - (1 - .05) * (1 - .20) = .24.
        probe.hit(attacker, wearer, 10);
        assertEquals(nearCut, wearer.health(), EPS);
        assertTrue(probe.resolver.hidden(wearer));
        wearer.advanceTo(129);
        assertTrue(probe.resolver.hidden(wearer));
        wearer.advanceTo(130);
        assertFalse(probe.resolver.hidden(wearer));

        probe.hit(attacker, wearer, 2409);
        assertEquals(1, probe.doubleDraws);
        assertEquals(5.0, wearer.health(), 2 * EPS);
        health(wearer, nearCut);
        probe.doubles(0.239);
        probe.hit(attacker, wearer, 2410);
        assertEquals(2, probe.doubleDraws);
        assertTrue(probe.resolver.hidden(wearer));

        final var fail = fighter(outfit);
        health(fail, nearCut);
        probe.doubles(0.241);
        probe.hit(attacker, fail, 0);
        assertFalse(probe.resolver.hidden(fail));
        assertEquals(5.0, fail.health(), 2 * EPS);
        assertEquals(3, probe.doubleDraws); // a failed HIGHEST attempt never retries at MONITOR
    }

    @Test
    void feignRetriesOnlyForAHitNewlyBelowTheCutAndStillPrecedesUndying() {
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Feign Death", 1, "Undying", 1, "Bulwark", 1))));
        final var attacker = fighter(SWORD);
        final var probe = new Probe();
        probe.monitor = ignored -> 100.0;
        probe.doubles(0.049);
        probe.hit(attacker, wearer, 0); // HIGHEST: not eligible; MONITOR: lethal
        assertEquals(20.0, wearer.health());
        assertTrue(probe.at(Lane.BULWARK) < 8.0);
        assertEquals(0.0, probe.at(Lane.MONITOR));
        assertTrue(probe.resolver.hidden(wearer));
        assertEquals(1, probe.doubleDraws);

        probe.hit(attacker, wearer, 10); // Feign already active/cooling down; Undying is still available
        assertEquals(1.0, wearer.health(), EPS);
        assertTrue(probe.at(Lane.BULWARK) < 8.0); // MONITOR Feign cancel discarded the first pending claim.
        assertEquals(1, probe.doubleDraws);
        probe.monitor = ignored -> null;
        final var opponent = fighter(SWORD);
        probe.hit(wearer, opponent, 20);
        assertFalse(probe.resolver.hidden(wearer)); // Feign I ends after one landed outgoing hit
    }

    @Test
    void bulwarkCutsThePostTenacityAndPostStrengthFinalDamageBeforeHighest() {
        final var attacker = fighter(SWORD);
        attacker.applyStatus(Status.STRENGTH, 2, 100);
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Tenacity", 2, "Bulwark", 3))));
        health(wearer, 8.0);
        final var probe = new Probe();
        probe.hit(attacker, wearer, 0);
        final var hit = hit(attacker, wearer, 0);
        final double low = probe.at(Lane.TENACITY);
        final double normal = StrengthDamage.strengthDamage(low, 2, tuning.strengthDamagePerLevel());
        assertTrue(low < probe.at(Lane.SERVER));
        assertEquals(normal, probe.at(Lane.STRENGTH), EPS);
        assertEquals(CombatMath.mitigateMelee(hit, normal).healthLoss() * 0.5,
                CombatMath.mitigateMelee(hit, probe.at(Lane.BULWARK)).healthLoss(), EPS);
        assertEquals(probe.at(Lane.BULWARK), probe.at(Lane.PRE_HIGHEST), EPS);
        assertEquals(List.of(Lane.SERVER, Lane.TENACITY, Lane.STRENGTH, Lane.BULWARK, Lane.PRE_HIGHEST),
                probe.order.subList(0, 5));
        assertEquals(0, probe.intDraws);
    }

    @Test
    void bulwarkOnlyCommitsForAnUncancelledPositiveHitAndReadiesAtNineSeconds() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Bulwark", 1, "Dodge", 1))));
        final var probe = new Probe();
        probe.ints(0);
        probe.hit(attacker, wearer, 0); // Dodge cancels after Bulwark's NORMAL claim.
        assertEquals(20.0, wearer.health());
        assertTrue(probe.at(Lane.BULWARK) < 8.0);

        for (final double invalid : new double[]{0.0, Double.NaN}) {
            probe.monitor = ignored -> invalid;
            probe.ints(99);
            probe.hit(attacker, wearer, invalid == 0.0 ? 10 : 20);
            assertTrue(probe.at(Lane.BULWARK) < 8.0);
            assertEquals(20.0, wearer.health());
        }
        probe.monitor = ignored -> null;
        probe.ints(99);
        probe.hit(attacker, wearer, 30);
        assertTrue(probe.at(Lane.BULWARK) < 8.0);
        probe.ints(99);
        probe.hit(attacker, wearer, 209);
        assertEquals(8.0, probe.at(Lane.BULWARK));
        probe.ints(99);
        probe.hit(attacker, wearer, 210);
        assertTrue(probe.at(Lane.BULWARK) < 8.0);
        assertTrue(wearer.health() < 20.0);
    }

    @Test
    void lastStandFlushKeepsTheTriggeringHitAndBuffsExpireIndependently() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Last Stand", 1))));
        final var probe = new Probe();
        final double loss = CombatMath.mitigateMelee(hit(attacker, wearer, 0), 8.0).healthLoss();
        final double threshold = 4.0 + loss - EPS;
        health(wearer, threshold + 0.01);
        probe.hit(attacker, wearer, 0);
        assertEquals(0, wearer.level(Status.ABSORPTION));

        health(wearer, threshold);
        probe.hit(attacker, wearer, 10);
        assertEquals(4.0, wearer.health(), 2 * EPS);
        assertEquals(2, wearer.level(Status.ABSORPTION));
        assertEquals(1, wearer.level(Status.RESISTANCE));
        assertEquals(8.0, wearer.absorption());
        wearer.advanceTo(89);
        assertEquals(1, wearer.level(Status.RESISTANCE));
        wearer.advanceTo(90);
        assertEquals(0, wearer.level(Status.RESISTANCE));
        assertEquals(2, wearer.level(Status.ABSORPTION));
        wearer.advanceTo(109);
        assertEquals(2, wearer.level(Status.ABSORPTION));
        wearer.advanceTo(110);
        assertEquals(0.0, wearer.absorption());

        health(wearer, threshold);
        probe.hit(attacker, wearer, 1509);
        assertEquals(0, wearer.level(Status.ABSORPTION));
        health(wearer, threshold);
        probe.hit(attacker, wearer, 1510);
        assertEquals(2, wearer.level(Status.ABSORPTION));
        assertEquals(0, probe.intDraws);
    }

    @Test
    void lastStandRewritesOnlyLaterGearDamageUnderTheNewBuffs() {
        final var attacker = fighter(SWORD.withGearSet("phantom"));
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Last Stand", 1))));
        final var target = wearer.setup();
        health(wearer, 9.0);
        final double original = CombatMath.mitigateMelee(hit(attacker, wearer, 0), 8.0).healthLoss();
        final var probe = new Probe();
        probe.hit(attacker, wearer, 0);
        final double oldAbsorbed = VanillaDamage.mitigate(8.0, target.armorPoints(), target.toughness(),
                0, 0, false, 1, 8.0).absorbed();
        final double newAbsorbed = VanillaDamage.mitigate(10.0, target.armorPoints(), target.toughness(),
                0, 0, false, 1, 8.0).absorbed();
        assertEquals(8.0, probe.at(Lane.LAST_STAND));
        assertEquals(10.0, probe.at(Lane.FINALIZER));
        assertEquals(9.0 - original, wearer.health(), EPS);
        assertEquals(8.0 - (newAbsorbed - oldAbsorbed), wearer.absorption(), EPS);
    }

    @Test
    void undyingLeavesOneHpReadiesAtNinetySecondsAndOnlyUnsavedLethalHitsEndTheDuel() {
        final var attacker = fighter(SWORD);
        final var outfit = SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Undying", 1)));
        final var wearer = fighter(outfit);
        final var probe = new Probe();
        health(wearer, 2.0);
        probe.hit(attacker, wearer, 0);
        assertEquals(1.0, wearer.health(), EPS);
        probe.hit(attacker, wearer, 1799);
        assertFalse(wearer.alive());

        final var fresh = fighter(outfit);
        health(fresh, 0.5);
        probe.hit(attacker, fresh, 0);
        assertEquals(1.0, fresh.health(), EPS);
        probe.hit(attacker, fresh, 1800);
        assertEquals(1.0, fresh.health(), EPS);

        final var overkill = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override public double monitor(final Hit hit, final double base, final double preRage) { return 100.0; }
        });
        final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1);
        final var match = new Matchup(tuning, policy, hit -> { if (hit.attacker().setup().equals(SWORD)) overkill.resolve(hit); });
        // Only SWORD's windows resolve; Undying saves every one of them, so no trial can end in a win.
        assertEquals(new WinRate(0, 0, 40), match.run(SWORD, outfit, 40, 17L));
        final var withoutSave = SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of()));
        final WinRate unsaved = match.run(SWORD, withoutSave, 40, 17L);
        assertEquals(0, unsaved.winsB());
        assertTrue(unsaved.winsA() > 0 && unsaved.draws() > 0); // the window goes to either side
        assertEquals(40, unsaved.winsA() + unsaved.draws());
    }

    @Test
    void curseFillsGapsAtTheLevelThresholdAndUsesHysteresisAndTimedLapse() {
        final var other = fighter(SWORD);
        final var wearer = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Curse", 5))));
        final var probe = new Probe();
        probe.monitor = ignored -> 0.0;
        health(wearer, 8.0); // V: exact 40% cutoff.
        wearer.applyStatus(Status.STRENGTH, 3, 30);
        probe.hit(wearer, other, 0);
        assertEquals(3, wearer.level(Status.STRENGTH));
        assertEquals(1, wearer.level(Status.SLOWNESS));
        assertEquals(2, wearer.level(Status.RESISTANCE));
        health(wearer, 8.5); // crossed the cutoff, but not the 45% re-arm threshold.
        probe.hit(wearer, other, 10);
        health(wearer, 8.0);
        probe.hit(wearer, other, 20);
        assertEquals(2, wearer.level(Status.RESISTANCE));
        probe.hit(wearer, other, 40);
        assertEquals(0, wearer.level(Status.RESISTANCE));
        assertEquals(0, wearer.level(Status.STRENGTH));
        assertEquals(0, wearer.level(Status.SLOWNESS));
        health(wearer, 9.0);
        probe.hit(wearer, other, 50);
        health(wearer, 8.0);
        probe.hit(wearer, other, 60);
        assertEquals(1, wearer.level(Status.STRENGTH));
        assertEquals(2, wearer.level(Status.RESISTANCE));
        assertEquals(1, wearer.level(Status.SLOWNESS));

        final var lower = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of("Curse", 4))));
        health(lower, 7.0);
        probe.hit(lower, other, 0);
        assertEquals(1, lower.level(Status.STRENGTH));
        assertEquals(1, lower.level(Status.RESISTANCE));
        assertEquals(1, lower.level(Status.SLOWNESS));
        assertEquals(0, probe.intDraws);
    }

    @Test
    void deadAndNonMeleeFightersCannotTriggerSavesAndZeroHpLossDoesNotSpendInversion() {
        final var outfit = sword(Map.of("Inversion", 4));
        final var attacker = fighter(SWORD);
        final var defender = fighter(outfit);
        final var probe = new Probe();
        defender.applyStatus(Status.ABSORPTION, 2, 10);
        probe.hit(attacker, defender, 0);
        assertEquals(20.0, defender.health()); // fully absorbed: no proc/claim
        assertEquals(0, probe.intDraws);
        probe.ints(10);
        probe.hit(attacker, defender, 10);
        assertEquals(20.0, defender.health());
        assertEquals(1, probe.intDraws);

        final var bow = fighter(new Setup(new Weapon(WeaponType.BOW)));
        probe.hit(bow, defender, 50);
        assertTrue(probe.order.isEmpty());
        defender.damage(100.0);
        probe.hit(attacker, defender, 60);
        assertTrue(probe.order.isEmpty());
        assertEquals(1, probe.intDraws);
        assertEquals(0.0, defender.health());
    }

    private static Setup sword(final Map<String, Integer> enchants) {
        return new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, enchants));
    }

    private static ArmorPiece armor(final Map<String, Integer> enchants) {
        return new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants);
    }

    private static FighterState fighter(final Setup setup) {
        return new FighterState(setups.validate(setup), setups.gearEffects(setup));
    }

    private static void health(final FighterState fighter, final double health) {
        if (health < fighter.health()) fighter.damage(fighter.health() - health + fighter.absorption());
        else fighter.heal(health - fighter.health());
    }

    private static Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        return new Hit(1L, tick, DuelPolicy.DEFAULT, tuning, new SplittableRandom(1L), attacker, defender);
    }

    private static final class Probe implements MeleeResolver.Hooks {
        final ArrayDeque<Integer> integers = new ArrayDeque<>();
        final ArrayDeque<Double> doubles = new ArrayDeque<>();
        final Map<Lane, Double> trace = new EnumMap<>(Lane.class);
        final List<Lane> order = new ArrayList<>();
        int intDraws;
        int doubleDraws;
        Function<Hit, Double> monitor = ignored -> null;
        final MeleeResolver resolver = new MeleeResolver(this, ignored -> {
            intDraws++;
            assertFalse(integers.isEmpty(), "Unexpected proc roll after " + order);
            return integers.remove();
        }, ignored -> {
            doubleDraws++;
            assertFalse(doubles.isEmpty(), "Unexpected combined roll after " + order);
            return doubles.remove();
        });

        void ints(final int... rolls) { for (final int roll : rolls) integers.add(roll); }
        void doubles(final double... rolls) { for (final double roll : rolls) doubles.add(roll); }
        double at(final Lane lane) { return trace.get(lane); }

        void hit(final FighterState attacker, final FighterState defender, final int tick) {
            order.clear();
            trace.clear();
            attacker.advanceTo(tick);
            defender.advanceTo(tick);
            resolver.resolve(MeleeSavesTest.hit(attacker, defender, tick));
            assertTrue(integers.isEmpty(), "Expected more per-piece rolls");
            assertTrue(doubles.isEmpty(), "Expected another combined roll");
        }

        @Override public double monitor(final Hit hit, final double base, final double preRage) {
            final Double override = monitor.apply(hit);
            return override == null ? base : override;
        }

        @Override public void trace(final Hit hit, final Lane lane, final double base) {
            trace.put(lane, base);
            order.add(lane);
        }
    }
}
