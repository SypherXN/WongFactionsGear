package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mixed melee-vs-bow duels: independent cadences, arrow flights, pause isolation and mixed routing. */
class MixedMatchupTest {

    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private static final Setup AXE = new Setup(new Weapon(WeaponType.NETHERITE_AXE));
    private static final Setup BOW = new Setup(new Weapon(WeaponType.BOW));

    private static DuelPolicy mixedPolicy(final int bowInterval, final int timeLimit) {
        return new DuelPolicy(Stance.STANDING,
                new DuelPolicy.BowPolicy(10.0, bowInterval, 20, 0, DuelPolicy.AimMode.UNIFORM,
                        DuelPolicy.MainArrowHit.ALWAYS_HIT), timeLimit);
    }

    private static Setup armored(final Setup base) {
        Setup result = base;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(ArmorMaterial.NETHERITE, 6, 6, Map.of()));
        }
        return result;
    }

    private static Setup feignArmor(final Setup base) {
        Setup result = base;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, Map.of("Feign Death", 1)));
        }
        return result;
    }

    /** Never damages anyone, so every due attack window for the whole duel is observed. */
    private static final class CadenceRecorder implements HitResolver {
        final List<Integer> meleeTicks = new ArrayList<>();
        final List<Integer> bowTicks = new ArrayList<>();
        final List<String> order = new ArrayList<>();

        @Override
        public void resolve(final Hit hit) {
            final boolean bow = hit.attacker().setup().bow();
            (bow ? bowTicks : meleeTicks).add(hit.tick());
            order.add((bow ? "bow@" : "melee@") + hit.tick());
        }
    }

    @Test
    void meleeAndBowKeepTheirOwnCadencesInEveryDirection() {
        final int timeLimit = 100;
        final List<Integer> expectedMelee = IntStream.range(0, timeLimit).filter(tick -> tick % 10 == 0)
                .boxed().toList();
        for (final Setup melee : List.of(SWORD, AXE)) {
            for (final int interval : new int[]{25, 12}) {
                final List<Integer> expectedBow = IntStream.range(0, timeLimit).filter(tick -> tick % interval == 0)
                        .boxed().toList();
                for (final boolean bowFirst : new boolean[]{false, true}) {
                    final DuelPolicy policy = mixedPolicy(interval, timeLimit);
                    final CadenceRecorder first = new CadenceRecorder();
                    optionalAssertRate(new Matchup(TUNING, policy, first)
                            .run(bowFirst ? BOW : melee, bowFirst ? melee : BOW, 1, 7L), 1);
                    assertEquals(expectedMelee, first.meleeTicks, "melee cadence vs bow interval " + interval);
                    assertEquals(expectedBow, first.bowTicks, "bow cadence interval " + interval);
                    // Both sides still act on ticks where the two cadences coincide, in deterministic order.
                    assertTrue(first.meleeTicks.stream().anyMatch(first.bowTicks::contains));
                    final CadenceRecorder repeat = new CadenceRecorder();
                    new Matchup(TUNING, policy, repeat).run(bowFirst ? BOW : melee, bowFirst ? melee : BOW, 1, 7L);
                    assertEquals(first.order, repeat.order);
                }
            }
        }
    }

    private static void optionalAssertRate(final WinRate rate, final int trials) {
        assertEquals(trials, rate.winsA() + rate.winsB() + rate.draws());
    }

    @Test
    void realMixedDuelsFireArrowsOnBowCadenceAndHitTheMeleeDefender() {
        final DuelPolicy policy = mixedPolicy(25, 100);
        for (final Setup melee : List.of(SWORD, AXE)) {
            for (final boolean bowFirst : new boolean[]{false, true}) {
                final List<Integer> meleeHits = new ArrayList<>();
                final List<Integer> releases = new ArrayList<>();
                final List<Integer> impacts = new ArrayList<>();
                final boolean[] arrowLaneResolved = {false};
                final MeleeResolver.Hooks meleeHooks = new MeleeResolver.Hooks() {
                    @Override public double monitor(final Hit hit, final double base, final double captured) {
                        assertFalse(hit.attacker().setup().bow());
                        assertTrue(hit.defender().setup().bow());
                        meleeHits.add(hit.tick());
                        return base;
                    }
                };
                final BowResolver.Hooks bowHooks = new BowResolver.Hooks() {
                    @Override public void arrowReleased(final Hit hit, final BowShot shot) {
                        assertTrue(hit.attacker().setup().bow());
                        assertFalse(hit.defender().setup().bow());
                        releases.add(hit.tick());
                    }

                    @Override public void arrowImpacted(final Hit hit, final BowShot shot) {
                        assertTrue(shot.hit(), "the arrow must reach the melee defender");
                        assertFalse(hit.defender().setup().bow());
                        impacts.add(hit.tick());
                    }

                    @Override public void bowTrace(final Hit hit, final BowResolver.Lane lane, final double value) {
                        if (lane == BowResolver.Lane.VENOM) {
                            assertFalse(hit.defender().setup().bow());
                            arrowLaneResolved[0] = true;
                        }
                    }
                };
                final var resolver = new CombatResolver(new MeleeResolver(meleeHooks), new BowResolver(bowHooks));
                final Setup a = armored(bowFirst ? BOW : melee);
                final Setup b = armored(bowFirst ? melee : BOW);
                optionalAssertRate(new Matchup(TUNING, policy, resolver).run(a, b, 1, 7L), 1);
                assertEquals(List.of(0, 10, 20, 30, 40, 50, 60, 70, 80, 90), meleeHits);
                assertEquals(List.of(25, 50, 75), releases);
                assertEquals(List.of(29, 54, 79), impacts);
                assertTrue(arrowLaneResolved[0], "the arrow hit must resolve bow lanes against the melee defender");
            }
        }
    }

    /** Starts one escape window on a chosen weapon category at tick 0 and records resolve calls. */
    private static final class PauseRecorder implements HitResolver {
        final boolean pauseBow;
        final List<Integer> meleeTicks = new ArrayList<>();
        final List<Integer> bowTicks = new ArrayList<>();
        boolean started;

        PauseRecorder(final boolean pauseBow) { this.pauseBow = pauseBow; }

        @Override public void tick(final Hit hit) {
            if (started || hit.tick() != 0) return;
            started = true;
            final FighterState target = hit.attacker().setup().bow() == pauseBow ? hit.attacker() : hit.defender();
            target.escape().start(0);
        }

        @Override public void resolve(final Hit hit) {
            (hit.attacker().setup().bow() ? bowTicks : meleeTicks).add(hit.tick());
        }
    }

    @Test
    void anEscapePausesOnlyThePausedFightersOwnMixedWindows() {
        final DuelPolicy policy = mixedPolicy(25, 100);
        final PauseRecorder bowPaused = new PauseRecorder(true);
        optionalAssertRate(new Matchup(TUNING, policy, bowPaused).run(SWORD, BOW, 1, 7L), 1);
        assertEquals(List.of(0, 10, 20, 30, 40, 50, 60, 70, 80, 90), bowPaused.meleeTicks);
        assertEquals(List.of(50, 75), bowPaused.bowTicks);

        final PauseRecorder meleePaused = new PauseRecorder(false);
        optionalAssertRate(new Matchup(TUNING, policy, meleePaused).run(BOW, SWORD, 1, 7L), 1);
        assertEquals(List.of(50, 60, 70, 80, 90), meleePaused.meleeTicks);
        assertEquals(List.of(0, 25, 50, 75), meleePaused.bowTicks);
    }

    @Test
    void bothLeadOrientationsResolveSimultaneousWindowsLeadFirst() {
        final DuelPolicy policy = mixedPolicy(25, 20);
        final Map<Long, List<String>> tickZeroOrder = new LinkedHashMap<>();
        final HitResolver recorder = hit -> {
            if (hit.tick() == 0) {
                tickZeroOrder.computeIfAbsent(hit.trialSeed(), ignored -> new ArrayList<>())
                        .add(hit.attacker().setup().bow() ? "bow" : "melee");
            }
        };
        final WinRate rate = new Matchup(TUNING, policy, recorder).run(SWORD, BOW, 32, 13L);
        assertEquals(32, rate.winsA() + rate.winsB() + rate.draws());
        final Set<String> leads = new HashSet<>();
        for (final Map.Entry<Long, List<String>> entry : tickZeroOrder.entrySet()) {
            final List<String> order = entry.getValue();
            assertEquals(2, order.size());
            assertFalse(order.get(0).equals(order.get(1)), order.toString());
            // SWORD sorts before BOW, so the canonically first fighter is SWORD: lead is SWORD on a true coin.
            final boolean leadIsSword = new SplittableRandom(entry.getKey()).nextBoolean();
            assertEquals(leadIsSword ? "melee" : "bow", order.get(0), "lead must resolve first at tick 0");
            leads.add(order.get(0));
        }
        assertEquals(Set.of("melee", "bow"), leads);
    }

    @Test
    void aFatalLeadAttackOnASimultaneousTickSkipsTheFollowReply() {
        final List<String> resolved = new ArrayList<>();
        final HitResolver killer = hit -> {
            if (hit.tick() != 0) return;
            resolved.add(hit.attacker().setup().bow() ? "bow" : "melee");
            hit.defender().damage(100.0);
        };
        final WinRate rate = new Matchup(TUNING, mixedPolicy(25, 100), killer).run(SWORD, BOW, 1, 7L);
        assertEquals(1, resolved.size(), "the follow side must not resolve after a lethal lead hit");
        final boolean swordWins = resolved.getFirst().equals("melee");
        assertEquals(swordWins ? 1 : 0, rate.winsA());
        assertEquals(swordWins ? 0 : 1, rate.winsB());
        assertEquals(0, rate.draws());
    }

    @Test
    void mixedMaxComboIsUnusedAndNoAttackWindowCoinIsDrawn() {
        final DuelPolicy base = mixedPolicy(25, 100);
        final DuelPolicy oneCombo = new DuelPolicy(Stance.STANDING, base.bow(), base.timeLimitTicks(), 1);
        final DuelPolicy fourCombo = new DuelPolicy(Stance.STANDING, base.bow(), base.timeLimitTicks(), 4);
        final CadenceRecorder oneRecorder = new CadenceRecorder();
        final CadenceRecorder fourRecorder = new CadenceRecorder();
        final WinRate oneRate = new Matchup(TUNING, oneCombo, oneRecorder).run(SWORD, BOW, 8, 13L);
        final WinRate fourRate = new Matchup(TUNING, fourCombo, fourRecorder).run(SWORD, BOW, 8, 13L);
        assertEquals(oneRate, fourRate, "max-combo must not change mixed duels");
        assertEquals(oneRecorder.order, fourRecorder.order);

        // Before the first resolve the shared stream has consumed only the opening lead coin.
        final List<Long> expectedAfterOpening = new ArrayList<>();
        final List<Long> actualAfterOpening = new ArrayList<>();
        final boolean[] firstResolve = {true};
        final HitResolver rngProbe = hit -> {
            if (!firstResolve[0]) return;
            firstResolve[0] = false;
            final var expected = new SplittableRandom(hit.trialSeed());
            expected.nextBoolean();
            expectedAfterOpening.add(expected.nextLong());
            actualAfterOpening.add(hit.random().nextLong());
        };
        assertEquals(new WinRate(0, 0, 1), new Matchup(TUNING, base, rngProbe).run(SWORD, BOW, 1, 7L));
        assertEquals(1, actualAfterOpening.size());
        assertEquals(expectedAfterOpening, actualAfterOpening, "no AttackWindows coin may be drawn before mixed resolve");
    }

    @Test
    void feignHiddenStateIsSharedAndClearedAcrossMixedResolvers() {
        final DuelPolicy policy = BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT);
        final MeleeResolver melee = new MeleeResolver(new MeleeResolver.Hooks() {}, hit -> 0, hit -> 0.0);

        // Arrow hit triggers Feign on the melee defender; the melee defender's outgoing hit clears it.
        final var bowman = BowKit.fighter(BOW);
        final var feigner = BowKit.fighter(feignArmor(SWORD));
        BowKit.health(feigner, 5.5);
        final var bowProbe = new BowKit.Probe();
        bowProbe.fallbackInt = 0;
        bowProbe.land(policy, bowman, feigner, 0, BowKit.fullShot(false));
        assertTrue(melee.hidden(feigner), "the melee resolver must see hidden state created by the arrow resolver");
        melee.resolve(BowKit.hit(policy, feigner, bowman, 10));
        assertFalse(melee.hidden(feigner), "an outgoing melee hit must clear hidden state created by the arrow resolver");

        // Melee hit triggers Feign on the bow defender; the bow defender's outgoing arrow clears it.
        final var striker = BowKit.fighter(SWORD);
        final var bowFeigner = BowKit.fighter(feignArmor(BOW));
        BowKit.health(bowFeigner, 5.5);
        final MeleeResolver meleeProc = new MeleeResolver(new MeleeResolver.Hooks() {}, hit -> 0, hit -> 0.0);
        meleeProc.resolve(BowKit.hit(policy, striker, bowFeigner, 0));
        assertTrue(meleeProc.hidden(bowFeigner), "the melee resolver must create hidden state for the bow defender");
        final var arrowProbe = new BowKit.Probe();
        arrowProbe.fallbackInt = 0;
        arrowProbe.land(policy, bowFeigner, striker, 4, BowKit.fullShot(false));
        assertFalse(meleeProc.hidden(bowFeigner), "an outgoing arrow hit must clear hidden state created by the melee resolver");
    }

    @Test
    void realMixedGreatswordAppliesToABowDefender() {
        final Setup greatsword = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Greatsword", 5)));
        final DuelPolicy policy = mixedPolicy(25, 100);
        final var match = new Matchup(TUNING, policy, new CombatResolver());
        final Setup bowTarget = armored(BOW);
        final var plain = match.runDetailed(SWORD, bowTarget, 8, 5L);
        final var withGreatsword = match.runDetailed(greatsword, bowTarget, 8, 5L);
        assertTrue(plain.a().damageDealt().mean() > 0.0, "baseline melee hits must land");
        assertTrue(withGreatsword.a().damageDealt().mean() > plain.a().damageDealt().mean(),
                "Greatsword must raise damage against a bow defender in a real mixed duel");
    }

    @Test
    void longbowGetsNoBonusAgainstAMeleeDefenderInARealMixedDuel() {
        final List<Double> longbowTrace = new ArrayList<>();
        final List<Double> combinedTrace = new ArrayList<>();
        final var hooks = new BowResolver.Hooks() {
            @Override public void bowTrace(final Hit hit, final BowResolver.Lane lane, final double value) {
                if (lane == BowResolver.Lane.LONGBOW) longbowTrace.add(value);
                if (lane == BowResolver.Lane.GEAR_SET) combinedTrace.add(value);
            }
        };
        final var resolver = new CombatResolver(new MeleeResolver(), new BowResolver(hooks));
        final Setup shooter = armored(BowKit.bow(7, Map.of("Longbow", 3)));
        final WinRate rate = new Matchup(TUNING, mixedPolicy(25, 100), resolver)
                .run(shooter, armored(SWORD), 1, 7L);
        assertEquals(1, rate.winsA() + rate.winsB() + rate.draws());
        assertFalse(longbowTrace.isEmpty(), "the arrow hit must reach the Longbow lane");
        assertEquals(combinedTrace.getFirst(), longbowTrace.getFirst(), 1e-9,
                "Longbow must leave the damage unchanged against a melee defender");
    }

    @Test
    void aRealMixedFeignDeathPauseSkipsOnlyTheMeleeDefendersWindows() {
        final DuelPolicy policy = mixedPolicy(25, 100);
        final List<Integer> meleeAttackTicks = new ArrayList<>();
        final List<Integer> releases = new ArrayList<>();
        final var real = new CombatResolver(
                new MeleeResolver(new MeleeResolver.Hooks() {
                    @Override public double monitor(final Hit hit, final double base, final double captured) {
                        assertFalse(hit.attacker().setup().bow());
                        meleeAttackTicks.add(hit.tick());
                        return base;
                    }
                }),
                new BowResolver(new BowResolver.Hooks() {
                    @Override public void arrowReleased(final Hit hit, final BowShot shot) {
                        if (!shot.extraArrow()) releases.add(hit.tick());
                    }
                }, hit -> 0, hit -> 0.0));
        final Set<Long> prepared = new HashSet<>();
        final HitResolver wrapper = new HitResolver() {
            @Override public void tick(final Hit hit) {
                if (prepared.add(hit.trialSeed())) {
                    final FighterState target = hit.attacker().setup().bow() ? hit.defender() : hit.attacker();
                    BowKit.health(target, 5.5);
                }
                real.tick(hit);
            }

            @Override public void resolve(final Hit hit) { real.resolve(hit); }
        };
        final WinRate rate = new Matchup(TUNING, policy, wrapper)
                .run(feignArmor(SWORD), armored(BOW), 1, 7L);
        assertEquals(1, rate.winsA() + rate.winsB() + rate.draws());
        // The first arrow lands at tick 29 and Feign pauses only the melee defender's new windows.
        assertEquals(List.of(0, 10, 20, 80, 90), meleeAttackTicks);
        assertEquals(List.of(25, 50, 75), releases);
    }
}
