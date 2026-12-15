package dev.sypherxn.customenchantments.paper.enchantments;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Behavioral checks for the pure bow guard helpers. */
class BowGuardHelpersTest {

    @Test
    void pullRejectsZeroNaNAndInfiniteDirections() {
        final Vector same = new Vector(1, 2, 3);

        assertNull(BowEnchantments.pullVelocity(same, same.clone(), 1.0));
        assertNull(BowEnchantments.pullVelocity(new Vector(Double.NaN, 0, 0), new Vector(), 1.0));
        assertNull(BowEnchantments.pullVelocity(new Vector(Double.POSITIVE_INFINITY, 0, 0), new Vector(), 1.0));
        assertNull(BowEnchantments.pullVelocity(new Vector(1, 0, 0), new Vector(), Double.NaN));
    }

    @Test
    void pullPointsFromVictimToShooterAtTheConfiguredStrength() {
        final Vector velocity = BowEnchantments.pullVelocity(new Vector(10, 0, 0), new Vector(4, 0, 0), 2.0);

        assertNotNull(velocity);
        assertEquals(2.0, velocity.getX(), 1.0e-9);
        assertEquals(0.0, velocity.getY(), 1.0e-9);
    }

    @Test
    void pullDoesNotMutateItsInputs() {
        final Vector shooter = new Vector(5, 0, 0);
        BowEnchantments.pullVelocity(shooter, new Vector(), 1.0);

        assertEquals(5.0, shooter.getX());
    }

    @Test
    void eagleEyeDistanceMustBeFiniteAndNonNegative() {
        assertFalse(BowEnchantments.validEagleEyeDistance(Double.NaN));
        assertFalse(BowEnchantments.validEagleEyeDistance(Double.POSITIVE_INFINITY));
        assertFalse(BowEnchantments.validEagleEyeDistance(-1.0));
        assertTrue(BowEnchantments.validEagleEyeDistance(0.0));
        assertTrue(BowEnchantments.validEagleEyeDistance(12.5));
    }

    @Test
    void eagleEyeDistanceHelperRejectsNonFiniteLocations() {
        final Location origin = new Location(null, 0, 0, 0);

        assertNull(BowEnchantments.eagleEyeDistance(origin, new Location(null, Double.NaN, 0, 0)));
        assertNull(BowEnchantments.eagleEyeDistance(origin, new Location(null, Double.POSITIVE_INFINITY, 0, 0)));
        assertEquals(5.0, BowEnchantments.eagleEyeDistance(origin, new Location(null, 3, 4, 0)), 1.0e-9);
    }

    @Test
    void tetherChecksOwnershipBeforeAnyLiveRead() {
        final List<String> calls = new ArrayList<>();
        final Player shooter = proxy(Player.class, calls, "shooter", true);
        final LivingEntity victim = proxy(LivingEntity.class, calls, "victim", true);

        assertFalse(BowEnchantments.tetherTargetReady(shooter, victim, e -> false));
        assertTrue(calls.isEmpty(), "unowned entities must not be read: " + calls);

        final Predicate<Entity> victimUnowned = e -> e == shooter;
        assertFalse(BowEnchantments.tetherTargetReady(shooter, victim, victimUnowned));
        assertTrue(calls.isEmpty(), "unowned victim must not be read: " + calls);
    }

    @Test
    void tetherRequiresOnlineValidLiveTargets() {
        assertTrue(BowEnchantments.tetherTargetReady(
                proxy(Player.class, new ArrayList<>(), "s", true), proxy(LivingEntity.class, new ArrayList<>(), "v", true),
                e -> true));
        assertFalse(BowEnchantments.tetherTargetReady(
                proxy(Player.class, new ArrayList<>(), "s", false), proxy(LivingEntity.class, new ArrayList<>(), "v", true),
                e -> true));
        assertFalse(BowEnchantments.tetherTargetReady(
                proxy(Player.class, new ArrayList<>(), "s", true), proxy(LivingEntity.class, new ArrayList<>(), "v", false),
                e -> true));
    }

    @Test
    void stickyShotOnlyAcceptsUncancelledFinitePositiveDamage() {
        assertTrue(BowEnchantments.stickyShotHitAccepted(false, 1.0));
        assertFalse(BowEnchantments.stickyShotHitAccepted(true, 1.0));
        for (final double damage : new double[] {0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertFalse(BowEnchantments.stickyShotHitAccepted(false, damage));
        }
    }

    /** healthy=false makes the player offline and the victim invalid. */
    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final List<String> calls, final String name, final boolean healthy) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, method, args) -> {
            calls.add(name + "." + method.getName());
            return switch (method.getName()) {
                case "isOnline", "isValid" -> healthy;
                case "isDead" -> false;
                case "hashCode" -> System.identityHashCode(p);
                case "equals" -> p == args[0];
                case "toString" -> name;
                default -> throw new UnsupportedOperationException(method.getName());
            };
        });
    }
}
