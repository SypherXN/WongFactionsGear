package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import org.junit.jupiter.api.Test;

import java.util.List;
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
    void ninjaContributesNoWornHealthBoost() {
        final var ninjaOnly = wear(SWORD, ArmorSlot.HEAD, "Ninja", 2);
        assertEquals(20.0, ninjaOnly.health());

        final var withOverload = wear(SWORD.withPiece(ArmorSlot.CHEST, BowKit.armor(Map.of("Overload", 1))),
                ArmorSlot.HEAD, "Ninja", 2);
        assertEquals(24.0, withOverload.health()); // Overload I only; Ninja II no longer adds Health Boost
        assertTrue(withOverload.damageArmor(ArmorSlot.HEAD, 1000));
        assertEquals(24.0, withOverload.health());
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
    void cauterizeAndBlightCoexistAtTheStrongestReductionAndExpireIndependently() {
        final var target = BowKit.fighter(SWORD);
        BowKit.health(target, 10.0);
        target.blight(0.35, 60);
        target.cauterize(0.50, 100);
        target.heal(4.0);
        assertEquals(12.0, target.health(), EPS); // Cauterize 50% beats Blight 35%

        // A weaker later Blight application never erases the active Cauterize.
        target.blight(0.20, 60);
        target.heal(4.0);
        assertEquals(14.0, target.health(), EPS);

        // Blight expires at tick 60; Cauterize (50%) still applies.
        target.advanceTo(60);
        target.heal(4.0);
        assertEquals(16.0, target.health(), EPS);

        // Blight can be the stronger source; Cauterize still expires on its own deadline.
        target.blight(0.60, 100); // expires at 160
        target.cauterize(0.10, 10); // expires at 70
        target.advanceTo(70);
        target.heal(2.0);
        assertEquals(16.0 + 2.0 * 0.40, target.health(), EPS);
        target.advanceTo(160);
        target.heal(2.0);
        assertEquals(16.8 + 2.0, target.health(), EPS); // both expired: full healing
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

    /**
     * A command-added Boom on a sword or axe: normal setup validation (book rules) bars it, but
     * {@code /customenchantments add} has no item-type gate, so the melee hit must still honor it.
     */
    private static FighterState boomMelee(final Setup setup) {
        return new FighterState(setup, BowKit.SETUPS.gearEffects(setup));
    }

    @Test
    void normalSetupsAcceptBoomOnBowsButRejectItOnSwordsAxesAndArmor() {
        final Setup bow = BowKit.bow(0, Map.of("Boom", 3));
        assertEquals(bow, BowKit.SETUPS.validate(bow));
        for (final WeaponType type : new WeaponType[]{WeaponType.NETHERITE_SWORD, WeaponType.NETHERITE_AXE}) {
            final Setup setup = SWORD.withWeapon(new Weapon(type, 0, Map.of("Boom", 3)));
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> BowKit.SETUPS.validate(setup));
        }
        final Setup armored = SWORD.withPiece(ArmorSlot.HEAD, BowKit.armor(Map.of("Boom", 1)));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> BowKit.SETUPS.validate(armored));
    }

    @Test
    void explosiveOnMeleeHitsFoldsAReliableSmallBlastOncePerCooldown() {
        final Setup explosiveSword = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Explosive", 5)));
        // Every chance roll fails (99): Explosive must still fire because it has no chance.
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {}, ignored -> 99, ignored -> 0.0);

        final var plainTarget = BowKit.fighter(SWORD);
        resolver.resolve(hit(BowKit.fighter(SWORD), plainTarget, 10));
        final double hitOnly = 20.0 - plainTarget.health();

        final var attacker = boomMelee(explosiveSword);
        final var target = BowKit.fighter(SWORD);
        resolver.resolve(hit(attacker, target, 10));
        final double blast = BowEffects.explosiveDamage(TUNING, 5);
        assertEquals(2.5, blast, EPS);
        assertEquals(hitOnly + blast, 20.0 - target.health(), 0.5, "the small blast folds into the first hit");
        assertTrue(20.0 - target.health() > hitOnly + EPS);

        final var cooling = BowKit.fighter(SWORD);
        resolver.resolve(hit(attacker, cooling, 69)); // 2.95 s later: cooling down
        assertEquals(hitOnly, 20.0 - cooling.health(), EPS, "no blast while the cooldown runs");

        final var ready = BowKit.fighter(SWORD);
        resolver.resolve(hit(attacker, ready, 70)); // 3.0 s after the first blast: ready again
        assertTrue(20.0 - ready.health() > hitOnly + EPS, "the blast returns once the 3s cooldown has elapsed");
    }

    @Test
    void aFullyAbsorbedMeleeHitStillSpendsExplosiveLikePaper() {
        final Setup explosiveSword = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Explosive", 1)));
        final var attacker = boomMelee(explosiveSword);
        final var shielded = BowKit.fighter(SWORD);
        shielded.applyStatus(Status.ABSORPTION, 5, 200);
        new MeleeResolver(new MeleeResolver.Hooks() {}, ignored -> 99, ignored -> 0.0).resolve(hit(attacker, shielded, 10));
        assertEquals(20.0, shielded.health(), EPS);
        assertFalse(attacker.explosiveReady(10 * 50L));
    }

    @Test
    void boomOnAnAxeMeleeHitAlsoFollowsWithOneBlast() {
        final Setup boomAxe = new Setup(new Weapon(WeaponType.NETHERITE_AXE, 0, Map.of("Boom", 3)));
        final var recorded = new java.util.ArrayList<String>();
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override
            public void retaliation(final Hit hit, final String effect, final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
                recorded.add(effect);
            }
        }, ignored -> 0, ignored -> 0.0);
        final var target = BowKit.fighter(SWORD);
        resolver.resolve(hit(boomMelee(boomAxe), target, 10));
        assertEquals(List.of("Boom"), recorded, "a command-applied axe Boom blasts once and never re-rolls");
        assertTrue(target.health() < 20.0 - BowEffects.boomDamage(TUNING) + EPS);
    }

    @Test
    void boomOnAMeleeHitIsASeparateBlastAfterTheHitAndNeverRollsItselfAgain() {
        final Setup boomSword = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Boom", 3)));
        final var recorded = new java.util.ArrayList<String>();
        final var rolls = new int[1];
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override
            public void retaliation(final Hit hit, final String effect, final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
                recorded.add(effect);
            }
        }, ignored -> {
            rolls[0]++;
            return 0;
        }, ignored -> 0.0);

        final var plain = BowKit.fighter(SWORD);
        final var plainTarget = BowKit.fighter(SWORD);
        new MeleeResolver(new MeleeResolver.Hooks() {}, ignored -> 0, ignored -> 0.0).resolve(hit(plain, plainTarget, 10));
        final double hitOnly = 20.0 - plainTarget.health();

        final var attacker = boomMelee(boomSword);
        final var target = BowKit.fighter(SWORD);
        resolver.resolve(hit(attacker, target, 10));
        assertEquals(List.of("Boom"), recorded, "exactly one blast, none from the blast itself");
        final double blast = BowEffects.boomDamage(TUNING);
        assertEquals(hitOnly + blast, 20.0 - target.health(), EPS, "blast is its own mitigated damage on top of the hit");

        // A forced-failed chance roll gives the hit only.
        final var missed = new MeleeResolver(new MeleeResolver.Hooks() {}, ignored -> 99, ignored -> 0.0);
        final var survivor = BowKit.fighter(SWORD);
        missed.resolve(hit(boomMelee(boomSword), survivor, 10));
        assertEquals(hitOnly, 20.0 - survivor.health(), EPS);
    }

    @Test
    void boomDoesNotFireWhenTheHitKillsOrIsCancelled() {
        final Setup boomSword = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Boom", 3)));
        final var recorded = new java.util.ArrayList<String>();
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override
            public void retaliation(final Hit hit, final String effect, final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
                recorded.add(effect);
            }
        }, ignored -> 0, ignored -> 0.0);
        final var doomed = BowKit.fighter(SWORD);
        BowKit.health(doomed, 1.0);
        resolver.resolve(hit(boomMelee(boomSword), doomed, 10));
        assertFalse(doomed.alive());
        assertTrue(recorded.isEmpty(), "a lethal hit leaves nothing for the blast to follow");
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
        // The blast now follows the arrow, so Creeper Armor III's heal lands on real missing health.
        assertTrue(protectedBow.health() >= arrowOnly.health() - EPS);
    }
}
