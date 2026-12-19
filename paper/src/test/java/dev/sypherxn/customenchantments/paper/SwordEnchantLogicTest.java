package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.utils.DisintegrateSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DoubleStrikeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.GreatswordSettings;
import dev.sypherxn.customenchantments.paper.api.utils.IceAspectSettings;
import dev.sypherxn.customenchantments.paper.api.utils.InversionSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The five new sword/all-weapon enchants: Double Strike, Inversion,
 * Disintegrate, Greatsword and Shackle. Pure-math rules are tested directly;
 * behaviour that lives inside a listener is guarded by reading its source as
 * text, in the style of AxeEnchantLogicTest and MeleeEnchantLogicTest. No
 * Bukkit server is loaded.
 */
class SwordEnchantLogicTest {

    private static final double EPS = 1.0e-9;

    private static final String ENUM_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/api/enums/CEnchantments.java";

    private static final String SWORD_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/enchantments/SwordEnchantments.java";

    private static final String SHACKLE_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/listeners/ShackleListener.java";

    private static final String SHACKLE_SUPPORT_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/api/utils/ShackleSupport.java";

    private static final String INVERSION_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/listeners/InversionListener.java";

    private static final String PLUGIN_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java";

    private static final String TUNING_SOURCE = "src/main/java/dev/sypherxn/customenchantments/paper/api/utils/TuningConfig.java";

    private static final String ENCHANTMENTS_YML = "src/main/resources/Enchantments.yml";

    // ---- Double Strike: 5 / +3, second hit, 1.0 s per attacker ----

    @Test
    void doubleStrikeCooldownIsOneSecondPerAttacker() {
        final DoubleStrikeSettings settings = DoubleStrikeSettings.DEFAULTS;
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();

        assertEquals(0.5, DoubleStrikeSettings.SECOND_HIT_FRACTION);
        assertEquals(4.0, 8.0 * DoubleStrikeSettings.SECOND_HIT_FRACTION);
        assertEquals(1_000L, settings.cooldownMillis());
        assertFalse(settings.onCooldown(cooldowns, first, 0L));

        assertTrue(settings.claim(cooldowns, first, 0L));
        assertTrue(settings.onCooldown(cooldowns, first, 999L));
        assertFalse(settings.onCooldown(cooldowns, first, 1_000L), "exactly one second later it is ready");
        assertTrue(settings.claim(cooldowns, first, 1_000L));

        assertTrue(settings.claim(cooldowns, second, 500L), "another attacker has its own cooldown");

        cooldowns.remove(first);

        assertFalse(settings.onCooldown(cooldowns, first, 1_001L), "quit clears the cooldown");
    }

    @Test
    void doubleStrikeValidationFallsBackOnBadValues() {
        final List<String> warnings = new ArrayList<>();

        assertEquals(DoubleStrikeSettings.DEFAULTS, DoubleStrikeSettings.validated(1.0, warnings::add));
        assertTrue(warnings.isEmpty());

        assertEquals(DoubleStrikeSettings.DEFAULTS, DoubleStrikeSettings.validated(-1.0, warnings::add));
        assertEquals(1, warnings.size());

        assertThrows(IllegalArgumentException.class, () -> new DoubleStrikeSettings(Double.NaN));
    }

    // ---- Ice Aspect: 2 / +3 (3/6/9 effective), 2x duration (6.0 s) per attacker ----

    @Test
    void iceAspectUsesLowChanceAndDoubleDurationCooldownPerAttacker() throws IOException {
        final String source = read(ENUM_SOURCE);
        final String yaml = read(ENCHANTMENTS_YML);
        final IceAspectSettings settings = IceAspectSettings.DEFAULTS;
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();

        assertTrue(source.contains("ICE_ASPECT(\"Ice Aspect\", \"Sword\", 2, 3),"));
        assertChance(yaml, "Ice Aspect", 2, 3);
        assertEquals(8, 2 + 3 * (3 - 1), "declared 8% at III; the roll's inclusive threshold makes it 3/6/9%");
        assertEquals(6_000L, settings.cooldownMillis(), "cooldown is 2x the 3 second duration");
        assertFalse(settings.onCooldown(cooldowns, first, 0L));

        assertTrue(settings.claim(cooldowns, first, 0L));
        assertTrue(settings.onCooldown(cooldowns, first, 5_999L));
        assertFalse(settings.onCooldown(cooldowns, first, 6_000L), "exactly six seconds later it is ready");
        assertTrue(settings.claim(cooldowns, first, 6_000L));
        assertTrue(settings.claim(cooldowns, second, 500L), "another attacker has its own cooldown");

        cooldowns.remove(first);

        assertFalse(settings.onCooldown(cooldowns, first, 6_001L), "quit clears the cooldown");
    }

    @Test
    void iceAspectValidationFallsBackOnBadValues() {
        final List<String> warnings = new ArrayList<>();

        assertEquals(IceAspectSettings.DEFAULTS, IceAspectSettings.validated(6.0, warnings::add));
        assertTrue(warnings.isEmpty());

        assertEquals(IceAspectSettings.DEFAULTS, IceAspectSettings.validated(-1.0, warnings::add));
        assertEquals(1, warnings.size());

        assertThrows(IllegalArgumentException.class, () -> new IceAspectSettings(Double.NaN));
    }

    @Test
    void paralyzeTrapAndIceAspectKeepDistinctOutgoingEffects() throws IOException {
        final String sword = read(SWORD_SOURCE);
        final String damage = method(sword, "onPlayerDamage");

        final String paralyze = between(damage, "isDebuffActive(CEnchantments.PARALYZE",
                "final int iceAspectLevel =");
        final String iceAspect = between(damage, "final int iceAspectLevel =",
                "en instanceof Player trapVictim");
        final String trap = between(damage, "en instanceof Player trapVictim",
                "EnchantUtils.isEventActive(CEnchantments.POISON");

        assertTrue(paralyze.contains("en.getWorld().strikeLightningEffect(en.getLocation());"),
                "Paralyze keeps its lightning visual");
        assertTrue(paralyze.contains("PotionEffectType.MINING_FATIGUE, shortDebuffTicks, 2"),
                "Paralyze keeps Mining Fatigue III");
        assertTrue(paralyze.contains("EntityDamageEvent.DamageCause.MAGIC")
                && paralyze.contains("5D"), "Paralyze keeps its 5 HP magic burst");
        assertFalse(paralyze.contains("PotionEffectType.SLOWNESS"), "Paralyze no longer applies Slowness");

        assertTrue(iceAspect.contains("PotionEffectType.SLOWNESS, IceAspectSettings.DURATION_TICKS, iceAspectLevel"),
                "Ice Aspect stays the level-scaled slow");
        assertFalse(iceAspect.contains("MINING_FATIGUE"), "Ice Aspect never adds Mining Fatigue");

        final int trapPlayerGuard = trap.indexOf("en instanceof Player trapVictim");
        final int trapRoll = trap.indexOf("isDebuffActive(CEnchantments.TRAP,");
        assertTrue(trapPlayerGuard >= 0 && trapPlayerGuard < trapRoll,
                "Trap checks for a player before rolling, so mob hits never spend the PvP proc or cooldown");
        assertTrue(trap.contains("isDebuffActive(CEnchantments.TRAP, damager, item, enchantments, shortDebuffTicks, debuffTargetReady)"),
                "Trap keeps its existing chance and 6 second cooldown window");
        assertTrue(trap.contains("trapVictim.setSprinting(false)"), "Trap stops the player sprinting");
        assertTrue(trap.contains("TuningConfig.fork().trap().durationTicks("),
                "Trap uses its level-scaled 1-2s lock duration");
        assertTrue(trap.contains("this.sprintLock.lockUntil(trapVictim.getUniqueId()"),
                "Trap shares the plugin-scoped sprint lock");
        assertFalse(trap.contains("SLOWNESS"), "Trap has no Slowness");
        assertFalse(trap.contains("addPotionEffect"), "non-player targets have no Slowness fallback");
    }

    @Test
    void trapShipsOneSecondPerLevelAndDifferentLore() throws IOException {
        final var trap = TuningConfig.fork().trap();

        assertEquals(20, trap.durationTicks(1), "1 second at I");
        assertEquals(40, trap.durationTicks(2), "2 seconds at II");

        final String yaml = read(ENCHANTMENTS_YML);
        final String trapBlock = entry(yaml, "Trap");
        assertTrue(trapBlock.contains("Base-Duration-Ticks: 20"));
        assertTrue(trapBlock.contains("Duration-Per-Level-Ticks: 20"));
        assertFalse(trapBlock.contains("&cSlowness"), "Trap lore no longer promises Slowness");
        assertFalse(entry(yaml, "Paralyze").contains("Slowness"), "Paralyze lore no longer promises Slowness");
        assertTrue(entry(yaml, "Ice Aspect").contains("Slowness"), "Ice Aspect lore stays the slow");
        assertTrue(trapBlock.contains("1-2 seconds"), "Trap lore states the 1-2s re-sprint lock");

        final String configTrap = read("src/main/java/dev/sypherxn/customenchantments/paper/api/utils/ForkEnchantSettings.java");
        assertTrue(configTrap.contains("new Trap(read.integer(\"Trap\", \"Base-Duration-Ticks\", 20, 1, 1200),"),
                "Trap defaults stay compatible with configs that predate its Tuning block");
        assertTrue(configTrap.contains("read.integer(\"Trap\", \"Duration-Per-Level-Ticks\", 20, 0, 1200))"));
    }

    // ---- Inversion: 4 / +2, heal 1/2/2/3, 2.0 s per wearer ----

    @Test
    void inversionHealsOneTwoTwoThreeAndNeverOverMaxHealth() {
        final InversionSettings settings = InversionSettings.DEFAULTS;

        assertEquals(1.0, settings.heal(1), EPS);
        assertEquals(2.0, settings.heal(2), EPS);
        assertEquals(2.0, settings.heal(3), EPS);
        assertEquals(3.0, settings.heal(4), EPS);
        assertEquals(0.0, settings.heal(0), EPS);
        assertEquals(3.0, settings.heal(9), EPS, "a level past the list uses the last entry");

        assertEquals(20.0, settings.healedHealth(4, 19.0, 20.0), EPS, "never above max health");
        assertEquals(13.0, settings.healedHealth(4, 10.0, 20.0), EPS);
        assertEquals(20.0, settings.healedHealth(4, 20.0, 20.0), EPS, "full health is left alone");
        assertEquals(0.0, settings.healedHealth(4, 0.0, 20.0), EPS, "a dead wearer is not healed");
        assertEquals(5.0, settings.healedHealth(4, 5.0, 0.0), EPS, "an unusable max health is left alone");
        assertEquals(5.0, settings.healedHealth(0, 5.0, 20.0), EPS, "no level heals nothing");
    }

    @Test
    void inversionCooldownIsTwoSecondsPerWearer() {
        final InversionSettings settings = InversionSettings.DEFAULTS;
        final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
        final UUID wearer = UUID.randomUUID();

        assertEquals(2_000L, settings.cooldownMillis());
        assertTrue(settings.claim(cooldowns, wearer, 0L));
        assertTrue(settings.onCooldown(cooldowns, wearer, 1_999L));
        assertFalse(settings.onCooldown(cooldowns, wearer, 2_000L));
        assertTrue(settings.claim(cooldowns, wearer, 2_000L));
    }

    @Test
    void inversionValidationFallsBackOnBadValues() {
        final List<String> warnings = new ArrayList<>();

        assertEquals(InversionSettings.DEFAULTS,
                InversionSettings.validated(List.of(1.0, 2.0, 2.0, 3.0), 2.0, warnings::add));
        assertTrue(warnings.isEmpty());

        assertEquals(InversionSettings.DEFAULTS, InversionSettings.validated(List.of(-1.0), -1.0, warnings::add));
        assertEquals(2, warnings.size());

        assertThrows(IllegalArgumentException.class, () -> new InversionSettings(List.of(), 2.0));
        assertThrows(IllegalArgumentException.class, () -> new InversionSettings(List.of(1.0), Double.NaN));
    }

    // ---- Disintegrate: 5 / +3, one point per 4 final damage, cap 4 ----

    @Test
    void disintegrateWearsOnePointPerFourFinalDamageWithAMinimumOfOneAndACapOfFour() {
        final DisintegrateSettings settings = DisintegrateSettings.DEFAULTS;

        assertEquals(0, settings.points(0.0));
        assertEquals(0, settings.points(-4.0));
        assertEquals(0, settings.points(Double.NaN));
        assertEquals(0, settings.points(Double.POSITIVE_INFINITY));

        assertEquals(1, settings.points(0.5), "at least one point");
        assertEquals(1, settings.points(3.9));
        assertEquals(1, settings.points(4.0));
        assertEquals(1, settings.points(4.1));
        assertEquals(2, settings.points(8.0));
        assertEquals(4, settings.points(16.0));
        assertEquals(4, settings.points(20.0), "capped at four per piece");
        assertEquals(4, settings.points(1_000.0));
    }

    @Test
    void disintegrateValidationFallsBackOnBadValues() {
        final List<String> warnings = new ArrayList<>();

        assertEquals(DisintegrateSettings.DEFAULTS, DisintegrateSettings.validated(4.0, 4, 0.25, 5.0, warnings::add));
        assertTrue(warnings.isEmpty());

        assertEquals(DisintegrateSettings.DEFAULTS, DisintegrateSettings.validated(0.0, 0, -1.0, 0.0, warnings::add));
        assertEquals(4, warnings.size());

        assertThrows(IllegalArgumentException.class, () -> new DisintegrateSettings(0.0, 4, 0.25, 5_000L));
        assertThrows(IllegalArgumentException.class, () -> new DisintegrateSettings(4.0, 0, 0.25, 5_000L));
        assertThrows(IllegalArgumentException.class, () -> new DisintegrateSettings(4.0, 4, -0.1, 5_000L));
        assertThrows(IllegalArgumentException.class, () -> new DisintegrateSettings(4.0, 4, 0.25, 50L));
        assertEquals(1.5, DisintegrateSettings.DEFAULTS.multiplierFactor(2), EPS);
        assertEquals(2.0, DisintegrateSettings.DEFAULTS.multiplierFactor(4), EPS);
        assertEquals(1.0, DisintegrateSettings.DEFAULTS.multiplierFactor(0), EPS);
    }

    // ---- Greatsword: always-on, 4 x level percent vs a bow or crossbow ----

    @Test
    void greatswordIsFourPercentPerLevelOnlyAgainstABowOrCrossbow() {
        final GreatswordSettings settings = GreatswordSettings.DEFAULTS;

        assertEquals(1.04, settings.multiplier(1, true), EPS);
        assertEquals(1.08, settings.multiplier(2, true), EPS);
        assertEquals(1.12, settings.multiplier(3, true), EPS);
        assertEquals(1.16, settings.multiplier(4, true), EPS);
        assertEquals(1.20, settings.multiplier(5, true), EPS);
        assertEquals(1.20, settings.multiplier(9, true), EPS, "past V uses the V bonus");
        assertEquals(1.0, settings.multiplier(0, true), EPS);
        assertEquals(1.0, settings.multiplier(5, false), EPS, "no bow, no bonus");

        assertTrue(GreatswordSettings.holdsBow("BOW"));
        assertTrue(GreatswordSettings.holdsBow("CROSSBOW"));
        assertFalse(GreatswordSettings.holdsBow("BOW_X"));
        assertFalse(GreatswordSettings.holdsBow("DIAMOND_SWORD"));
        assertFalse(GreatswordSettings.holdsBow("AIR"));
        assertFalse(GreatswordSettings.holdsBow(null));
    }

    @Test
    void greatswordValidationFallsBackOnBadValues() {
        final List<String> warnings = new ArrayList<>();

        assertEquals(GreatswordSettings.DEFAULTS, GreatswordSettings.validated(4.0, warnings::add));
        assertTrue(warnings.isEmpty());

        assertEquals(GreatswordSettings.DEFAULTS, GreatswordSettings.validated(-1.0, warnings::add));
        assertEquals(1, warnings.size());

        assertThrows(IllegalArgumentException.class, () -> new GreatswordSettings(101.0));
    }

    // ---- Registry: enum, Enchantments.yml and the chance formula agree ----

    @Test
    void theNewEnchantsUseTheApprovedEnumAndYamlOdds() throws IOException {
        final String source = read(ENUM_SOURCE);
        final String yaml = read(ENCHANTMENTS_YML);

        assertTrue(source.contains("DOUBLE_STRIKE(\"Double Strike\", \"Sword\", 5, 3),"), "Double Strike must be 5 / +3");
        assertTrue(source.contains("INVERSION(\"Inversion\", \"Sword\", 4, 2),"), "Inversion must be 4 / +2");
        assertTrue(source.contains("DISINTEGRATE(\"Disintegrate\", \"Sword\", 5, 3),"), "Disintegrate must be 5 / +3");
        assertTrue(source.contains("GREATSWORD(\"Greatsword\", \"Sword\"),"), "Greatsword must have no chance values");
        assertTrue(source.contains("SHACKLE(\"Shackle\", \"Sword-with-Copper\", 50, 25),"), "Shackle must be 50 / +25");

        assertChance(yaml, "Double Strike", 5, 3);
        assertChance(yaml, "Inversion", 4, 2);
        assertChance(yaml, "Disintegrate", 5, 3);
        assertChance(yaml, "Shackle", 50, 25);

        // chance + increase x (level - 1) at the maximum level.
        assertEquals(11, 5 + 3 * (3 - 1), "Double Strike is 11% at III");
        assertEquals(10, 4 + 2 * (4 - 1), "Inversion is 10% at IV");
        assertEquals(14, 5 + 3 * (4 - 1), "Disintegrate is 14% at IV");
        assertEquals(100, 50 + 25 * (3 - 1), "Shackle is 100% at III");
    }

    @Test
    void alwaysOnGreatswordCarriesNoChanceValuesAndNoChanceSystem() throws IOException {
        final String source = read(ENUM_SOURCE);
        final String yaml = read(ENCHANTMENTS_YML);

        assertFalse(entry(yaml, "Greatsword").contains("Chance-System"), "Greatsword must not declare a Chance-System");
        assertFalse(source.contains("GREATSWORD(\"Greatsword\", \"Sword\", 0"), "a zero chance must never be declared");
    }

    @Test
    void yamlEntriesDeclareTheApprovedMaxPowerTypeAndCategory() throws IOException {
        final String yaml = read(ENCHANTMENTS_YML);

        final Map<String, String[]> expected = new HashMap<>();

        expected.put("Double Strike", new String[]{"3", "Sword", "Legendary"});
        expected.put("Inversion", new String[]{"4", "Sword", "Ultimate"});
        expected.put("Disintegrate", new String[]{"4", "Sword", "Ultimate"});
        expected.put("Greatsword", new String[]{"5", "Sword", "Unique"});
        expected.put("Shackle", new String[]{"3", "Sword-with-Copper", "Elite"});

        expected.forEach((name, values) -> {
            final String entry = entry(yaml, name);

            assertTrue(entry.contains("Enabled: true"), name + " must be enabled");
            assertTrue(entry.contains("MaxPower: " + values[0] + "\n"), name + " MaxPower");
            assertTrue(entry.contains("Enchantment-Type: '" + values[1] + "'"), name + " item type");
            assertTrue(entry.contains("Name: '&7" + name + "'"), name + " needs its &7 name");
            assertTrue(entry.contains("Categories:\n      - '" + values[2] + "'\n"), name + " must be only in " + values[2]);
            assertTrue(entry.contains("Info:") && entry.contains("Description:"), name + " needs Info and a Description");
        });
    }

    @Test
    void configShipsEveryNewTunableAtItsRecordDefault() throws IOException {
        final String yaml = read(ENCHANTMENTS_YML);

        assertEquals("1.0", value(yaml, "DoubleStrike", "Cooldown-Seconds"));
        assertEquals("6.0", value(yaml, "IceAspect", "Cooldown-Seconds"));
        assertEquals("2.0", value(yaml, "Inversion", "Cooldown-Seconds"));
        assertEquals("[1.0, 2.0, 2.0, 3.0]", value(yaml, "Inversion", "Heal"));
        assertEquals("4.0", value(yaml, "Disintegrate", "Damage-Per-Point"));
        assertEquals("4", value(yaml, "Disintegrate", "Cap-Per-Piece"));
        assertEquals("0.25", value(yaml, "Disintegrate", "Multiplier-Per-Tier"));
        assertEquals("5.0", value(yaml, "Disintegrate", "Duration-Seconds"));
        assertEquals("4.0", value(yaml, "Greatsword", "Bonus-Per-Level-PP"));

        assertEquals(DoubleStrikeSettings.DEFAULTS.cooldownSeconds(),
                Double.parseDouble(value(yaml, "DoubleStrike", "Cooldown-Seconds")), EPS);
        assertEquals(IceAspectSettings.DEFAULTS.cooldownSeconds(),
                Double.parseDouble(value(yaml, "IceAspect", "Cooldown-Seconds")), EPS);
        assertEquals(InversionSettings.DEFAULTS.cooldownSeconds(),
                Double.parseDouble(value(yaml, "Inversion", "Cooldown-Seconds")), EPS);
        assertEquals(DisintegrateSettings.DEFAULTS.damagePerPoint(),
                Double.parseDouble(value(yaml, "Disintegrate", "Damage-Per-Point")), EPS);
        assertEquals(DisintegrateSettings.DEFAULTS.multiplierPerTier(),
                Double.parseDouble(value(yaml, "Disintegrate", "Multiplier-Per-Tier")), EPS);
        assertEquals(DisintegrateSettings.DEFAULTS.durationMillis() / 1000.0,
                Double.parseDouble(value(yaml, "Disintegrate", "Duration-Seconds")), EPS);
        assertEquals(GreatswordSettings.DEFAULTS.bonusPerLevelPp(),
                Double.parseDouble(value(yaml, "Greatsword", "Bonus-Per-Level-PP")), EPS);
    }

    @Test
    void tuningConfigReadsEveryNewKeyThroughItsValidatedSettings() throws IOException {
        final String tuning = read(TUNING_SOURCE);

        for (final String key : List.of(
                "CosmicEnchants.DoubleStrike.Cooldown-Seconds",
                "CosmicEnchants.IceAspect.Cooldown-Seconds",
                "CosmicEnchants.Inversion.Cooldown-Seconds", "CosmicEnchants.Inversion.Heal",
                "CosmicEnchants.Disintegrate.Damage-Per-Point", "CosmicEnchants.Disintegrate.Cap-Per-Piece",
                "CosmicEnchants.Disintegrate.Multiplier-Per-Tier", "CosmicEnchants.Disintegrate.Duration-Seconds",
                "CosmicEnchants.Greatsword.Bonus-Per-Level-PP")) {
            assertTrue(tuning.contains("\"" + key + "\"")
                    || tuning.contains("values.number(\"" + key.substring("CosmicEnchants.".length()) + "\""),
                    "TuningConfig must read " + key);
        }

        for (final String settings : List.of("DoubleStrikeSettings", "IceAspectSettings", "InversionSettings", "DisintegrateSettings", "GreatswordSettings")) {
            assertTrue(tuning.contains(settings + ".validated("), "TuningConfig must validate " + settings);
        }
    }

    // ---- Listener behaviour, guarded by reading the source ----

    @Test
    void doubleStrikeUsesTheCapturedBaseDamageAndDefersTheSecondHitToMonitor() throws IOException {
        final String sword = read(SWORD_SOURCE);
        final String damage = method(sword, "onPlayerDamage");
        final String duel = method(sword, "applyDuelEnchants");

        assertTrue(damage.contains("final double baseDamage = HitAccumulator.doubleStrikeBase(event);"),
                "the base damage comes from before Rage, or the current base when Rage did not multiply");

        assertTrue(damage.contains("applyDuelEnchants(event, damager, en, item, enchantments, baseDamage);"),
                "the captured base damage reaches the duel layer");

        // HIGHEST only records the pending hit; MONITOR queues the separate second hit.
        assertFalse(duel.contains("SyntheticHit.damage("), "the HIGHEST stage must not damage directly");
        assertTrue(duel.contains("doubleStrikeLevel > 0 && !DOUBLE_STRIKE_SECOND_HIT.get()"),
                "the second hit must not queue another Double Strike");
        assertTrue(duel.contains("final UUID attackerId = damager.getUniqueId();"));
        assertTrue(duel.contains("this.pendingDoubleStrike.put(event, new PendingStrike(attackerId, baseDamage));"));
        assertTrue(duel.contains("baseDamage > 0.0"), "an empty hit cannot proc");
        assertTrue(duel.contains("TuningConfig.doubleStrike()"));
        assertTrue(duel.contains("doubleStrike.onCooldown("));
        assertFalse(duel.contains("doubleStrike.claim("));

        // The roll must pass before the proc can reach MONITOR.
        assertTrue(duel.indexOf("EnchantUtils.isEventActive(CEnchantments.DOUBLE_STRIKE, damager, item, enchantments)")
                        < duel.indexOf("this.pendingDoubleStrike.put("),
                "only a successful use-event roll is queued");

        final int rageBreak = damage.indexOf("new RageBreakEvent(");
        final int resolve = damage.indexOf("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)");
        assertTrue(rageBreak >= 0 && resolve > rageBreak && damage.indexOf("final Player damager = hit.attacker();") > resolve);
        assertTrue(damage.contains("EventUtils.isIgnoredUUID(event.getDamager().getUniqueId())")
                && damage.contains("EventUtils.isIgnoredUUID(damager.getUniqueId())"));
        assertFalse(duel.contains("event.getCause()"), "both deliveries reach the duel layer");
    }

    @Test
    void doubleStrikeMonitorDropsACancelledOrEmptyHitAndSchedulesASeparateSecondHit() throws IOException {
        final String sword = read(SWORD_SOURCE);
        final String body = method(sword, "onDoubleStrikeResolved");

        assertTrue(body.contains("this.pendingDoubleStrike.remove(event);"), "the entry is removed unconditionally");
        final int reject = body.indexOf("strike == null || event.isCancelled() || !(event.getFinalDamage() > 0.0)");
        final int claim = body.indexOf("doubleStrike.claim(");
        final int schedule = body.indexOf("victim.getScheduler().runDelayed(");
        assertTrue(body.contains("doubleStrike.claim(this.doubleStrikeCooldowns, strike.attackerId(), now)"));
        assertTrue(reject >= 0 && reject < claim && claim < schedule);
        assertTrue(body.contains("strike.amount() * DoubleStrikeSettings.SECOND_HIT_FRACTION"),
                "the separate hit carries half the captured base damage");
        final int damage = body.indexOf("victim.damage(amount, attacker);");
        assertTrue(schedule >= 0 && schedule < damage, "the second hit runs from the next-tick scheduler task");
        assertTrue(body.contains("}, null, 1L);"), "the second hit is delayed one tick");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(victim)") && body.contains("Bukkit.isOwnedByCurrentRegion(attacker)"),
                "the task checks both Folia regions");
        assertTrue(body.contains("this.support.isFriendly(attacker, victim)"));
        assertTrue(body.contains("attacker.isOnline()") && body.contains("attacker.isDead()")
                && body.contains("victim.isDead()"), "both entities must still be alive and online");
        assertTrue(body.contains("victim.setNoDamageTicks(0)"), "the hurt window is cleared for the scripted hit");
        assertTrue(body.contains("DOUBLE_STRIKE_SECOND_HIT.set(Boolean.TRUE)"));
        assertTrue(body.contains("DOUBLE_STRIKE_SECOND_HIT.remove()"));
        assertTrue(body.contains("IllegalPluginAccessException"));
        assertTrue(sword.contains("ThreadLocal<Boolean> DOUBLE_STRIKE_SECOND_HIT"));
        assertFalse(body.contains("event.setDamage("), "the second hit is not folded into the same event");
        assertFalse(body.contains("SyntheticHit.damage("), "the second hit is a real damage call, not synthetic");
        assertFalse(body.contains("EventUtils.addIgnoredEvent("), "the second hit must not suppress on-hit enchants");
    }

    @Test
    void inversionCancelsOnlyADirectMeleeHitOnTheOwningRegion() throws IOException {
        final String source = read(INVERSION_SOURCE);
        final String body = method(source, "onInversion");

        assertTrue(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n    public void onInversion"),
                "HIGHEST with ignoreCancelled, early enough to cancel");
        assertFalse(read(SWORD_SOURCE).contains("public void onInversion"),
                "Inversion lives in its own listener so it runs before the sword damage handler");
        assertTrue(read(PLUGIN_SOURCE).contains("new InversionListener()"), "the listener is registered");
        assertTrue(read(PLUGIN_SOURCE).indexOf("new BlockListener()") < read(PLUGIN_SOURCE).indexOf("new InversionListener()"),
                "Inversion is registered next to Block, before SwordEnchantments");

        assertTrue(body.contains("if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;"));
        assertTrue(body.contains("EntityDamageEvent.DamageCause.ENTITY_ATTACK")
                && body.contains("EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK"), "direct melee only");
        assertFalse(body.contains("PROJECTILE"), "a projectile must never proc Inversion");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(victim)") && body.contains("Bukkit.isOwnedByCurrentRegion(attacker)"));
        assertTrue(body.contains("this.support.isFriendly(player, victim)"), "an ally's hit never procs it");
        assertTrue(body.contains("EnchantUtils.isEventActive(CEnchantments.INVERSION, victim, item, enchantments)"));
        assertTrue(body.contains("inversion.healedHealth(level, victim.getHealth(), maxHealth.getValue())"),
                "the heal is clamped by the settings record");

        // A zero-damage event must not spend the cooldown or heal.
        assertTrue(body.contains("if (!(event.getDamage() > 0.0)) return;"), "a hit that deals nothing never procs");

        // The cancel must come after every guard, never before them.
        final int cancel = body.indexOf("event.setCancelled(true)");

        assertTrue(cancel > body.indexOf("if (level < 1) return;"), "the cancel must follow the level guard");
        assertTrue(cancel > body.indexOf("EnchantUtils.isEventActive(CEnchantments.INVERSION"), "the cancel must follow the roll");
        assertTrue(cancel > body.indexOf("Bukkit.isOwnedByCurrentRegion(victim)"), "the cancel must follow the ownership guards");
        assertTrue(cancel > body.indexOf("if (!(event.getDamage() > 0.0)) return;"), "the cancel must follow the damage guard");
    }

    @Test
    void disintegrateAppliesVulnerabilityAtMonitorWithoutDirectWear() throws IOException {
        final String sword = read(SWORD_SOURCE);
        final String body = method(sword, "onDisintegrate");

        assertTrue(sword.contains("@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)\n    public void onDisintegrate"),
                "MONITOR so the tier is based on the finalized pre-armor damage");
        assertTrue(body.contains("!(finalDamage > 0.0) || !Double.isFinite(finalDamage)"), "a hit that did no damage inflicts no debuff");
        assertTrue(body.contains("event.getEntity() instanceof Player victim")
                && body.contains("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)")
                && body.contains("final Player damager = hit.attacker();"));
        assertTrue(body.contains("ds.points(event.getDamage())"), "tier scales with pre-armor damage");
        assertFalse(body.contains("ds.points(event.getFinalDamage())"));
        assertTrue(body.contains("this.support.isFriendly(damager, victim)"));
        assertTrue(body.contains("this.plugin.getDurabilityModule()"));
        assertTrue(body.contains("durability.applyVulnerability(victim.getUniqueId(), ds.multiplierFactor(tier), tier, ds.durationMillis())"));
        assertFalse(sword.contains("private void wearArmor("), "direct armor wear helper must be removed");
    }

    @Test
    void shackleCancelsKnockbackOnSpawnerMobsOnly() throws IOException {
        final String body = method(read(SHACKLE_SOURCE), "onKnockback");
        final String support = read(SHACKLE_SUPPORT_SOURCE);

        // Plan #45 keys on the spawner tag, with the vanilla reason only as a fallback.
        assertTrue(body.contains("ShackleSupport.isSpawnerMob(victim)"), "the tag decides, not the live reason");
        assertFalse(body.contains("getEntitySpawnReason"), "the listener no longer reads the spawn reason itself");
        assertTrue(support.contains("entity.getPersistentDataContainer().has(SPAWNER_KEY, PersistentDataType.BYTE)"),
                "the tag is read first");
        assertTrue(support.contains("entity.getEntitySpawnReason() == SpawnReason.SPAWNER"),
                "an untagged mob still matches its vanilla spawn reason");
        assertTrue(support.contains("getPersistentDataContainer().set(SPAWNER_KEY, PersistentDataType.BYTE"),
                "the spawner lane can tag a mob");

        assertTrue(body.contains("source instanceof Projectile projectile ? projectile.getShooter() : source")
                && body.contains("attacker instanceof Player wielder"), "only the wielder's knockback");
        assertTrue(body.contains("WeaponHit.arrow(arrow, this.books, this.bowUtils)")
                && body.contains("WeaponHit.melee(wielder, this.books)"), "knockback resolves melee and ranged shots through WeaponHit");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(wielder)") && body.contains("Bukkit.isOwnedByCurrentRegion(victim)"));
        assertTrue(body.contains("ShackleSupport.suppressesKnockback(victim, hit.attacker(), hit.weapon(), hit.enchantments())"));
        assertTrue(support.contains("EnchantUtils.isEventActive(CEnchantments.SHACKLE, wielder, weapon, enchantments)"));
        assertTrue(body.contains("event.setCancelled(true)"));

        // The spawner and source guards must both come before the cancel.
        final int cancel = body.indexOf("event.setCancelled(true)");

        assertTrue(body.indexOf("ShackleSupport.isSpawnerMob(victim)") < cancel,
                "the spawner guard must precede the cancel");
        assertTrue(body.indexOf("attacker instanceof Player wielder") < cancel,
                "the source guard must precede the cancel");
        assertTrue(read(PLUGIN_SOURCE).contains("new ShackleListener()"), "the listener is registered");

        // Obliterate sets a velocity by hand, which never fires the knockback event, so
        // it asks the same rule before pushing a spawner mob.
        final String damage = method(read(SWORD_SOURCE), "onPlayerDamage");

        assertTrue(damage.contains("ShackleSupport.suppressesKnockback(en, damager, item, enchantments)"),
                "Obliterate honours Shackle without the knockback event");
    }

    @Test
    void bothCooldownMapsAreClearedOnQuitDeathAndWorldChange() throws IOException {
        final String sword = read(SWORD_SOURCE);
        final String inversion = read(INVERSION_SOURCE);

        assertTrue(method(sword, "onQuit").contains("this.doubleStrikeCooldowns.remove("));
        assertTrue(method(sword, "onQuit").contains("this.iceAspectCooldowns.remove("));
        assertTrue(method(inversion, "onQuit").contains("this.inversionCooldowns.remove("));

        assertTrue(method(sword, "onPlayerDeath").contains("this.doubleStrikeCooldowns.remove("),
                "a respawn starts a fresh Double Strike window");
        assertTrue(method(sword, "onPlayerDeath").contains("this.iceAspectCooldowns.remove("),
                "a respawn starts a fresh Ice Aspect window");
        assertTrue(method(inversion, "onDeath").contains("this.inversionCooldowns.remove("),
                "a respawn starts a fresh Inversion window");

        assertTrue(method(sword, "onWorldChange").contains("this.doubleStrikeCooldowns.remove("));
        assertTrue(method(sword, "onWorldChange").contains("this.iceAspectCooldowns.remove("));
        assertTrue(method(inversion, "onWorldChange").contains("this.inversionCooldowns.remove("));

        // A reload publishes a new settings record, and the first proc under it drops
        // the cooldowns claimed under the old one.
        assertTrue(method(sword, "applyDuelEnchants").contains("doubleStrike != this.doubleStrikeSettings"));
        assertTrue(method(sword, "applyDuelEnchants").contains("this.doubleStrikeCooldowns.clear()"));
        assertTrue(method(sword, "onPlayerDamage").contains("iceAspect != this.iceAspectSettings"));
        assertTrue(method(sword, "onPlayerDamage").contains("this.iceAspectCooldowns.clear()"));
        assertTrue(method(inversion, "onInversion").contains("inversion != this.inversionSettings"));
        assertTrue(method(inversion, "onInversion").contains("this.inversionCooldowns.clear()"));

        final String damage = method(sword, "onPlayerDamage");
        final int cooldown = damage.indexOf("!iceAspect.onCooldown(");
        final int roll = damage.indexOf("EnchantUtils.isEventActive(CEnchantments.ICE_ASPECT");
        final int claim = damage.indexOf("iceAspect.claim(");
        final int effect = damage.indexOf("new PotionEffect(PotionEffectType.SLOWNESS, IceAspectSettings.DURATION_TICKS, iceAspectLevel)");

        assertTrue(cooldown > 0 && roll > cooldown && claim > roll && effect > claim,
                "Ice Aspect skips the roll on cooldown and claims only after a successful roll");
    }

    // ---- helpers ----

    private static void assertChance(final String yaml, final String name, final int base, final int increase) {
        final Matcher chance = Pattern.compile("(?s)Chance-System:\\s*Base: (\\d+)\\s*Increase: (\\d+)").matcher(entry(yaml, name));

        assertTrue(chance.find(), name + " must declare Base/Increase");
        assertEquals(base, Integer.parseInt(chance.group(1)), name + " Base");
        assertEquals(increase, Integer.parseInt(chance.group(2)), name + " Increase");
    }

    /**
     * The text of one top-level Enchantments.yml entry, up to the next
     * "#Do not change this line." marker (or the end of the file).
     */
    private static String entry(final String yaml, final String name) {
        final Matcher start = Pattern.compile("(?m)^  " + Pattern.quote(name) + ":\\s*$").matcher(yaml);

        assertTrue(start.find(), "Enchantments.yml must define " + name);

        final int from = start.end();
        final int to = yaml.indexOf("#Do not change this line.", from);

        return to < 0 ? yaml.substring(from) : yaml.substring(from, to);
    }

    /**
     * The value of one key inside one enchant's Tuning block in Enchantments.yml.
     */
    private static String value(final String yaml, final String block, final String key) {
        final String enchant = TuningConfig.sectionKeys().get(block);

        assertNotNull(enchant, "no enchant key for tuning block " + block);

        final Matcher start = Pattern.compile("(?m)^  " + Pattern.quote(enchant) + ":[ \\t]*$").matcher(yaml);

        assertTrue(start.find(), "Enchantments.yml must define " + enchant);

        final Matcher next = Pattern.compile("(?m)^  [^ #]").matcher(yaml);
        final int from = start.end();
        final int to = next.find(from) ? next.start() : yaml.length();

        final Matcher line = Pattern.compile("(?m)^      " + Pattern.quote(key) + ": (.+?)\\s*$").matcher(yaml.substring(from, to));

        assertTrue(line.find(), "Enchantments.yml must define " + enchant + ".Tuning." + key);

        return line.group(1);
    }

    private static String between(final String source, final String from, final String to) {
        final int start = source.indexOf(from);
        final int end = source.indexOf(to, start);

        assertTrue(start >= 0, "missing " + from);
        assertTrue(end > start, "missing " + to + " after " + from);

        return source.substring(start, end);
    }

    /**
     * The source of one method, from its declaration to its closing brace at four-space indent.
     */
    private static String method(final String source, final String name) {
        final Matcher start = Pattern.compile("(?m)^    (?:public |private )?(?:static )?\\w+ " + Pattern.quote(name) + "\\(").matcher(source);

        assertTrue(start.find(), "SwordEnchantments must declare " + name);

        final int end = source.indexOf("\n    }\n", start.start());

        assertTrue(end > 0, "could not find the end of " + name);

        return source.substring(start.start(), end + 6);
    }

    // ---- Insomnia: sword proc, no worn effects, no retaliation ----

    @Test
    void insomniaAcceptsEnemyPlayerHitsIncludingProjectilesButNotSweeps() throws IOException {
        assertTrue(read(ENUM_SOURCE).contains("INSOMNIA(\"Insomnia\", \"Sword\", 10, 5)"));

        final String sword = read(SWORD_SOURCE);
        final String damage = method(sword, "onPlayerDamage");
        assertTrue(damage.contains("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)"));
        assertTrue(damage.contains("this.support.isFriendly(damager, en)"));
        assertTrue(damage.contains("en instanceof Player && !en.equals(damager) && event.getCause() != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK"));
        assertFalse(damage.contains("DamageCause.ENTITY_ATTACK") || damage.contains("WeaponHit.Delivery.MELEE"));
        assertTrue(damage.matches("(?s).*HitAccumulator\\.finalDamage\\(event\\) > 0\\.0\\s*&&\\s*isDebuffActive\\(CEnchantments\\.INSOMNIA.*"),
                "positive damage before checking cooldown or rolling the proc");
        assertFalse(sword.contains("isInsomniaWeapon"), "held item material is not an activation gate");
        assertTrue(sword.contains("PotionEffectType.SLOWNESS, INSOMNIA_TICKS, INSOMNIA_AMPLIFIER"));
        assertTrue(sword.contains("PotionEffectType.MINING_FATIGUE, INSOMNIA_TICKS, INSOMNIA_AMPLIFIER"));
        assertTrue(sword.contains("PotionEffectType.NAUSEA, INSOMNIA_TICKS, 0"));
        assertEquals(60, 3 * 20);
        assertTrue(sword.contains("INSOMNIA_TICKS = 3 * 20"));

        final var type = org.bukkit.Material.DIAMOND_SWORD;
        assertTrue(type.name().endsWith("_SWORD"));
        assertFalse(org.bukkit.Material.DIAMOND_CHESTPLATE.name().endsWith("_SWORD"));
    }

    @Test
    void swordMovementDebuffsUseAttackerCooldownsAndClearWithCombatState() throws IOException {
        final String sword = read(SWORD_SOURCE);
        final String damage = method(sword, "onPlayerDamage");
        for (final String enchant : List.of("PARALYZE", "TRAP", "INSOMNIA")) {
            assertTrue(damage.contains("isDebuffActive(CEnchantments." + enchant + ","), enchant);
        }
        for (final String enchant : List.of("BLIND", "POISON", "FAMISHED")) {
            assertTrue(damage.contains("EnchantUtils.isEventActive(CEnchantments." + enchant + ","), enchant);
            assertFalse(damage.contains("isDebuffActive(CEnchantments." + enchant + ","), enchant);
        }
        assertTrue(method(sword, "isDebuffActive").contains("tryProc(attacker.getUniqueId()"));
        for (final String handler : List.of("onQuit", "onWorldChange", "onPlayerDeath")) {
            assertTrue(method(sword, handler).contains("debuffCooldown.clear("), handler);
        }
    }

    @Test
    void insomniaNoLongerWorksFromArmor() throws IOException {
        final String armor = read("src/main/java/dev/sypherxn/customenchantments/paper/enchantments/ArmorEnchantments.java");
        assertFalse(armor.contains("isEventActive(CEnchantments.INSOMNIA"), "retaliation removed");
        assertFalse(armor.contains("LEGACY_INSOMNIA_EFFECTS"), "no automatic potion cleanup");

        assertFalse(read("src/main/java/dev/sypherxn/customenchantments/paper/api/CustomManager.java")
                .contains("CEnchantments.INSOMNIA"), "no worn potion map entry");

        final String yml = read(ENCHANTMENTS_YML);
        final int start = yml.indexOf("\n  Insomnia:");
        final String block = yml.substring(start, yml.indexOf("#Do not change this line.", start));
        assertTrue(block.contains("Enchantment-Type: 'Sword'"));
        assertTrue(block.contains("MaxPower: 1"));
        assertTrue(block.contains("Base: 10") && block.contains("Increase: 5"));
        assertFalse(block.contains("Armor"));
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
