package dev.sypherxn.customenchantments.sim.combat;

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

import java.util.Map;
import java.util.SplittableRandom;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.SETUPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Burning, Resistance and Fire Resistance. A burn deals 1 HP per pulse (five pulses per 100 ticks), skips armor
 * but not Resistance, and is refused outright while Fire Resistance is active (worn Obsidianshield).
 */
class FireResistanceTest {

    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private static final DuelPolicy POLICY = new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, 4, false, 20, 25);
    private static final int BURN_TICKS = 100;
    private static final double FULL_BURN = 5.0; // pulses at ticks 1, 21, 41, 61, 81

    private static Setup wearing(final Map<ArmorSlot, Map<String, Integer>> enchants) {
        Setup result = SWORD;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 0, 0,
                    enchants.getOrDefault(slot, Map.of())));
        }
        return result;
    }

    private static final MeleeEffects BURNER = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 99);

    private static Hit hit(final FighterState source, final FighterState victim, final int tick, final SplittableRandom random) {
        source.advanceTo(tick);
        victim.advanceTo(tick);
        return new Hit(1L, tick, POLICY, TUNING, random, source, victim);
    }

    /** Ticks the victim from tick 1 through {@code through}, returning the HP burn took. */
    private static double burn(final FighterState victim, final FighterState source, final int from, final int through,
                               final SplittableRandom random) {
        final var resolver = new CombatResolver();
        final double before = victim.health();
        for (int tick = from; tick <= through; tick++) resolver.tick(hit(source, victim, tick, random));
        return before - victim.health();
    }

    private static FighterState ignited(final Setup setup) {
        final var victim = BowKit.fighter(setup);
        BURNER.applyFire(victim, BowKit.fighter(SWORD), BURN_TICKS, 0, false);
        return victim;
    }

    @Test
    void obsidianshieldIsInTheRosterAndIsAWornFireResistancePassive() {
        assertTrue(dev.sypherxn.customenchantments.sim.data.SetupSpace.roster().contains("Obsidianshield"));
        SETUPS.validate(wearing(Map.of(ArmorSlot.HEAD, Map.of("Obsidianshield", 1))));
        assertEquals(0, BowKit.fighter(wearing(Map.of())).level(Status.FIRE_RESISTANCE));
        assertEquals(1, BowKit.fighter(wearing(Map.of(ArmorSlot.FEET, Map.of("Obsidianshield", 1)))).level(Status.FIRE_RESISTANCE));
        // One piece is enough: copies do not stack into a higher level.
        assertEquals(1, BowKit.fighter(wearing(Map.of(ArmorSlot.HEAD, Map.of("Obsidianshield", 1),
                ArmorSlot.CHEST, Map.of("Obsidianshield", 1)))).level(Status.FIRE_RESISTANCE));
    }

    @Test
    void anUnprotectedBurnDealsFivePulsesAndResistanceShrinksEveryPulse() {
        final var random = new SplittableRandom(1L);
        final var source = BowKit.fighter(SWORD);
        assertEquals(FULL_BURN, burn(ignited(wearing(Map.of())), source, 1, 100, random), EPS);

        for (final int level : new int[]{1, 2, 3, 4}) {
            final var victim = ignited(wearing(Map.of()));
            victim.applyStatus(Status.RESISTANCE, level, 1_000);
            // Resistance removes 20% per level from the 1 HP pulse; armor does not matter for fire.
            assertEquals(FULL_BURN * (1.0 - 0.2 * level), burn(victim, source, 1, 100, random), 1e-9, "resistance " + level);
        }
        final var immune = ignited(wearing(Map.of()));
        immune.applyStatus(Status.RESISTANCE, 5, 1_000);
        assertEquals(0.0, burn(immune, source, 1, 100, random), EPS);
    }

    @Test
    void armorPointsDoNotReduceBurnDamage() {
        final var bare = ignited(SWORD);
        final var armored = ignited(wearing(Map.of()));
        final var source = BowKit.fighter(SWORD);
        final var random = new SplittableRandom(1L);
        assertEquals(burn(bare, source, 1, 100, random), burn(armored, source, 1, 100, random), EPS);
    }

    @Test
    void fireResistanceRemovesTheBurnButNotTheBurnTimer() {
        final var victim = ignited(wearing(Map.of()));
        victim.applyStatus(Status.FIRE_RESISTANCE, 1, 1_000);
        final var source = BowKit.fighter(SWORD);
        assertEquals(0.0, burn(victim, source, 1, 100, new SplittableRandom(1L)), EPS);
        assertEquals(20.0, victim.health(), EPS);
    }

    @Test
    void wornObsidianshieldRemovesTheBurnOnAnyPiece() {
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var victim = ignited(wearing(Map.of(slot, Map.of("Obsidianshield", 1))));
            assertEquals(0.0, burn(victim, BowKit.fighter(SWORD), 1, 100, new SplittableRandom(1L)), EPS, slot.name());
        }
    }

    @Test
    void breakingTheObsidianshieldPieceMidBurnRestoresTheRemainingPulses() {
        final var victim = ignited(wearing(Map.of(ArmorSlot.CHEST, Map.of("Obsidianshield", 1))));
        final var source = BowKit.fighter(SWORD);
        final var random = new SplittableRandom(1L);
        assertEquals(0.0, burn(victim, source, 1, 30, random), EPS); // pulses at 1 and 21 are refused
        assertTrue(victim.damageArmor(ArmorSlot.CHEST, 10_000));
        assertEquals(0, victim.level(Status.FIRE_RESISTANCE));
        assertEquals(3.0, burn(victim, source, 31, 100, random), EPS); // pulses at 41, 61 and 81 land
    }

    @Test
    void aSecondObsidianshieldPieceKeepsTheImmunityWhenOneBreaks() {
        final var victim = ignited(wearing(Map.of(ArmorSlot.CHEST, Map.of("Obsidianshield", 1),
                ArmorSlot.FEET, Map.of("Obsidianshield", 1))));
        assertTrue(victim.damageArmor(ArmorSlot.CHEST, 10_000));
        assertEquals(1, victim.level(Status.FIRE_RESISTANCE));
        assertEquals(0.0, burn(victim, BowKit.fighter(SWORD), 1, 100, new SplittableRandom(1L)), EPS);
    }

    @Test
    void everyFireSourceIsRefusedButTheDirectHitStillLands() {
        final var random = new SplittableRandom(3L);
        final var shielded = wearing(Map.of(ArmorSlot.HEAD, Map.of("Obsidianshield", 1)));

        // Fire Aspect: the hit lands, the burn starts, no burn damage follows.
        final var fireSword = BowKit.fighter(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, 4, Map.of())));
        final var victim = BowKit.fighter(shielded);
        BURNER.fireAspect(hit(fireSword, victim, 0, random), new dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result(0.0, 5.0));
        assertTrue(victim.level(Status.FIRE) > 0);
        assertEquals(0.0, burn(victim, fireSword, 1, 400, random), EPS);

        // Molten: the defender's enchant sets the attacker on fire; the attacker's own Obsidianshield refuses it.
        final var molten = new MeleeEffects(new MeleeResolver.Hooks() {}, h -> 0);
        final var attacker = BowKit.fighter(shielded);
        final var wearer = BowKit.fighter(SWORD);
        molten.armor(hit(attacker, wearer, 0, random), Map.of("Molten", 3));
        assertTrue(attacker.level(Status.FIRE) > 0);
        assertEquals(0.0, burn(attacker, wearer, 1, 400, random), EPS);

        // Flame: the arrow lands, the target burns for 100 ticks but takes no burn damage.
        final var probe = new BowKit.Probe();
        final var shooter = BowKit.fighter(BowKit.flameBow(0, 3, Map.of()));
        final var target = BowKit.fighter(wearing(Map.of(ArmorSlot.LEGS, Map.of("Obsidianshield", 1)))
                .withWeapon(BowKit.bow(0, Map.of()).weapon()));
        probe.land(BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT), shooter, target, 4,
                BowKit.fullShot(false));
        final double afterArrow = target.health();
        assertTrue(afterArrow < 20.0, "the arrow's own damage is not fire damage");
        assertTrue(target.level(Status.FIRE) > 0);
        assertEquals(0.0, burn(target, shooter, 5, 104, random), EPS);
    }

    @Test
    void theSameFlameBurnsAnUnshieldedTargetForFivePulses() {
        final var probe = new BowKit.Probe();
        final var shooter = BowKit.fighter(BowKit.flameBow(0, 3, Map.of()));
        final var target = BowKit.fighter(wearing(Map.of()).withWeapon(BowKit.bow(0, Map.of()).weapon()));
        probe.land(BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT), shooter, target, 4,
                BowKit.fullShot(false));
        assertEquals(FULL_BURN, burn(target, shooter, 5, 104, new SplittableRandom(3L)), EPS);
    }

    @Test
    void fireResistancePreservesDirectBlastsAndExplosiveDoesNotIgnite() {
        final var policy = BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT);
        for (final var enchant : new String[]{"Infernal", "Explosive"}) {
            final var probe = new BowKit.Probe();
            probe.fallbackInt = 0;
            final Setup target = wearing(Map.of()).withWeapon(BowKit.bow(0, Map.of()).weapon());
            final var bare = BowKit.fighter(target);
            final var shielded = BowKit.fighter(target.withPiece(ArmorSlot.HEAD,
                    target.armor().get(ArmorSlot.HEAD).withEnchants(Map.of("Obsidianshield", 1))));
            final Setup bow = BowKit.bow(0, Map.of(enchant, 1));
            probe.land(policy, BowKit.fighter(bow), bare, 4, BowKit.fullShot(false));
            final var shooter = BowKit.fighter(bow);
            probe.land(policy, shooter, shielded, 4, BowKit.fullShot(false));
            assertTrue(probe.order.contains(BowResolver.Lane.BLAST_FOLD), enchant);
            assertTrue(bare.health() < 20.0, enchant);
            assertEquals(bare.health(), shielded.health(), EPS, enchant);
            assertEquals(enchant.equals("Explosive") ? 0 : 1, shielded.level(Status.FIRE), enchant);
            assertEquals(0.0, burn(shielded, shooter, 5, 200, new SplittableRandom(3L)), EPS, enchant);
        }
    }

    @Test
    void hellfireDirectTargetAddsNoBlastAndStillBurnsBehindFireResistance() {
        final var policy = BowKit.policy(DuelPolicy.AimMode.HEAD, DuelPolicy.MainArrowHit.ALWAYS_HIT);
        final var probe = new BowKit.Probe();
        final Setup target = wearing(Map.of()).withWeapon(BowKit.bow(0, Map.of()).weapon());
        final var bare = BowKit.fighter(target);
        final var shielded = BowKit.fighter(target.withPiece(ArmorSlot.HEAD,
                target.armor().get(ArmorSlot.HEAD).withEnchants(Map.of("Obsidianshield", 1))));
        final Setup bow = BowKit.bow(0, Map.of("Hellfire", 1));
        probe.land(policy, BowKit.fighter(bow), bare, 4, BowKit.fullShot(false));
        final var shooter = BowKit.fighter(bow);
        probe.land(policy, shooter, shielded, 4, BowKit.fullShot(false));

        assertFalse(probe.order.contains(BowResolver.Lane.BLAST_FOLD));
        assertTrue(bare.health() < 20.0);
        assertEquals(bare.health(), shielded.health(), EPS);
        assertEquals(1, bare.level(Status.FIRE));
        assertEquals(1, shielded.level(Status.FIRE));
        assertEquals(0.0, burn(shielded, shooter, 5, 200, new SplittableRandom(3L)), EPS);
    }
}
