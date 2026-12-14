package dev.sypherxn.customenchantments.paper.api.utils;

import com.google.common.base.Function;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The one-calculation contract: lanes fold in execution order, a flat bonus is
 * still scaled by later multipliers, GearSets stays a final multiplicative
 * factor, the event is written and rounded exactly once, and a mid-hit read is
 * exact even when Paper's armor/resistance deltas depend on the base.
 */
class HitAccumulatorTest {

    private static EntityDamageEvent plain(final double damage) {
        return new EntityDamageEvent(null, DamageCause.CUSTOM, null, damage);
    }

    /**
     * A real Paper event whose ARMOR (20%) and RESISTANCE (10%) deltas are
     * base-dependent, exactly as the server builds them. At base 10 the final is
     * 7.2; at base 20 it must be 14.4, not 20 + (7.2 - 10).
     */
    private static EntityDamageEvent scaled(final double base) {
        final Map<DamageModifier, Double> modifiers = new EnumMap<>(DamageModifier.class);
        final Map<DamageModifier, Function<Double, Double>> functions = new EnumMap<>(DamageModifier.class);

        modifiers.put(DamageModifier.BASE, base);
        functions.put(DamageModifier.BASE, function(0.0));

        modifiers.put(DamageModifier.ARMOR, -0.2 * base);
        functions.put(DamageModifier.ARMOR, function(-0.2));

        modifiers.put(DamageModifier.RESISTANCE, -0.08 * base);
        functions.put(DamageModifier.RESISTANCE, function(-0.1));

        return new EntityDamageEvent(null, DamageCause.CUSTOM, null, modifiers, functions);
    }

    private static Function<Double, Double> function(final double factor) {
        return new Function<Double, Double>() {
            @Override
            public Double apply(final Double input) {
                return factor * input;
            }
        };
    }

    @Test
    void lanesFoldInTheOrderTheyRun() {
        final var event = plain(10.0);

        HitAccumulator.multiply(event, 2.0);   // 20
        HitAccumulator.addFlat(event, 5.0);    // 25
        HitAccumulator.addBonus(event, 3.0);   // 28
        HitAccumulator.multiply(event, 1.5);   // 42

        assertEquals(42.0, HitAccumulator.current(event), 1e-9);

        HitAccumulator.finish(event);
        assertEquals(42.0, event.getDamage(), 1e-9);
    }

    @Test
    void doubleStrikeUsesPostDeathbringerPreRageBase() {
        final var event = plain(23.5);
        HitAccumulator.addBonus(event, 23.5 * 0.5);
        assertEquals(35.25, HitAccumulator.current(event), 1e-9);
        assertEquals(35.25, HitAccumulator.doubleStrikeBase(event), 1e-9);

        HitAccumulator.captureDoubleStrikeBase(event);
        HitAccumulator.multiply(event, 4.0);
        assertEquals(141.0, HitAccumulator.current(event), 1e-9);
        HitAccumulator.captureDoubleStrikeBase(event); // A later capture cannot overwrite the first.
        final double strike = HitAccumulator.doubleStrikeBase(event);
        assertEquals(35.25, strike, 1e-9);
        HitAccumulator.finish(event);
        event.setDamage(event.getDamage() + strike); // MONITOR fold
        assertEquals(176.25, event.getDamage(), 1e-9);
        assertEquals(176.25, HitAccumulator.doubleStrikeBase(event), 1e-9);
    }

    @Test
    void doubleStrikeFallsBackToCurrentBaseWithoutRage() {
        final var event = plain(23.5);
        assertEquals(23.5, HitAccumulator.doubleStrikeBase(event), 1e-9);
        HitAccumulator.addBonus(event, 23.5 * 0.5);
        assertEquals(35.25, HitAccumulator.doubleStrikeBase(event), 1e-9);
        HitAccumulator.finish(event);
    }

    @Test
    void flatBonusIsScaledByAFollowingMultiplier() {
        final var event = plain(10.0);

        HitAccumulator.addFlat(event, 10.0);   // 20
        HitAccumulator.multiply(event, 2.0);   // 40, not base*product + flat

        assertEquals(40.0, HitAccumulator.current(event), 1e-9);

        HitAccumulator.finish(event);
        assertEquals(40.0, event.getDamage(), 1e-9);
    }

    @Test
    void gearSetDealtAndTakenStayMultiplicativeAndLast() {
        final var event = plain(100.0);

        HitAccumulator.addBonus(event, 25.0);  // CE flat bonus -> 125
        HitAccumulator.multiply(event, 1.10);  // set damage-dealt +10%
        HitAccumulator.multiply(event, 0.90);  // set damage-taken -10%

        assertEquals(123.75, HitAccumulator.current(event), 1e-9);

        HitAccumulator.finish(event);
        assertEquals(123.75, event.getDamage(), 1e-9);
    }

    @Test
    void finishRoundsOnlyOnce() {
        final var event = plain(10.0);

        HitAccumulator.multiply(event, 1.0 / 3.0);

        HitAccumulator.finish(event);
        assertEquals(3.33, event.getDamage(), 1e-9);
    }

    @Test
    void finalDamageProbesBaseDependentModifiersAndRestoresTheEvent() {
        final var event = scaled(10.0);

        assertEquals(7.2, event.getFinalDamage(), 1e-9);

        HitAccumulator.multiply(event, 2.0);   // total 20

        assertEquals(20.0, HitAccumulator.current(event), 1e-9);
        assertEquals(14.4, HitAccumulator.finalDamage(event), 1e-9,
                "armor/resistance are recomputed for 20, not reused from the base-10 deltas");

        // The probe must leave the event exactly as it found it.
        assertEquals(10.0, event.getDamage(), 1e-9);
        assertEquals(7.2, event.getFinalDamage(), 1e-9);

        HitAccumulator.finish(event);
        assertEquals(20.0, event.getDamage(), 1e-9);
        assertEquals(14.4, event.getFinalDamage(), 1e-9);
    }

    @Test
    void flushCommitsThenTheFinalizerWritesOnlyTheLaterDelta() {
        final var event = scaled(10.0);

        HitAccumulator.multiply(event, 2.0);   // total 20
        HitAccumulator.flush(event);

        assertEquals(20.0, event.getDamage(), 1e-9);
        assertEquals(14.4, event.getFinalDamage(), 1e-9);
        assertEquals(20.0, HitAccumulator.current(event), 1e-9);

        HitAccumulator.addFlat(event, 5.0);    // 25, after the flush
        HitAccumulator.finish(event);

        assertEquals(25.0, event.getDamage(), 1e-9);
        assertEquals(18.0, event.getFinalDamage(), 1e-9, "25 after 20% armor and 10% resistance");
    }

    @Test
    void flushWithNothingToCommitIsANoOp() {
        final var event = plain(10.0);

        HitAccumulator.multiply(event, 1.0);   // entry exists, total still 10
        HitAccumulator.flush(event);

        assertEquals(10.0, event.getDamage(), 1e-9);
    }

    @Test
    void venomSpendCarriesIntoTheHighestBudget() throws Exception {
        final Field field = TuningConfig.class.getDeclaredField("damageModifiers");
        field.setAccessible(true);
        final Object previous = field.get(null);
        field.set(null, new DamageModifierSettings(80.0, 5.0, 1.85, 2.0, 1.85, 1.5, 25.0, 1.0));

        try {
            final var event = plain(10.0);

            // Venom at LOWEST spends 3 of the 5 HP shared cap.
            assertEquals(3.0, DamageModifiers.applyOutgoingBonus(event, 10.0, 3.0), 1e-9);
            assertEquals(13.0, event.getDamage(), 1e-9);

            // The HIGHEST accumulator adopts that baseline/spend: only 2 HP is left,
            // not a fresh 5 HP on top of the burst.
            assertEquals(2.0, HitAccumulator.addBonus(event, 5.0), 1e-9);

            HitAccumulator.finish(event);
            assertEquals(15.0, event.getDamage(), 1e-9);
        } finally {
            field.set(null, previous);
        }
    }

    @Test
    void clampNonNegativeTurnsANegativeRunningHitIntoZero() {
        final var event = plain(10.0);

        HitAccumulator.multiply(event, -1.0);  // -10

        HitAccumulator.clampNonNegative(event);
        assertEquals(0.0, HitAccumulator.current(event), 1e-9);

        HitAccumulator.finish(event);
        assertEquals(0.0, event.getDamage(), 1e-9);
    }

    @Test
    void finishLeavesNoEntryForALaterRead() {
        final var event = plain(10.0);

        HitAccumulator.multiply(event, 2.0);
        HitAccumulator.finish(event);

        assertEquals(20.0, event.getDamage(), 1e-9);

        // A later read (Feign's MONITOR retry, for one) must not recreate an entry
        // or fall back to a stale total.
        assertEquals(20.0, HitAccumulator.current(event), 1e-9);
        assertEquals(event.getFinalDamage(), HitAccumulator.finalDamage(event), 1e-9);

        HitAccumulator.finish(event);
        assertEquals(20.0, event.getDamage(), 1e-9);
    }

    @Test
    void untouchedHitIsLeftAlone() {
        final var event = plain(10.0);

        HitAccumulator.finish(event);
        assertEquals(10.0, event.getDamage(), 1e-9);
    }

    @Test
    void cancelledHitIsNotWritten() {
        final var event = plain(10.0);

        HitAccumulator.multiply(event, 2.0);
        event.setCancelled(true);

        HitAccumulator.finish(event);
        assertEquals(10.0, event.getDamage(), 1e-9);
    }
}
