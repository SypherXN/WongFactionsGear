package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.managers.BowEnchantmentManager;
import dev.sypherxn.customenchantments.paper.api.utils.ExplosionHelper.Blast;
import dev.sypherxn.customenchantments.paper.api.utils.PacifySettings.PacifyState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class BowEnchantLogicTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";
    private static final String RESOURCES = "src/main/resources/";
    private static final double EPS = 1.0e-9;

    @Test
    void unfocusReductionAndDurationAtEveryLevel() {
        for (int level = 1; level <= 5; level++) {
            final var effect = UnfocusSettings.DEFAULTS.refresh(null, level, 100L);
            assertEquals(10.0 * level, effect.reductionPp(), EPS);
            assertEquals(100L + 2_000L * level, effect.expiryMillis());
            assertEquals(1.0 - 0.1 * level, effect.multiplier(), EPS);
        }
    }

    @Test
    void unfocusWeakerHitMayExtendButCannotShortenOrWeaken() {
        final var settings = UnfocusSettings.DEFAULTS;
        final var strong = settings.refresh(null, 5, 0L);

        assertEquals(strong, settings.refresh(strong, 1, 1_000L));
        final var refreshed = settings.refresh(strong, 1, 9_000L);
        assertEquals(50.0, refreshed.reductionPp(), EPS);
        assertEquals(11_000L, refreshed.expiryMillis());
    }

    @Test
    void unfocusStrongerHitReplacesNeverAddsAndExpiredEffectDoesNotCarry() {
        final var settings = UnfocusSettings.DEFAULTS;
        final var weak = settings.refresh(null, 1, 0L);
        final var strong = settings.refresh(weak, 4, 100L);

        assertEquals(40.0, strong.reductionPp(), EPS);
        assertTrue(strong.active(8_099L));
        assertFalse(strong.active(8_100L));
        assertEquals(10.0, settings.refresh(strong, 1, 8_100L).reductionPp(), EPS);
    }

    @Test
    void arrowLifestealHealsFiftyPercent() {
        assertEquals(15.0, ArrowLifestealSettings.DEFAULTS.healedHealth(10.0, 20.0, 10.0), EPS);
    }

    @Test
    void arrowLifestealDoesNotOverheal() {
        final var settings = ArrowLifestealSettings.DEFAULTS;
        assertEquals(20.0, settings.healedHealth(19.0, 20.0, 30.0), EPS);
        assertEquals(20.0, settings.healedHealth(20.0, 20.0, 30.0), EPS);
    }

    @Test
    void arrowLifestealIgnoresZeroDamageAndInvalidDamage() {
        for (final double damage : new double[]{0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertEquals(12.0, ArrowLifestealSettings.DEFAULTS.healedHealth(12.0, 20.0, damage), EPS);
        }
    }

    @Test
    void venomBurstPlusFourPoisonTicksOutDamagesPoisonShotMax() {
        // Verified in the bundled Paper server sources: Poison damages on
        // remaining-duration multiples of 25 >> amplifier, and magic damage is
        // not in the bypasses_cooldown tag, so the 20-tick hurt window (and its
        // 10-tick half) drops the faster ticks. This pins the resulting totals,
        // not the potion registration itself (that is pinned below). The burst is
        // the upfront figure, before armor, Heavy/Valor, Sniper or Longbow.
        final double poisonShotMax = 8.0; // III: 8 proc ticks in 5 s
        final double venomMax = BowEnchantmentManager.venomBurstHp(5) + 4.0; // V: 4 proc ticks in 2 s

        assertTrue(venomMax > poisonShotMax, "Venom V must out-damage Poison Shot III per proc");
        assertEquals(6.25, BowEnchantmentManager.venomBurstHp(5), EPS);
        assertEquals(10.25, venomMax, EPS);
        assertEquals(1.25, BowEnchantmentManager.venomBurstHp(1), EPS);
        assertEquals(0.0, BowEnchantmentManager.venomBurstHp(0), EPS, "no level, no burst");
        assertTrue(BowEnchantmentManager.venomBurstHp(5) < 12.5, "well under the old flat burst");
    }

    @Test
    void venomRollsOnceAtLowestAndAddsItsBurstBeforeAnyDefenceOrMultiplier() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String hit = method(source, "public void onVenomHit(");
        final String damage = method(source, "public void onArrowDamage(");
        final int annotationStart = source.lastIndexOf("@EventHandler", source.indexOf("public void onVenomHit("));

        // LOWEST is before the shared reduction (HIGHEST), Bulwark (NORMAL),
        // Tenacity (LOW) and Sniper/Longbow, so every one of them sees the burst.
        assertTrue(source.substring(annotationStart, source.indexOf("public void onVenomHit("))
                .contains("priority = EventPriority.LOWEST, ignoreCancelled = true"));

        // The same gates as the other hit effects (melee and projectile), then
        // exactly one roll, then the burst.
        final int roll = hit.indexOf("EnchantUtils.isEventActive(CEnchantments.VENOM");

        assertTrue(roll > 0);
        assertFalse(hit.contains("debuffCooldown"), "Venom does not impair movement");
        for (final String gate : List.of("SyntheticHit.isSynthetic()", "EventUtils.isIgnoredEvent(event)",
                "WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)",
                "Bukkit.isOwnedByCurrentRegion(event.getEntity())",
                "Bukkit.isOwnedByCurrentRegion(event.getDamager())",
                "hit.attacker()", "isCombatEnabled(", "eligibleArrowTarget(shooter, entity)")) {
            assertTrue(hit.contains(gate), gate);
            assertTrue(hit.indexOf(gate) < roll, gate + " must come before the roll");
        }

        assertTrue(roll < hit.indexOf("DamageModifiers.applyOutgoingBonus(event, event.getDamage(), "
                + "BowEnchantmentManager.venomBurstHp(level))"), "no proc, no budget request");
        assertTrue(hit.indexOf("applyOutgoingBonus(") < hit.indexOf("this.pendingVenom.put(event, new PendingVenom("));

        // The level and the potion descriptor are captured before the use event
        // runs plugin code, and ownership is rechecked after it, before the burst.
        assertTrue(hit.indexOf("storedLevel(CEnchantments.VENOM") > 0
                && hit.indexOf("storedLevel(CEnchantments.VENOM") < roll);
        assertTrue(hit.indexOf("venomPoison(venom, level)") > 0 && hit.indexOf("venomPoison(venom, level)") < roll);
        assertFalse(hit.contains("getLevel("), "no enchantment-key lookup after the use event");
        assertTrue(hit.indexOf("Bukkit.isOwnedByCurrentRegion(shooter)", roll) > roll);
        assertTrue(hit.indexOf("Bukkit.isOwnedByCurrentRegion(shooter)", roll)
                < hit.indexOf("DamageModifiers.applyOutgoingBonus("));
        assertEquals(1, count(source, "isEventActive(CEnchantments.VENOM"), "Venom is rolled in one place only");

        // The generic bow-potion roll skips Venom before it can roll or poison.
        assertTrue(damage.contains("if (enchantment == CEnchantments.VENOM) continue;"));
        assertTrue(damage.indexOf("if (enchantment == CEnchantments.VENOM) continue;")
                < damage.indexOf("EnchantUtils.isEventActive(enchantment"));
        assertFalse(damage.contains("venomLevel"));
    }

    @Test
    void venomPoisonWaitsForTheUncancelledHitAndNothingChangesDamageAtMonitor() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String resolved = method(source, "public void onVenomResolved(");
        final String plugin = read(JAVA + "CustomEnchantments.java");

        assertTrue(resolved.contains("this.pendingVenom.remove(event)"));
        assertTrue(resolved.contains("event.isCancelled()"));
        assertTrue(resolved.contains("for (final PotionEffect effect : pending.poison())"));
        assertTrue(resolved.contains("victim.addPotionEffect(effect);"));
        assertFalse(resolved.contains("bowEnchantmentManager"), "no manager lookup after the roll");
        assertFalse(resolved.contains("getLevel("), "no enchantment-key lookup after the roll");

        // Ownership is checked before any victim state is read.
        assertTrue(resolved.indexOf("venomParticipantsOwned(shooter, victim)") < resolved.indexOf("victim.isValid()"));
        assertTrue(resolved.indexOf("Bukkit.isOwnedByCurrentRegion(event.getDamager())") < resolved.indexOf("victim.isValid()"));
        assertFalse(resolved.contains("setDamage"), "the resolution pass never mutates damage");
        assertFalse(resolved.contains("applyOutgoingBonus"), "the resolution pass never mutates damage");
        assertFalse(resolved.contains("debuffCooldown"), "Venom resolves without a cooldown");

        // Not an annotated handler: registered once, explicitly, at MONITOR including cancelled hits.
        assertFalse(source.substring(source.lastIndexOf("\n", source.indexOf("public void onVenomResolved(") - 2),
                source.indexOf("public void onVenomResolved(")).contains("@EventHandler"));
        assertTrue(plugin.contains("EntityDamageByEntityEvent.class, bow, EventPriority.MONITOR, (listener, event) -> {\n"
                + "            if (event instanceof EntityDamageByEntityEvent hit) bow.onVenomResolved(hit);\n"
                + "        }, this, false);"));
        assertTrue(plugin.indexOf("bow.onVenomResolved(hit)") > plugin.indexOf("bow.onTetherResolved(hit)"),
                "Venom resolves after Arrow Deflect, Feign Death and Undying like Tether");
    }

    @Test
    void bowDebuffStateClearsOnQuitWorldChangeAndDeath() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        for (final String handler : List.of("onQuit", "onWorldChange", "onCombatDeath")) {
            final String body = method(source, "public void " + handler + "(");
            assertTrue(body.contains("debuffCooldown.clear("), handler);
            assertFalse(body.contains("pendingVenom") || body.contains("pendingTether"),
                    handler + " must only clear the cooldown, not in-flight effects");
        }
    }

    @Test
    void virusStillExtendsVenomPoisonExactlyOnce() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String damage = method(source, "public void onArrowDamage(");
        final String resolved = method(source, "public void onVenomResolved(");

        // A pending Venom proc defers Virus; otherwise it runs where it always did.
        assertTrue(damage.contains("if (!deferVirusToVenom(event)) applyVirus(entity, shooter, hit);"));
        assertEquals(1, count(damage, "applyVirus("), "no second Virus roll in the damage handler");
        assertTrue(resolved.contains("if (pending.virusDeferred()) applyVirus(victim, shooter, pending.hit());"));
        assertTrue(resolved.indexOf("victim.addPotionEffect(") < resolved.indexOf("applyVirus("),
                "Virus runs after Venom's poison lands");
        assertTrue(resolved.indexOf("victim.addPotionEffect(")
                < resolved.indexOf("venomParticipantsOwned(shooter, victim)", resolved.indexOf("victim.addPotionEffect(")),
                "ownership is rechecked after the potion callback");
        assertTrue(resolved.indexOf("venomParticipantsOwned(shooter, victim)", resolved.indexOf("victim.addPotionEffect("))
                < resolved.indexOf("applyVirus("), "and before the deferred Virus");
    }

    @Test
    void venomUsesNoIncomingReductionPlumbing() throws IOException {
        final String listener = read(JAVA + "listeners/DamageModifierListener.java");
        final String modifiers = read(JAVA + "api/utils/DamageModifiers.java");

        assertTrue(listener.contains("HitAccumulator.multiply(event, 1.0 - Math.min(reductionPp, 100.0) / 100.0)"),
                "the incoming reduction is still applied once, as a lane");
        assertFalse(listener.contains("recordIncomingReduction"));
        assertFalse(modifiers.contains("incomingMultiplier"));
        assertFalse(modifiers.contains("recordIncomingReduction"));
    }

    @Test
    void poisonShotAndVenomKeepTheirPotionRegistrations() throws IOException {
        final String manager = read(JAVA + "api/managers/BowEnchantmentManager.java");

        assertTrue(manager.contains("CEnchantments.VENOM, List.of(new PotionEffects(PotionEffectType.POISON, venom.durationTicks(), venom.baseAmplifier() - 1)), true"),
                "Venom stays tuned at amplifier level-1");
        assertTrue(manager.contains("CEnchantments.POISON_SHOT, List.of(new PotionEffects(PotionEffectType.POISON, poisonShot.durationTicks(), poisonShot.baseAmplifier() - 1)), true"),
                "Poison Shot stays tuned at amplifier level-1");
    }

    @Test
    void pacifyDurationAtEveryLevel() {
        final long[] expected = {1_000, 1_700, 2_300, 3_000};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], PacifySettings.DEFAULTS.durationMillis(i + 1));
        }
    }

    @Test
    void pacifyExpiresExactlyAtDeadlineAndDoesNotAffectOtherVictims() {
        final UUID victim = UUID.randomUUID();
        PacifyState.apply(victim, PacifySettings.DEFAULTS, 2, 100L);

        assertEquals(1L, PacifyState.remainingMillis(victim, 1_799L));
        assertEquals(0L, PacifyState.remainingMillis(UUID.randomUUID(), 1_799L));
        assertEquals(0L, PacifyState.remainingMillis(victim, 1_800L));
    }

    @Test
    void pacifyDoesNotShortenAndPrunesOnlyExpiredEntries() {
        final UUID victim = UUID.randomUUID();
        PacifyState.apply(victim, PacifySettings.DEFAULTS, 4, 0L);
        PacifyState.apply(victim, PacifySettings.DEFAULTS, 1, 100L);

        PacifyState.prune(2_999L);
        assertEquals(1L, PacifyState.remainingMillis(victim, 2_999L));
        PacifyState.prune(3_000L);
        assertEquals(0L, PacifyState.remainingMillis(victim, 2_999L));
    }

    @Test
    void pacifiedRageHoldsExistingStackWithoutRolling() {
        assertEquals(PacifySettings.RageHit.HOLD,
                PacifySettings.rageHit(true, true, true, () -> fail("Pacify must not roll Rage")));
        assertEquals(PacifySettings.RageHit.NONE,
                PacifySettings.rageHit(true, true, false, () -> fail("Pacify must not roll without a Rage weapon")));
    }

    @Test
    void pacifiedWithoutRageDoesNothingWithoutRolling() {
        assertEquals(PacifySettings.RageHit.NONE,
                PacifySettings.rageHit(true, false, true, () -> fail("Pacify must not start Rage")));
        assertEquals(PacifySettings.RageHit.GAIN, PacifySettings.rageHit(false, false, true, () -> true));
    }

    @Test
    void longbowMultipliersAtEveryLevel() {
        final double[] expected = {1.0, 1.05, 1.10, 1.15, 1.20, 1.20};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], LongbowSettings.DEFAULTS.multiplier(i), EPS);
        }
    }

    @Test
    void eagleEyeDistanceBandsHonorAllThreeBoundaries() {
        final var settings = EagleEyeSettings.DEFAULTS;
        assertEquals(1, settings.wearPoints(Math.nextDown(15.0)));
        assertEquals(2, settings.wearPoints(15.0));
        assertEquals(2, settings.wearPoints(Math.nextDown(30.0)));
        assertEquals(3, settings.wearPoints(30.0));
        assertEquals(3, settings.wearPoints(Math.nextDown(45.0)));
        assertEquals(4, settings.wearPoints(45.0));
    }

    @Test
    void eagleEyeDefaultsAndMultiplierFactorScaleWithTier() {
        final var settings = EagleEyeSettings.DEFAULTS;
        assertEquals(15.0, settings.bandWidthBlocks(), EPS);
        assertEquals(0.5, settings.multiplierPerTier(), EPS);
        assertEquals(6_000L, settings.durationMillis());
        assertEquals(1.0, settings.multiplierFactor(0), EPS);
        assertEquals(1.5, settings.multiplierFactor(1), EPS);
        assertEquals(3.0, settings.multiplierFactor(4), EPS);
    }

    @Test
    void infernalHasFlatRadiusAndDamageWithLevelledFire() {
        final var settings = InfernalSettings.DEFAULTS;
        assertEquals(2.0, settings.radius(), EPS);
        assertEquals(1.0, settings.damageHp(), EPS);
        assertEquals(60, settings.fireTicks(1));
        assertEquals(80, settings.fireTicks(2));
        assertEquals(100, settings.fireTicks(3));
    }

    @Test
    void explosiveDamageAtEveryLevelAndRadius() {
        final var settings = ExplosiveSettings.DEFAULTS;
        assertEquals(2.0, settings.radius(), EPS);
        for (int level = 1; level <= 5; level++) {
            assertEquals(1.5 + 0.25 * (level - 1), settings.damageHp(level), EPS);
        }
        assertEquals(2.5, settings.damageHp(5), EPS, "half of Boom's 5.0 HP at most");
        assertEquals(3.0, settings.cooldownSeconds(), EPS);
        assertEquals(3_000L, settings.cooldownMillis());
        assertThrows(IllegalArgumentException.class, () -> new ExplosiveSettings(2.0, 1.5, 0.25, -1.0));
        assertThrows(IllegalArgumentException.class, () -> new ExplosiveSettings(2.0, 1.5, 0.25, 601.0));
    }

    @Test
    void explosiveCooldownBlocksUntilElapsedAndIsPerShooter() {
        final var settings = ExplosiveSettings.DEFAULTS;
        final var cooldowns = new java.util.concurrent.ConcurrentHashMap<java.util.UUID, Long>();
        final var a = java.util.UUID.randomUUID();
        final var b = java.util.UUID.randomUUID();

        assertFalse(settings.onCooldown(cooldowns, a, 0L));
        assertTrue(settings.claim(cooldowns, a, 1_000L));
        assertTrue(settings.onCooldown(cooldowns, a, 3_999L));
        assertFalse(settings.claim(cooldowns, a, 3_999L), "a denied claim must not extend the window");
        assertFalse(settings.onCooldown(cooldowns, a, 4_000L));
        assertTrue(settings.claim(cooldowns, a, 4_000L));
        assertTrue(settings.claim(cooldowns, b, 1_500L), "cooldowns are per shooter");
    }

    @Test
    void explosiveIsReliableAndOnlyALandedHitSpendsItsCooldown() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String claim = method(source, "private int claimExplosive(");
        assertTrue(claim.indexOf("settings.onCooldown(") < claim.indexOf("activeLevel(CEnchantments.EXPLOSIVE"),
                "a cooling-down enchant sends no use event or proc notification");
        assertTrue(claim.indexOf("activeLevel(CEnchantments.EXPLOSIVE") < claim.indexOf("settings.claim("),
                "the cooldown is spent only after permission and the use event accept");

        final String explosions = method(source, "private List<Blast> rollExplosions(");
        assertTrue(explosions.contains("allowExplosive ? claimExplosive("));
        final String block = method(source, "public void onBowBlockImpact(");
        assertTrue(block.contains("rollExplosions(player, hit.weapon(), hit.enchantments(), true)"),
                "a block impact fires Explosive and spends its cooldown");
        assertTrue(block.contains("applyBoomAtBlock(player, hit.weapon(), hit.enchantments(), impact)"));
        assertTrue(block.indexOf("event.getHitEntity() != null") < block.indexOf("rollExplosions("),
                "an entity hit is not a block impact, so one arrow never fires twice");
        final String landed = method(source, "public void onLandedBowDamage(");
        assertTrue(landed.indexOf("if (!(effectiveDamage > 0.0)) return;") < landed.indexOf("rollExplosions("));
        assertTrue(landed.contains("rollExplosions(player, bow, enchantments, eligibleArrowTarget(player, target))"));

        final Map<?, ?> explosive = section(section(yaml("Enchantments.yml"), "Enchantments"), "Explosive");
        assertFalse(explosive.containsKey("Chance-System"), "reliable, not a proc chance");
        assertEquals(Map.of("Radius", 2.0, "Base-Damage-HP", 1.5, "Damage-Per-Level-HP", 0.25, "Cooldown-Seconds", 3.0),
                section(explosive, "Tuning"));
        assertEquals("Bow", explosive.get("Enchantment-Type"));
        assertFalse(String.valueOf(explosive.get("Info")).contains("%"), "lore must not claim a proc chance");
    }

    @Test
    void hellfireDirectEffectScalesIgniteAndCauterizeAtEveryLevel() {
        final var settings = HellfireSettings.DEFAULTS;
        assertEquals(3.0, settings.igniteSeconds(), EPS);
        assertEquals(60, settings.fireTicks());
        assertEquals(5.0, settings.cauterizeSeconds(), EPS);
        assertEquals(5_000L, settings.cauterizeMillis());
        assertEquals(100, settings.cauterizeTicks());
        for (int level = 1; level <= 5; level++) {
            assertEquals(level * 0.10, settings.healReduction(level), EPS);
        }
        assertEquals(0.10, settings.healReduction(0), EPS);
        assertEquals(0.50, settings.healReduction(6), EPS);
        assertTrue(settings.hasCauterize(1));
    }

    @Test
    void sharedImpactSumsInRangeSplashIntoOneHitPerBystander() {
        final var impact = ExplosionHelper.planImpact(List.of(new Blast(2, 1, 80, 80),
                new Blast(3, 4, 0, 0), new Blast(2, 2, 0, 60)),
                null, Map.of("near", 4.0, "far", 9.0, "outside", Math.nextUp(9.0)));

        assertEquals(Map.of("near", new ExplosionHelper.Hit(7.0, 80),
                "far", new ExplosionHelper.Hit(4.0, 0)), impact.bystanders());
        assertEquals(0.0, impact.arrowDamage(0.0), EPS);
    }

    @Test
    void directTargetGetsAllSplashAndLongestFireRegardlessOfRadiusNotSyntheticDamage() {
        final var blasts = List.of(new Blast(2, 1, 100, 100), new Blast(3, 3, 0, 0),
                new Blast(2, 1.5, 0, 60));
        final var impact = ExplosionHelper.planImpact(blasts, "direct", Map.of("direct", 100.0, "near", 1.0));
        final var withinRadius = ExplosionHelper.planImpact(blasts, "direct", Map.of("direct", 1.0, "near", 1.0));
        assertEquals(impact, withinRadius);
        assertEquals(12.5, impact.arrowDamage(7.0), EPS);
        assertEquals(100, impact.direct().fireTicks());
        assertEquals(Map.of("near", new ExplosionHelper.Hit(5.5, 100)), impact.bystanders());
    }

    @Test
    void hellfireAllowsOnlyFiveExecutionsPerRollingSecond() {
        var gate = HellfireSettings.Window.EMPTY;
        for (int i = 0; i < 5; i++) {
            final var next = gate.claim(900L + 20L * i);
            assertNotSame(gate, next);
            gate = next;
        }
        assertSame(gate, gate.claim(1_000L), "not a fixed wall-clock second");
        assertSame(gate, gate.claim(1_899L));
        final var next = gate.claim(1_900L);
        assertNotSame(gate, next);
        assertSame(next, next.claim(1_919L));
        assertNotSame(next, next.claim(1_920L));
    }

    @Test
    void hellfireWindowIsIndependentByShooterAndIdleTimeReleasesSlots() {
        final var b = HellfireSettings.Window.EMPTY;
        var a = b;
        for (int i = 0; i < 5; i++) a = a.claim(0L);
        assertSame(a, a.claim(0L));
        assertNotSame(b, b.claim(0L));
        assertFalse(a.expired(999L));
        assertTrue(a.expired(1_000L));
        for (int i = 0; i < 5; i++) {
            final var next = a.claim(3_000L);
            assertNotSame(a, next);
            a = next;
        }
        assertSame(a, a.claim(3_000L));
    }

    @Test
    void malformedMissingAndOutOfRangeTuningWarnOncePerKey() {
        final List<String> warnings = new ArrayList<>();
        final Map<String, ?> raw = Map.of(
                "CosmicEnchants.ArrowLifesteal.Damage-Share", "0.8",
                "CosmicEnchants.Hellfire.Heal-Reduction-PP", 200,
                "CosmicEnchants.Unfocus.Reduction-PP", List.of(10, "20", 30, 40, 50),
                "CosmicEnchants.Longbow.Bonus-Per-Level-PP", 7);
        final var values = new TuningConfig.BowValues(raw::get, warnings::add);
        assertEquals(0.5, values.number("ArrowLifesteal.Damage-Share", 0.5, 0.0, 1.0), EPS);
        assertEquals(10.0, values.number("Hellfire.Heal-Reduction-PP", 10.0, 0.0, 100.0), EPS);
        assertEquals(UnfocusSettings.DEFAULTS.reductionPp(),
                values.table("Unfocus.Reduction-PP", UnfocusSettings.DEFAULTS.reductionPp(), 0.0, 100.0));
        assertEquals(0.5, values.number("Infernal.Radius", 0.5, 0.5, 16.0), EPS);
        assertEquals(7.0, values.number("Longbow.Bonus-Per-Level-PP", 5.0, 0.0, 100.0), EPS);
        assertEquals(4, warnings.size());
        assertTrue(warnings.getFirst().contains("CosmicEnchants.ArrowLifesteal.Damage-Share"));
        assertTrue(warnings.getLast().contains("CosmicEnchants.Infernal.Radius"));
    }

    @Test
    void settingsRejectInvalidRangesAndSnapshotDurationTables() {
        assertThrows(IllegalArgumentException.class, () -> new LongbowSettings(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new HellfireSettings(-1.0, 10.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> new HellfireSettings(3.0, 101.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> new PacifySettings(List.of(1.0, 2.0, 3.0)));

        final var table = new ArrayList<>(PacifySettings.DEFAULTS.durationSeconds());
        final var settings = new PacifySettings(table);
        table.set(0, 100.0);
        assertEquals(1_000L, settings.durationMillis(1));
    }

    private record Registry(String name, String block, int level, String category, Integer base, Integer increase) {}

    static Stream<Registry> registry() {
        return Stream.of(
                new Registry("Unfocus", "Unfocus", 5, "Simple", 8, 3),
                new Registry("Arrow Lifesteal", "ArrowLifesteal", 5, "Legendary", 15, 5),
                new Registry("Pacify", "Pacify", 4, "Unique", 10, 5),
                new Registry("Longbow", "Longbow", 4, "Ultimate", null, null),
                new Registry("Eagle Eye", "EagleEye", 5, "Ultimate", 6, 3),
                new Registry("Infernal", "Infernal", 3, "Simple", 6, 3),
                new Registry("Explosive", "Explosive", 5, "Simple", null, null),
                new Registry("Hellfire", "Hellfire", 5, "Elite", null, null));
    }

    @ParameterizedTest
    @MethodSource("registry")
    void enumAndYamlAgreeAndCosmicTuningExists(final Registry expected) throws IOException {
        final Map<?, ?> enchant = section(section(yaml("Enchantments.yml"), "Enchantments"), expected.name());
        assertEquals(Boolean.TRUE, enchant.get("Enabled"));
        assertEquals("Bow", enchant.get("Enchantment-Type"));
        assertEquals(expected.level(), enchant.get("MaxPower"));
        assertEquals(List.of(expected.category()), enchant.get("Categories"));

        final String symbol = expected.name().toUpperCase(Locale.ROOT).replace(' ', '_');
        final String parameters;
        if (expected.base() == null) {
            assertFalse(enchant.containsKey("Chance-System"));
            parameters = "";
        } else {
            final Map<?, ?> chance = section(enchant, "Chance-System");
            assertEquals(expected.base(), chance.get("Base"));
            assertEquals(expected.increase(), chance.get("Increase"));
            parameters = ", " + expected.base() + ", " + expected.increase();
        }
        final String enumSource = read(JAVA + "api/enums/CEnchantments.java");
        assertTrue(enumSource.contains(symbol + "(\"" + expected.name() + "\", \"Bow\"" + parameters + "),"));

        final Map<?, ?> config = section(enchant, "Tuning");
        assertFalse(config.isEmpty());
        final String tuning = read(JAVA + "api/utils/TuningConfig.java");
        for (final Object key : config.keySet()) {
            assertTrue(tuning.contains("\"" + expected.block() + "." + key + "\""), "Unwired tuning key: " + key);
        }
    }

    @Test
    void arrowLifestealShipsOnlyTheDamageShareTuning() throws IOException {
        final Map<?, ?> enchant = section(section(yaml("Enchantments.yml"), "Enchantments"), "Arrow Lifesteal");
        assertEquals(Map.of("Damage-Share", ArrowLifestealSettings.DEFAULTS.damageShare()), section(enchant, "Tuning"));
    }

    @Test
    void promotedBowEnchantsUseOnlyTheLegendaryPool() throws IOException {
        final Map<?, ?> enchants = section(yaml("Enchantments.yml"), "Enchantments");
        for (final String name : List.of("Arrow Lifesteal", "Overdraw", "Piercing")) {
            final Map<?, ?> enchant = section(enchants, name);
            assertEquals("Legendary", enchant.get("Rarity"), name);
            assertEquals(List.of("Legendary"), enchant.get("Categories"), name);
        }
    }

    @Test
    void pacifyKeepsCurrentMultiplierAndRefreshesTheSameRageTask() throws IOException {
        final String rageSource = read(JAVA + "enchantments/RageEnchantments.java");
        final int rage = rageSource.indexOf("final var rageHit = PacifySettings.rageHit(");
        assertTrue(rage >= 0);
        final String body = rageSource.substring(rage, rageSource.indexOf("}.runDelayed(TuningConfig.classic().rage().decayTicks()))", rage));
        assertTrue(body.indexOf("PacifyState.remainingMillis") < body.indexOf("() -> EnchantUtils.isEventActive(CEnchantments.RAGE"));
        assertTrue(body.contains("if (rageHit != PacifySettings.RageHit.NONE)"));
        assertTrue(body.contains("if (rageHit == PacifySettings.RageHit.GAIN)"));
        assertTrue(body.contains("}\n\n                    HitAccumulator.captureDoubleStrikeBase(event);\n"
                + "                    HitAccumulator.multiply(event, cePlayer.getRageMultiplier());"));
        assertTrue(body.contains("final double rageMax = this.customManager.getRageMaxLevel();"));
        assertTrue(body.contains("gainedRageMultiplier(cePlayer.getRageMultiplier(),"),
                "Rage gain is hard-capped at MaxRageLevel");
        assertTrue(body.contains("cePlayer.setRageMultiplier(gained);"));
        assertTrue(body.contains("final var task = cePlayer.getRageTask();"));
        assertTrue(body.contains("if (task != null) task.cancel();"));
        assertTrue(body.indexOf("if (task != null) task.cancel();") < body.indexOf("cePlayer.setRageTask("),
                "previous rage task is cancelled before scheduling the new one");
        assertTrue(body.indexOf("if (frozenMillis > 0L)") < body.indexOf("cePlayer.setRageMultiplier(0.0)"));
        assertTrue(body.contains("cePlayer.setRageTask(damager.getScheduler().runDelayed("));
    }

    @Test
    void newExplosionsAreVisualOnlyAndDamageIsSynthetic() throws IOException {
        final String helper = read(JAVA + "api/utils/ExplosionHelper.java");
        final String bow = read(JAVA + "enchantments/BowEnchantments.java");
        assertFalse(helper.contains("createExplosion("));
        assertFalse(bow.contains("createExplosion("));
        assertEquals(2, helper.split("SyntheticHit\\.damageBlast\\(", -1).length, "one blast damage call site");
        assertTrue(helper.contains("SyntheticHit.damageBlast(source, target, hit.damageHp())"));
        assertTrue(helper.contains("target instanceof ArmorStand"));
        assertTrue(helper.contains("Bukkit.isOwnedByCurrentRegion(target)"));
        assertTrue(helper.contains("setFireTicks("));
        assertTrue(helper.contains("support.isFriendly(source, target)"));
    }

    @Test
    void landedEffectsUseMonitorAndLifestealUsesFinalDamageAfterArmorAndFeign() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String plugin = read(JAVA + "CustomEnchantments.java");
        final int defensive = plugin.indexOf("new DefensiveArmorListener()");
        final int feign = plugin.indexOf("feignDeath.onDamageResolved(hit)");
        final int lifesteal = plugin.indexOf("registerEvent(EntityDamageByEntityEvent.class, bow, EventPriority.MONITOR");
        assertTrue(defensive >= 0 && feign > defensive && lifesteal > feign);
        assertTrue(plugin.contains("bow.onArrowLifestealResolved(hit);\n        }, this, false);"),
                "cancelled hits still reach the handler for cleanup");

        final int resolved = source.indexOf("public void onArrowLifestealResolved(");
        assertTrue(resolved >= 0);
        final String heal = source.substring(resolved, source.indexOf("\n    }\n", resolved));
        assertTrue(source.contains("@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)\n    public void onLandedBowDamage"));
        assertTrue(source.contains("event.setDamage(combinedDamage)"));
        assertFalse(source.contains("Bukkit.getRegionScheduler()"), "no delayed synthetic hit at an entity impact");
        assertTrue(heal.contains("final PendingLifesteal pending = this.pendingLifesteal.remove(event);\n"
                + "        if (pending == null || event.isCancelled() || SyntheticHit.isSynthetic()"));
        assertTrue(heal.contains("Math.min(finalDamage, target.getHealth())"));
        assertTrue(heal.contains("EntityDamageEvent.DamageModifier.BLOCKING) >= 0.0"));
        assertTrue(heal.contains("Bukkit.isOwnedByCurrentRegion(player)"));
        assertTrue(heal.contains("Bukkit.isOwnedByCurrentRegion(target)"));
    }

    @Test
    void longbowReadsTheTargetMainHandAndARemoteShooterIsAnExplicitSkip() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final int modifiers = source.indexOf("public void onBowDamageModifiers");
        assertTrue(modifiers >= 0);
        final String body = source.substring(modifiers, source.indexOf("\n    }\n", modifiers));
        assertTrue(body.contains("event.getDamager() instanceof AbstractArrow"));
        assertTrue(body.contains("livingShooter(arrow)"));
        assertTrue(body.contains("equipment = target.getEquipment()"));
        assertTrue(body.contains("equipment.getItemInMainHand()"));
        assertTrue(body.contains("SyntheticHit.isSynthetic()"));
        assertTrue(body.contains("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)"),
                "Longbow resolves any melee or projectile weapon carrying it");

        // The cross-region rule is explicit here too, so a remote shot is a skip
        // and never a cross-region read.
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(arrow)"));
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(shooter)"));

        // Both bow bonuses spend the shared budget instead of capping the hit again.
        assertTrue(body.contains("HitAccumulator.addBonus("));
        assertFalse(body.contains("capBonus("));
    }

    @Test
    void bowStateExpiresLazilyAndCannotBeClearedByRelogging() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String quit = method(source, "public void onQuit(");
        for (final String persistent : List.of("unfocusEffects", "PacifyState", "hellfireWindows", "teleportCooldowns")) {
            assertFalse(quit.contains(persistent), persistent + " survives relogging");
        }
        assertTrue(source.contains("this.unfocusEffects.values().removeIf"));
        assertTrue(source.contains("PacifyState.prune(now)"));
        assertTrue(source.contains("this.hellfireWindows.values().removeIf"));
    }

    @Test
    void hellfireClaimUsesAnAtomicPerShooterCompute() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final int claim = source.indexOf("private boolean claimHellfire(");
        assertTrue(claim >= 0);
        final String body = source.substring(claim, source.indexOf("\n    }\n", claim));
        assertTrue(body.contains("this.hellfireWindows.compute(shooter,"));
        assertTrue(body.contains("current.claim(nowMillis())"));
        assertFalse(body.contains("this.hellfireWindows.put("));
    }

    @Test
    void hellfireAffectsOnlyTheDirectTargetAndNeverFoldsABlast() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String explosions = method(source, "private List<Blast> rollExplosions(");
        assertFalse(explosions.contains("HELLFIRE"));
        assertFalse(explosions.contains("Hellfire"));
        final String block = method(source, "public void onBowBlockImpact(");
        assertFalse(block.contains("Hellfire") || block.contains("hellfire"));
        final String landed = method(source, "public void onLandedBowDamage(");
        assertTrue(landed.contains("applyHellfire(player, target, bow, enchantments)"));
        final String apply = method(source, "private void applyHellfire(");
        assertTrue(apply.indexOf("if (fireTicks <= 0 && !cauterizes) return;") < apply.indexOf("claimHellfire("),
                "the cap is claimed only when the direct target receives an effect");
        assertTrue(apply.contains("target.setFireTicks(Math.max(target.getFireTicks(), fireTicks))"));
        assertTrue(apply.contains("BlightState.applyCauterize(target, level)"));
        assertFalse(apply.contains("SyntheticHit") || apply.contains("ExplosionHelper") || apply.contains("Blast"));
    }

    private static Map<?, ?> yaml(final String file) throws IOException {
        return new Yaml().load(read(RESOURCES + file));
    }

    private static Map<?, ?> section(final Map<?, ?> data, final String key) {
        return assertInstanceOf(Map.class, data.get(key), key);
    }

    /** The text of one method, from its signature to the closing brace at class-member depth. */
    private static String method(final String source, final String signature) {
        final int start = source.indexOf(signature);

        assertTrue(start >= 0, signature);

        return source.substring(start, source.indexOf("\n    }\n", start));
    }

    private static int count(final String source, final String needle) {
        int found = 0;

        for (int at = source.indexOf(needle); at >= 0; at = source.indexOf(needle, at + needle.length())) found++;

        return found;
    }

    private static String read(final String path) throws IOException {
        final Path direct = Path.of(path);
        return Files.readString(Files.exists(direct) ? direct : Path.of("paper").resolve(path)).replace("\r\n", "\n");
    }
}
