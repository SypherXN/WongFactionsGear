package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Armor wear, Unbreaking, mcMMO Armor Impact, breakage consequences and fire. */
class DurabilityTest {

    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private static final Setup AXE = new Setup(new Weapon(WeaponType.NETHERITE_AXE));
    private static final Result LANDED = new Result(0.0, 5.0);

    private static Setup armored(final Setup base, final ArmorMaterial material, final int unbreaking,
                                 final Map<String, Integer> enchants) {
        Setup result = base;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(material, 0, 0, 0, unbreaking, enchants));
        }
        return result;
    }

    private static FighterState fighter(final Setup setup) { return BowKit.fighter(setup); }

    private static DuelPolicy policy(final boolean durability, final int rank, final int chance) {
        return new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, 4, durability, rank, chance);
    }

    private static Hit hit(final DuelPolicy policy, final FighterState attacker, final FighterState defender, final int tick,
                           final SplittableRandom random) {
        attacker.advanceTo(tick);
        defender.advanceTo(tick);
        return new Hit(1L, tick, policy, TUNING, random, attacker, defender);
    }

    // ---- formulas ----

    @Test
    void maxDurabilityFollowsTheVanillaTables() {
        final int[] netherite = {407, 592, 555, 481};
        final int[] diamond = {363, 528, 495, 429};
        final int[] set = {480, 680, 640, 560};
        for (final ArmorSlot slot : ArmorSlot.values()) {
            assertEquals(netherite[slot.ordinal()], ArmorWear.maxDurability(ArmorMaterial.NETHERITE, slot));
            assertEquals(diamond[slot.ordinal()], ArmorWear.maxDurability(ArmorMaterial.DIAMOND, slot));
            assertEquals(set[slot.ordinal()], ArmorWear.maxDurability(ArmorMaterial.GEAR_SET, slot));
        }
    }

    @Test
    void vanillaWearScalesByTheShippedDurabilityModifierWithAFloorOfOnePoint() {
        assertEquals(1, ArmorWear.vanillaPoints(0.5));
        assertEquals(1, ArmorWear.vanillaPoints(7.99));
        assertEquals(2, ArmorWear.vanillaPoints(8.0));
        assertEquals(5, ArmorWear.vanillaPoints(21.0));
        final var unused = new SplittableRandom(1L);
        for (int points = 1; points <= 6; points++) assertEquals(1, ArmorWear.scaled(points, unused)); // 0.15 x points < 1
        // 10 points -> 1.5 -> stochastic rounding: one or two, averaging 1.5.
        final var random = new SplittableRandom(4L);
        double sum = 0.0;
        for (int i = 0; i < 20_000; i++) {
            final int landed = ArmorWear.scaled(10, random);
            assertTrue(landed == 1 || landed == 2);
            sum += landed;
        }
        assertEquals(1.5, sum / 20_000, 0.02);
    }

    @Test
    void vanillaWearPointsLandWithProbabilityOneOverLevelPlusOne() {
        assertEquals(40, ArmorWear.afterUnbreaking(40, 0, new SplittableRandom(1L)));
        final var random = new SplittableRandom(9L);
        int landed = 0;
        for (int i = 0; i < 30_000; i++) landed += ArmorWear.afterUnbreaking(1, 5, random);
        assertEquals(5_000, landed, 240.0);
    }

    @Test
    void armorImpactDamageIsMcmmosFormulaCappedAtTheMaximum() {
        assertEquals(130, ArmorWear.impactDamage(20, 0, 407));
        assertEquals(86, ArmorWear.impactDamage(20, 5, 407)); // 130 * (0.6 + 0.4 / 6) = 86.67 -> 86
        assertEquals(6, ArmorWear.impactDamage(1, 0, 407));
        assertEquals(65, ArmorWear.impactDamage(10, 0, 407));
        assertEquals(100, ArmorWear.impactDamage(20, 0, 100));
        assertEquals(0, ArmorWear.impactDamage(0, 0, 407));
    }

    // ---- breakage ----

    @Test
    void aBrokenPieceLeavesTheWornSetupTakingItsStatsEnchantsAndPassivesAlong() {
        Setup base = armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of());
        base = base.withPiece(ArmorSlot.HEAD, new ArmorPiece(ArmorMaterial.NETHERITE, 4, 0, 0, 0, Map.of("Overload", 5)));
        base = base.withPiece(ArmorSlot.CHEST, new ArmorPiece(ArmorMaterial.NETHERITE, 4, 0, 0, 0, Map.of("Hulk", 2)));
        final var wearer = fighter(base);
        assertEquals(2, wearer.level(Status.STRENGTH));
        assertEquals(40.0, wearer.maxHealth(), EPS);
        final double armor = wearer.setup().armorPoints();
        assertEquals(8, wearer.setup().protection());

        assertFalse(wearer.damageArmor(ArmorSlot.HEAD, 406));
        assertEquals(406, wearer.wearOf(ArmorSlot.HEAD));
        assertTrue(wearer.damageArmor(ArmorSlot.HEAD, 50)); // capped at 407, then broken
        assertEquals(407, wearer.wearOf(ArmorSlot.HEAD));
        assertEquals(3, wearer.setup().armor().size());
        assertEquals(armor - 3.0, wearer.setup().armorPoints(), EPS); // a netherite helmet is worth 3 armor
        assertEquals(4, wearer.setup().protection());
        assertEquals(20.0, wearer.maxHealth(), EPS); // Overload went with the helmet
        assertEquals(2, wearer.level(Status.STRENGTH)); // Hulk is still worn on the chestplate

        assertTrue(wearer.damageArmor(ArmorSlot.CHEST, 1_000));
        assertEquals(0, wearer.level(Status.STRENGTH)); // Hulk went with the chestplate
        wearer.advanceTo(1);
        assertTrue(wearer.health() <= 20.0);
        assertFalse(wearer.damageArmor(ArmorSlot.HEAD, 5)); // nothing left to wear
    }

    @Test
    void anyBrokenPieceEndsTheGearSetBonus() {
        final Setup phantom = armored(SWORD.withGearSet("phantom"), ArmorMaterial.GEAR_SET, 0, Map.of());
        final var wearer = fighter(phantom);
        assertEquals(15.0, wearer.gearEffects().damageDealtPp(), EPS);
        assertEquals(24.0, wearer.setup().armorPoints(), EPS);
        assertTrue(wearer.damageArmor(ArmorSlot.FEET, 560));
        assertEquals(0.0, wearer.gearEffects().damageDealtPp(), EPS);
        assertEquals(null, wearer.setup().gearSet());
        assertEquals(20.0, wearer.setup().armorPoints(), EPS); // three set pieces keep their own armor stats
    }

    // ---- vanilla wear after landed hits ----

    @Test
    void everyWornPieceLosesOnePointPerLandedHitAndNothingFromHitsThatDoNothing() {
        final var wearer = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of()));
        final var attacker = fighter(SWORD);
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 99);
        final var random = new SplittableRandom(1L);
        final Hit hit = hit(policy(true, 20, 25), attacker, wearer, 0, random);
        effects.armorWear(hit, 7.0, LANDED);
        for (final ArmorSlot slot : ArmorSlot.values()) assertEquals(1, wearer.wearOf(slot));
        effects.armorWear(hit, 7.0, new Result(0.0, 0.0)); // a hit that did nothing
        effects.armorWear(hit(policy(false, 20, 25), attacker, wearer, 1, random), 7.0, LANDED); // durability off
        for (final ArmorSlot slot : ArmorSlot.values()) assertEquals(1, wearer.wearOf(slot));
        effects.armorWear(hit, 40.0, LANDED); // ten wear points -> 1.5 after scaling: one or two more
        assertTrue(wearer.wearOf(ArmorSlot.HEAD) >= 2 && wearer.wearOf(ArmorSlot.HEAD) <= 3);
    }

    @Test
    void unbreakingFiveWearsPiecesSlowerThanUnenchantedOnes() {
        final var plain = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of()));
        final var guarded = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 5, Map.of()));
        final var attacker = fighter(SWORD);
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 99);
        final var random = new SplittableRandom(3L);
        for (int i = 0; i < 300; i++) {
            effects.armorWear(hit(policy(true, 0, 0), attacker, plain, 0, random), 5.0, LANDED);
            effects.armorWear(hit(policy(true, 0, 0), attacker, guarded, 0, random), 5.0, LANDED);
        }
        assertEquals(300, plain.wearOf(ArmorSlot.HEAD));
        assertEquals(50, guarded.wearOf(ArmorSlot.HEAD), 20.0);
        assertTrue(guarded.wearOf(ArmorSlot.HEAD) < plain.wearOf(ArmorSlot.HEAD));
    }

    @Test
    void arrowsWearArmorToo() {
        final var probe = new BowKit.Probe();
        final var shooter = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var wearer = BowKit.fighter(armored(BowKit.bow(0, Map.of()), ArmorMaterial.DIAMOND, 0, Map.of()));
        probe.land(BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT), shooter, wearer, 4,
                BowKit.fullShot(false));
        for (final ArmorSlot slot : ArmorSlot.values()) assertEquals(1, wearer.wearOf(slot));
    }

    @Test
    void damageOverTimeAndFireNeverWearArmor() {
        final var wearer = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of()));
        final var source = fighter(SWORD);
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 99);
        effects.applyFire(wearer, source, 200, 0, false);
        effects.applyPoison(wearer, source, 2, 200, 0);
        final var resolver = new MeleeResolver();
        final var random = new SplittableRandom(2L);
        for (int tick = 1; tick <= 120; tick++) resolver.tick(hit(policy(true, 20, 25), source, wearer, tick, random));
        assertTrue(wearer.health() < 20.0);
        for (final ArmorSlot slot : ArmorSlot.values()) assertEquals(0, wearer.wearOf(slot));
    }

    // ---- mcMMO Armor Impact ----

    @Test
    void armorImpactRollsOncePerWornPieceInSlotOrderAndOnlyForAxes() {
        final var wearer = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of()));
        final var rolls = new ArrayDeque<>(List.of(0, 25, 24, 99)); // head hits, chest misses, legs hit, feet miss
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> rolls.remove());
        final var random = new SplittableRandom(1L);
        effects.armorImpact(hit(policy(true, 20, 25), fighter(AXE), wearer, 0, random), LANDED);
        assertTrue(rolls.isEmpty());
        assertEquals(130, wearer.wearOf(ArmorSlot.HEAD));
        assertEquals(0, wearer.wearOf(ArmorSlot.CHEST));
        assertEquals(130, wearer.wearOf(ArmorSlot.LEGS));
        assertEquals(0, wearer.wearOf(ArmorSlot.FEET));

        final var quiet = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> { throw new AssertionError("no roll expected"); });
        quiet.armorImpact(hit(policy(true, 20, 25), fighter(SWORD), wearer, 1, random), LANDED); // a sword
        quiet.armorImpact(hit(policy(true, 0, 25), fighter(AXE), wearer, 1, random), LANDED); // rank 0
        quiet.armorImpact(hit(policy(true, 20, 0), fighter(AXE), wearer, 1, random), LANDED); // chance 0
        quiet.armorImpact(hit(policy(false, 20, 25), fighter(AXE), wearer, 1, random), LANDED); // durability off
        quiet.armorImpact(hit(policy(true, 20, 25), fighter(AXE), wearer, 1, random), new Result(0.0, 0.0)); // no damage
        assertEquals(130, wearer.wearOf(ArmorSlot.HEAD));
    }

    @Test
    void repeatedImpactsBreakPiecesInTheOrderOfTheirDurabilityAndUnbreakingFiveSlowsIt() {
        final var wearer = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of()));
        final var guarded = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 5, Map.of()));
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 0); // every roll hits
        final var random = new SplittableRandom(1L);
        int hits = 0;
        while (wearer.setup().armor().size() == 4) {
            effects.armorImpact(hit(policy(true, 20, 25), fighter(AXE), wearer, 0, random), LANDED);
            hits++;
        }
        assertEquals(4, hits); // 4 x 130 = 520 >= 407 breaks the helmet first
        assertFalse(wearer.setup().armor().containsKey(ArmorSlot.HEAD));
        int guardedHits = 0;
        while (guarded.setup().armor().size() == 4) {
            effects.armorImpact(hit(policy(true, 20, 25), fighter(AXE), guarded, 0, random), LANDED);
            guardedHits++;
        }
        assertEquals(5, guardedHits); // 5 x 86 = 430 >= 407
        // After enough hits the whole set is gone and its protection with it.
        for (int i = 0; i < 20; i++) effects.armorImpact(hit(policy(true, 20, 25), fighter(AXE), wearer, 0, random), LANDED);
        assertTrue(wearer.setup().armor().isEmpty());
        assertEquals(0.0, wearer.setup().armorPoints(), EPS);
    }

    @Test
    void inARealDuelAnAxeStripsArmorButASwordAndDisabledSettingsDoNot() {
        final Setup wearer = armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of());
        final int axeBreaks = brokenPiecesAfterDuels(AXE, wearer, policy(true, 20, 25));
        final int swordBreaks = brokenPiecesAfterDuels(SWORD, wearer, policy(true, 20, 25));
        final int rankZero = brokenPiecesAfterDuels(AXE, wearer, policy(true, 0, 25));
        final int off = brokenPiecesAfterDuels(AXE, wearer, policy(false, 20, 25));
        assertTrue(axeBreaks > 0, "axe impact should break pieces, saw " + axeBreaks);
        assertEquals(0, swordBreaks);
        assertEquals(0, rankZero);
        assertEquals(0, off);
        // More Unbreaking, fewer breaks.
        final int guarded = brokenPiecesAfterDuels(AXE, armored(SWORD, ArmorMaterial.NETHERITE, 5, Map.of()), policy(true, 20, 25));
        assertTrue(guarded < axeBreaks, guarded + " vs " + axeBreaks);
    }

    /** Total pieces lost by the defender across 60 duels (the defender is armored; the attacker is bare). */
    private static int brokenPiecesAfterDuels(final Setup attacker, final Setup defender, final DuelPolicy policy) {
        final Set<FighterState> known = new HashSet<>();
        final Set<FighterState> armored = new HashSet<>();
        final MeleeResolver melee = new MeleeResolver();
        final HitResolver recorder = new HitResolver() {
            @Override public void tick(final Hit hit) { melee.tick(hit); }
            @Override public void resolve(final Hit hit) {
                // The first window of a trial precedes any wear, so a fighter's setup still equals its starting setup.
                for (final FighterState fighter : List.of(hit.attacker(), hit.defender())) {
                    if (known.add(fighter) && fighter.setup().equals(defender)) armored.add(fighter);
                }
                melee.resolve(hit);
            }
        };
        new Matchup(TUNING, policy, recorder).run(attacker, defender, 60, 11L);
        int lost = 0;
        for (final FighterState fighter : armored) lost += 4 - fighter.setup().armor().size();
        return lost;
    }

    // ---- fire ----

    @Test
    void maxFireAspectBurnsThreeHundredTwentyTicksAndMaxFlameOneHundredWhateverTheLevel() {
        final var burn = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 99);
        final var random = new SplittableRandom(1L);
        for (final int level : new int[]{1, 2, 4}) {
            final var attacker = fighter(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, level, Map.of())));
            final var victim = fighter(SWORD);
            burn.fireAspect(hit(policy(true, 0, 0), attacker, victim, 0, random), LANDED);
            victim.advanceTo(80 * level - 1);
            assertTrue(victim.level(Status.FIRE) > 0, "fire aspect " + level);
            victim.advanceTo(80 * level);
            assertEquals(0, victim.level(Status.FIRE), "fire aspect " + level);
        }

        final var shooter = BowKit.fighter(BowKit.flameBow(0, 3, Map.of()));
        final var lowFlame = BowKit.fighter(BowKit.flameBow(0, 1, Map.of()));
        final var targetHigh = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var targetLow = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var probe = new BowKit.Probe();
        final var policy = BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT);
        probe.land(policy, shooter, targetHigh, 4, BowKit.fullShot(false));
        probe.land(policy, lowFlame, targetLow, 4, BowKit.fullShot(false));
        targetHigh.advanceTo(4 + 99);
        targetLow.advanceTo(4 + 99);
        assertTrue(targetHigh.level(Status.FIRE) > 0 && targetLow.level(Status.FIRE) > 0);
        targetHigh.advanceTo(4 + 100);
        targetLow.advanceTo(4 + 100);
        assertEquals(0, targetHigh.level(Status.FIRE));
        assertEquals(0, targetLow.level(Status.FIRE));
    }

    @Test
    void burningKeepsHurtingAfterEveryPieceBrokenBypassingArmorAndDoesNotWearIt() {
        final var wearer = fighter(armored(SWORD, ArmorMaterial.NETHERITE, 0, Map.of()));
        for (final ArmorSlot slot : ArmorSlot.values()) wearer.damageArmor(slot, 10_000);
        assertTrue(wearer.setup().armor().isEmpty());
        final var source = fighter(SWORD);
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 99);
        effects.applyFire(wearer, source, 100, 0, false);
        final var resolver = new MeleeResolver();
        final var random = new SplittableRandom(5L);
        for (int tick = 1; tick <= 100; tick++) resolver.tick(hit(policy(true, 20, 25), source, wearer, tick, random));
        assertTrue(wearer.health() <= 20.0 - 4.0, "five pulses of 1 HP expected, health " + wearer.health());
        // Wear stays at each piece's maximum: fire never touched anything.
        for (final ArmorSlot slot : ArmorSlot.values()) {
            assertEquals(ArmorWear.maxDurability(ArmorMaterial.NETHERITE, slot), wearer.wearOf(slot));
        }
    }
}
