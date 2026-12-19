package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Source guard: the simulator's melee lane order is the plugin's HIGHEST order. Reordering a call in
 * MeleeResolver (or the plugin's listener registration) fails here before it silently changes results.
 */
class CombatOrderGuardTest {

    private static Path source(final String relative) {
        final Path local = Path.of("src").resolve(relative);
        return Files.isRegularFile(local) ? local : Path.of("paper", "src").resolve(relative);
    }

    private static String read(final String relative) throws IOException {
        return Files.readString(source(relative));
    }

    /** Asserts each token appears after the previous one, searching from the previous hit. */
    private static void assertInOrder(final String text, final String label, final String... tokens) {
        int from = 0;
        String previous = "(start)";
        for (final String token : tokens) {
            final int at = text.indexOf(token, from);
            assertTrue(at >= 0, label + ": '" + token + "' must follow '" + previous + "'");
            from = at + token.length();
            previous = token;
        }
    }

    @Test
    void highestFoldsSharedModifiersAndRageThenSwordFeignArmorAxeGearSetsAndTheFinalizer() throws IOException {
        final String text = read("sim/java/dev/sypherxn/customenchantments/sim/combat/MeleeResolver.java");
        final String highest = text.substring(text.indexOf("private Fold highest("), text.indexOf("private static boolean melee("));
        assertInOrder(highest, "MeleeResolver.highest",
                "attempt.negate(",          // Block / Inversion gates
                "lanes.incoming()",         // shared incoming reduction lane
                "lanes.deathbringer()",     // shared outgoing lane
                "captureDoubleStrikeBase()",
                "rage.compute(",            // shared Rage
                "lanes.sword(effects)",     // SwordEnchantments
                "Lane.FEIGN_DEATH",         // Feign hook (checkpoint trace + cancel hook)
                "hooks.cancel(hit, Lane.FEIGN_DEATH",
                "attempt.feign(",
                "lanes.armor(attempt, effects)", // ArmorEnchantments
                "attempt.lastStand(",
                "lanes.axe()",              // AxeEnchantments
                "lanes.gearSet()",          // GearSets
                "Lane.FINALIZER");          // DamageFinalizerListener
    }

    @Test
    void resolveRunsServerTenacityStrengthBulwarkBeforeTheHighestFoldAndMonitorAfterIt() throws IOException {
        final String text = read("sim/java/dev/sypherxn/customenchantments/sim/combat/MeleeResolver.java");
        final String resolve = text.substring(text.indexOf("public void resolve("), text.indexOf("record Fold("));
        assertInOrder(resolve, "MeleeResolver.resolve",
                "CombatMath.serverMelee(", "CombatMath.tenacityBase(", "StrengthDamage.strengthDamage(",
                "attempt.bulwark(", "highest(hit, afterBulwark, attempt, secondHit)", "hooks.monitor(",
                "effects.bleed(", "attempt.monitor(", "stateEffects.claimDoubleStrike(",
                "effects.fireAspect(");
    }

    @Test
    void theLaneEnumKeepsTheSameOrder() {
        final List<Lane> order = MeleeResolver.ORDER;
        assertEquals(List.of(Lane.SERVER, Lane.TENACITY, Lane.STRENGTH, Lane.BULWARK, Lane.PRE_HIGHEST, Lane.INCOMING,
                Lane.DEATHBRINGER, Lane.DOUBLE_STRIKE_BASE, Lane.RAGE, Lane.FAST_TURN, Lane.SWORD_MULTIPLIER,
                Lane.EXECUTE, Lane.THUNDERING_BLOW, Lane.FEIGN_DEATH, Lane.ARMOR, Lane.LAST_STAND, Lane.REKT,
                Lane.AXE_MULTIPLIER, Lane.AXE_MATCHUP, Lane.DEVOUR, Lane.GEAR_SET, Lane.FINALIZER, Lane.MONITOR),
                order);
        assertTrue(order.indexOf(Lane.DEATHBRINGER) < order.indexOf(Lane.RAGE));
        assertTrue(order.indexOf(Lane.RAGE) < order.indexOf(Lane.FAST_TURN));
        assertTrue(order.indexOf(Lane.THUNDERING_BLOW) < order.indexOf(Lane.FEIGN_DEATH));
        assertTrue(order.indexOf(Lane.FEIGN_DEATH) < order.indexOf(Lane.ARMOR));
        assertTrue(order.indexOf(Lane.ARMOR) < order.indexOf(Lane.REKT));
        assertTrue(order.indexOf(Lane.DEVOUR) < order.indexOf(Lane.GEAR_SET));
        assertTrue(order.indexOf(Lane.GEAR_SET) < order.indexOf(Lane.FINALIZER));
    }

    @Test
    void theBowLaneOrderKeepsFeignBeforeDeflectAndTheSharedFoldFirst() {
        final List<BowResolver.Lane> order = BowResolver.ORDER;
        assertTrue(order.indexOf(BowResolver.Lane.HEAVY) < order.indexOf(BowResolver.Lane.SHARED_OUTGOING));
        assertTrue(order.indexOf(BowResolver.Lane.SHARED_OUTGOING) < order.indexOf(BowResolver.Lane.GEAR_SET));
        assertTrue(order.indexOf(BowResolver.Lane.GEAR_SET) < order.indexOf(BowResolver.Lane.FINALIZER));
        assertTrue(order.indexOf(BowResolver.Lane.FINALIZER) < order.indexOf(BowResolver.Lane.FEIGN_DEATH));
        assertTrue(order.indexOf(BowResolver.Lane.FEIGN_DEATH) < order.indexOf(BowResolver.Lane.ARROW_DEFLECT));
        assertTrue(order.indexOf(BowResolver.Lane.ARROW_DEFLECT) < order.indexOf(BowResolver.Lane.MONITOR));
    }

    @Test
    void thePluginStillRegistersItsDamageListenersInTheSimulatedOrder() throws IOException {
        final String plugin = read("main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java");
        assertInOrder(plugin, "CustomEnchantments.registerEvents",
                "new DamageModifierListener()", "new RageEnchantments()", "new SwordEnchantments()",
                "new FeignDeathListener(", "new ArmorEnchantments()", "new AxeEnchantments()",
                "new BowEnchantments()", "new DefensiveArmorListener()", "new GearSetsModule(",
                "new DamageFinalizerListener()");
    }
}
