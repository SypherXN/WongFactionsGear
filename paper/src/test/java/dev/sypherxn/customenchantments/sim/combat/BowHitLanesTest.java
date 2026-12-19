package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.ArrowLifestealSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.sim.combat.BowKit.Probe;
import dev.sypherxn.customenchantments.sim.combat.BowResolver.Lane;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.armor;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.bow;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.fighter;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.fullShot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BowHitLanesTest {

    private static final DuelPolicy POLICY = BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT);
    private static final int LAND = 4;
    private static final double ARROW = VanillaDamage.arrow(6.0, 0);

    private static Setup withMarksman(final Setup setup, final int level) {
        Setup result = setup;
        for (final ArmorSlot slot : ArmorSlot.values()) result = result.withPiece(slot, armor(Map.of("Marksman", level)));
        return result;
    }

    @Test
    void lanesRunInTheDocumentedOrderAndEveryOffensiveEffectLands() {
        final var probe = new Probe();
        probe.fallbackInt = 0; // every chance roll passes
        final Setup attackerSetup = withMarksman(BowKit.flameBow(0, 1, Map.of("Venom", 3, "Piercing", 2,
                "Poison Shot", 2, "Sniper", 5, "Virus", 2, "Unfocus", 3, "Longbow", 2, "Arrow Lifesteal", 3,
                 "Infernal", 2)), 4);
        final var attacker = fighter(attackerSetup);
        Setup tank = bow(0, Map.of());
        for (final ArmorSlot slot : ArmorSlot.values()) tank = tank.withPiece(slot, armor(Map.of("Heavy", 5)));
        final var defender = fighter(tank);
        BowKit.health(attacker, 10.0);
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));

        final List<Lane> expected = new ArrayList<>(BowResolver.ORDER);
        expected.remove(Lane.BOOM); // no separate impact blast without Boom
        expected.remove(Lane.ARROW_DEFLECT_ARM); // the victim wears no Arrow Deflect
        assertEquals(expected, probe.order);
        assertTrue(probe.at(Lane.HEAVY) < probe.at(Lane.BULWARK));
        assertTrue(probe.at(Lane.PIERCING) > probe.at(Lane.OVERDRAW));
        assertTrue(defender.alive());
        assertTrue(defender.level(Status.POISON) > 0);
        assertTrue(defender.level(Status.FIRE) > 0);
        assertTrue(attacker.health() > 10.0);
        assertTrue(probe.retaliation.isEmpty());
    }

    @Test
    void venomBurstIsBaseDamageAndItsPoisonLandsAfterTheHit() {
        final var probe = new Probe();
        probe.ints(0);
        final var attacker = fighter(bow(0, Map.of("Venom", 2)));
        final var defender = fighter(bow(0, Map.of()));
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        assertEquals(ARROW + 2.5, probe.at(Lane.VENOM), EPS);
        assertEquals(20.0 - (ARROW + 2.5), defender.health(), EPS);
        assertEquals(2, defender.level(Status.POISON));
        defender.advanceTo(LAND + 39);
        assertEquals(2, defender.level(Status.POISON));
        defender.advanceTo(LAND + 40);
        assertEquals(0, defender.level(Status.POISON));

        final var nothing = new Probe(); // a failed roll gives neither burst nor poison
        final var other = fighter(bow(0, Map.of()));
        nothing.land(POLICY, attacker, other, LAND, fullShot(false));
        assertEquals(ARROW, nothing.at(Lane.VENOM), EPS);
        assertEquals(0, other.level(Status.POISON));
    }

    @Test
    void virusWaitsForVenomsPoisonAndNeedsADebuffToExtend() {
        final var probe = new Probe();
        probe.ints(0, 0); // Venom, then Virus after the poison landed
        final var attacker = fighter(bow(0, Map.of("Venom", 2, "Virus", 2)));
        final var defender = fighter(bow(0, Map.of()));
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        final int extended = BowEffects.virusExtendedTicks(TUNING, 40, 2);
        assertTrue(extended > 40);
        defender.advanceTo(LAND + extended - 1);
        // Venom II's Poison II is raised one step by Virus (default cap: amplifier 2 = status level 3).
        assertEquals(3, defender.level(Status.POISON));
        defender.advanceTo(LAND + extended);
        assertEquals(0, defender.level(Status.POISON));

        final var bare = new Probe();
        bare.ints(99, 0); // Venom fails; Virus passes but finds nothing to extend
        final var target = fighter(bow(0, Map.of()));
        bare.land(POLICY, attacker, target, LAND, fullShot(false));
        assertEquals(0, target.level(Status.POISON));
        assertEquals(0, target.level(Status.WITHER));
    }

    @Test
    void poisonShotAppliesFiveSecondsOfPoison() {
        final var probe = new Probe();
        probe.ints(0);
        final var attacker = fighter(bow(0, Map.of("Poison Shot", 2)));
        final var defender = fighter(bow(0, Map.of()));
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        defender.advanceTo(LAND + 99);
        assertEquals(2, defender.level(Status.POISON));
        defender.advanceTo(LAND + 100);
        assertEquals(0, defender.level(Status.POISON));
    }

    @Test
    void sniperNeedsAFullyDrawnOrQuickdrawnShotAndAHeadshot() {
        final var attacker = fighter(bow(0, Map.of("Sniper", 3)));
        final double multiplier = BowEffects.sniperSettings(TUNING).multiplier(3);
        assertEquals(2.5, multiplier, EPS);

        final var head = new Probe();
        head.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(true));
        assertEquals(ARROW * multiplier, head.at(Lane.SNIPER), EPS);

        final var body = new Probe();
        body.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(false));
        assertEquals(ARROW, body.at(Lane.SNIPER), EPS);

        // A weak release without Quickdraw never reaches the 0.9 minimum draw force: no multiplier.
        final var partial = new Probe();
        final BowShot weak = new BowShot(0.52, 0.52, 0.6, false, false, 0, 10.0, 7, 1.0, true, true, false);
        partial.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, weak);
        assertEquals(BowBallistics.arrowBaseDamage(0.52, 0), partial.at(Lane.SNIPER), EPS);
    }

    @Test
    void aQuickdrawPartialCountsAsFullyDrawnForSniperAndStartsOverdrawAtItsThreshold() {
        final var attacker = fighter(bow(0, Map.of("Sniper", 3, "Overdraw", 3, "Quickdraw", 3)));
        final double multiplier = BowEffects.sniperSettings(TUNING).multiplier(3);
        // Quickdraw scaled this 0.52 draw to full velocity; the held clock is far past the threshold time.
        final BowShot quick = new BowShot(0.52, 1.0, 5.0, false, true, 0, 10.0, 4, 1.0, true, true, false);
        final BowShot below = new BowShot(0.4, 0.4, 5.0, false, false, 0, 10.0, 7, 1.0, true, true, false);

        final var boosted = new Probe();
        boosted.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, quick);
        final double overdraw = BowBallistics.overdrawMultipliers(TUNING, attacker.setup().weapon(), 0.52, 5.0).damage();
        assertTrue(overdraw > 1.0);
        assertEquals(ARROW * overdraw, boosted.at(Lane.OVERDRAW), EPS);
        assertEquals(ARROW * overdraw * multiplier, boosted.at(Lane.SNIPER), EPS);

        final var unboosted = new Probe();
        unboosted.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, below);
        assertEquals(BowBallistics.arrowBaseDamage(0.4, 0), unboosted.at(Lane.OVERDRAW), EPS); // below threshold: no Overdraw
        assertEquals(BowBallistics.arrowBaseDamage(0.4, 0), unboosted.at(Lane.SNIPER), EPS);
        assertTrue(boosted.at(Lane.SNIPER) > unboosted.at(Lane.SNIPER));

        // A quickdraw bow held to a real full draw keeps the earlier start at 1.0 s.
        final var real = new Probe();
        real.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND,
                new BowShot(1.0, 1.0, 1.0, true, false, 0, 10.0, 4, 1.0, true, true, false));
        assertTrue(real.at(Lane.OVERDRAW) > ARROW);
    }

    @Test
    void everyMultiArrowArrowOfAQuickdrawShotSharesTheFullyDrawnSniperForce() {
        final BowShot main = new BowShot(0.52, 1.0, 0.6, false, true, 0, 10.0, 4, 1.0, true, true, false);
        final BowShot extra = main.withHit(true, true);
        assertEquals(BowEffects.sniperMultiplier(TUNING, 4, main), BowEffects.sniperMultiplier(TUNING, 4, extra), EPS);
        assertTrue(BowEffects.sniperMultiplier(TUNING, 4, extra) > 1.0);
    }

    @Test
    void longbowAndPiercingAndOverdrawMultiplyTheBase() {
        final var probe = new Probe();
        probe.ints(0);
        final var attacker = fighter(bow(0, Map.of("Piercing", 1, "Longbow", 2, "Overdraw", 3)));
        probe.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(false));
        final double overdraw = BowBallistics.overdrawMultipliers(TUNING, attacker.setup().weapon(), 1.0, 1.25).damage();
        assertTrue(overdraw > 1.0);
        assertEquals(ARROW * overdraw, probe.at(Lane.OVERDRAW), EPS);
        assertEquals(ARROW * overdraw * 2.0, probe.at(Lane.PIERCING), EPS);
        assertEquals(ARROW * overdraw * 2.0 * BowEffects.longbowSettings(TUNING).multiplier(2), probe.at(Lane.LONGBOW), 1e-6);
        assertEquals(1.0, BowEffects.longbowMultiplier(TUNING, 2, false), EPS);
    }

    @Test
    void marksmanStaysUnderItsOwnCapAndSharesTheOutgoingLane() throws Exception {
        final Setup shooter = withMarksman(bow(0, Map.of()), 4);
        final double pp = BowDefense.marksmanBonusPp(TUNING, shooter);
        assertTrue(pp > 0.0 && pp <= 25.0);
        final var probe = new Probe();
        probe.land(POLICY, fighter(shooter), fighter(bow(0, Map.of())), LAND, fullShot(false));
        assertEquals(ARROW * DamageModifiers.outgoingMultiplier(pp), probe.at(Lane.SHARED_OUTGOING), EPS);
    }

    @Test
    void marksmanIsCappedByItsConfiguredBonus(@TempDir final Path dir) throws Exception {
        final var capped = BowKit.withConfig(dir, "Enchantments.yml", "Bonus-Cap-PP: 25.0", "Bonus-Cap-PP: 10.0");
        final Setup shooter = withMarksman(bow(0, Map.of()), 4);
        assertEquals(10.0, BowDefense.marksmanBonusPp(capped, shooter), EPS);
        final var probe = new Probe();
        probe.land(capped, POLICY, fighter(shooter), fighter(bow(0, Map.of())), LAND, fullShot(false));
        assertEquals(ARROW * 1.10, probe.at(Lane.SHARED_OUTGOING), EPS);
    }

    @Test
    void oneBonusBudgetIsSharedAndANonProcNeverSpendsIt(@TempDir final Path dir) throws Exception {
        final var capped = BowKit.withConfig(dir, "config.yml", "Bonus-Damage-Cap-HP: 0.0", "Bonus-Damage-Cap-HP: 3.0");
        final var attacker = fighter(bow(0, Map.of("Venom", 3, "Sniper", 5)));

        final var spent = new Probe();
        spent.ints(0); // Venom burst 3.75 is accepted up to the 3.0 budget
        spent.land(capped, POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(true));
        assertEquals(ARROW + 3.0, spent.at(Lane.VENOM), EPS);
        assertEquals(ARROW + 3.0, spent.at(Lane.SNIPER), EPS);

        final var unspent = new Probe();
        unspent.ints(99); // Venom fails, so Sniper may use the whole budget
        unspent.land(capped, POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(true));
        assertEquals(ARROW, unspent.at(Lane.VENOM), EPS);
        assertEquals(ARROW + 3.0, unspent.at(Lane.SNIPER), EPS);
    }

    @Test
    void unfocusOnlyWeakensTheVictimsFutureArrows() {
        final var probe = new Probe();
        probe.ints(0);
        final var shooter = fighter(bow(0, Map.of("Unfocus", 3)));
        final var victim = fighter(bow(0, Map.of()));
        probe.land(POLICY, shooter, victim, LAND, fullShot(false));
        assertEquals(probe.at(Lane.VIRUS), probe.at(Lane.UNFOCUS), EPS); // not applied to the same hit
        assertTrue(probe.resolver.unfocusActive(victim, LAND + 1));
        assertEquals(30.0, probe.resolver.unfocusReductionPp(victim), EPS);
        assertFalse(probe.resolver.unfocusActive(shooter, LAND + 1));

        probe.land(POLICY, victim, shooter, LAND + 1, fullShot(false));
        assertEquals(probe.at(Lane.VIRUS) * 0.7, probe.at(Lane.UNFOCUS), EPS);
        assertTrue(probe.resolver.unfocusActive(victim, LAND + 119));
        assertFalse(probe.resolver.unfocusActive(victim, LAND + 120));
    }

    @Test
    void arrowLifestealLoadsSwordChanceAndDefaultTuning() {
        final var arrow = TUNING.enchant("Arrow Lifesteal");
        final var sword = TUNING.enchant("Lifesteal");
        assertEquals(15, arrow.chanceBase());
        assertEquals(5, arrow.chanceIncrease());
        assertEquals(sword.chanceBase(), arrow.chanceBase());
        assertEquals(sword.chanceIncrease(), arrow.chanceIncrease());
        assertEquals(ArrowLifestealSettings.DEFAULTS, BowEffects.arrowLifestealSettings(TUNING));
    }

    @Test
    void arrowLifestealHealsHalfOfActualHealthLostIncludingLethalHits() {
        final var attacker = fighter(bow(0, Map.of("Arrow Lifesteal", 3)));
        final var probe = new Probe();
        probe.ints(0);
        BowKit.health(attacker, 5.0);
        final var shielded = fighter(bow(0, Map.of()));
        shielded.applyStatus(Status.ABSORPTION, 1, LAND + 1);
        probe.land(POLICY, attacker, shielded, LAND, fullShot(false));
        assertEquals(5.0 + (ARROW - 4.0) * 0.50, attacker.health(), EPS);

        final var strong = fighter(bow(7, Map.of("Arrow Lifesteal", 3)));
        final var big = new Probe();
        big.ints(0);
        BowKit.health(strong, 5.0);
        big.land(POLICY, strong, fighter(bow(0, Map.of())), LAND, fullShot(false));
        assertEquals(14.0, strong.health(), EPS); // 50% of 18 HP

        final var killer = fighter(bow(7, Map.of("Arrow Lifesteal", 3)));
        final var kill = new Probe();
        kill.ints(0);
        BowKit.health(killer, 5.0);
        final var dying = fighter(bow(0, Map.of()));
        BowKit.health(dying, 5.0);
        kill.land(POLICY, killer, dying, LAND, fullShot(false));
        assertFalse(dying.alive());
        assertEquals(7.5, killer.health(), EPS); // a lethal arrow still heals: 50% of the 5 HP it removed
    }

    @Test
    void arrowLifestealLimitsHealingToMissingHealthBeforeBlight() {
        final var attacker = fighter(bow(7, Map.of("Arrow Lifesteal", 3)));
        BowKit.health(attacker, 18.0);
        attacker.blight(0.50, LAND + 1);
        final var probe = new Probe();
        probe.ints(0);
        probe.land(POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(false));
        assertEquals(19.0, attacker.health(), EPS); // Paper applies Blight to the 2 HP that fit.
    }

    @Test
    void blastsFoldIntoTheArrowHitAndIgniteTheVictim() {
        final var probe = new Probe();
        probe.ints(0); // Infernal passes; Explosive and Hellfire are always on (no roll)
        final var attacker = fighter(bow(0, Map.of("Infernal", 2, "Explosive", 2, "Hellfire", 3)));
        final var defender = fighter(bow(0, Map.of()));
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        final double blast = BowEffects.infernalDamage(TUNING) + BowEffects.explosiveDamage(TUNING, 2);
        assertEquals(probe.at(Lane.FINALIZER) + blast, probe.at(Lane.BLAST_FOLD), EPS); // Hellfire adds no blast HP
        assertEquals(20.0 - (ARROW + blast), defender.health(), EPS);
        final int fire = BowEffects.infernalFireTicks(TUNING, 2);
        defender.advanceTo(LAND + fire - 1);
        assertTrue(defender.level(Status.FIRE) > 0);
        defender.advanceTo(LAND + fire);
        assertEquals(0, defender.level(Status.FIRE));
        assertTrue(probe.retaliation.isEmpty()); // blasts never resolve as their own hit

        // Hellfire's direct-target Cauterize still runs alongside the folded blasts.
        final double hp = defender.health();
        defender.heal(4.0);
        assertEquals(hp + 4.0 * (1.0 - 0.30), defender.health(), EPS);
    }

    @Test
    void explosiveIsReliableButOnlyOncePerCooldownAndNeverRollsAChance() {
        final var probe = new Probe(); // every chance roll would fail: Explosive must not depend on one
        final var attacker = fighter(bow(0, Map.of("Explosive", 5)));
        final var defender = fighter(bow(0, Map.of()));
        final double blast = BowEffects.explosiveDamage(TUNING, 5);
        assertEquals(2.5, blast, EPS);

        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        assertEquals(probe.at(Lane.FINALIZER) + blast, probe.at(Lane.BLAST_FOLD), EPS);
        assertEquals(0, probe.intDraws, "no proc roll is consumed");
        final double afterFirst = defender.health();
        assertEquals(20.0 - (ARROW + blast), afterFirst, EPS);

        probe.land(POLICY, attacker, defender, LAND + 59, fullShot(false)); // 2.95 s later: still cooling down
        assertFalse(probe.order.contains(Lane.BLAST_FOLD));
        assertEquals(afterFirst - ARROW, defender.health(), EPS);

        probe.land(POLICY, attacker, defender, LAND + 60, fullShot(false)); // exactly 3.0 s after the first blast
        assertTrue(probe.order.contains(Lane.BLAST_FOLD));
    }

    @Test
    void explosiveCooldownIsSpentOnlyByALandedHitThatRemovedHealth() {
        final var probe = new Probe();
        final var attacker = fighter(bow(0, Map.of("Explosive", 1)));
        final var defender = fighter(bow(0, Map.of()));
        assertTrue(attacker.explosiveReady(0L));
        // A missed arrow never resolves a hit, so it cannot spend the cooldown.
        probe.land(POLICY, attacker, defender, LAND, new BowShot(1.0, 1.0, 1.25, true, false, 0, 10.0, 4, 0.5, false, false, false));
        assertTrue(attacker.explosiveReady(LAND * 50L), "a miss spends nothing");
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        assertFalse(attacker.explosiveReady(LAND * 50L), "a landed health-loss hit spends it");
        assertTrue(attacker.explosiveReady(LAND * 50L + 3_000L));
    }

    @Test
    void aFullyAbsorbedHitStillFiresAndSpendsExplosiveLikePaper() {
        final var probe = new Probe();
        final var attacker = fighter(bow(0, Map.of("Explosive", 1)));
        final var shielded = fighter(bow(0, Map.of()));
        shielded.applyStatus(Status.ABSORPTION, 5, LAND + 100); // 20 HP soaks arrow plus blast
        probe.land(POLICY, attacker, shielded, LAND, fullShot(false));
        assertTrue(probe.order.contains(Lane.BLAST_FOLD));
        assertEquals(20.0, shielded.health(), EPS, "absorption took the whole hit");
        // Paper's effectiveDamage gate counts pre-absorption damage, so the cooldown is spent.
        assertFalse(attacker.explosiveReady(LAND * 50L));
    }

    @Test
    void aStaleChanceSystemBlockIsIgnoredBecauseExplosiveHasNoChanceInPaper(@TempDir final Path dir) throws Exception {
        final var stale = BowKit.withConfig(dir, "Enchantments.yml", "Name: '&7Explosive'",
                "Name: '&7Explosive'\n    Chance-System:\n      Base: 1\n      Increase: 0");
        assertTrue(stale.enchant("Explosive").hasChanceSystem(), "the raw YAML still carries the block");
        final var probe = new Probe(); // every chance roll fails
        final var attacker = fighter(bow(0, Map.of("Explosive", 2)));
        probe.land(stale, POLICY, attacker, fighter(bow(0, Map.of())), LAND, fullShot(false));
        assertTrue(probe.order.contains(Lane.BLAST_FOLD));
        assertEquals(0, probe.intDraws);
    }

    @Test
    void hellfireOnlyIgnitesAndCauterizesTheDirectTargetWithoutBlastDamage() {
        for (int level = 1; level <= 5; level++) {
            final var probe = new Probe();
            final var attacker = fighter(bow(0, Map.of("Hellfire", level)));
            final var defender = fighter(bow(0, Map.of()));
            BowKit.health(defender, 12.0);
            probe.land(POLICY, attacker, defender, LAND, fullShot(false));
            assertFalse(probe.order.contains(Lane.BLAST_FOLD), "Hellfire must not fold a blast into the hit");
            assertEquals(12.0 - ARROW, defender.health(), EPS);

            assertEquals(1, defender.level(Status.FIRE));
            defender.advanceTo(LAND + 59);
            assertEquals(1, defender.level(Status.FIRE));
            defender.advanceTo(LAND + 60);
            assertEquals(0, defender.level(Status.FIRE));

            final double beforeHeal = defender.health();
            defender.heal(4.0);
            assertEquals(beforeHeal + 4.0 * (1.0 - level * 0.10), defender.health(), EPS);
        }
    }

    @Test
    void hellfireCauterizeExpiresAfterFiveSecondsAndRestoresHealing() {
        final var probe = new Probe();
        final var attacker = fighter(bow(0, Map.of("Hellfire", 5)));
        final var defender = fighter(bow(0, Map.of()));
        BowKit.health(defender, 12.0);
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));

        defender.advanceTo(LAND + 99);
        double hp = defender.health();
        defender.heal(2.0);
        assertEquals(hp + 1.0, defender.health(), EPS); // 50% cut is still active

        defender.advanceTo(LAND + 100);
        hp = defender.health();
        defender.heal(2.0);
        assertEquals(hp + 2.0, defender.health(), EPS); // expired
    }

    @Test
    void hellfireIsCappedAtFiveClaimsPerRollingSecond() {
        final var shooter = fighter(bow(0, Map.of("Hellfire", 1)));
        final var probe = new Probe();
        for (int tick = 0; tick < 5; tick++) assertTrue(probe.resolver.claimHellfire(shooter, tick));
        assertFalse(probe.resolver.claimHellfire(shooter, 5));
        assertFalse(probe.resolver.claimHellfire(shooter, 19));
        assertTrue(probe.resolver.claimHellfire(shooter, 20));

        final var capped = fighter(bow(0, Map.of("Hellfire", 5)));
        for (int tick = 0; tick < 5; tick++) probe.resolver.claimHellfire(capped, tick);
        final var defender = fighter(bow(0, Map.of()));
        BowKit.health(defender, 12.0);
        probe.land(POLICY, capped, defender, 6, fullShot(false));
        assertFalse(probe.order.contains(Lane.BLAST_FOLD));
        assertEquals(12.0 - ARROW, defender.health(), EPS);
        assertEquals(0, defender.level(Status.FIRE));
        final double hp = defender.health();
        defender.heal(2.0);
        assertEquals(hp + 2.0, defender.health(), EPS); // denied claim applies no Cauterize
    }

    @Test
    void boomAddsOneSeparateBlastAfterTheArrowHitHasResolved() {
        final var probe = new Probe();
        probe.ints(0);
        final var attacker = fighter(bow(0, Map.of("Boom", 3)));
        final var defender = fighter(bow(0, Map.of()));
        probe.land(POLICY, attacker, defender, LAND, fullShot(false));
        assertEquals(List.of("Boom"), probe.retaliation);
        assertEquals(20.0 - BowEffects.boomDamage(TUNING) - ARROW, defender.health(), EPS);
        assertEquals(1, probe.order.stream().filter(lane -> lane == Lane.BOOM).count());
        assertTrue(probe.order.indexOf(Lane.BOOM) > probe.order.indexOf(Lane.MONITOR),
                "the blast follows the arrow hit instead of preceding it");
        assertTrue(probe.order.indexOf(Lane.BOOM) > probe.order.indexOf(Lane.VENOM));
    }

    @Test
    void boomNeverFollowsALethalArrow() {
        final var probe = new Probe();
        probe.ints(0);
        final var attacker = fighter(bow(0, Map.of("Boom", 3)));
        final var doomed = fighter(bow(0, Map.of()));
        BowKit.health(doomed, 1.0);
        probe.land(POLICY, attacker, doomed, LAND, fullShot(false));
        assertFalse(doomed.alive());
        assertTrue(probe.retaliation.isEmpty());
        assertFalse(probe.order.contains(Lane.BOOM));
    }

    @Test
    void flameIgnitesForItsFireTicksAndAFireKillBelongsToTheShooter() {
        final var probe = new Probe();
        final var shooter = fighter(BowKit.flameBow(0, 1, Map.of()));
        final var victim = fighter(bow(0, Map.of()));
        BowKit.health(victim, 9.0); // the arrow leaves 1.5 HP
        probe.land(POLICY, shooter, victim, LAND, fullShot(false));
        assertEquals(9.0 - ARROW, victim.health(), EPS);
        assertTrue(victim.level(Status.FIRE) > 0);
        probe.order.clear();
        for (int tick = LAND + 1; tick <= LAND + 60 && victim.alive(); tick++) {
            shooter.advanceTo(tick);
            victim.advanceTo(tick);
            probe.resolver.tick(BowKit.hit(POLICY, shooter, victim, tick));
        }
        assertFalse(victim.alive());
        assertFalse(probe.periodicSources.isEmpty());
        for (final FighterState source : probe.periodicSources) assertTrue(source == shooter);
        assertTrue(probe.periodicStatuses.contains(Status.FIRE));
        assertTrue(probe.order.isEmpty()); // a damage-over-time pulse never re-enters the arrow lanes
    }
}
