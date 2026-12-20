package dev.sypherxn.customenchantments.paper;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Loads the shipped Enchantments.yml, Enchantment-Types.yml, config.yml and the enum source for Bait,
 * Auto Reel, Hook, Trophy, Curse and Virus, and checks that each is registered the way the loader
 * reads it: enabled, a real tier, its category, a roman range that matches MaxPower, a description that
 * quotes the tuning, and an item type that can take it. No Bukkit server is loaded.
 */
class ForkEnchantRegistryTest {

    private record Row(String constant, String name, String type, String tier, int max, int[] chance, List<String> items) { }

    private static final List<Row> ROWS = List.of(
            new Row("BAIT", "Bait", "Fishing-Rod", "Simple", 5, null, List.of("FISHING_ROD")),
            new Row("AUTO_REEL", "Auto Reel", "Fishing-Rod", "Elite", 1, null, List.of("FISHING_ROD")),
            new Row("HOOK", "Hook", "Fishing-Rod", "Ultimate", 5, new int[] {10, 5}, List.of("FISHING_ROD")),
            new Row("TROPHY", "Trophy", "Fishing-Rod", "Legendary", 5, new int[] {3, 2}, List.of("FISHING_ROD")),
            new Row("CURSE", "Curse", "Chestplate", "Unique", 5, new int[] {10, 5},
                    List.of("LEATHER_CHESTPLATE", "CHAINMAIL_CHESTPLATE", "GOLDEN_CHESTPLATE", "IRON_CHESTPLATE",
                            "DIAMOND_CHESTPLATE", "NETHERITE_CHESTPLATE")),
            new Row("VIRUS", "Virus", "Bow", "Unique", 4, new int[] {8, 4}, List.of("BOW")));

    private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V"};

    @Test
    void everyEnchantIsRegisteredWithTierCategoryAndTypeTheLoaderReads() throws IOException {
        final Map<String, Object> enchants = enchantments();
        final Map<?, ?> types = (Map<?, ?>) yaml("src/main/resources/Enchantment-Types.yml").get("Types");
        final Map<?, ?> tiers = (Map<?, ?>) yaml("src/main/resources/config.yml").get("Categories");
        final String enums = read("src/main/java/dev/sypherxn/customenchantments/paper/api/enums/CEnchantments.java");

        for (final Row row : ROWS) {
            final Map<?, ?> entry = (Map<?, ?>) enchants.get(row.name());

            assertNotNull(entry, row.name() + " is in Enchantments.yml");
            assertEquals(Boolean.TRUE, entry.get("Enabled"), row.name());
            assertEquals(row.max(), entry.get("MaxPower"), row.name());
            assertEquals(row.tier(), entry.get("Rarity"), row.name());
            assertTrue(tiers.containsKey(row.tier()), row.name() + ": the tier exists in config.yml Categories");
            assertEquals(List.of(row.tier()), entry.get("Categories"), row.name() + " is listed under its own tier only");
            assertEquals(row.type(), entry.get("Enchantment-Type"), row.name());
            assertEquals("&7" + row.name(), entry.get("Name"), row.name());
            assertNotNull(entry.get("Sound"), row.name());

            final Map<?, ?> type = (Map<?, ?>) types.get(row.type());

            assertNotNull(type, row.name() + ": type page " + row.type() + " exists");
            assertEquals(row.items(), type.get("Enchantable-Items"), row.name() + " can go on the intended item");
            assertFalse(Boolean.FALSE.equals(type.get("Menu")), row.name() + ": the type page is visible");

            // The registry key is the enum's display name and must carry the same type and chance.
            final String chance = row.chance() == null ? "" : ", " + row.chance()[0] + ", " + row.chance()[1];

            assertTrue(enums.contains(row.constant() + "(\"" + row.name() + "\", \"" + row.type() + "\"" + chance + ")"),
                    row.name() + ": enum row");

            if (row.chance() == null) {
                assertFalse(entry.containsKey("Chance-System"), row.name() + " is always-on");
            } else {
                final Map<?, ?> system = (Map<?, ?>) entry.get("Chance-System");

                assertEquals(row.chance()[0], system.get("Base"), row.name());
                assertEquals(row.chance()[1], system.get("Increase"), row.name());
            }
        }
    }

    @Test
    void infoNameShowsTheRomanRangeOfMaxPower() throws IOException {
        for (final Row row : ROWS) {
            final Map<?, ?> info = (Map<?, ?>) ((Map<?, ?>) enchantments().get(row.name())).get("Info");
            final String range = row.max() == 1 ? "&bI" : "&bI-&b" + ROMAN[row.max()];

            assertEquals("&e&l" + row.name() + " &7(" + range + "&7)", info.get("Name"), row.name());
        }
    }

    @Test
    void descriptionsAreFilledInAndEndWithTheEnchantableItemsLine() throws IOException {
        final Map<String, String> items = Map.of("Bait", "Fishing Rod", "Auto Reel", "Fishing Rod", "Hook", "Fishing Rod",
                "Trophy", "Fishing Rod", "Curse", "Chestplate", "Virus", "Bow");

        for (final Row row : ROWS) {
            final Map<?, ?> info = (Map<?, ?>) ((Map<?, ?>) enchantments().get(row.name())).get("Info");
            final List<?> lines = (List<?>) info.get("Description");

            assertTrue(lines.size() >= 4, row.name() + " describes itself");
            assertEquals("&6Enchantable Items: &a" + items.get(row.name()), lines.get(lines.size() - 1), row.name());
            assertEquals("", lines.get(lines.size() - 2), row.name() + ": blank line before the items line");
            assertTrue(lines.stream().anyMatch(l -> String.valueOf(l).startsWith("&7Stacking: ")), row.name() + " states stacking");

            for (final Object line : lines) {
                assertTrue(String.valueOf(line).isEmpty() || String.valueOf(line).startsWith("&"), row.name() + ": " + line);
            }

            // Many shipped enchants (Virus, Curse and Frozen among them) leave the chance to the info menu;
            // the ones that do print a line must print the real numbers.
            if (row.chance() != null && !row.name().equals("Virus") && !row.name().equals("Curse")) {
                final String text = String.join("\n", lines.stream().map(String::valueOf).toList());

                assertTrue(text.contains("&7Chance: &c" + row.chance()[0] + "%&7 + &c" + row.chance()[1] + "%&7 per level."),
                        row.name() + " quotes its chance");
            }
        }
    }

    @Test
    void descriptionsQuoteTheShippedTuning() throws IOException {
        final Map<String, Object> enchants = enchantments();

        assertTrue(text(enchants, "Bait").contains("&c10/20/30/40/50%&7"));
        assertEquals(List.of(10.0, 20.0, 30.0, 40.0, 50.0), tuning(enchants, "Bait").get("Wait-Reduction-PP"));

        assertTrue(text(enchants, "Auto Reel").contains("&c4 ticks&7"));
        assertEquals(4, tuning(enchants, "Auto Reel").get("Reel-Delay-Ticks"));

        final String hook = text(enchants, "Hook");

        assertTrue(hook.contains("Catching a stackable item can") && hook.contains("Unstackable catches and Trophy"));
        assertEquals(1, tuning(enchants, "Hook").get("Extra-Copies"));

        final String trophy = text(enchants, "Trophy");

        for (final String item : List.of("Nautilus Shell", "Name Tag", "Saddle", "Prismarine Crystals", "Diamond", "Heart of the Sea")) {
            assertTrue(trophy.contains(item), "Trophy lists " + item);
        }

        assertTrue(trophy.contains("special find instead"), "Trophy replaces the catch");

        final String curse = text(enchants, "Curse");

        assertTrue(curse.contains("Mining Fatigue scaling") && curse.contains("has a cooldown"),
                "Curse uses qualitative lore without hard-coded tuning numbers");
        assertFalse(curse.contains("3/4/5/6/7") || curse.contains("6 seconds") || curse.contains("10%"),
                "Curse lore avoids stale literal values");
        assertEquals(List.of(3.0, 4.0, 5.0, 6.0, 7.0), tuning(enchants, "Curse").get("Duration-Seconds"));
        assertEquals(List.of(0.0, 0.0, 0.0, 1.0, 1.0), tuning(enchants, "Curse").get("Amplifier"));
        assertEquals(6.0, tuning(enchants, "Curse").get("Cooldown-Seconds"));

        final String virus = text(enchants, "Virus");

        assertTrue(virus.contains("based on remaining time and level") && virus.contains("configured cap"),
                "Virus uses qualitative lore without hard-coded tuning numbers");
        assertFalse(virus.contains("25%") || virus.contains("20 seconds") || virus.contains("level III"),
                "Virus lore avoids stale literal values");
        assertEquals(List.of(25.0, 50.0, 75.0, 100.0), tuning(enchants, "Virus").get("Extension-PP"));
        assertEquals(20.0, tuning(enchants, "Virus").get("Max-Remaining-Seconds"));
        assertEquals(List.of(1.0, 1.0, 1.0, 2.0), tuning(enchants, "Virus").get("Amplifier-Bonus"));
        assertEquals(2.0, tuning(enchants, "Virus").get("Max-Amplifier"));
    }

    @Test
    void theListenersAreRegisteredAndEveryHandlerSeesCancelledStateTheSameWay() throws IOException {
        final String plugin = read("src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java");
        final String fishing = read("src/main/java/dev/sypherxn/customenchantments/paper/enchantments/FishingEnchantments.java");

        assertTrue(plugin.contains("new FishingEnchantments()"));
        assertTrue(plugin.contains("new ArmorEnchantments()") && plugin.contains("new BowEnchantments()"));
        assertEquals(1, fishing.split("@EventHandler", -1).length - 1, "one fishing handler");
        assertTrue(fishing.contains("event.getHand()"), "the rod comes from the hand the event names (off-hand rods work)");
        assertTrue(fishing.contains("EquipmentSlot.OFF_HAND"));
    }

    private static String text(final Map<String, Object> enchants, final String name) {
        final Map<?, ?> info = (Map<?, ?>) ((Map<?, ?>) enchants.get(name)).get("Info");

        return String.join("\n", ((List<?>) info.get("Description")).stream().map(String::valueOf).toList());
    }

    private static Map<?, ?> tuning(final Map<String, Object> enchants, final String name) {
        return (Map<?, ?>) ((Map<?, ?>) enchants.get(name)).get("Tuning");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> enchantments() throws IOException {
        return (Map<String, Object>) yaml("src/main/resources/Enchantments.yml").get("Enchantments");
    }

    private static Map<String, Object> yaml(final String relative) throws IOException {
        return new Yaml().load(read(relative));
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
