package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.utils.CurseSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DebuffCooldown;
import dev.sypherxn.customenchantments.paper.api.utils.DestructionSettings;
import dev.sypherxn.customenchantments.paper.api.utils.FeignDeathSettings;
import dev.sypherxn.customenchantments.paper.api.utils.PlagueCarrierSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SpiritsSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.enchantments.ArmorEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.ArmorEnchantments.CurseEffect;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Curse, Destruction, Plague Carrier and Feign Death: pure tables, predicates
 * and source guards. No Bukkit is loaded.
 */
class ArmorTriggeredLogicTest {

    private static final UUID WEARER = new UUID(0, 3);
    private static final UUID OTHER = new UUID(0, 4);
    private static final long SECOND = 1_000_000_000L;
    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";
    private static final String ARMOR = JAVA + "enchantments/ArmorEnchantments.java";
    private static final String FEIGN = JAVA + "enchantments/ArmorFeignDeath.java";
    private static final String PLAGUE = JAVA + "enchantments/ArmorPlagueBursts.java";

    // ---------------------------------------------------------------------------------------------
    // Curse: Mining Fatigue on the attacker
    // ---------------------------------------------------------------------------------------------

    @Test
    void curseDurationAndAmplifierFollowTheLevelTables() {
        final CurseSettings settings = CurseSettings.DEFAULTS;
        final int[] ticks = {60, 80, 100, 120, 140};
        final int[] amplifier = {0, 0, 0, 1, 1};

        for (int level = 1; level <= ticks.length; level++) {
            assertEquals(ticks[level - 1], settings.durationTicks(level), "level " + level);
            assertEquals(amplifier[level - 1], settings.amplifier(level), "level " + level);
        }

        assertEquals(0, settings.durationTicks(0));
        assertEquals(0, settings.amplifier(0));
        assertEquals(140, settings.durationTicks(99), "a level past V reads the top entry");
    }

    @Test
    void curseNeverDowngradesAMiningFatigueTheAttackerAlreadyHas() {
        assertTrue(CurseSettings.shouldApply(-1, 0, 0, 60), "no current effect: always applied");
        assertTrue(CurseSettings.shouldApply(0, 200, 1, 60), "a stronger amplifier wins even when shorter");
        assertFalse(CurseSettings.shouldApply(1, 20, 0, 600), "a weaker amplifier never replaces a stronger one");
        assertTrue(CurseSettings.shouldApply(0, 20, 0, 60), "same amplifier: a longer one refreshes");
        assertFalse(CurseSettings.shouldApply(0, 60, 0, 60), "same amplifier and length: left alone");
        assertFalse(CurseSettings.shouldApply(0, 100, 0, 60), "same amplifier, shorter: left alone");
        assertFalse(CurseSettings.shouldApply(-1, 0, 0, 0), "a zero-length effect is never applied");
    }

    @Test
    void curseCooldownMatchesFrozensSharedWindow() {
        // DebuffCooldown multiplies its tick argument by 100 ms, so ten ticks per second: 6 s is 60.
        assertEquals(60, CurseSettings.DEFAULTS.debuffWindowTicks());
        assertEquals(6000L, CurseSettings.DEFAULTS.debuffWindowTicks() * 100L, "the window DebuffCooldown derives is 6 s, Frozen's");
        assertEquals(0, new CurseSettings(CurseSettings.DEFAULTS.durationSeconds(), CurseSettings.DEFAULTS.amplifier(), 0.0).debuffWindowTicks());
    }

    @Test
    void curseRejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> new CurseSettings(List.of(3.0), List.of(0.0), 6.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CurseSettings(List.of(3.0, 4.0, 5.0, 6.0, 7.0), List.of(0.0, 0.0, 0.0, 0.0, 11.0), 6.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CurseSettings(List.of(0.0, 4.0, 5.0, 6.0, 7.0), List.of(0.0, 0.0, 0.0, 1.0, 1.0), 6.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CurseSettings(List.of(3.0, 4.0, 5.0, 6.0, 7.0), List.of(0.0, 0.0, 0.0, 1.0, 1.0), -1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CurseSettings(List.of(3.0, 4.0, 5.0, 6.0, 7.0), List.of(0.0, 0.0, 0.0, 1.0, 1.0), 601.0));
    }

    @Test
    void curseHitsTheAttackerOnlyAndLeavesTheWearerAlone() {
        final Player wearer = stubWearer(WEARER);
        final Player otherWearer = stubWearer(OTHER);
        final LivingEntity attacker = stubAttacker(new AtomicBoolean(true), new AtomicBoolean(false));
        final DebuffCooldown<String> cooldown = new DebuffCooldown<>();
        final AtomicInteger rolls = new AtomicInteger();
        final List<LivingEntity> preRollTargets = new ArrayList<>();
        final List<LivingEntity> scheduledTargets = new ArrayList<>();
        final List<LivingEntity> ownerReadTargets = new ArrayList<>();
        final List<Map.Entry<LivingEntity, CurseEffect>> applied = new ArrayList<>();

        assertTrue(ArmorEnchantments.tryCurseProc(wearer, attacker, CurseSettings.DEFAULTS, 4, cooldown, "Curse",
                () -> false,
                target -> { preRollTargets.add(target); return null; },
                () -> rolls.incrementAndGet() > 0,
                (target, task) -> { scheduledTargets.add(target); task.run(); },
                target -> { ownerReadTargets.add(target); return null; },
                (target, effect) -> applied.add(Map.entry(target, effect))));

        assertEquals(1, rolls.get());
        assertEquals(1, preRollTargets.size());
        assertSame(attacker, preRollTargets.get(0), "pre-roll check reads the attacker, never the wearer");
        assertEquals(1, scheduledTargets.size());
        assertSame(attacker, scheduledTargets.get(0), "effect application is scheduled on the attacker");
        assertEquals(1, ownerReadTargets.size());
        assertSame(attacker, ownerReadTargets.get(0), "owner check reads the attacker, never the wearer");
        assertEquals(1, applied.size());
        assertSame(attacker, applied.get(0).getKey(), "the attacker receives Mining Fatigue; the wearer is untouched");
        assertEquals(new CurseEffect(1, 120), applied.get(0).getValue(), "Curse IV applies Mining Fatigue II for 6 s");

        // Second hit inside the 6 s shared cooldown skips pre-roll read, roll and effect.
        assertFalse(ArmorEnchantments.tryCurseProc(wearer, attacker, CurseSettings.DEFAULTS, 4, cooldown, "Curse",
                () -> false,
                target -> { preRollTargets.add(target); return null; },
                () -> rolls.incrementAndGet() > 0,
                (target, task) -> { scheduledTargets.add(target); task.run(); },
                target -> { ownerReadTargets.add(target); return null; },
                (target, effect) -> applied.add(Map.entry(target, effect))));

        assertEquals(1, rolls.get(), "a cooling-down wearer never rolls");
        assertEquals(1, preRollTargets.size(), "cooldown gates before reading attacker state");
        assertEquals(1, applied.size());

        // Another wearer keeps an independent cooldown window.
        assertTrue(ArmorEnchantments.tryCurseProc(otherWearer, attacker, CurseSettings.DEFAULTS, 1, cooldown, "Curse",
                () -> false,
                target -> null,
                () -> rolls.incrementAndGet() > 0,
                (target, task) -> task.run(),
                target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(2, applied.size());
        assertSame(attacker, applied.get(1).getKey());
        assertEquals(new CurseEffect(0, 60), applied.get(1).getValue(), "Curse I applies Mining Fatigue I for 3 s");

        assertTrue(Arrays.stream(ArmorEnchantments.class.getDeclaredFields())
                        .noneMatch(field -> field.getName().equals("curseRuns")),
                "the old always-on health-cut ticker is gone");
        assertTrue(Arrays.stream(ArmorEnchantments.class.getDeclaredMethods())
                        .noneMatch(method -> method.getName().equals("startCurse") || method.getName().equals("tickCurse")),
                "the old always-on health-cut ticker is gone");
    }

    @Test
    void curseNoOpSkipsRollAndDoesNotSpendCooldown() {
        final Player wearer = stubWearer(WEARER);
        final LivingEntity attacker = stubAttacker(new AtomicBoolean(true), new AtomicBoolean(false));
        final DebuffCooldown<String> cooldown = new DebuffCooldown<>();
        final Map<LivingEntity, CurseEffect> current = new HashMap<>();
        final AtomicInteger rolls = new AtomicInteger();
        final List<Map.Entry<LivingEntity, CurseEffect>> applied = new ArrayList<>();

        // Curse III is amplifier 0, 100 ticks: stronger amplifier or equal-or-longer duration is a no-op.
        current.put(attacker, new CurseEffect(1, 20));
        assertFalse(ArmorEnchantments.tryCurseProc(wearer, attacker, CurseSettings.DEFAULTS, 3, cooldown, "Curse",
                () -> false, current::get, () -> rolls.incrementAndGet() > 0,
                (target, task) -> task.run(), current::get,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(0, rolls.get(), "a stronger existing Mining Fatigue skips the roll");
        assertTrue(applied.isEmpty());

        current.put(attacker, new CurseEffect(0, 100));
        assertFalse(ArmorEnchantments.tryCurseProc(wearer, attacker, CurseSettings.DEFAULTS, 3, cooldown, "Curse",
                () -> false, current::get, () -> rolls.incrementAndGet() > 0,
                (target, task) -> task.run(), current::get,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(0, rolls.get(), "an equal-or-longer existing Mining Fatigue skips the roll");
        assertTrue(applied.isEmpty());

        // Because neither no-op spent the cooldown, a shorter effect immediately rolls and applies.
        current.put(attacker, new CurseEffect(0, 40));
        assertTrue(ArmorEnchantments.tryCurseProc(wearer, attacker, CurseSettings.DEFAULTS, 3, cooldown, "Curse",
                () -> false, current::get, () -> rolls.incrementAndGet() > 0,
                (target, task) -> task.run(), current::get,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(1, rolls.get());
        assertEquals(1, applied.size());
        assertSame(attacker, applied.get(0).getKey());
        assertEquals(new CurseEffect(0, 100), applied.get(0).getValue());

        // A missed chance roll also releases the cooldown slot.
        final Player otherWearer = stubWearer(OTHER);
        assertFalse(ArmorEnchantments.tryCurseProc(otherWearer, attacker, CurseSettings.DEFAULTS, 3, cooldown, "Curse",
                () -> false, target -> null, () -> false,
                (target, task) -> task.run(), target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(1, applied.size());
        assertTrue(ArmorEnchantments.tryCurseProc(otherWearer, attacker, CurseSettings.DEFAULTS, 3, cooldown, "Curse",
                () -> false, target -> null, () -> true,
                (target, task) -> task.run(), target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(2, applied.size());
    }

    @Test
    void curseRechecksAttackerStateOnOwnerRegionAndRespectsReload() {
        final Player wearer = stubWearer(WEARER);
        final AtomicBoolean valid = new AtomicBoolean(true);
        final AtomicBoolean dead = new AtomicBoolean(false);
        final LivingEntity attacker = stubAttacker(valid, dead);
        final DebuffCooldown<String> cooldown = new DebuffCooldown<>();
        final Map<LivingEntity, CurseEffect> ownerEffects = new HashMap<>();
        final List<Runnable> queued = new ArrayList<>();
        final AtomicInteger ownerReads = new AtomicInteger();
        final List<Map.Entry<LivingEntity, CurseEffect>> applied = new ArrayList<>();

        // Off-region or un-debuffed at roll time, but attacker gains stronger Mining Fatigue before owner task runs.
        assertTrue(ArmorEnchantments.tryCurseProc(wearer, attacker, CurseSettings.DEFAULTS, 1, cooldown, "Curse",
                () -> false, target -> null, () -> true,
                (target, task) -> queued.add(task),
                target -> { ownerReads.incrementAndGet(); return ownerEffects.get(target); },
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(1, queued.size());
        ownerEffects.put(attacker, new CurseEffect(1, 60));
        queued.get(0).run();
        assertEquals(1, ownerReads.get());
        assertTrue(applied.isEmpty(), "re-checking on the attacker's region prevents downgrading a stronger effect");

        // Dead attacker when the scheduled task executes is skipped before reading or applying effects.
        final Player otherWearer = stubWearer(OTHER);
        assertTrue(ArmorEnchantments.tryCurseProc(otherWearer, attacker, CurseSettings.DEFAULTS, 1, cooldown, "Curse",
                () -> false, target -> null, () -> true,
                (target, task) -> queued.add(task),
                target -> { ownerReads.incrementAndGet(); return null; },
                (target, effect) -> applied.add(Map.entry(target, effect))));
        dead.set(true);
        queued.get(1).run();
        assertEquals(1, ownerReads.get(), "a dead attacker skips effect reads and writes");
        assertTrue(applied.isEmpty());

        // Null level and stale reload epochs abort without rolling or spending cooldown.
        dead.set(false);
        final Player reloadWearer = stubWearer(new UUID(0, 99));
        final AtomicBoolean stale = new AtomicBoolean(true);
        final AtomicInteger rolls = new AtomicInteger();
        assertFalse(ArmorEnchantments.tryCurseProc(reloadWearer, attacker, CurseSettings.DEFAULTS, null, cooldown, "Curse",
                () -> false, target -> null, () -> rolls.incrementAndGet() > 0,
                (target, task) -> task.run(), target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertFalse(ArmorEnchantments.tryCurseProc(reloadWearer, attacker, CurseSettings.DEFAULTS, 1, cooldown, "Curse",
                stale::get, target -> null, () -> rolls.incrementAndGet() > 0,
                (target, task) -> task.run(), target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(0, rolls.get());

        // A reload triggered during the roll aborts and does not lock the cooldown.
        stale.set(false);
        assertFalse(ArmorEnchantments.tryCurseProc(reloadWearer, attacker, CurseSettings.DEFAULTS, 1, cooldown, "Curse",
                stale::get, target -> null, () -> { stale.set(true); return true; },
                (target, task) -> task.run(), target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertTrue(applied.isEmpty());

        stale.set(false);
        assertTrue(ArmorEnchantments.tryCurseProc(reloadWearer, attacker, CurseSettings.DEFAULTS, 1, cooldown, "Curse",
                stale::get, target -> null, () -> true,
                (target, task) -> task.run(), target -> null,
                (target, effect) -> applied.add(Map.entry(target, effect))));
        assertEquals(1, applied.size());
        assertEquals(new CurseEffect(0, 60), applied.get(0).getValue());
    }
    // ---------------------------------------------------------------------------------------------
    // Destruction
    // ---------------------------------------------------------------------------------------------

    @Test
    void destructionRollsEveryThreeSecondsForThreeHp() {
        final DestructionSettings settings = DestructionSettings.DEFAULTS;

        assertEquals(3.0, settings.cadenceSeconds());
        assertEquals(60L, settings.cadenceTicks());
        assertEquals(4.0, settings.radiusBlocks());
        assertEquals(3.0, settings.damageHp());
    }

    @Test
    void destructionSlownessShipsOffAtTwoSeconds() {
        final DestructionSettings settings = DestructionSettings.DEFAULTS;

        assertFalse(settings.applySlowness());
        assertEquals(2.0, settings.slownessSeconds());
        assertEquals(40, settings.slownessTicks());
        assertTrue(new DestructionSettings(3.0, 4.0, 3.0, true, 2.0).applySlowness());
    }

    @Test
    void destructionNeverTargetsTheWearerAlliesDeadForeignOrIgnoredEntities() {
        final DestructionSettings settings = DestructionSettings.DEFAULTS;

        assertTrue(settings.mayHit(false, false, false, true, false, 16.0), "exactly 4 blocks is inside");
        assertFalse(settings.mayHit(false, false, false, true, false, 16.01));
        assertFalse(settings.mayHit(true, false, false, true, false, 1.0), "never the wearer");
        assertFalse(settings.mayHit(false, true, false, true, false, 1.0), "never an ally");
        assertFalse(settings.mayHit(false, false, true, true, false, 1.0), "never a dead entity");
        assertFalse(settings.mayHit(false, false, false, false, false, 1.0), "never another region's entity");
        assertFalse(settings.mayHit(false, false, false, true, true, 1.0), "never an ignored entity");
    }

    @Test
    void destructionChanceMatchesTheEnumAndTheYaml() throws IOException {
        checkChanceEnchant("DESTRUCTION", "Destruction", "Helmet", "Legendary", 5, 10, 5);
    }

    // ---------------------------------------------------------------------------------------------
    // Plague Carrier
    // ---------------------------------------------------------------------------------------------

    @Test
    void plagueCreeperCountFollowsTheLevelTable() {
        final int[] expected = {1, 1, 1, 2, 2, 2, 3, 3};

        for (int level = 1; level <= expected.length; level++) {
            assertEquals(expected[level - 1], PlagueCarrierSettings.DEFAULTS.creepers(level), "level " + level);
        }

        assertEquals(0, PlagueCarrierSettings.DEFAULTS.creepers(0));
        assertEquals(0, PlagueCarrierSettings.DEFAULTS.creepers(Integer.MIN_VALUE));
        assertEquals(3, PlagueCarrierSettings.DEFAULTS.creepers(99));
    }

    @Test
    void plagueTriggersAtThirtyAndOnlyRearmsAtFifty() {
        final PlagueCarrierSettings settings = PlagueCarrierSettings.DEFAULTS;

        assertTrue(settings.triggers(6.0, 20.0), "exactly 30% must fire");
        assertFalse(settings.triggers(6.01, 20.0));
        assertTrue(settings.triggers(0.0, 20.0));
        assertFalse(settings.triggers(19.0, 0.0));

        assertFalse(settings.rearmed(9.99, 20.0), "49.95% is not above 50%");
        assertFalse(settings.rearmed(10.0, 20.0), "exactly 50% must not re-arm");
        assertTrue(settings.rearmed(10.01, 20.0), "just above 50% re-arms");

        assertEquals(30.0, settings.triggerPp());
        assertEquals(50.0, settings.rearmPp());
        assertTrue(settings.rearmPp() > settings.triggerPp(), "the re-arm cut must sit above the trigger");
    }

    @Test
    void plagueCooldownBoundaryIsSixtySecondsPerWearer() {
        final PlagueCarrierSettings settings = PlagueCarrierSettings.DEFAULTS;
        final var cooldowns = new ConcurrentHashMap<UUID, Long>();

        assertEquals(60.0, settings.cooldownSeconds());
        assertTrue(settings.claim(cooldowns, WEARER, 0));
        assertFalse(settings.claim(cooldowns, WEARER, 60 * SECOND - 1));
        assertTrue(settings.claim(cooldowns, OTHER, 60 * SECOND - 1));
        assertTrue(settings.claim(cooldowns, WEARER, 60 * SECOND));
        assertFalse(settings.claim(cooldowns, WEARER, 60 * SECOND + 1));
    }

    @Test
    void plagueBurstIsAVisualOnlyBlastWithAPoisonRing() {
        final PlagueCarrierSettings settings = PlagueCarrierSettings.DEFAULTS;

        assertEquals(4.0, settings.fuseSeconds());
        assertEquals(80L, settings.fuseTicks());
        assertEquals(3.0, settings.explosionRadius());
        assertEquals(4.0, settings.explosionDamageHp());
        assertEquals(4.0, settings.poisonRadius());
        assertEquals(80, settings.poisonTicks());

        assertTrue(settings.withinPoison(16.0), "exactly 4 blocks is poisoned");
        assertFalse(settings.withinPoison(16.01));
        assertFalse(settings.withinPoison(-1.0), "a foreign entity has no distance here");
    }

    // ---------------------------------------------------------------------------------------------
    // Feign Death
    // ---------------------------------------------------------------------------------------------

    @Test
    void feignTriggersAtOrBelowTwentyFivePercent() {
        final FeignDeathSettings settings = FeignDeathSettings.DEFAULTS;

        assertTrue(settings.triggers(5.0, 20.0), "exactly 25% must trigger");
        assertFalse(settings.triggers(5.01, 20.0), "above 25% must not trigger");
        assertTrue(settings.triggers(0.0, 20.0));
        assertTrue(settings.triggers(-3.0, 20.0));
        assertFalse(settings.triggers(1.0, 0.0));
    }

    @Test
    void feignHitCounterFollowsTheLevelTable() {
        final FeignDeathSettings settings = FeignDeathSettings.DEFAULTS;
        final int[] expected = {1, 2, 3, 4};

        for (int level = 1; level <= expected.length; level++) {
            assertEquals(expected[level - 1], settings.hitsToEnd(level), "level " + level);
        }

        assertEquals(0, settings.hitsToEnd(0));
        assertEquals(4, settings.hitsToEnd(9));
        assertFalse(settings.endsAfter(3, 2));
        assertTrue(settings.endsAfter(3, 3));
        assertTrue(settings.endsAfter(3, 4));
        assertFalse(settings.endsAfter(0, 100), "no level never ends a vanish");
    }

    @Test
    void feignLastsSixSecondsOnATwoMinuteCooldown() {
        final FeignDeathSettings settings = FeignDeathSettings.DEFAULTS;
        final var cooldowns = new ConcurrentHashMap<UUID, Long>();

        assertEquals(6.0, settings.durationSeconds());
        assertEquals(120L, settings.durationTicks());
        assertEquals(120.0, settings.cooldownSeconds());

        assertTrue(settings.claim(cooldowns, WEARER, 0));
        assertFalse(settings.claim(cooldowns, WEARER, 120 * SECOND - 1));
        assertTrue(settings.claim(cooldowns, OTHER, 120 * SECOND - 1));
        assertTrue(settings.claim(cooldowns, WEARER, 120 * SECOND));
    }

    @Test
    void feignChanceMatchesTheEnumAndTheYaml() throws IOException {
        checkChanceEnchant("FEIGN_DEATH", "Feign Death", "Armor", "Legendary", 4, 5, 5);
    }

    @Test
    void plagueCarrierShipsWithoutAChanceSystem() throws IOException {
        // CEnchantments cannot be initialized headlessly (it calls JavaPlugin.getPlugin in
        // instance fields), so enum getter verification requires a live server runtime;
        // verify the shipped Enchantments.yml configuration that drives runtime registration.
        final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new StringReader(read("src/main/resources/Enchantments.yml")));

        assertEquals("Chestplate", yaml.getString("Enchantments.Curse.Enchantment-Type"));
        assertEquals(10, yaml.getInt("Enchantments.Curse.Chance-System.Base"), "Curse has a 10% base chance");
        assertEquals(5, yaml.getInt("Enchantments.Curse.Chance-System.Increase"), "Curse has a +5% per-level chance");

        assertEquals("Leggings", yaml.getString("Enchantments.Plague Carrier.Enchantment-Type"));
        assertFalse(yaml.contains("Enchantments.Plague Carrier.Chance-System"),
                "Plague Carrier ships without a Chance-System");
    }

    // ---------------------------------------------------------------------------------------------
    // Tuning keys
    // ---------------------------------------------------------------------------------------------

    @Test
    void everyShippedNewTuningKeyIsValidatedAndMatchesTheRecordDefault() throws IOException {
        final String yaml = read("src/main/resources/Enchantments.yml");
        final String tuning = read(JAVA + "api/utils/TuningConfig.java");
        final var destruction = DestructionSettings.DEFAULTS;
        final var plague = PlagueCarrierSettings.DEFAULTS;
        final var feign = FeignDeathSettings.DEFAULTS;

        Map.of(
                "Destruction", Map.of(
                        "Cadence-Seconds", String.valueOf(destruction.cadenceSeconds()),
                        "Radius", String.valueOf(destruction.radiusBlocks()),
                        "Damage-HP", String.valueOf(destruction.damageHp()),
                        "Apply-Slowness", String.valueOf(destruction.applySlowness()),
                        "Slowness-Seconds", String.valueOf(destruction.slownessSeconds())),
                "PlagueCarrier", Map.of(
                        "Trigger-PP", String.valueOf(plague.triggerPp()),
                        "Rearm-PP", String.valueOf(plague.rearmPp()),
                        "Cooldown-Seconds", String.valueOf(plague.cooldownSeconds()),
                        "Fuse-Seconds", String.valueOf(plague.fuseSeconds()),
                        "Explosion-Radius", String.valueOf(plague.explosionRadius()),
                        "Explosion-Damage-HP", String.valueOf(plague.explosionDamageHp()),
                        "Poison-Radius", String.valueOf(plague.poisonRadius()),
                        "Poison-Seconds", String.valueOf(plague.poisonSeconds())),
                "FeignDeath", Map.of(
                        "Health-PP", String.valueOf(feign.healthPp()),
                        "Duration-Seconds", String.valueOf(feign.durationSeconds()),
                        "Cooldown-Seconds", String.valueOf(feign.cooldownSeconds()))
        ).forEach((name, keys) -> {
            final String enchant = TuningConfig.sectionKeys().get(name);
            assertNotNull(enchant, "no enchant key for tuning block " + name);
            final var block = Pattern.compile("(?ms)^  " + Pattern.quote(enchant) + ":\\n(.*?)(?=^  \\S|\\z)").matcher(yaml);

            assertTrue(block.find(), name);

            keys.forEach((key, value) -> {
                assertTrue(block.group(1).contains("      " + key + ": " + value + "\n"), name + "." + key);
                assertTrue(tuning.contains("\"" + name + "." + key + "\""), name + "." + key);
            });
        });

        assertTrue(yaml.contains("      Duration-Seconds: [3.0, 4.0, 5.0, 6.0, 7.0]\n"), "Curse.Duration-Seconds list");
        assertTrue(yaml.contains("      Amplifier: [0.0, 0.0, 0.0, 1.0, 1.0]\n"), "Curse.Amplifier list");
        assertTrue(tuning.contains("values.table(\"Curse.Duration-Seconds\""), "Curse.Duration-Seconds is validated as a table");
        assertTrue(tuning.contains("values.table(\"Curse.Amplifier\""), "Curse.Amplifier is validated as a table");
        assertTrue(yaml.contains("      Cooldown-Seconds: 6.0\n"), "Curse.Cooldown-Seconds");
        assertTrue(tuning.contains("values.number(\"Curse.Cooldown-Seconds\""), "Curse.Cooldown-Seconds is validated");
        assertEquals(6.0, CurseSettings.DEFAULTS.cooldownSeconds());
        assertTrue(tuning.contains("values.bool(\"Destruction.Apply-Slowness\""), "Apply-Slowness is validated as a boolean");
    }

    // ---------------------------------------------------------------------------------------------
    // Source guards
    // ---------------------------------------------------------------------------------------------

    @Test
    void everyRunUsesAnEntitySchedulerAndNeverBukkitScheduler() throws IOException {
        final String source = read(ARMOR);
        final String feign = read(FEIGN);

        assertFalse(source.contains("Bukkit.getScheduler()"), "Folia: never the global scheduler");
        assertFalse(feign.contains("Bukkit.getScheduler()"), "Feign also stays off the global scheduler");
        final String worn = read(JAVA + "enchantments/ArmorWornRuns.java");
        assertFalse(worn.contains("Bukkit.getScheduler()"), "worn runs stay off the global scheduler");
        assertTrue(method(worn, "scheduleRun").contains("wearer.getScheduler().runAtFixedRate(this.plugin"));
        final String plague = read(PLAGUE);
        assertFalse(plague.contains("Bukkit.getScheduler()"), "Plague stays off the global scheduler");
        assertTrue(method(plague, "scheduleFuse").contains("creeper.getScheduler().runDelayed(this.plugin"));
        final String start = method(feign, "startFeign");
        final int expiry = start.indexOf("wearer.getScheduler().runDelayed(this.plugin");
        assertTrue(expiry >= 0 && expiry < start.indexOf("hideFromOthers(wearer)"));
        assertTrue(start.contains("if (run.task == null) endFeign(id, run);"), "a refused timer retires its run");
        assertTrue(method(source, "onArmorJoin").contains("Bukkit.isOwnedByCurrentRegion(player)"));
    }

    @Test
    void plagueBurstsNeverBreakBlocksOrStartFires() throws IOException {
        final String source = read(PLAGUE);
        final String burst = method(source, "explodePlagueCreeper");

        assertFalse(source.contains("createExplosion"), "no world explosion may be created");
        assertTrue(burst.contains("ExplosionHelper.explode("), "the visual blast comes from ExplosionHelper");
        assertTrue(burst.contains("new ExplosionHelper.Blast(settings.explosionRadius(), settings.explosionDamageHp(), 0, 0)"),
                "the blast carries no fire ticks");
        assertTrue(burst.contains("Bukkit.isOwnedByCurrentRegion(creeper)"), "only the owning region may blast");
    }

    @Test
    void summonedCreepersAreTaggedPassiveAndCannotLootOrHit() throws IOException {
        final String source = read(PLAGUE);
        final String configure = method(source, "configurePlagueCreeper");

        assertTrue(configure.contains("plagueCreeperKey"));
        assertTrue(configure.contains("setAI(false)") && configure.contains("setTarget(null)"));
        assertTrue(configure.contains("setInvulnerable(true)") && configure.contains("setPersistent(false)"));
        assertTrue(configure.contains("setLootTable(null)"));
        assertTrue(configure.contains("setExplosionRadius(0)"));

        assertTrue(method(source, "onPlagueTarget").contains("isPlagueCreeper(event.getTarget())"));
        assertTrue(method(source, "onPlagueDamage").contains("isPlagueCreeper(event.getEntity()) || isPlagueCreeper(attacker.apply(event))"));
        assertTrue(method(source, "isPlagueCreeper").contains("entity instanceof Creeper && Bukkit.isOwnedByCurrentRegion(entity)"));

        final String death = method(source, "onPlagueDeath");

        assertTrue(death.contains("getDrops().clear()") && death.contains("setDroppedExp(0)"));
        final String armor = read(ARMOR);
        assertTrue(armor.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n    public void onPlagueTarget("));
        assertTrue(armor.contains("@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)\n    public void onPlagueDamage("));
        assertTrue(armor.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n    public void onPlagueDeath("));
        assertTrue(method(armor, "onPlagueTarget").contains("this.plagueBursts.onPlagueTarget(event)"));
        assertTrue(method(armor, "onPlagueDamage").contains("this.plagueBursts.onPlagueDamage(event, ArmorEnchantments::attacker)"));
        assertTrue(method(armor, "onPlagueDeath").contains("this.plagueBursts.onPlagueDeath(event)"));
    }

    @Test
    void creeperCleanupCoversExpiryDeathQuitDisableAndReload() throws IOException {
        final String source = read(PLAGUE);

        assertTrue(method(source, "scheduleFuse").contains("settings == TuningConfig.plagueCarrier()"), "reload");
        assertTrue(method(source, "explodePlagueCreeper").contains("retirePlagueCreeper("), "expiry");
        assertTrue(method(source, "retirePlagueRun").contains("run.fuses"), "fuses are cancelled");
        assertTrue(method(source, "retirePlagueRun").contains("removeSummon(creeper,"), "summons are removed");
        final String armor = read(ARMOR);
        assertTrue(method(armor, "onRunDeath").contains("stopRuns("), "death ends every worn run immediately");
        assertTrue(method(armor, "onArmorQuit").contains("stopRuns("), "quit");
        assertTrue(method(armor, "onArmorWorldChange").contains("stopRuns("), "world change");
        assertTrue(method(armor, "stopRuns").contains("this.plagueBursts.stopPlague(id, true)"));
        assertTrue(method(armor, "stop").contains("this.plagueBursts.stopAllPlague();\n        this.feignDeath.endAllRuns();"), "disable");
        assertTrue(method(source, "stopAllPlague").contains("this.plagueRuns.keySet().forEach(id -> stopPlague(id, false));"));
        final String remove = method(source, "removeSummon");
        assertTrue(remove.contains("if (Bukkit.isOwnedByCurrentRegion(summon)) {\n            if (!summon.isValid()) return;"));
        assertTrue(remove.contains("if (mayRemoveDirectly)") && remove.contains("EntityUtils.scheduleTerminal("));
        assertTrue(method(read(JAVA + "api/utils/EntityUtils.java"), "scheduleTerminal").contains(".taskScheduler.schedule("));
    }

    @Test
    void feignEndRestoresVisibilityWithoutHealingOrTeleporting() throws IOException {
        final String source = read(FEIGN);
        final String reveal = method(source, "revealToAll");

        assertTrue(source.contains("viewer.hideEntity(ArmorFeignDeath.this.plugin, target)"),
                "the production seam hides the target for that viewer");
        assertTrue(source.contains("viewer.showEntity(ArmorFeignDeath.this.plugin, target)"),
                "and only undoes a hide it recorded");
        assertFalse(source.contains("setInvisible"), "Feign never owns the wearer's invisibility flag");
        assertFalse(reveal.contains("teleport"));
        assertFalse(reveal.contains("setHealth"));

        final String trigger = method(source, "tryFeignDeath");

        assertTrue(trigger.contains("this.feignRuns.containsKey(id)"), "never re-triggers while active");
        assertTrue(trigger.contains("TuningConfig.feignDeath()"));
        assertTrue(method(source, "onFeignHit").contains("endsAfter(run.level, ++run.hits)"), "hits end the vanish");
        assertTrue(method(source, "onFeignHit").contains("damager instanceof Player"));
    }

    @Test
    void feignDeathNegatesTheTriggeringHit() throws IOException {
        final String source = read(FEIGN);
        final String trigger = method(source, "tryFeignDeath");

        assertTrue(trigger.contains("event.setCancelled(true)"), "feign death must negate the killing blow");
        assertTrue(trigger.contains("event.setDamage(0.0)"), "and clear its damage");
        assertTrue(trigger.indexOf("settings.claim(") < trigger.indexOf("event.setCancelled(true)"),
                "a hit is only negated once the cooldown was claimed");
        assertFalse(trigger.contains("setHealth("), "feign death must not heal");
        assertFalse(trigger.contains(".teleport("), "feign death must not move the wearer");
    }

    @Test
    void spiritsOnlyAnswerDamageFromAnotherEntity() throws IOException {
        final String source = read(JAVA + "enchantments/ArmorSupportRuns.java");
        final String worn = method(source, "onSupportDamage");

        // The shared hostile-source rule: a living attacker that is not the wearer, is owned by
        // this region and is not an ally. It is defined once and the Spirits branch reads it, so
        // deleting Spirits' own guard fails here instead of matching Angelic's earlier one.
        assertTrue(worn.contains("attacker instanceof LivingEntity && SpiritsSettings.hostileSource("),
                "spirits need a living, non-self, owned, non-ally source");
        assertTrue(worn.contains("() -> this.allyPolicy.isSupportAlly(wearer, attacker)"),
                "the ally provider is a lazy argument, so an off-region attacker never reaches it");

        final int start = worn.indexOf("startSpirits(");
        final int guard = worn.lastIndexOf("if (hostile", start);

        assertTrue(guard >= 0 && guard < start, "the hostile guard must be the branch that summons");
        assertTrue(worn.substring(guard, start).contains("!this.spiritsRuns.containsKey(id)"),
                "and the summon is inside Spirits' own guard");

        final int declaration = worn.indexOf("final boolean hostile");
        final int body = worn.indexOf("if (hostile) {");
        final int angelic = worn.indexOf("startAngelic(");
        final int spiritLink = worn.indexOf("healAllies(");

        assertTrue(declaration >= 0 && body > declaration, "the shared rule is declared once");
        assertTrue(angelic > body && spiritLink > angelic, "Angelic and Spirit Link share the same rule");
    }

    @Test
    void supportRechecksTheCapturedEpochAfterProviderAndUseCallbacks() throws IOException {
        final String armor = read(ARMOR);
        assertTrue(armor.contains("new ArmorSupportRuns(this.plugin, this.armorPieces, this.allyPolicy,\n"
                + "            () -> this.supportStopped, () -> this.registryUnpublished, () -> this.reloadEpoch.get(), this::staleProc);"));
        final String facade = method(armor, "onSupportDamage");
        assertTrue(facade.contains("final long epoch = this.reloadEpoch.get();"));
        assertTrue(facade.contains("this.supportRuns.onSupportDamage(wearer, attacker(event), epoch)"));
        final String worn = method(read(JAVA + "enchantments/ArmorSupportRuns.java"), "onSupportDamage");
        final int provider = worn.indexOf("this.allyPolicy.isSupportAlly(wearer, attacker)");
        final int gate = worn.indexOf("if (this.staleProc.test(epoch)) return;");
        assertTrue(provider >= 0 && gate > provider && gate < worn.indexOf("if (hostile)"));
        assertTrue(worn.contains("CEnchantments.ANGELIC, armor) > 0\n                    && !this.staleProc.test(epoch)"));
        assertTrue(worn.contains("link > 0 && !this.staleProc.test(epoch) && settings.claim("));
        assertTrue(worn.contains("spirits > 0 && !this.staleProc.test(epoch)) startSpirits("));
    }

    @Test
    void theHostilePredicateNeverAsksForAnAllyItCannotReach() {
        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();

        assertFalse(SpiritsSettings.hostileSource(false, false, () -> { calls.incrementAndGet(); return false; }),
                "an attacker owned by another region is never hostile");
        assertEquals(0, calls.get(), "an off-region attacker must not reach the ally provider");

        assertFalse(SpiritsSettings.hostileSource(true, true, () -> { calls.incrementAndGet(); return false; }),
                "a self-inflicted hit is never hostile");
        assertEquals(0, calls.get(), "a self-inflicted hit must not reach the ally provider");

        assertTrue(SpiritsSettings.hostileSource(false, true, () -> { calls.incrementAndGet(); return false; }),
                "an in-region non-ally is hostile");
        assertEquals(1, calls.get(), "the provider is reached once both earlier checks pass");

        assertFalse(SpiritsSettings.hostileSource(false, true, () -> { calls.incrementAndGet(); return true; }),
                "an in-region ally is not hostile");
        assertEquals(2, calls.get());
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static Player stubWearer(final UUID id) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "WearerStub(" + id + ")";
                    default -> throw new AssertionError("Curse must not touch wearer." + method.getName());
                });
    }

    private static LivingEntity stubAttacker(final AtomicBoolean valid, final AtomicBoolean dead) {
        return (LivingEntity) Proxy.newProxyInstance(LivingEntity.class.getClassLoader(), new Class<?>[]{LivingEntity.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isValid" -> valid.get();
                    case "isDead" -> dead.get();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "AttackerStub@" + System.identityHashCode(proxy);
                    default -> throw new AssertionError("Unexpected attacker call: " + method.getName());
                });
    }

    private static void checkChanceEnchant(final String constant, final String name, final String type,
                                           final String category, final int max, final int base, final int increase) throws IOException {
        final String source = read(JAVA + "api/enums/CEnchantments.java");
        final String yaml = read("src/main/resources/Enchantments.yml");

        assertTrue(source.contains("%s(\"%s\", \"%s\", %d, %d)".formatted(constant, name, type, base, increase)), constant);

        final var entry = Pattern.compile("(?ms)^  " + Pattern.quote(name) + ":\\n(.*?)(?=^  \\S|\\z)").matcher(yaml);

        assertTrue(entry.find(), name);

        final String body = entry.group(1);

        assertTrue(body.contains("MaxPower: " + max + "\n"), name);
        assertTrue(body.contains("Enchantment-Type: '" + type + "'"), name);
        assertTrue(body.contains("Categories:\n      - '" + category + "'"), name);
        assertTrue(body.contains("Chance-System:\n      Base: " + base + "\n      Increase: " + increase + "\n"), name);
    }

    private static String method(final String source, final String name) {
        final var start = Pattern.compile("(?m)^    (?:(?:public|private) )?(?:static )?\\S+ " + name + "\\(").matcher(source);

        assertTrue(start.find(), name);

        final int end = source.indexOf("\n    }", start.end());

        assertTrue(end > start.end(), name);

        return source.substring(start.start(), end);
    }

    private static String read(final String relative) throws IOException {
        final Path path = Path.of(relative);

        return Files.readString(Files.exists(path) ? path : Path.of("paper").resolve(path)).replace("\r\n", "\n");
    }
}
