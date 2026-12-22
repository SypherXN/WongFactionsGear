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
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

        assertEquals(40.0, yaml.getDouble("sets.ranger.effects.bow-damage-dealt"), 0.0);
        assertEquals(5.0, yaml.getDouble("sets.ranger.effects.damage-taken"), 0.0);
        assertEquals(List.of("SPEED:4"), yaml.getStringList("sets.ranger.effects.potion-effects"));
        assertEquals("#4E9B40", yaml.getString("sets.ranger.display.color"));

        assertEquals(List.of("SPEED:4"), yaml.getStringList("sets.phantom.effects.potion-effects"));
    }

    /**
     * Regression guard for the shipped resource: it must parse as YAML and keep every bundled set
     * with its four pieces and effects block. Raw keys only, for the same registry reason as above.
     */
    @Test
    void bundledSetsYamlParsesAndKeepsEveryShippedSet() throws Exception {
        Path target = dataFolder.resolve("bundled-sets.yml");
        try (var stream = SetConfigTest.class.getResourceAsStream("/sets.yml")) {
            assertNotNull(stream, "sets.yml is bundled on the classpath");
            Files.copy(stream, target);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(target.toFile());

        var sets = yaml.getConfigurationSection("sets");
        assertNotNull(sets, "sets section is present");
        assertEquals(Set.of("yeti", "phantom", "yijki", "traveller", "grinder", "ranger"), sets.getKeys(false));

        for (String id : sets.getKeys(false)) {
            String path = "sets." + id;
            assertNotNull(yaml.getString(path + ".name"), id + " has a name");
            assertNotNull(yaml.getConfigurationSection(path + ".effects"), id + " has an effects block");
            List<String> slots = yaml.getMapList(path + ".pieces").stream()
                    .map(piece -> String.valueOf(piece.get("slot")))
                    .toList();
            assertEquals(4, slots.size(), id + " declares exactly four pieces");
            assertEquals(Set.of("head", "chest", "legs", "feet"), Set.copyOf(slots), id + " covers every slot");
        }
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

    @Test
    void setsWithoutWeaponsHaveEmptyWeaponMapAndFiveArgConstructorWorks() throws IOException {
        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        SetConfig config = config();

        assertTrue(config.reload());
        GearSet yeti = config.sets().get("yeti");
        assertTrue(yeti.weapons().isEmpty());
        GearSet legacy = new GearSet(yeti.id(), yeti.name(), yeti.pieces(), yeti.effects(), yeti.display());
        assertTrue(legacy.weapons().isEmpty());
    }

    @Test
    void weaponsParseAllEffectFieldsInDeclarationOrder() throws IOException {
        String weapons = """
                  weapons:
                    zeta:
                      material: DIAMOND_SWORD
                      name: Zeta Blade
                      effects:
                        damage-dealt: 12.5
                        mob-damage-dealt: 7.5
                        damage-taken: 10.0
                        ignore-reduction: 25.0
                        enchantments:
                          - "Life Steal:3"
                          - "wither_touch:1"
                        suppress-victim-enchants:
                          - "Shield Wall"
                          - "guard_up"
                    Alpha:
                      material: NETHERITE_AXE
                """;
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                withWeapons(setBlock("armed", "#FF4E6A", "10.0"), weapons + "  display:")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti", "armed"), List.copyOf(config.sets().keySet()));
        GearSet armed = config.sets().get("armed");
        assertEquals(List.of("zeta", "alpha"), List.copyOf(armed.weapons().keySet()));

        GearSet.Weapon zeta = armed.weapons().get("zeta");
        assertEquals("zeta", zeta.id());
        assertEquals(Material.DIAMOND_SWORD, zeta.material());
        assertEquals("Zeta Blade", zeta.name());
        GearSet.WeaponEffects effects = zeta.effects();
        assertEquals(12.5, effects.damageDealt(), 0.0);
        assertEquals(7.5, effects.mobDamageDealt(), 0.0);
        assertEquals(10.0, effects.damageTaken(), 0.0);
        assertEquals(25.0, effects.ignoreReduction(), 0.0);
        assertTrue(effects.potions().isEmpty());
        assertEquals(List.of("life_steal", "wither_touch"), List.copyOf(effects.enchantments().keySet()));
        assertEquals(3, effects.enchantments().get("life_steal").intValue());
        assertEquals(1, effects.enchantments().get("wither_touch").intValue());
        assertEquals(List.of("shield_wall", "guard_up"), List.copyOf(effects.suppressVictimEnchants()));

        GearSet.WeaponEffects defaults = armed.weapons().get("alpha").effects();
        assertEquals(0.0, defaults.damageDealt(), 0.0);
        assertEquals(0.0, defaults.ignoreReduction(), 0.0);
        assertTrue(defaults.enchantments().isEmpty());
        assertTrue(defaults.suppressVictimEnchants().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> armed.weapons().clear());
        assertThrows(UnsupportedOperationException.class, () -> effects.enchantments().clear());
        assertThrows(UnsupportedOperationException.class, () -> effects.suppressVictimEnchants().clear());
    }

    @Test
    void invalidWeaponsRejectOnlyThatSet() throws IOException {
        write(yaml(
                setBlock("yeti", "#9BE7FF", "10.0"),
                weaponSet("reservedhead", "head:\n      material: DIAMOND_SWORD"),
                weaponSet("reservedall", "all:\n      material: DIAMOND_SWORD"),
                weaponSet("casedup", "Blade:\n      material: DIAMOND_SWORD\n    blade:\n      material: DIAMOND_AXE"),
                weaponSet("badid", "\"bad id!\":\n      material: DIAMOND_SWORD"),
                weaponSet("airweapon", "blade:\n      material: AIR"),
                weaponSet("nomaterial", "blade:\n      name: Nothing"),
                weaponSet("negdamage", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        damage-dealt: -1.0"),
                weaponSet("nanmob", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        mob-damage-dealt: .nan"),
                weaponSet("hightaken", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        damage-taken: 100.5"),
                weaponSet("badignore", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        ignore-reduction: 101.0"),
                weaponSet("neglevel", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        enchantments:\n          - \"Life Steal:0\""),
                weaponSet("blankench", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        enchantments:\n          - \" :2\""),
                weaponSet("nolevelench", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        enchantments:\n          - \"Life Steal\""),
                weaponSet("nonlistsuppress", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        suppress-victim-enchants: \"Shield Wall\""),
                weaponSet("blanksuppress", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        suppress-victim-enchants:\n          - \" \""),
                weaponSet("nonlistpotion", "blade:\n      material: DIAMOND_SWORD\n      effects:\n        potion-effects: \"SPEED:1\""),
                setBlock("survivor", "#8A6BFF", "5.0")));
        SetConfig config = config();

        assertTrue(config.reload());
        assertEquals(List.of("yeti", "survivor"), List.copyOf(config.sets().keySet()));
        assertTrue(logged("'head' is a reserved word"));
        assertTrue(logged("'all' is a reserved word"));
        assertTrue(logged("duplicate weapon id"));
        assertTrue(logged("weapon id must match"));
        assertTrue(logged("non-item weapon material 'AIR'"));
        assertTrue(logged("is missing material"));
        assertTrue(logged("damage-dealt must be 0 or higher"));
        assertTrue(logged("mob-damage-dealt must be a finite number"));
        assertTrue(logged("damage-taken must be between 0 and 100"));
        assertTrue(logged("ignore-reduction must be between 0 and 100"));
        assertTrue(logged("level must be 1 or higher"));
        assertTrue(logged("blank enchantment name"));
        assertTrue(logged("must be NAME:level"));
        assertTrue(logged("suppress-victim-enchants must be a list"));
        assertTrue(logged("suppress-victim-enchants entries must be non-blank"));
        assertTrue(logged("potion-effects must be a list"));
    }

    @Test
    void invalidWeaponOnReloadKeepsPreviousConfigurationWhenNothingElseIsValid() throws IOException {
        write(yaml(withWeapons(setBlock("armed", "#FF4E6A", "10.0"),
                "  weapons:\n    blade:\n      material: DIAMOND_SWORD\n  display:")));
        SetConfig config = config();
        assertTrue(config.reload());
        assertEquals(1, config.sets().get("armed").weapons().size());

        write(yaml(weaponSet("armed", "full:\n      material: DIAMOND_SWORD")));
        assertFalse(config.reload());
        assertEquals(1, config.sets().get("armed").weapons().size());
    }

    @Test
    void hasWeaponsTracksLoadAndReload() throws IOException {
        SetConfig config = config();
        assertFalse(config.hasWeapons());

        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        assertTrue(config.reload());
        assertFalse(config.hasWeapons());

        write(yaml(setBlock("yeti", "#9BE7FF", "10.0"),
                weaponSet("armed", "blade:\n      material: DIAMOND_SWORD")));
        assertTrue(config.reload());
        assertTrue(config.hasWeapons());

        write(yaml(setBlock("yeti", "#9BE7FF", "10.0")));
        assertTrue(config.reload());
        assertFalse(config.hasWeapons());
    }

    private static String withWeapons(String setBlock, String weaponsBlock) {
        return setBlock.replace("  display:", weaponsBlock);
    }

    /** A valid set carrying the given weapons mapping body (entries indented 4 spaces). */
    private static String weaponSet(String id, String weaponsBody) {
        return withWeapons(setBlock(id, "#FF4E6A", "10.0"),
                "  weapons:\n    " + weaponsBody + "\n  display:");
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
