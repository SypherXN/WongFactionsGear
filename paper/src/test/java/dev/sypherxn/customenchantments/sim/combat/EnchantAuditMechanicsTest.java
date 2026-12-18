package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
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

class EnchantAuditMechanicsTest {
    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private final DuelPolicy policy = new DuelPolicy(DuelPolicy.Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, 4, true, 0, 0);
    private final MeleeResolver melee = new MeleeResolver(new MeleeResolver.Hooks() {}, ignored -> 0, ignored -> 0.0);

    private static FighterState wear(final Setup base, final ArmorSlot slot, final String name, final int level) {
        return BowKit.fighter(base.withPiece(slot, BowKit.armor(Map.of(name, level))));
    }

    private Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        attacker.advanceTo(tick);
        defender.advanceTo(tick);
        return new Hit(7, tick, policy, TUNING, new SplittableRandom(tick), attacker, defender);
    }

    @Test
    void ninjaUsesTheStrongestHealthBoostAndLosesItOnBreak() {
        final var wearer = wear(SWORD.withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Overload", 1))),
                ArmorSlot.HEAD, "Ninja", 2);
        assertEquals(28.0, wearer.health());
        assertTrue(wearer.damageArmor(ArmorSlot.HEAD, 1000));
        assertEquals(24.0, wearer.health());
    }

    @Test
    void blightReducesHealingUntilItsExactExpiry() {
        final var attacker = BowKit.fighter(SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Blight", 3))));
        final var target = BowKit.fighter(SWORD);
        melee.resolve(hit(attacker, target, 10));
        final double hp = target.health();
        target.heal(4.0);
        // Blight: 35% of the heal is cut (Base-Reduction-PP 35, no per-level term), so 4.0 heals 4.0 * 0.65 = 2.6.
        assertEquals(hp + 4.0 * (1.0 - 0.35), target.health(), EPS);
        target.advanceTo(110);
        target.damage(6.0);
        final double after = target.health();
        target.heal(4.0);
        assertEquals(after + 4.0, target.health(), EPS);
    }

    @Test
    void blacksmithStealsTheWearThatLandedOnALandedHitAndDemonForgedExpires() {
        final var axe = new Setup(new Weapon(WeaponType.NETHERITE_AXE, 7, Map.of("Blacksmith", 5, "Demon Forged", 4)));
        final var attacker = wear(axe, ArmorSlot.HEAD, "Ninja", 1);
        final var target = wear(SWORD, ArmorSlot.CHEST, "Overload", 5);
        attacker.damageArmor(ArmorSlot.HEAD, 5);
        melee.resolve(hit(attacker, target, 0));
        // Level V asks 2 bonus points, durability scaling floors that to 1: the chest takes one ordinary point
        // plus one bonus point, and only the bonus point is stolen (5 lost -> 4), not the requested 2.
        assertEquals(2, target.wearOf(ArmorSlot.CHEST));
        assertEquals(4, attacker.wearOf(ArmorSlot.HEAD));
        assertTrue(target.wearMultiplier() > 1.0);
        target.advanceTo(80);
        assertEquals(1.0, target.wearMultiplier());
    }

    @Test
    void implantsAndEnderShiftUseWornSlotsAndDestructionUsesMeleeDistance() {
        final var wearer = wear(SWORD.withPiece(ArmorSlot.FEET, BowKit.armor(Map.of("Ender Shift", 3))),
                ArmorSlot.HEAD, "Implants", 3);
        final var enemy = BowKit.fighter(SWORD);
        wearer.damage(14);
        melee.tick(hit(enemy, wearer, 20));
        assertEquals(24.0, wearer.maxHealth());
        melee.tick(hit(enemy, wearer, 80));
        assertEquals(7.0, wearer.health());
        wearer.heal(4);
        melee.tick(hit(enemy, wearer, 100));
        assertEquals(20.0, wearer.maxHealth());

        final var destroyer = wear(SWORD, ArmorSlot.HEAD, "Destruction", 5);
        melee.tick(hit(enemy, destroyer, 59));
        assertEquals(20.0, enemy.health());
        melee.tick(hit(enemy, destroyer, 60));
        assertEquals(17.0, enemy.health(), EPS);
    }

    @Test
    void nurseryProtectionAndHellForgedRunAsOncePerSecondMovementTicks() {
        final Setup nurserySetup = SWORD
                .withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Nursery", 1)))
                .withPiece(ArmorSlot.LEGS, BowKit.armor(Map.of("Nursery", 1)));
        final var nursery = BowKit.fighter(nurserySetup);
        final var enemy = BowKit.fighter(SWORD);
        BowKit.health(nursery, 10.0);
        melee.tick(hit(enemy, nursery, 20));
        assertEquals(11.0, nursery.health(), EPS); // two pieces, shared cooldown: only one heal
        melee.tick(hit(enemy, nursery, 40));
        assertEquals(12.0, nursery.health(), EPS);
        BowKit.health(nursery, 20.0);
        melee.tick(hit(enemy, nursery, 60));
        assertEquals(20.0, nursery.health(), EPS); // full health does not heal or roll

        final var protectedWearer = wear(SWORD, ArmorSlot.CHEST, "Protection", 1);
        final var other = BowKit.fighter(SWORD);
        BowKit.health(protectedWearer, 15.0);
        melee.tick(hit(other, protectedWearer, 20));
        assertEquals(1, protectedWearer.level(Status.REGENERATION));
        int healedAt = -1;
        for (int tick = 21; tick <= 40 && healedAt < 0; tick++) {
            melee.tick(hit(other, protectedWearer, tick));
            if (protectedWearer.health() > 15.0) healedAt = tick;
        }
        assertEquals(31, healedAt); // Regeneration I heals 1 HP every 50 ticks

        final var smith = SWORD
                .withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Hell Forged", 2)))
                .withPiece(ArmorSlot.HEAD, BowKit.armor(Map.of("Hell Forged", 2)));
        final var repairer = BowKit.fighter(smith);
        repairer.damageArmor(ArmorSlot.CHEST, 5);
        repairer.damageArmor(ArmorSlot.HEAD, 5);
        melee.tick(hit(BowKit.fighter(SWORD), repairer, 20));
        assertEquals(3, repairer.wearOf(ArmorSlot.CHEST)); // chest is first in feet-to-head order
        assertEquals(5, repairer.wearOf(ArmorSlot.HEAD)); // shared cooldown skips the second piece
    }

    @Test
    void movementAurasApplyTheirConfiguredEffectsAndRespectRadius() {
        final Setup auraWearer = SWORD
                .withPiece(ArmorSlot.HEAD, BowKit.armor(Map.of("Blizzard", 1, "Sand Storm", 1)))
                .withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Acid Rain", 1)))
                .withPiece(ArmorSlot.LEGS, BowKit.armor(Map.of("Radiant", 1)))
                .withPiece(ArmorSlot.FEET, BowKit.armor(Map.of("Intimidate", 2)));
        final var wearer = BowKit.fighter(auraWearer);
        final var enemy = BowKit.fighter(SWORD);
        melee.tick(hit(enemy, wearer, 60));
        assertEquals(1, enemy.level(Status.SLOWNESS));
        assertEquals(1, enemy.level(Status.BLINDNESS));
        assertEquals(2, enemy.level(Status.POISON)); // Acid Rain amplifier 1
        assertEquals(1, enemy.level(Status.FIRE)); // Radiant sets 100 fire ticks
        assertEquals(2, enemy.level(Status.WEAKNESS)); // Intimidate II amplifier 1

        final var ranged = BowKit.fighter(BowKit.bow(0, Map.of())
                .withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Acid Rain", 1, "Intimidate", 2))));
        final var target = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var policy = BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT);
        new BowResolver().tick(BowKit.hit(policy, target, ranged, 60));
        assertEquals(0, target.level(Status.POISON));
        assertEquals(0, target.level(Status.WEAKNESS));
    }

    @Test
    void curseTicksAtLowHealthInBowDuelsWithoutAnArrowImpact() {
        final Setup cursed = BowKit.bow(0, Map.of())
                .withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Curse", 5)));
        final var wearer = BowKit.fighter(cursed);
        final var enemy = BowKit.fighter(BowKit.bow(0, Map.of()));
        BowKit.health(wearer, 8.0); // Curse V cutoff is exactly 40% of 20 max health.
        new BowResolver().tick(hit(enemy, wearer, 20));
        assertEquals(1, wearer.level(Status.STRENGTH));
        assertEquals(2, wearer.level(Status.RESISTANCE));
        assertEquals(1, wearer.level(Status.SLOWNESS));

        final var healthy = BowKit.fighter(cursed);
        final var other = BowKit.fighter(BowKit.bow(0, Map.of()));
        BowKit.health(healthy, 10.0);
        new BowResolver().tick(hit(other, healthy, 20));
        assertEquals(0, healthy.level(Status.RESISTANCE));
    }

    @Test
    void plaguePoisonsAtLowHealthAndCreeperArmorStopsOnlyTheBoomBlast() {
        final var wearer = wear(SWORD, ArmorSlot.LEGS, "Plague Carrier", 1);
        final var enemy = BowKit.fighter(SWORD);
        wearer.damage(14.0);
        melee.tick(hit(enemy, wearer, 1));
        assertEquals(1, enemy.level(Status.POISON));

        final var probe = new BowKit.Probe();
        probe.fallbackInt = 0;
        final var bow = BowKit.bow(7, Map.of("Boom", 3));
        final var protectedBow = wear(BowKit.bow(0, Map.of()), ArmorSlot.HEAD, "Creeper Armor", 3);
        probe.land(policy, BowKit.fighter(bow), protectedBow, 4, BowKit.fullShot(false));
        assertTrue(probe.order.contains(BowResolver.Lane.BOOM));
        final var arrowOnly = wear(BowKit.bow(0, Map.of()), ArmorSlot.HEAD, "Creeper Armor", 3);
        new BowKit.Probe().land(policy, BowKit.fighter(BowKit.bow(7, Map.of())), arrowOnly, 4, BowKit.fullShot(false));
        assertTrue(probe.order.contains(BowResolver.Lane.FINALIZER));
        assertTrue(protectedBow.health() < 20.0);
        assertEquals(arrowOnly.health(), protectedBow.health(), EPS);
    }
}
