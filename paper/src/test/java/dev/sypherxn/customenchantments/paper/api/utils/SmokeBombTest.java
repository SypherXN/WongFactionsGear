package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke Bomb: low-health proc settings plus source guards for the nearby-enemy
 * Slowness II / Blindness I application, friendly/self exclusion, shared 6s
 * cooldown and Frozen's unchanged direct-attacker behavior. No Bukkit server is loaded.
 */
class SmokeBombTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";
    private static final String ARMOR = JAVA + "enchantments/ArmorEnchantments.java";
    private static final String MANAGER = JAVA + "api/managers/ArmorEnchantmentManager.java";
    private static final String TUNING = JAVA + "api/utils/TuningConfig.java";
    private static final String YML = "src/main/resources/Enchantments.yml";

    @Test
    void smokeBombTriggersOnlyAtOrBelowFortyPercent() {
        final SmokeBombSettings settings = SmokeBombSettings.DEFAULTS;

        assertEquals(40.0, settings.triggerPp(), 1.0e-9);
        assertEquals(4.0, settings.radius(), 1.0e-9);
        assertTrue(settings.triggers(8.0, 20.0), "exactly 40% triggers");
        assertTrue(settings.triggers(7.99, 20.0));
        assertFalse(settings.triggers(8.01, 20.0));
        assertFalse(settings.triggers(0.0, 20.0), "a dead wearer never triggers");
        assertFalse(settings.triggers(-1.0, 20.0));
        assertFalse(settings.triggers(5.0, 0.0), "no max health, no trigger");
    }

    @Test
    void smokeBombRejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> new SmokeBombSettings(-1.0, 4.0));
        assertThrows(IllegalArgumentException.class, () -> new SmokeBombSettings(101.0, 4.0));
        assertThrows(IllegalArgumentException.class, () -> new SmokeBombSettings(40.0, 0.4));
        assertThrows(IllegalArgumentException.class,
                () -> new SmokeBombSettings(40.0, SmokeBombSettings.MAX_RADIUS + 0.1));
        assertEquals(100.0, new SmokeBombSettings(100.0, SmokeBombSettings.MAX_RADIUS).triggerPp(), 1.0e-9);
    }

    @Test
    void smokeBombShipsTuningKeysAndReadsThemThroughTuningConfig() throws IOException {
        final String yaml = read(YML);
        final Matcher block = Pattern.compile("(?ms)^  Smoke Bomb:\\n(.*?)(?=^  \\S|\\z)").matcher(yaml);

        assertTrue(block.find(), "Enchantments.yml must keep the Smoke Bomb block");
        final String body = block.group(1);

        assertTrue(body.contains("MaxPower: 3\n"));
        assertTrue(body.contains("Enchantment-Type: 'Armor'"));
        assertTrue(body.contains("Chance-System:\n      Base: 5\n      Increase: 5\n"));
        assertTrue(body.contains("Trigger-PP: 40.0\n"));
        assertTrue(body.contains("Radius: 4.0\n"));
        assertTrue(body.contains("40% health") && body.contains("4 blocks"));

        final String tuning = read(TUNING);

        assertTrue(tuning.contains("\"SmokeBomb.Trigger-PP\""));
        assertTrue(tuning.contains("\"SmokeBomb.Radius\""));
        assertTrue(tuning.contains("public static SmokeBombSettings smokeBomb()"));
    }

    @Test
    void smokeBombOnlyRollsAtLowHealthBeforeTheCooldownAndChanceRoll() throws IOException {
        final String hit = method(read(ARMOR), "onPlayerDamage");
        final int smokeBranch = hit.indexOf("enchantment == CEnchantments.SMOKEBOMB");

        assertTrue(smokeBranch >= 0, "Smoke Bomb must have its own low-health gate");
        final int trigger = hit.indexOf(
                "TuningConfig.smokeBomb().triggers(player.getHealth(), player.getMaxHealth())", smokeBranch);
        final int roll = hit.indexOf("debuffCooldown.tryProc(wearerId, enchantment, ticks", smokeBranch);

        assertTrue(trigger > smokeBranch, "the low-health trigger must be checked on the wearer");
        assertTrue(roll > trigger, "health above the cut must not roll the chance or start the cooldown");
        assertTrue(hit.contains("if (enchantment == CEnchantments.FROZEN || enchantment == CEnchantments.SMOKEBOMB)"),
                "Smoke Bomb keeps the shared debuff cooldown");
        assertTrue(hit.contains("debuffCooldown.tryProc(wearerId, enchantment, ticks,"),
                "Smoke Bomb keeps the shared per-wearer cooldown roll");
    }

    @Test
    void smokeBombAppliesToNearbyLivingEnemiesNotJustTheAttacker() throws IOException {
        final String source = read(ARMOR);
        final String apply = method(source, "applySmokeBomb");

        assertTrue(apply.contains("TuningConfig.smokeBomb().radius()"));
        assertTrue(apply.contains("this.methods.getNearbyLivingEntities(radius, wearer)"),
                "the proc scans living entities around the wearer");
        assertTrue(apply.contains("for (final PotionEffects effect : armorEnchantment.getPotionEffects())"),
                "the enchant's Slowness and Blindness effects are applied to each nearby target");
        assertTrue(apply.contains("runOnOwner(target,"),
                "each target's effect is applied on that target's own region");
        assertTrue(apply.contains("target.addPotionEffect(effect)"));
        assertFalse(apply.contains("damager"), "the proc no longer targets only the recorded attacker");

        final String hit = method(source, "onPlayerDamage");

        assertTrue(hit.contains("applySmokeBomb(player, armorEnchantment, level)"),
                "an accepted Smoke Bomb proc calls the nearby-target helper");
    }

    @Test
    void smokeBombExcludesNonEnemiesAndEnforcesSphericalReachOnTheTargetsRegion() throws IOException {
        final String apply = method(read(ARMOR), "applySmokeBomb");
        final int owner = apply.indexOf("runOnOwner(target,");

        assertTrue(owner >= 0, "target work must run on the target's owning region");
        assertFalse(apply.substring(0, owner).contains("target."),
                "no target state is read on the wearer's region before runOnOwner");

        assertTrue(apply.indexOf("if (target instanceof ArmorStand) return;") > owner,
                "Armor Stands are excluded on the target's region");
        assertTrue(apply.indexOf("wearerId.equals(target.getUniqueId())") > owner,
                "the wearer is excluded on the target's region");
        assertTrue(apply.indexOf("target.isDead() || !target.isValid()") > owner,
                "dead or invalid entities are skipped on the target's region");
        assertTrue(apply.indexOf("origin.getWorld().equals(target.getWorld())") > owner,
                "a target in another world is skipped on its region");
        assertTrue(apply.indexOf("target.getLocation().distanceSquared(origin) > radiusSquared") > owner,
                "the spherical radius is enforced from the snapshot on the target's region");
        assertTrue(apply.indexOf("EventUtils.isIgnoredUUID(target.getUniqueId())") > owner,
                "ignored UUIDs are skipped on the target's region");
        assertTrue(apply.indexOf("isSupportAlly(wearer, target)") > owner,
                "allies, wearer pets and AllyMob summons are excluded through isSupportAlly");
        assertTrue(apply.indexOf("!this.support.isCombatEnabled(target.getLocation())") > owner,
                "protected areas are skipped on the target's region");
        assertFalse(apply.contains("this.support.isFriendly("),
                "the ally filter goes through isSupportAlly, not a bare isFriendly check");
        assertTrue(apply.contains("final double radiusSquared = radius * radius;"));
    }

    @Test
    void tuningConfigLoadsSmokeBombDefaultsOverrideAndInvalidFallback() throws Exception {
        final YamlConfiguration config = parse(read("src/main/resources/config.yml"));

        final List<String> defaultsWarnings = new ArrayList<>();
        TuningConfig.load(config, parse(read(YML)), defaultsWarnings::add);
        assertEquals(SmokeBombSettings.DEFAULTS, TuningConfig.smokeBomb());
        assertTrue(smokeWarnings(defaultsWarnings).isEmpty(), defaultsWarnings.toString());

        final YamlConfiguration overridden = parse(read(YML));
        overridden.set("Enchantments.Smoke Bomb.Tuning.Trigger-PP", 25.0);
        overridden.set("Enchantments.Smoke Bomb.Tuning.Radius", 6.5);
        final List<String> overrideWarnings = new ArrayList<>();
        TuningConfig.load(config, overridden, overrideWarnings::add);
        assertEquals(25.0, TuningConfig.smokeBomb().triggerPp(), 1.0e-9);
        assertEquals(6.5, TuningConfig.smokeBomb().radius(), 1.0e-9);
        assertTrue(smokeWarnings(overrideWarnings).isEmpty(), overrideWarnings.toString());

        final YamlConfiguration invalid = parse(read(YML));
        invalid.set("Enchantments.Smoke Bomb.Tuning.Trigger-PP", 150.0);
        invalid.set("Enchantments.Smoke Bomb.Tuning.Radius", "wide");
        final List<String> invalidWarnings = new ArrayList<>();
        TuningConfig.load(config, invalid, invalidWarnings::add);
        assertEquals(SmokeBombSettings.DEFAULTS, TuningConfig.smokeBomb());
        final List<String> smokeWarnings = smokeWarnings(invalidWarnings);
        assertEquals(2, smokeWarnings.size(), invalidWarnings.toString());
        assertTrue(smokeWarnings.stream().anyMatch(warning -> warning.contains("Trigger-PP")));
        assertTrue(smokeWarnings.stream().anyMatch(warning -> warning.contains("Radius")));
    }

    @Test
    void smokeBombKeepsSixSecondSharedCooldownAndLeavesFrozenUntouched() throws IOException {
        assertEquals(6000L, DebuffCooldown.cooldownMillis(3 * 20),
                "a 3s effect still means a 6s shared cooldown");

        final String manager = read(MANAGER);

        assertTrue(manager.contains("new ArmorEnchantment(CEnchantments.SMOKEBOMB, Arrays.asList("
                + "new PotionEffects(PotionEffectType.SLOWNESS, smoke.slownessDurationTicks(), smoke.slownessAmplifier()), "
                + "new PotionEffects(PotionEffectType.BLINDNESS, smoke.blindnessDurationTicks(), smoke.blindnessAmplifier())), false))"),
                "Smoke Bomb reads Slowness and Blindness from its tuning (defaults II and I for 3s)");
        assertTrue(manager.contains("new ArmorEnchantment(CEnchantments.FROZEN, "
                + "new PotionEffects(PotionEffectType.SLOWNESS, classic.frozen().durationTicks(), classic.frozen().amplifier()), true)"),
                "Frozen reads its effect from the classic tuning");

        final String source = read(ARMOR);
        final String hit = method(source, "onPlayerDamage");

        assertTrue(hit.contains("if (enchantment == CEnchantments.SMOKEBOMB) {\n"
                + "                        applySmokeBomb(player, armorEnchantment, level);\n"
                + "                    } else if (armorEnchantment.isPotionEnchantment())"),
                "only Smoke Bomb takes the nearby path; other potion procs stay on the attacker");
        assertTrue(hit.contains("runOnOwner(damager, () -> damager.addPotionEffect(applied))"),
                "Frozen still applies its Slowness to the direct attacker");
        assertFalse(method(source, "applySmokeBomb").contains("FROZEN"),
                "Frozen never uses Smoke Bomb's nearby-enemy path");
    }

    private static String method(final String source, final String name) {
        final var start = Pattern.compile("(?m)^    (?:public |private )(?:static )?\\S+ " + name + "\\(")
                .matcher(source);

        assertTrue(start.find(), name);

        final int end = source.indexOf("\n    }", start.end());

        assertTrue(end > start.end(), name);

        return source.substring(start.start(), end);
    }

    private static List<String> smokeWarnings(final List<String> warnings) {
        return warnings.stream().filter(warning -> warning.contains("SmokeBomb")).toList();
    }

    private static YamlConfiguration parse(final String yaml) {
        final YamlConfiguration configuration = new YamlConfiguration();

        try {
            configuration.loadFromString(yaml);
        } catch (final Exception exception) {
            throw new AssertionError(exception);
        }

        return configuration;
    }

    private static String read(final String relative) throws IOException {
        final Path path = Path.of(relative);

        return Files.readString(Files.exists(path) ? path : Path.of("paper").resolve(path)).replace("\r\n", "\n");
    }
}
