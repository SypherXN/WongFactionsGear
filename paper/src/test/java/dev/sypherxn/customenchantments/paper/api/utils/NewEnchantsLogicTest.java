package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.enchantments.ArmorEnchantments;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure maths and ordering for the new bow, axe and chestplate enchants. No
 * server, no scheduler: every assertion is a function of the tuning records.
 */
class NewEnchantsLogicTest {

    private static final double EPS = 1.0e-9;
    private static final String ARMOR_PACKAGE = "src/main/java/dev/sypherxn/customenchantments/paper/enchantments/";

    @Test
    void overdrawRampsAfterFullDrawAndCaps() {
        final ForkEnchantSettings.Overdraw overdraw =
                new ForkEnchantSettings.Overdraw(1.0, 3.0, 10.0, 5.0, 40.0, 20.0);

        assertEquals(0.0, overdraw.rampFraction(1.0), EPS);
        assertEquals(1.0 / 3.0, overdraw.rampFraction(2.0), EPS);
        assertEquals(1.0, overdraw.rampFraction(4.0), EPS);

        assertEquals(1.10, overdraw.damageMultiplier(1, 4.0), EPS);
        assertEquals(1.20, overdraw.damageMultiplier(2, 4.0), EPS);
        assertEquals(1.40, overdraw.damageMultiplier(9, 4.0), EPS);
        assertEquals(1.20, overdraw.speedMultiplier(9, 4.0), EPS);

        // Quickdraw lowers the ramp start to the pull curve's inverse threshold time.
        final ForkEnchantSettings.Quickdraw quickdraw = new ForkEnchantSettings.Quickdraw(70.0, 10.0, 30.0);
        final double thresholdIII = overdraw.rampStartSeconds(quickdraw, 3, 0.50);
        final double thresholdI = overdraw.rampStartSeconds(quickdraw, 1, 0.70);
        assertEquals(0.581138830084, thresholdIII, 1e-9);
        assertEquals(0.7606816861659007, thresholdI, 1e-9);
        assertTrue(thresholdIII < thresholdI && thresholdI < 1.0);
        assertEquals(thresholdIII, overdraw.rampStartSeconds(quickdraw, 3, 1.0), EPS); // full draw keeps early start
        assertEquals(1.0, overdraw.rampStartSeconds(quickdraw, 3, 0.49), EPS); // below threshold unchanged
        assertEquals(0.0, overdraw.rampFraction(thresholdIII, thresholdIII), EPS);
        assertEquals(0.0, overdraw.rampFraction(thresholdIII - 0.1, thresholdIII), EPS);
        assertTrue(overdraw.rampFraction(1.0, thresholdIII) > 0.0);
        assertTrue(overdraw.damageMultiplier(2, 1.0, thresholdIII) > overdraw.damageMultiplier(2, 1.0));
    }

    @Test
    void quickdrawThresholdDropsPerLevelAndFiresOnlyPartialDraws() {
        final ForkEnchantSettings.Quickdraw quickdraw = new ForkEnchantSettings.Quickdraw(70.0, 10.0, 30.0);

        assertEquals(0.70, quickdraw.threshold(1), EPS);
        assertEquals(0.60, quickdraw.threshold(2), EPS);
        assertEquals(0.50, quickdraw.threshold(3), EPS);
        assertEquals(0.30, quickdraw.threshold(9), EPS);

        assertTrue(quickdraw.activates(1, 0.70f));
        assertTrue(quickdraw.activates(3, 0.50f));
        assertFalse(quickdraw.activates(1, 0.699f));
        assertFalse(quickdraw.activates(1, 1.0f));
        assertTrue(quickdraw.reaches(1, 1.0f));
        assertTrue(quickdraw.reaches(3, 0.50f));
        assertFalse(quickdraw.reaches(3, 0.49f));
        assertEquals(Math.sqrt(1.0 + 3.0 * 0.5) - 1.0, ForkEnchantSettings.drawTimeFraction(0.5), EPS);
        assertEquals(0.581138830084, quickdraw.thresholdSeconds(3, 1.0), 1e-9);
        assertEquals(0.7606816861659007, quickdraw.thresholdSeconds(1, 1.0), 1e-9);
        assertTrue(quickdraw.thresholdSeconds(3, 1.0) < 1.0);
        assertEquals(1.0 / 0.6f, quickdraw.velocityMultiplier(0.6f), EPS);
    }

    @Test
    void tetherDurationGrowsWithLevel() {
        final ForkEnchantSettings.Tether tether = new ForkEnchantSettings.Tether(40, 20, 1, true);

        assertEquals(40, tether.durationTicks(1));
        assertEquals(60, tether.durationTicks(2));
        assertEquals(80, tether.durationTicks(3));
    }

    @Test
    void trapDefaultsToOneSecondAtIAndTwoSecondsAtII() {
        final ForkEnchantSettings.Trap trap = ForkEnchantSettings.DEFAULTS.trap();

        assertEquals(20, trap.durationTicks(1));
        assertEquals(40, trap.durationTicks(2));
        assertEquals(1, trap.durationTicks(0), "no level never makes a zero-tick lock");
    }

    @Test
    void bulwarkAbsorbsAndHonoursItsCooldown() {
        final ForkEnchantSettings.Bulwark bulwark = new ForkEnchantSettings.Bulwark(30.0, 10.0, 75.0, 9);

        assertEquals(0.30, bulwark.absorb(1), EPS);
        assertEquals(0.40, bulwark.absorb(2), EPS);
        assertEquals(0.50, bulwark.absorb(3), EPS);
        assertEquals(0.75, bulwark.absorb(10), EPS);

        assertTrue(ChestplateDamageLogic.ready(null, 1_000L, 9_000L));
        assertFalse(ChestplateDamageLogic.ready(1_000L, 9_999L, 9_000L));
        assertTrue(ChestplateDamageLogic.ready(1_000L, 10_000L, 9_000L));
    }

    @Test
    void tenacityAppliesTheFullLevelReductionStrictlyBelowHalfHealth() {
        final ForkEnchantSettings.Tenacity tenacity = ForkEnchantSettings.DEFAULTS.tenacity();

        assertEquals(0.0, tenacity.reduction(1, 20.0, 20.0), EPS);
        assertEquals(0.0, tenacity.reduction(3, 20.0, 40.0), EPS);
        assertEquals(0.10, tenacity.reduction(1, Math.nextDown(20.0), 40.0), EPS);
        assertEquals(0.10, tenacity.reduction(1, 6.0, 20.0), EPS);
        assertEquals(0.20, tenacity.reduction(2, 9.0, 20.0), EPS);
        assertEquals(0.30, tenacity.reduction(3, 0.0, 20.0), EPS);
        assertEquals(0.35, tenacity.reduction(9, 0.0, 20.0), EPS);
    }

    @Test
    void undyingSavesOnlyLethalHitsAndLeavesTheConfiguredHealth() {
        final ForkEnchantSettings.Undying undying = ForkEnchantSettings.DEFAULTS.undying();

        assertFalse(undying.saves(20.0, 19.9));
        assertTrue(undying.saves(10.0, 10.0));
        assertEquals(9.0, undying.damageAfterSave(10.0), EPS);
        assertEquals(0.0, undying.damageAfterSave(1.0), EPS);
        assertEquals(0.0, undying.damageAfterSave(0.5), EPS);
        assertEquals(30_000L, undying.cooldownMillis());
        assertFalse(ChestplateDamageLogic.ready(1_000L, 30_999L, undying.cooldownMillis()));
        assertTrue(ChestplateDamageLogic.ready(1_000L, 31_000L, undying.cooldownMillis()));
    }

    @Test
    void chestplateChainRunsTenacityThenBulwarkThenLastStandThenUndying() {
        final ForkEnchantSettings.Tenacity tenacity = ForkEnchantSettings.DEFAULTS.tenacity();
        final ForkEnchantSettings.Bulwark bulwark = new ForkEnchantSettings.Bulwark(30.0, 10.0, 75.0, 9);
        final ForkEnchantSettings.LastStand lastStand = new ForkEnchantSettings.LastStand(20.0, 75, 5, 1, 4, 0);
        final ForkEnchantSettings.Undying undying = ForkEnchantSettings.DEFAULTS.undying();

        // Tenacity (below 50%) and Bulwark turn a lethal 12 into 7.56, which
        // is no longer lethal, so Undying must not fire.
        final ChestplateDamageLogic.Outcome notLethal = ChestplateDamageLogic.resolve(
                9.0, 20.0, 12.0, 1, 1, 1, 1,
                true, true, true, tenacity, bulwark, lastStand, undying);

        assertTrue(notLethal.bulwark());
        assertTrue(notLethal.lastStand());
        assertFalse(notLethal.undying());
        assertFalse(notLethal.consumesTotem(9.0));
        assertEquals(7.56, notLethal.damage(), 1.0e-6);

        // At 4 HP the same hit stays lethal, so Undying saves and leaves 1 HP.
        final ChestplateDamageLogic.Outcome saved = ChestplateDamageLogic.resolve(
                4.0, 20.0, 12.0, 1, 1, 1, 1,
                true, true, true, tenacity, bulwark, lastStand, undying);

        assertTrue(saved.undying());
        assertEquals(3.0, saved.damage(), EPS);
        assertFalse(saved.consumesTotem(4.0));

        // With Undying on cooldown the hit is still lethal, so the vanilla totem
        // is the next save and would be consumed.
        final ChestplateDamageLogic.Outcome onCooldown = ChestplateDamageLogic.resolve(
                4.0, 20.0, 12.0, 1, 1, 1, 1,
                true, true, false, tenacity, bulwark, lastStand, undying);

        assertFalse(onCooldown.undying());
        assertTrue(onCooldown.consumesTotem(4.0));
    }

    @Test
    void finalDamageTargetFindsABaseUnderAnArmorLikeCurve() {
        // Simulates armor plus absorption: half the base, then two points eaten.
        final DoubleUnaryOperator armor = damage -> Math.max(0.0, damage * 0.5 - 2.0);

        final double base = DamageModifiers.baseForFinal(20.0, 4.0, armor);

        assertEquals(4.0, armor.applyAsDouble(base), 1.0e-6);
        assertTrue(armor.applyAsDouble(base) <= 4.0 + 1.0e-9);
        assertEquals(0.0, DamageModifiers.baseForFinal(20.0, 0.0, armor), EPS);
        assertEquals(20.0, DamageModifiers.baseForFinal(20.0, 100.0, armor), EPS);
    }

    @Test
    void stripperLimitRespectsTheHardCapAndConnectedWalkStopsAtTheLimit() {
        assertEquals(0, StripperLogic.limit(4, 2, 16, 0));
        assertEquals(4, StripperLogic.limit(4, 2, 16, 1));
        assertEquals(6, StripperLogic.limit(4, 2, 16, 2));
        assertEquals(8, StripperLogic.limit(4, 2, 16, 3));
        assertEquals(16, StripperLogic.limit(4, 2, 16, 20));

        final StripperLogic.Pos start = new StripperLogic.Pos(0, 0, 0);
        final Set<StripperLogic.Pos> column = Set.of(
                start,
                new StripperLogic.Pos(0, 1, 0),
                new StripperLogic.Pos(0, 2, 0),
                new StripperLogic.Pos(0, 3, 0),
                new StripperLogic.Pos(0, 4, 0),
                new StripperLogic.Pos(0, 5, 0));

        final List<StripperLogic.Pos> found = StripperLogic.connected(start, 5, column::contains);

        assertEquals(5, found.size());
        assertTrue(found.contains(start));
        assertFalse(found.contains(new StripperLogic.Pos(0, 5, 0)));

        // A diagonal log is not connected through a face.
        final Set<StripperLogic.Pos> diagonal = Set.of(start, new StripperLogic.Pos(1, 1, 0));

        assertEquals(1, StripperLogic.connected(start, 8, diagonal::contains).size());
    }

    @Test
    void wiringPinsTheOrderAndThePaperEventGuards() throws IOException, NoSuchMethodException {
        final String plugin = read("src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java");
        final int feign = plugin.indexOf("feignDeath.clearDamage");
        final int bulwark = plugin.indexOf("onBulwarkResolved(hit)");
        final int undying = plugin.indexOf("onUndying(hit)");
        final int tether = plugin.indexOf("onTetherResolved(hit)");
        final int lifesteal = plugin.indexOf("onArrowLifestealResolved(hit)");

        assertTrue(feign >= 0 && bulwark > feign, "Bulwark commits after Feign Death's cancel");
        assertTrue(undying > bulwark, "Undying runs after the deferred Bulwark commit");
        assertTrue(tether > undying, "Tether runs after Undying");
        assertTrue(lifesteal > tether, "lifesteal resolves after Tether");

        final String armor = read(ARMOR_PACKAGE + "ArmorEnchantments.java");
        for (final var entry : Map.of("onTenacity", EventPriority.LOW, "onBulwark", EventPriority.NORMAL,
                "onLastStand", EventPriority.HIGHEST).entrySet()) {
            final EventHandler handler = armorHandler(entry.getKey());
            assertNotNull(handler, entry.getKey());
            assertEquals(entry.getValue(), handler.priority(), entry.getKey());
            assertTrue(handler.ignoreCancelled(), entry.getKey());
            final int start = armor.indexOf("public void " + entry.getKey() + "(EntityDamageEvent event) {");
            assertTrue(start >= 0, entry.getKey());
            final int end = armor.indexOf("\n    }", start);
            assertTrue(end > start, entry.getKey());
            assertTrue(armor.substring(start, end).contains("this.chestplateDefense." + entry.getKey() + "(event);"),
                    entry.getKey());
        }
        final String registration = "this.pluginManager.registerEvent(EntityDamageEvent.class, this.armorEnchantments, "
                + "EventPriority.MONITOR, (listener, event) -> { ";
        final String callback = "if (event instanceof EntityDamageEvent hit) this.armorEnchantments.";
        final String normalizedPlugin = plugin.replaceAll("\\s+", " ");
        assertTrue(normalizedPlugin.contains(registration + callback + "onBulwarkResolved(hit); }, this, false);"),
                "Bulwark must receive cancelled hits to clear pending claims");
        assertTrue(normalizedPlugin.contains(registration + callback + "onUndying(hit); }, this, true);"),
                "Undying must ignore cancelled hits at MONITOR");
        for (final String name : List.of("onBulwarkResolved", "onUndying")) {
            assertTrue(armor.contains("this.chestplateDefense." + name + "(event);"), name);
            assertNull(armorHandler(name), name + " must only be registered at the ordered MONITOR point");
        }
        assertTrue(armor.contains("removeWade(player)"));

        final String bow = read("src/main/java/dev/sypherxn/customenchantments/paper/enchantments/BowEnchantments.java");
        assertTrue(bow.contains("new DrawKey(player.getUniqueId(), hand)"));
        assertTrue(bow.contains("originalForce >= 0.999f"));
        assertTrue(bow.contains("rampStartSeconds("));
        assertTrue(bow.contains("setPersistent(false)"));

        final String axe = read("src/main/java/dev/sypherxn/customenchantments/paper/enchantments/AxeEnchantments.java");
        assertTrue(axe.contains("EntityChangeBlockEvent"));
        assertTrue(axe.contains("instanceof Orientable source"));
        assertTrue(axe.contains("useItemInHand() == Event.Result.DENY"));
    }

    private static EventHandler armorHandler(final String name) throws NoSuchMethodException {
        return ArmorEnchantments.class.getMethod(name, EntityDamageEvent.class).getAnnotation(EventHandler.class);
    }

    @Test
    void chestplateLaneKeepsCommitAndCleanupInTheirOriginalPhases() throws IOException {
        final String armor = read(ARMOR_PACKAGE + "ArmorEnchantments.java");
        final String defense = read(ARMOR_PACKAGE + "ArmorChestplateDefense.java");

        assertInOrder(armor, "this.bloodLustCooldowns.clear()", "this.chestplateDefense.clear()", "this.wornRuns.removeWade(player)");
        assertInOrder(armor, "this.chestplateDefense.clearCooldowns(id)", "this.wornRuns.resetDamageCheck(id)",
                "this.chestplateDefense.clearPendingBulwark(id)", "stopRocketEscapeHeal(id)");
        assertInOrder(defense, "this.pendingBulwark.remove(event)", "this.pendingBulwarkIds.remove(claim.wearer())",
                "if (event.isCancelled() || !(event.getFinalDamage() > 0.0)) return;",
                "this.bulwarkCooldowns.put(claim.wearer(), claim.now())");
        assertInOrder(defense, "HitAccumulator.flush(event)", "new PotionEffect(PotionEffectType.ABSORPTION",
                "new PotionEffect(PotionEffectType.RESISTANCE");
        assertInOrder(defense, "targetFinalDamage(event, after)", "if (after <= 0.0 && health < settings.leaveHealthHp())",
                "wearer.setHealth(Math.min(settings.leaveHealthHp(), cap))", "this.undyingCooldowns.put(id, now)");
    }

    private static void assertInOrder(final String source, final String... steps) {
        int previous = -1;
        for (final String step : steps) {
            final int next = source.indexOf(step, previous + 1);
            assertTrue(next > previous, step);
            previous = next;
        }
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative));
    }
}
