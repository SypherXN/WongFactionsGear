package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.CreeperArmorSettings;
import dev.sypherxn.customenchantments.sim.combat.BowKit.Probe;
import dev.sypherxn.customenchantments.sim.combat.BowResolver.Lane;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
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

class BowDefenseTest {

    private static final DuelPolicy POLICY = BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT);
    private static final int LAND = 4;
    private static final double ARROW = VanillaDamage.arrow(6.0, 0);

    private static Setup wear(final Setup base, final Map<String, Integer> enchants) {
        Setup result = base;
        for (final ArmorSlot slot : ArmorSlot.values()) result = result.withPiece(slot, armor(enchants));
        return result;
    }

    private static Setup chest(final Setup base, final Map<String, Integer> enchants) {
        return base.withPiece(ArmorSlot.CHEST, armor(enchants));
    }

    private static final Setup PLAIN = bow(0, Map.of());

    /** Health lost to one arrow of {@code base} damage through the wearer's vanilla armor. */
    private static double loss(final Setup wearer, final double base) {
        return VanillaDamage.mitigate(base, wearer.armorPoints(), wearer.toughness(), wearer.protection(),
                wearer.projectileProtection(), true, 0, 0.0).healthLoss();
    }

    @Test
    void heavyCutsIncomingArrowsAndValorNeedsASwordInHand() {
        final Setup heavy = wear(PLAIN, Map.of("Heavy", 5));
        final double pp = BowDefense.heavyReductionPp(TUNING, heavy);
        assertTrue(pp > 0.0 && pp <= 80.0);
        final var probe = new Probe();
        probe.land(POLICY, fighter(PLAIN), fighter(heavy), LAND, fullShot(false));
        assertEquals(probe.at(Lane.BULWARK) * (1.0 - pp / 100.0), probe.at(Lane.HEAVY), EPS);

        final Setup valorBow = wear(PLAIN, Map.of("Valor", 4));
        assertEquals(0.0, BowDefense.valorReductionPp(TUNING, valorBow), EPS);
        assertEquals(0.0, BowDefense.incomingReductionPp(TUNING, valorBow), EPS);
        final Setup valorSword = wear(new Setup(new Weapon(WeaponType.NETHERITE_SWORD)), Map.of("Valor", 4));
        assertTrue(BowDefense.valorReductionPp(TUNING, valorSword) > 0.0);
    }

    @Test
    void heavyStopsAtTheSharedIncomingReductionCap(@TempDir final Path dir) throws Exception {
        final var capped = BowKit.withConfig(dir, "config.yml", "Incoming-Reduction-Cap-PP: 80.0",
                "Incoming-Reduction-Cap-PP: 15.0");
        final Setup heavy = wear(PLAIN, Map.of("Heavy", 5));
        assertEquals(15.0, BowDefense.incomingReductionPp(capped, heavy), EPS);
        final var probe = new Probe();
        probe.land(capped, POLICY, fighter(PLAIN), fighter(heavy), LAND, fullShot(false));
        assertEquals(ARROW * 0.85, probe.at(Lane.HEAVY), EPS);
    }

    @Test
    void protectionAndProjectileProtectionBothMitigateArrowsButProjectileProtectionMoreSo() {
        final double none = healthLossFrom(wear(PLAIN, Map.of()));
        Setup protection = PLAIN;
        Setup projectile = PLAIN;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            protection = protection.withPiece(slot, armor(4, 0, Map.of()));
            projectile = projectile.withPiece(slot, armor(0, 4, Map.of()));
        }
        final double withProtection = healthLossFrom(protection);
        final double withProjectile = healthLossFrom(projectile);
        assertTrue(withProtection < none);
        assertTrue(withProjectile < withProtection);
    }

    private static double healthLossFrom(final Setup defenderSetup) {
        final var defender = fighter(defenderSetup);
        new Probe().land(POLICY, fighter(PLAIN), defender, LAND, fullShot(false));
        return defender.maxHealth() - defender.health();
    }

    @Test
    void arrowDeflectBlocksForItsWindowAfterAPositiveHitAndBlockedHitsDoNotRefresh() {
        final var probe = new Probe();
        final var shooter = fighter(PLAIN);
        final Setup wearer = wear(PLAIN, Map.of("Arrow Deflect", 2));
        final var defender = fighter(wearer);
        assertEquals(1500L, BowDefense.arrowDeflectWindowMillis(TUNING, 2));

        probe.land(POLICY, shooter, defender, LAND, fullShot(false)); // tick 4 = 200 ms
        final double afterFirst = defender.health();
        assertEquals(20.0 - loss(wearer, ARROW), afterFirst, EPS);
        final long armed = probe.resolver.arrowDeflectUntilMillis(defender);
        assertEquals(200L + 1500L, armed);

        probe.land(POLICY, shooter, defender, 20, fullShot(false)); // 1000 ms: blocked
        assertEquals(afterFirst, defender.health(), EPS);
        assertEquals(armed, probe.resolver.arrowDeflectUntilMillis(defender));
        assertFalse(probe.order.contains(Lane.MONITOR));

        probe.land(POLICY, shooter, defender, 34, fullShot(false)); // 1700 ms: the window has closed
        assertTrue(defender.health() < afterFirst);
        assertEquals(34 * 50L + 1500L, probe.resolver.arrowDeflectUntilMillis(defender));
    }

    @Test
    void aZeroDamageArrowNeverArmsDeflect() {
        final var probe = new Probe();
        final var defender = fighter(wear(PLAIN, Map.of("Arrow Deflect", 2)));
        defender.applyStatus(Status.RESISTANCE, 5, 400);
        probe.land(POLICY, fighter(PLAIN), defender, LAND, fullShot(false));
        assertEquals(20.0, defender.health(), EPS);
        assertEquals(Long.MIN_VALUE, probe.resolver.arrowDeflectUntilMillis(defender));
        assertFalse(probe.order.contains(Lane.ARROW_DEFLECT_ARM));
    }

    @Test
    void aBlockedArrowSpendsNoSaveCooldown() {
        final var probe = new Probe();
        final Setup wearer = chest(wear(PLAIN, Map.of("Arrow Deflect", 2)), Map.of("Bulwark", 3, "Arrow Deflect", 2));
        final var shooter = fighter(PLAIN);
        final var defender = fighter(wearer);
        probe.resolver.armArrowDeflect(defender, 1500L);
        probe.land(POLICY, shooter, defender, LAND, fullShot(false)); // 200 ms: blocked by Deflect
        assertTrue(probe.at(Lane.BULWARK) < probe.at(Lane.TENACITY)); // Bulwark rolled and would have cut it
        assertFalse(probe.order.contains(Lane.MONITOR));
        assertEquals(20.0, defender.health(), EPS);
        probe.land(POLICY, shooter, defender, 40, fullShot(false)); // 2000 ms: the window has closed
        assertTrue(defender.health() < 20.0);
        assertTrue(probe.at(Lane.BULWARK) < probe.at(Lane.TENACITY)); // the cooldown was never spent
        final double firstLanded = 20.0 - defender.health();
        probe.land(POLICY, shooter, defender, 60, fullShot(false)); // Bulwark is now cooling down
        assertEquals(probe.at(Lane.TENACITY), probe.at(Lane.BULWARK), EPS);
        assertTrue(firstLanded > 0.0);
    }

    @Test
    void creeperArmorRemovesTheFoldedBlastAndHealsOnlyAtLevelThreeOnCooldown() {
        final var shooter = fighter(bow(0, Map.of("Explosive", 3)));
        final double blast = BowEffects.explosiveDamage(TUNING, 3);
        final Setup wearer = chest(PLAIN, Map.of("Creeper Armor", 3));
        assertEquals(100.0, BowDefense.creeperArmorTotalPp(TUNING, wearer), EPS);

        final var probe = new Probe();
        probe.ints(0, 0, 0, 0);
        final var defender = fighter(wearer);
        BowKit.health(defender, 10.0);
        probe.land(POLICY, shooter, defender, LAND, fullShot(false));
        assertEquals(probe.at(Lane.FINALIZER) + blast, probe.at(Lane.BLAST_FOLD), EPS);
        assertEquals(probe.at(Lane.FINALIZER), probe.at(Lane.CREEPER_ARMOR), EPS);
        final double hit = loss(wearer, ARROW);
        assertEquals(10.0 + 1.0 - hit, defender.health(), EPS);

        BowKit.health(defender, 10.0);
        probe.land(POLICY, shooter, defender, 24, fullShot(false)); // 1.0 s later: still cooling down
        assertEquals(10.0 - hit, defender.health(), EPS);
        BowKit.health(defender, 10.0);
        probe.land(POLICY, shooter, defender, 4 + 60, fullShot(false)); // 3.0 s later
        assertEquals(10.0 + 1.0 - hit, defender.health(), EPS);
    }

    @Test
    void creeperArmorBelowLevelThreeReducesWithoutHealing() {
        final var shooter = fighter(bow(0, Map.of("Explosive", 3)));
        final double blast = BowEffects.explosiveDamage(TUNING, 3);
        final Setup wearer = chest(PLAIN, Map.of("Creeper Armor", 2));
        final double pp = BowDefense.creeperArmorTotalPp(TUNING, wearer);
        assertTrue(pp > 0.0 && pp < 100.0);
        final var probe = new Probe();
        probe.ints(0);
        final var defender = fighter(wearer);
        BowKit.health(defender, 15.0);
        probe.land(POLICY, shooter, defender, LAND, fullShot(false));
        final double reduced = CreeperArmorSettings.reducedFinal(blast, pp);
        assertEquals(probe.at(Lane.FINALIZER) + reduced, probe.at(Lane.CREEPER_ARMOR), EPS);
        assertEquals(15.0 - loss(wearer, ARROW + reduced), defender.health(), EPS);
    }

    @Test
    void sharedSavesStillApplyToArrows() {
        final var shooter = fighter(PLAIN);

        final var undying = new Probe();
        undying.ints(0);
        final var survivor = fighter(chest(PLAIN, Map.of("Undying", 1)));
        BowKit.health(survivor, 5.0);
        undying.land(POLICY, shooter, survivor, LAND, fullShot(false));
        assertTrue(survivor.alive());

        final var lastStand = new Probe();
        lastStand.ints(0);
        final var standing = fighter(chest(PLAIN, Map.of("Last Stand", 1)));
        BowKit.health(standing, 8.0);
        lastStand.land(POLICY, shooter, standing, LAND, fullShot(false));
        assertTrue(standing.level(Status.RESISTANCE) > 0);
        assertTrue(standing.absorption() > 0.0 || standing.health() > 0.0);

        final var feign = new Probe();
        final var hidden = fighter(wear(PLAIN, Map.of("Feign Death", 4)));
        BowKit.health(hidden, 5.5); // the armored hit would leave under Feign's 25% threshold
        feign.land(POLICY, shooter, hidden, LAND, fullShot(false));
        assertEquals(5.5, hidden.health(), EPS);
        assertFalse(feign.order.contains(Lane.MONITOR));
    }

    @Test
    void meleeOnlySavesAreNeverConsultedByArrows() {
        // Block and Inversion are sword enchants: a bow holder cannot carry them and arrows never roll them.
        final var probe = new Probe();
        final var defender = fighter(PLAIN);
        probe.land(POLICY, fighter(PLAIN), defender, LAND, fullShot(false));
        assertEquals(0, probe.intDraws);
        assertEquals(20.0 - ARROW, defender.health(), EPS);
    }
}
