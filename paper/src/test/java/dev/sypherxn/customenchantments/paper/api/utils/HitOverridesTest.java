package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitOverridesTest {

    private static EntityDamageEvent hit() {
        return new EntityDamageEvent(null, DamageCause.CUSTOM, null, 10.0);
    }

    @Test
    void suppressionOnlyMatchesTheVictimAndNormalizesNames() {
        final EntityDamageEvent event = hit();
        final UUID victim = UUID.randomUUID();
        final UUID attacker = UUID.randomUUID();

        HitOverrides.begin(event, victim, Set.of("ice_aspect"), 0.0);
        try {
            assertTrue(HitOverrides.isSuppressed(victim, "ICE_ASPECT"));
            assertTrue(HitOverrides.isSuppressed(victim, "Ice Aspect"));
            assertTrue(HitOverrides.isSuppressed(victim, " ice__  Aspect "));
            assertFalse(HitOverrides.isSuppressed(attacker, "Ice Aspect"));
            assertFalse(HitOverrides.isSuppressed(victim, "Ice"));
        } finally {
            HitOverrides.finish(event);
        }
    }

    @Test
    void nestedOverridesShadowTheOuterVictimAndPopByEventIdentity() {
        final EntityDamageEvent outer = hit();
        final EntityDamageEvent reflected = hit();
        final UUID victim = UUID.randomUUID();
        final UUID attacker = UUID.randomUUID();

        HitOverrides.begin(outer, victim, Set.of("tenacity"), 30.0);
        HitOverrides.isolateNested(reflected);
        HitOverrides.begin(reflected, attacker, Set.of("bulwark"), 65.0);
        try {
            assertEquals(30.0, HitOverrides.ignoreReduction(outer));
            assertEquals(65.0, HitOverrides.ignoreReduction(reflected));
            assertEquals(0.0, HitOverrides.ignoreReduction(hit()));
            assertFalse(HitOverrides.isSuppressed(victim, "tenacity"));
            assertFalse(HitOverrides.isSuppressed(attacker, "tenacity"));
            assertTrue(HitOverrides.isSuppressed(attacker, "bulwark"));

            HitOverrides.finish(reflected);
            HitOverrides.finish(reflected); // A second cleanup must not touch the outer hit.
            assertEquals(0.0, HitOverrides.ignoreReduction(reflected));
            assertTrue(HitOverrides.isSuppressed(victim, "tenacity"));
            assertFalse(HitOverrides.isSuppressed(attacker, "bulwark"));
        } finally {
            HitOverrides.finish(reflected);
            HitOverrides.finish(outer);
        }
    }

    @Test
    void unconfiguredChildDoesNotInheritEvenForTheSameVictim() {
        final EntityDamageEvent outer = hit();
        final EntityDamageEvent child = hit();
        final UUID victim = UUID.randomUUID();

        HitOverrides.begin(outer, victim, Set.of("undying"), 50.0);
        try {
            HitOverrides.isolateNested(child);
            assertFalse(HitOverrides.isSuppressed(victim, "undying"));
            assertEquals(0.0, HitOverrides.ignoreReduction(child));

            HitOverrides.finish(child);
            assertTrue(HitOverrides.isSuppressed(victim, "undying"));
        } finally {
            HitOverrides.finish(child);
            HitOverrides.finish(outer);
        }
    }

    @Test
    void cancelledHitStillClearsItsOverrides() {
        final EntityDamageEvent event = hit();
        final UUID victim = UUID.randomUUID();

        HitOverrides.begin(event, victim, Set.of("bulwark"), 25.0);
        event.setCancelled(true);
        HitOverrides.finish(event);

        assertTrue(event.isCancelled());
        assertEquals(10.0, event.getDamage());
        assertEquals(0.0, HitOverrides.ignoreReduction(event));
        assertFalse(HitOverrides.isSuppressed(victim, "bulwark"));
    }

    @Test
    void ignoreReductionIsClampedAndDefaultsToZero() {
        final EntityDamageEvent event = hit();
        final UUID victim = UUID.randomUUID();

        HitOverrides.isolateNested(event);
        try {
            assertEquals(0.0, HitOverrides.ignoreReduction(event));
            HitOverrides.begin(event, victim, Set.of(), -15.0);
            assertEquals(0.0, HitOverrides.ignoreReduction(event));
            HitOverrides.begin(event, victim, Set.of(), 125.0);
            assertEquals(100.0, HitOverrides.ignoreReduction(event));
            HitOverrides.begin(event, victim, Set.of(), Double.NaN);
            assertEquals(0.0, HitOverrides.ignoreReduction(event));
            assertFalse(HitOverrides.isSuppressed(victim, "tenacity"));
        } finally {
            HitOverrides.finish(event);
        }
    }
}
