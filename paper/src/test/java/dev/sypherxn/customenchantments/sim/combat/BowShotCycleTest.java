package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.BowKit.Probe;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.bow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BowShotCycleTest {

    private static WinRate duel(final Probe probe, final DuelPolicy policy, final Setup a, final Setup b) {
        return new Matchup(TUNING, policy, probe.resolver).run(a, b, 1, 7L);
    }

    @Test
    void drawForceFollowsThePullCurveAndHoldClockFollowsTheCycle() {
        assertEquals(0.0, BowBallistics.drawForce(0, 20), EPS);
        assertEquals((0.25 + 1.0) / 3.0, BowBallistics.drawForce(10, 20), EPS);
        assertEquals(1.0, BowBallistics.drawForce(20, 20), EPS);
        assertEquals(1.0, BowBallistics.drawForce(40, 20), EPS);
        assertEquals(1.0, BowBallistics.drawForce(DuelPolicy.DEFAULT.bow()), EPS);
        assertEquals(1.25, BowBallistics.heldSeconds(DuelPolicy.DEFAULT.bow()), EPS);
    }

    @Test
    void defaultCycleReleasesEveryTwentyFiveTicksAndImpactsAfterTheFlightDelay() {
        final var probe = new Probe();
        final var policy = BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT);
        final WinRate rate = duel(probe, policy, bow(0, Map.of()), bow(1, Map.of()));
        assertEquals(1, rate.winsA() + rate.winsB() + rate.draws());
        // One side draws per shared window, so there is one release every 25 ticks.
        assertEquals(List.of(25, 50, 75), probe.releaseTicks.subList(0, 3));
        // 10 blocks at 3 blocks/tick is 4 ticks of flight; the arrow lands at release + 4.
        assertEquals(List.of(29, 54, 79), probe.impactTicks.subList(0, 3));
    }

    @Test
    void theBowCadenceIsTheAttackIntervalSeam() {
        final var probe = new Probe();
        final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING,
                new BowPolicy(10.0, 40, 20, 20, AimMode.HEAD, MainArrowHit.ALWAYS_HIT), 1200);
        duel(probe, policy, bow(0, Map.of()), bow(1, Map.of()));
        assertEquals(List.of(40, 80, 120), probe.releaseTicks.subList(0, 3));
        assertEquals(2.0, BowBallistics.heldSeconds(policy.bow()), EPS);
    }

    @Test
    void meleeKeepsItsTenTickCadenceWhateverTheBowIntervalIs() {
        final List<Integer> serverTicks = new ArrayList<>();
        final MeleeResolver.Hooks hooks = new MeleeResolver.Hooks() {
            @Override public void trace(final HitResolver.Hit hit, final MeleeResolver.Lane lane, final double base) {
                if (lane == MeleeResolver.Lane.SERVER && !serverTicks.contains(hit.tick())) serverTicks.add(hit.tick());
            }
        };
        final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING,
                new BowPolicy(10.0, 40, 20, 20, AimMode.HEAD, MainArrowHit.ALWAYS_HIT), 1200);
        final Setup sword = new Setup(new Setup.Weapon(Setup.WeaponType.NETHERITE_SWORD));
        final Setup other = new Setup(new Setup.Weapon(Setup.WeaponType.DIAMOND_SWORD));
        new Matchup(TUNING, policy, new MeleeResolver(hooks)).run(sword, other, 1, 3L);
        assertTrue(serverTicks.size() >= 2);
        assertEquals(0, serverTicks.get(0));
        assertEquals(10, serverTicks.get(1));
        for (final int tick : serverTicks) assertEquals(0, tick % 10);
    }

    @Test
    void quickdrawCountsAsFullyDrawnForSniperAndStartsOverdrawAtItsThreshold() {
        final var probe = new Probe();
        // 12 ticks of a 20 tick draw: force 0.52, above Quickdraw III's 50% threshold.
        final var policy = BowKit.policy(10.0, 12, 20, AimMode.HEAD);
        duel(probe, policy, bow(0, Map.of("Quickdraw", 3, "Sniper", 5, "Overdraw", 3)), bow(1, Map.of()));
        final BowShot shot = probe.released.stream().filter(BowShot::quickdraw).findFirst().orElseThrow();
        assertEquals(BowBallistics.drawForce(12, 20), shot.drawForce(), EPS); // the recorded draw stays partial
        assertTrue(shot.drawForce() < 1.0);
        assertTrue(shot.quickdraw());
        assertEquals(1.0, shot.velocityForce(), EPS);
        assertFalse(shot.fullDraw()); // the recorded draw stays partial, but Quickdraw counts for Overdraw
        // Quickdraw III starts Overdraw at its 0.5 threshold time (~0.5811 s), earlier than 1.0 s.
        final var weapon = bow(0, Map.of("Quickdraw", 3, "Overdraw", 3)).weapon();
        final double threshold = BowBallistics.quickdraw(TUNING).thresholdSeconds(3, 1.0);
        assertEquals(0.581138830084, threshold, 1e-9);
        assertTrue(threshold < 1.0);
        assertTrue(shot.heldSeconds() > threshold); // 0.6 s is past the Quickdraw threshold
        final var early = BowBallistics.overdrawMultipliers(TUNING, weapon, shot.drawForce(), shot.heldSeconds());
        assertTrue(early.damage() > 1.0);
        assertEquals(BowBallistics.overdraw(TUNING).damageMultiplier(3, shot.heldSeconds(), threshold), early.damage(), EPS);
        // A full draw held to the same second keeps the earlier Quickdraw start (no discontinuity at force 1.0).
        final var full = BowBallistics.overdrawMultipliers(TUNING, weapon, 1.0, 1.0);
        assertTrue(full.damage() > 1.0);
        assertEquals(BowBallistics.overdraw(TUNING).damageMultiplier(3, 1.0, threshold), full.damage(), EPS);
        // Below the Quickdraw threshold there is no Overdraw ramp, however long it was held.
        assertEquals(BowBallistics.OverdrawMultipliers.ONE,
                BowBallistics.overdrawMultipliers(TUNING, weapon, 0.4, 5.0));
        // Without Quickdraw the old full-draw rule still applies.
        final var plainWeapon = bow(0, Map.of("Overdraw", 3)).weapon();
        assertEquals(BowBallistics.OverdrawMultipliers.ONE,
                BowBallistics.overdrawMultipliers(TUNING, plainWeapon, shot.drawForce(), shot.heldSeconds() + 5.0));
        assertEquals(BowBallistics.OverdrawMultipliers.ONE,
                BowBallistics.overdrawMultipliers(TUNING, plainWeapon, 1.0, 1.0));
        // Sniper reads the effective force: the shot counts as fully drawn.
        assertEquals(1.0, BowEffects.sniperForce(shot), EPS);
        assertEquals(BowEffects.sniperSettings(TUNING).multiplier(5), BowEffects.sniperMultiplier(TUNING, 5, shot), EPS);
    }

    @Test
    void withoutQuickdrawAPartialShotGetsNoSniperMultiplierUntilItReachesTheMinimumDrawForce() {
        final BowShot weak = new BowShot(0.52, 0.52, 0.6, false, false, 0, 10.0, 7, 1.0, true, true, false);
        assertEquals(0.52, BowEffects.sniperForce(weak), EPS);
        assertEquals(1.0, BowEffects.sniperMultiplier(TUNING, 5, weak), EPS);
        // The plugin's gate is the 0.9 minimum draw force, not a perfect 1.0.
        final BowShot nearlyFull = new BowShot(0.93, 0.93, 0.95, false, false, 0, 10.0, 5, 1.0, true, true, false);
        assertEquals(BowEffects.sniperSettings(TUNING).multiplier(5), BowEffects.sniperMultiplier(TUNING, 5, nearlyFull), EPS);
        // No headshot, no multiplier, quickdraw or not.
        final BowShot body = new BowShot(0.52, 1.0, 0.6, false, true, 0, 10.0, 4, 0.5, false, true, false);
        assertEquals(1.0, BowEffects.sniperMultiplier(TUNING, 5, body), EPS);
    }

    @Test
    void quickdrawStillRaisesVelocityAndReachOfAPartialDraw() {
        final var probe = new Probe();
        final var policy = BowKit.policy(20.0, 12, 20, AimMode.HEAD); // a 0.52 draw reaches only ~10.8 blocks
        duel(probe, policy, bow(0, Map.of("Quickdraw", 3)), bow(1, Map.of()));
        final BowShot quick = probe.released.stream().filter(BowShot::quickdraw).findFirst().orElseThrow();
        final BowShot plain = probe.released.stream().filter(shot -> !shot.quickdraw()).findFirst().orElseThrow();
        assertEquals(quick.drawForce(), plain.drawForce(), EPS);
        assertEquals(1.0, quick.velocityForce(), EPS);
        assertEquals(plain.drawForce(), plain.velocityForce(), EPS);
        assertTrue(quick.flightTicks() < plain.flightTicks());
        assertTrue(quick.hit()); // full velocity reaches 20 blocks
        assertFalse(plain.hit()); // the same partial draw without Quickdraw falls short
        assertTrue(BowBallistics.maxRange(quick.velocityForce(), 1.0) > BowBallistics.maxRange(plain.velocityForce(), 1.0));
    }

    @Test
    void quickdrawStaysOffBelowItsThreshold() {
        final var probe = new Probe();
        final var policy = BowKit.policy(10.0, 10, 20, AimMode.HEAD);
        duel(probe, policy, bow(0, Map.of("Quickdraw", 3)), bow(1, Map.of()));
        final BowShot shot = probe.released.get(0);
        assertFalse(shot.quickdraw());
        assertEquals(shot.drawForce(), shot.velocityForce(), EPS);
        assertFalse(shot.fullDraw());
    }

    @Test
    void overdrawNeedsAFullDrawHeldPastTheFullDrawClock() {
        final var weapon = bow(0, Map.of("Overdraw", 2)).weapon();
        final var settings = BowBallistics.overdraw(TUNING);
        final var held = BowBallistics.overdrawMultipliers(TUNING, weapon, 1.0, 1.25);
        assertEquals(settings.damageMultiplier(2, 1.25), held.damage(), EPS);
        assertEquals(settings.speedMultiplier(2, 1.25), held.speed(), EPS);
        assertTrue(held.damage() > 1.0 && held.speed() > 1.0);
        // Exactly the full-draw second has not been held past it.
        assertEquals(BowBallistics.OverdrawMultipliers.ONE, BowBallistics.overdrawMultipliers(TUNING, weapon, 1.0, 1.0));
        assertEquals(BowBallistics.OverdrawMultipliers.ONE, BowBallistics.overdrawMultipliers(TUNING, weapon, 0.9, 5.0));
        // Faster arrows shorten the flight.
        assertTrue(BowBallistics.flightTicks(10.0, 1.0, held.speed()) <= BowBallistics.flightTicks(10.0, 1.0, 1.0));
    }

    @Test
    void flightDelayScalesWithVelocityAndIsAtLeastOneTick() {
        assertEquals(4, BowBallistics.flightTicks(10.0, 1.0, 1.0));
        assertEquals(7, BowBallistics.flightTicks(10.0, 0.5, 1.0));
        assertEquals(3, BowBallistics.flightTicks(10.0, 1.0, 1.2));
        assertEquals(1, BowBallistics.flightTicks(0.5, 1.0, 1.0));
        assertEquals(0, BowBallistics.flightTicks(0.0, 1.0, 1.0));
    }

    @Test
    void multiArrowReleasesExtraArrowsCarryingTheMainArrowsShotData() {
        final var probe = new Probe();
        probe.ints(0); // Multi Arrow procs at the first release.
        probe.doubles(0.1, 0.9); // The first extra arrow lands, the second misses.
        final var policy = BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT);
        duel(probe, policy, bow(0, Map.of("Multi Arrow", 2)), bow(1, Map.of()));
        final List<BowShot> extras = probe.released.stream().filter(BowShot::extraArrow).toList();
        assertEquals(2, extras.size());
        final BowShot main = probe.released.stream().filter(shot -> !shot.extraArrow()).findFirst().orElseThrow();
        for (final BowShot extra : extras) {
            assertEquals(main.drawForce(), extra.drawForce(), EPS);
            assertEquals(main.velocityForce(), extra.velocityForce(), EPS);
            assertEquals(main.heldSeconds(), extra.heldSeconds(), EPS);
            assertEquals(main.headshot(), extra.headshot());
            assertEquals(main.releaseTick(), extra.releaseTick());
            assertEquals(main.flightTicks(), extra.flightTicks());
        }
        assertTrue(extras.get(0).hit());
        assertFalse(extras.get(1).hit());
    }

    @Test
    void multiArrowSpreadIsAGeometricHitChance() {
        // 0.2 blocks/tick over 10/3 ticks drifts 0.667 blocks; the half-width is 0.3.
        assertEquals(0.3 / (0.2 * 10.0 / 3.0), BowBallistics.extraArrowHitProbability(0.2, 10.0, 1.0, 1.0), EPS);
        assertEquals(1.0, BowBallistics.extraArrowHitProbability(0.2, 1.0, 1.0, 1.0), EPS);
        assertTrue(BowBallistics.extraArrowHitProbability(0.2, 10.0, 0.5, 1.0)
                < BowBallistics.extraArrowHitProbability(0.2, 10.0, 1.0, 1.0));
        assertEquals(1.0, BowBallistics.extraArrowHitProbability(0.0, 30.0, 1.0, 1.0), EPS);
    }

    @Test
    void theMainArrowHitPolicyAndReachDecideWhetherItLands() {
        final var missing = new Probe();
        final var miss = duel(missing, BowKit.policy(AimMode.HEAD, MainArrowHit.MISS), bow(0, Map.of()), bow(0, Map.of()));
        assertEquals(1, miss.draws());
        for (final BowShot shot : missing.released) assertFalse(shot.hit());

        final var landing = new Probe();
        final var landed = duel(landing, BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT), bow(0, Map.of()), bow(0, Map.of()));
        assertEquals(1, landed.winsA() + landed.winsB() + landed.draws());
        assertTrue(landing.released.get(0).hit());

        // A short draw at long range falls short of the target.
        final var short_ = new Probe();
        duel(short_, BowKit.policy(10.0, 10, 20, AimMode.HEAD), bow(0, Map.of()), bow(1, Map.of()));
        assertFalse(short_.released.get(0).hit());
        assertFalse(BowBallistics.canReach(10.0, BowBallistics.drawForce(10, 20), 1.0));
        assertTrue(BowBallistics.canReach(10.0, 1.0, 1.0));
    }

    @Test
    void theArrowIsPowerScaledWithNoCritOrStrength() {
        final var probe = new Probe();
        final var policy = BowKit.policy(AimMode.BODY, MainArrowHit.ALWAYS_HIT);
        final var attacker = BowKit.fighter(bow(2, Map.of()));
        final var defender = BowKit.fighter(bow(0, Map.of()));
        attacker.applyStatus(FighterState.Status.STRENGTH, 3, 400);
        probe.land(policy, attacker, defender, 4, BowKit.fullShot(false));
        assertEquals(VanillaDamage.arrow(6.0, 2), probe.at(BowResolver.Lane.VENOM), EPS);
        assertEquals(BowBallistics.arrowBaseDamage(1.0, 2), probe.at(BowResolver.Lane.VENOM), EPS);
        assertTrue(BowBallistics.arrowBaseDamage(1.0, 4) > BowBallistics.arrowBaseDamage(1.0, 2));
        assertTrue(defender.health() < defender.maxHealth());
    }
}
