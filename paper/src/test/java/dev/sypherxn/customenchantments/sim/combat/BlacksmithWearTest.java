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

import java.util.Map;
import java.util.SplittableRandom;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Blacksmith: no damage change, extra wear on every worn enemy piece, and the wear that really landed
 * (after durability scaling, Unbreaking and Hardened, never ordinary wear or Armor Impact) repairs the
 * attacker's damaged worn armor evenly, helmet to boots, at most the requested points per piece.
 */
class BlacksmithWearTest {

    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private static final Setup AXE = new Setup(new Weapon(WeaponType.NETHERITE_AXE));

    private static Setup armored(final Setup base, final int unbreaking, final Map<String, Integer> enchants) {
        Setup result = base;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 0, unbreaking, enchants));
        }
        return result;
    }

    private static DuelPolicy policy(final boolean durability, final int rank, final int chance) {
        return new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, 4, durability, rank, chance);
    }

    private static Hit hit(final DuelPolicy policy, final FighterState attacker, final FighterState defender,
                           final SplittableRandom random) {
        attacker.advanceTo(0);
        defender.advanceTo(0);
        return new Hit(1L, 0, policy, TUNING, random, attacker, defender);
    }

    private static MeleeEffects effects(final int roll) {
        return new MeleeEffects(new MeleeResolver.Hooks() {}, h -> roll);
    }

    private static int totalWear(final FighterState fighter) {
        int total = 0;
        for (final ArmorSlot slot : ArmorSlot.values()) total += fighter.wearOf(slot);
        return total;
    }

    @Test
    void scalingFloorsTheRequestSoOnlyTheLandedPointIsStolenEvenlyHelmetToBoots() {
        final var defender = BowKit.fighter(armored(SWORD, 0, Map.of()));
        final var attacker = BowKit.fighter(armored(AXE, 0, Map.of()));
        attacker.damageArmor(ArmorSlot.HEAD, 5);
        attacker.damageArmor(ArmorSlot.CHEST, 1);
        attacker.damageArmor(ArmorSlot.FEET, 3);

        // Level IV/V asks 2 per piece, but 2 x 0.15 floors to 1: four pieces land 1 each, not 2 each.
        effects(99).blacksmith(hit(policy(true, 0, 0), attacker, defender, new SplittableRandom(1L)), 2);

        for (final ArmorSlot slot : ArmorSlot.values()) assertEquals(1, defender.wearOf(slot));
        // Pool 4 over head (5 lost), chest (1), feet (3), legs undamaged, capped at 2 per piece:
        // round one gives head, chest, feet one each, round two gives the odd point to the helmet.
        assertEquals(3, attacker.wearOf(ArmorSlot.HEAD));
        assertEquals(0, attacker.wearOf(ArmorSlot.CHEST));
        assertEquals(0, attacker.wearOf(ArmorSlot.LEGS));
        assertEquals(2, attacker.wearOf(ArmorSlot.FEET));
    }

    @Test
    void theEnemyWearStandsWithoutRepairableGearAndNothingIsGeneratedOrStolenWhenOff() {
        final var defender = BowKit.fighter(armored(SWORD, 0, Map.of()));
        final var naked = BowKit.fighter(AXE);
        effects(99).blacksmith(hit(policy(true, 0, 0), naked, defender, new SplittableRandom(1L)), 2);
        assertEquals(4, totalWear(defender));
        assertTrue(naked.setup().armor().isEmpty());

        // An undamaged attacker has nothing to repair: the pool is dropped, wear never goes negative.
        final var intact = BowKit.fighter(armored(AXE, 0, Map.of()));
        effects(99).blacksmith(hit(policy(true, 0, 0), intact, defender, new SplittableRandom(1L)), 1);
        assertEquals(8, totalWear(defender));
        assertEquals(0, totalWear(intact));

        // Durability off, or nothing requested: neither side changes.
        final var attacker = BowKit.fighter(armored(AXE, 0, Map.of()));
        attacker.damageArmor(ArmorSlot.HEAD, 9);
        effects(99).blacksmith(hit(policy(false, 0, 0), attacker, defender, new SplittableRandom(1L)), 2);
        effects(99).blacksmith(hit(policy(true, 0, 0), attacker, defender, new SplittableRandom(1L)), 0);
        assertEquals(8, totalWear(defender));
        assertEquals(9, totalWear(attacker));

        // A defender with no armor wears nothing and so repairs nothing.
        effects(99).blacksmith(hit(policy(true, 0, 0), attacker, BowKit.fighter(SWORD), new SplittableRandom(1L)), 2);
        assertEquals(9, totalWear(attacker));
    }

    @Test
    void theLastPointBreaksThePieceAndCreditsOnlyWhatItHadLeft() {
        final var defender = BowKit.fighter(SWORD.withPiece(ArmorSlot.HEAD,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 0, 0, Map.of())));
        final var attacker = BowKit.fighter(armored(AXE, 0, Map.of()));
        attacker.damageArmor(ArmorSlot.HEAD, 10);
        defender.damageArmor(ArmorSlot.HEAD, 406); // netherite helmet: 407, one point left
        defender.vulnerable(10.0, 1, 5_000L); // 2 x 0.15 x 10 = 3 points land, but only 1 remained

        effects(99).blacksmith(hit(policy(true, 0, 0), attacker, defender, new SplittableRandom(1L)), 2);

        assertFalse(defender.setup().armor().containsKey(ArmorSlot.HEAD), "the piece broke");
        assertEquals(407, defender.wearOf(ArmorSlot.HEAD));
        assertEquals(9, attacker.wearOf(ArmorSlot.HEAD), "one stolen point, not the overshoot");
    }

    @Test
    void creditNeverExceedsTheRequestEvenWhenAVulnerabilityScalesTheWearAboveIt() {
        final var defender = BowKit.fighter(armored(SWORD, 0, Map.of()));
        final var attacker = BowKit.fighter(armored(AXE, 0, Map.of()));
        for (final ArmorSlot slot : ArmorSlot.values()) attacker.damageArmor(slot, 100);
        defender.vulnerable(10.0, 1, 5_000L);

        effects(99).blacksmith(hit(policy(true, 0, 0), attacker, defender, new SplittableRandom(1L)), 2);

        for (final ArmorSlot slot : ArmorSlot.values()) {
            assertEquals(3, defender.wearOf(slot));
            assertEquals(98, attacker.wearOf(slot), "at most the requested 2 on each attacker piece");
        }
    }

    @Test
    void ordinaryWearAndArmorImpactNeverFeedTheRepair() {
        final var defender = BowKit.fighter(armored(SWORD, 0, Map.of()));
        final var attacker = BowKit.fighter(armored(AXE, 0, Map.of()));
        for (final ArmorSlot slot : ArmorSlot.values()) attacker.damageArmor(slot, 100);
        final var effects = effects(0); // every Armor Impact roll hits
        final var hit = hit(policy(true, 20, 25), attacker, defender, new SplittableRandom(1L));

        effects.armorWear(hit, 7.0, new dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result(0.0, 5.0));
        effects.armorImpact(hit, new dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result(0.0, 5.0));
        final int before = totalWear(defender);
        assertTrue(before >= 4 * (1 + 130));
        assertEquals(400, totalWear(attacker));

        effects.blacksmith(hit, 2);

        assertEquals(before + 4, totalWear(defender), "one landed bonus point per piece");
        assertEquals(396, totalWear(attacker), "only the four bonus points were stolen");
    }

    @Test
    void stolenWearAlwaysEqualsTheWearThatLandedUnderUnbreakingAndHardened() {
        boolean sawNone = false;
        boolean sawSome = false;
        for (long seed = 0; seed < 400; seed++) {
            final var defender = BowKit.fighter(armored(SWORD, 3, Map.of("Hardened", 3)));
            final var attacker = BowKit.fighter(armored(AXE, 0, Map.of()));
            for (final ArmorSlot slot : ArmorSlot.values()) attacker.damageArmor(slot, 100);

            effects(0).blacksmith(hit(policy(true, 0, 0), attacker, defender, new SplittableRandom(seed)), 2);

            final int landed = totalWear(defender);
            assertEquals(landed, 400 - totalWear(attacker), "seed " + seed);
            sawNone |= landed == 0;
            sawSome |= landed > 0;
        }
        assertTrue(sawNone && sawSome, "the seeds must cover prevented and landed wear");
    }

    @Test
    void aLandedBlacksmithHitKeepsItsDamageAndWearsTheEnemyOnTopOfOrdinaryWear() {
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {}, ignored -> 0, ignored -> 0.0);
        final Setup smith = armored(AXE.withWeapon(new Weapon(WeaponType.NETHERITE_AXE, 0, Map.of("Blacksmith", 5))), 0, Map.of());
        final var plainAttacker = BowKit.fighter(armored(AXE, 0, Map.of()));
        final var smithAttacker = BowKit.fighter(smith);
        smithAttacker.damageArmor(ArmorSlot.HEAD, 10);
        final var plainDefender = BowKit.fighter(armored(SWORD, 0, Map.of()));
        final var smithDefender = BowKit.fighter(armored(SWORD, 0, Map.of()));

        resolver.resolve(hit(policy(true, 0, 0), plainAttacker, plainDefender, new SplittableRandom(7L)));
        resolver.resolve(hit(policy(true, 0, 0), smithAttacker, smithDefender, new SplittableRandom(7L)));

        assertTrue(plainDefender.health() < 20.0, "the hit landed");
        assertEquals(plainDefender.health(), smithDefender.health(), EPS, "Blacksmith leaves the damage alone");
        for (final ArmorSlot slot : ArmorSlot.values()) {
            assertEquals(plainDefender.wearOf(slot) + 1, smithDefender.wearOf(slot), "one bonus point on top of ordinary wear");
        }
        // Pool 4, only the helmet is damaged, so it takes the per-piece cap of 2.
        assertEquals(8, smithAttacker.wearOf(ArmorSlot.HEAD));
    }
}
