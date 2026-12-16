package dev.gearsets.config;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the real YAML and per-set validation without a server. Material item checks need a
 * live registry in Paper 26.2, so the test injects a permissive item check; AIR is still rejected
 * by identity in production code.
 */
class SetConfigTest {

    @TempDir
    Path dataFolder;

    private final List<LogRecord> logs = new ArrayList<>();

    @Test
    void preservesDeclarationOrderAndSkipsCaseInsensitiveDuplicates() throws IOException {
        write(yaml(
                setBlock("zeta", "#9BE7FF", "10.0"),
                setBlock("alpha", "#FF4E6A", "15.0"),
                setBlock("ZETA", "#FFCC33", "20.0")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("zeta", "alpha"), List.copyOf(config.sets().keySet()));
        assertEquals("zeta", config.sets().get("zeta").name());
        assertTrue(logged("duplicate gear set id"));
    }

    @Test
    void explicitEmptySetsSectionReplacesLiveSets() throws IOException {
        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        SetConfig config = config();
        assertTrue(config.reload());

        write("sets: {}\n");
        assertTrue(config.reload());
        assertTrue(config.sets().isEmpty());
    }

    @Test
    void allInvalidEntriesKeepPreviousConfiguration() throws IOException {
        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        SetConfig config = config();
        assertTrue(config.reload());

        write(yaml(invalidPercentage("bad")));
        assertFalse(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("none are valid"));
    }

    @Test
    void malformedYamlKeepsPreviousConfiguration() throws IOException {
        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        SetConfig config = config();
        assertTrue(config.reload());

        write("sets:\n\tbroken: true\n"); // tab indentation is invalid YAML
        assertFalse(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("Could not read sets.yml"));
    }

    @Test
    void nonFinitePercentageIsSkippedWithoutDiscardingOtherSets() throws IOException {
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                invalidPercentage("nan")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
    }

    @Test
    void negativeDamageDealtIsRejectedButAboveOneHundredIsAllowed() throws IOException {
        write(yaml(
                setBlock("negative", "#FF4E6A", "-5.0"),
                setBlock("boosted", "#8A6BFF", "150.0")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("boosted"), List.copyOf(config.sets().keySet()));
        assertEquals(150.0, config.sets().get("boosted").effects().damageDealt(), 0.0);
        assertTrue(logged("damage-dealt must be 0 or higher"));
    }

    @Test
    void airPieceIsRejected() throws IOException {
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                setBlock("airset", "#FF4E6A", "10.0")
                        .replace("material: LEATHER_HELMET", "material: AIR")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("non-item piece material 'AIR'"));
    }

    @Test
    void materialMustMatchItsArmourSlot() throws IOException {
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                setBlock("wrongslot", "#FF4E6A", "10.0")
                        .replace("material: LEATHER_HELMET", "material: LEATHER_BOOTS")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("not valid for slot"));
    }

    @Test
    void nonListPotionEffectsRejectsOnlyThatSet() throws IOException {
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                setBlock("badpotion", "#FF4E6A", "10.0")
                        .replace("damage-taken: 0.0", "damage-taken: 0.0\n    potion-effects: \"SPEED:1\"")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("potion-effects must be a list"));
    }

    /**
     * Raw YAML check of the shipped resource. Parsing it through SetConfig needs the live potion
     * registry, so the bundled values are read structurally here; the synthetic tests above cover
     * the parse path.
     */
    @Test
    void bundledSetsYamlContainsGrinderAndRanger() throws Exception {
        try (var stream = SetConfigTest.class.getResourceAsStream("/sets.yml")) {
            Files.copy(stream, dataFolder.resolve("sets.yml"));
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(dataFolder.resolve("sets.yml").toFile());
        assertEquals(List.of("yeti", "phantom", "yijki", "traveller", "grinder", "ranger"),
                List.copyOf(yaml.getConfigurationSection("sets").getKeys(false)));

        var grinder = yaml.getConfigurationSection("sets.grinder.effects");
        assertEquals(25.0, grinder.getDouble("mob-damage-dealt"), 0.0);
        assertEquals(2.0, grinder.getDouble("mob-xp-multiplier"), 0.0);
        assertEquals(2.0, grinder.getDouble("mob-drops-multiplier"), 0.0);
        assertEquals("#F07824", yaml.getString("sets.grinder.display.color"));

        assertEquals(30.0, yaml.getDouble("sets.ranger.effects.bow-damage-dealt"), 0.0);
        assertEquals(5.0, yaml.getDouble("sets.ranger.effects.damage-taken"), 0.0);
        assertEquals(List.of("SPEED:4"), yaml.getStringList("sets.ranger.effects.potion-effects"));
        assertEquals("#4E9B40", yaml.getString("sets.ranger.display.color"));

        assertEquals(List.of("SPEED:4"), yaml.getStringList("sets.phantom.effects.potion-effects"));
    }

    @Test
    void mobAndBowEffectsDefaultToNeutral() throws IOException {
        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        SetConfig config = config();

        assertTrue(config.reload());
        GearSet.Effects effects = config.sets().get("yeti").effects();
        assertEquals(0.0, effects.mobDamageDealt(), 0.0);
        assertEquals(1.0, effects.mobXpMultiplier(), 0.0);
        assertEquals(1.0, effects.mobDropsMultiplier(), 0.0);
        assertEquals(0.0, effects.bowDamageDealt(), 0.0);
    }

    @Test
    void mobAndBowEffectKeysParse() throws IOException {
        String effects = "damage-taken: 5.0\n"
                + "    mob-damage-dealt: 25.0\n"
                + "    mob-xp-multiplier: 2.0\n"
                + "    mob-drops-multiplier: 2.0\n"
                + "    bow-damage-dealt: 30.0";
        write(yaml(setBlock("grinder", "#F07824", "0.0")
                .replace("damage-taken: 0.0", effects)));
        SetConfig config = config();

        assertTrue(config.reload());
        GearSet.Effects parsed = config.sets().get("grinder").effects();
        assertEquals(25.0, parsed.mobDamageDealt(), 0.0);
        assertEquals(2.0, parsed.mobXpMultiplier(), 0.0);
        assertEquals(2.0, parsed.mobDropsMultiplier(), 0.0);
        assertEquals(30.0, parsed.bowDamageDealt(), 0.0);
    }

    @Test
    void invalidMobAndBowEffectsRejectOnlyThatSet() throws IOException {
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                setBlock("badxp", "#FF4E6A", "10.0")
                        .replace("damage-taken: 0.0", "damage-taken: 0.0\n    mob-xp-multiplier: 11.0"),
                setBlock("baddrops", "#FFCC33", "10.0")
                        .replace("damage-taken: 0.0", "damage-taken: 0.0\n    mob-drops-multiplier: 0.5"),
                setBlock("badmob", "#8A6BFF", "10.0")
                        .replace("damage-taken: 0.0", "damage-taken: 0.0\n    mob-damage-dealt: -1.0"),
                setBlock("badbow", "#4E9B40", "10.0")
                        .replace("damage-taken: 0.0", "damage-taken: 0.0\n    bow-damage-dealt: -1.0")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("mob-xp-multiplier must be between"));
        assertTrue(logged("mob-drops-multiplier must be between"));
        assertTrue(logged("mob-damage-dealt must be 0 or higher"));
        assertTrue(logged("bow-damage-dealt must be 0 or higher"));
    }

    private SetConfig config() {
        return new SetConfig(plugin(), material -> true, SetConfigTest::slotOf);
    }

    private static EquipmentSlot slotOf(Material material) {
        String name = material.name();
        if (name.endsWith("_HELMET")) {
            return EquipmentSlot.HEAD;
        }
        if (name.endsWith("_CHESTPLATE")) {
            return EquipmentSlot.CHEST;
        }
        if (name.endsWith("_LEGGINGS")) {
            return EquipmentSlot.LEGS;
        }
        if (name.endsWith("_BOOTS")) {
            return EquipmentSlot.FEET;
        }
        return null;
    }

    private void write(String yaml) throws IOException {
        Files.writeString(dataFolder.resolve("sets.yml"), yaml);
    }

    private static String yaml(String... setBlocks) {
        StringBuilder builder = new StringBuilder("sets:\n");
        for (String block : setBlocks) {
            builder.append(block.indent(2));
        }
        return builder.toString();
    }

    private static String invalidPercentage(String id) {
        return setBlock(id, "#FF4E6A", "10.0")
                .replace("damage-dealt: 10.0", "damage-dealt: .nan");
    }

    private static String setBlock(String id, String color, String damageDealt) {
        return """
                %s:
                  name: %s
                  pieces:
                    - slot: head
                      material: LEATHER_HELMET
                    - slot: chest
                      material: LEATHER_CHESTPLATE
                    - slot: legs
                      material: LEATHER_LEGGINGS
                    - slot: feet
                      material: LEATHER_BOOTS
                  effects:
                    damage-dealt: %s
                    damage-taken: 0.0
                  display:
                    color: "%s"
                """.formatted(id, id, damageDealt, color);
    }

    private Plugin plugin() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                logs.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return (Plugin) Proxy.newProxyInstance(
                Plugin.class.getClassLoader(),
                new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDataFolder" -> dataFolder.toFile();
                    case "getLogger" -> logger;
                    case "getName" -> "GearSets";
                    case "saveResource" -> null;
                    case "toString" -> "SetConfigTestPlugin";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private boolean logged(String text) {
        return logs.stream().anyMatch(record -> record.getMessage() != null && record.getMessage().contains(text));
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == double.class) {
            return 0.0d;
        }
        if (type == char.class) {
            return '\0';
        }
        return null;
    }
}
