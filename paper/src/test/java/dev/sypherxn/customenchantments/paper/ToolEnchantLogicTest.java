package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.utils.ToolEnchantLogic;
import dev.sypherxn.customenchantments.paper.enchantments.EnchantMaterialRules;
import dev.sypherxn.customenchantments.paper.enchantments.ToolEnchantments;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ToolEnchantLogicTest {

    private static final Path JAVA = Path.of("src/main/java/dev/sypherxn/customenchantments/paper");
    private static final Path RESOURCES = Path.of("src/main/resources");
    private static final String PICKS = "enchantments/PickaxeEnchantments.java";

    @Test
    void reforgedNominalChanceAtEveryLevel() throws IOException {
        assertChanceTable("Reforged", 4, 4, List.of(4, 8, 12, 16, 20, 24, 28, 32, 36, 40));
    }

    @Test
    void obsidianDestroyerNominalChanceAtEveryLevel() throws IOException {
        assertChanceTable("Obsidian Destroyer", 10, 5, List.of(10, 15, 20, 25, 30));
    }

    @Test
    void tiersAndApplicationTypesMatchRegistry() throws IOException {
        assertEntry("Reforged", "Elite", "Weapons-and-Tools", 10);
        assertEntry("Fuse", "Ultimate", "Pickaxe", 1);
        assertEntry("Obsidian Destroyer", "Unique", "Pickaxe", 5);
    }

    @Test
    void shippedSetsAreExactAndRuntimeLimitsMatchEvenWithoutServerConfig() throws IOException {
        var types = section(yaml("Enchantment-Types.yml"), "Types");
        var tiers = List.of("WOODEN", "STONE", "COPPER", "IRON", "GOLDEN", "DIAMOND", "NETHERITE");
        var swords = items(tiers, "SWORD");
        var weapons = items(tiers, "AXE", "SWORD");
        weapons.add("BOW");
        var tools = items(tiers, "AXE", "PICKAXE", "SHOVEL");
        var weaponsAndTools = new HashSet<>(weapons);
        weaponsAndTools.addAll(tools);
        var armor = items(List.of("LEATHER", "CHAINMAIL", "IRON", "GOLDEN", "DIAMOND", "NETHERITE"),
                "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS");
        armor.add("TURTLE_HELMET");
        var damaged = new HashSet<>(weaponsAndTools);
        damaged.addAll(armor);

        assertMaterials(types, "Tool", tools);
        assertMaterials(types, "Weapons", weapons);
        assertMaterials(types, "Weapons-and-Tools", weaponsAndTools);
        assertMaterials(types, "Armor", armor);
        assertMaterials(types, "Damaged-Items", damaged);
        assertMaterials(types, "Sword-with-Copper", swords);
        assertEquals(swords, runtimeMaterials(EnchantMaterialRules::isSword));
        assertEquals(tools, runtimeMaterials(EnchantMaterialRules::isTool));
        assertEquals(weaponsAndTools, runtimeMaterials(EnchantMaterialRules::isWeaponOrTool));
        assertEquals(damaged, runtimeMaterials(EnchantMaterialRules::isRepairableGear));
    }

    @Test
    void onlyVisiblePagesUseAnUnoccupiedInventoryIndex() throws IOException {
        var types = section(yaml("Enchantment-Types.yml"), "Types");
        var positions = new HashSet<Integer>();
        for (var type : types.keySet()) {
            var config = section(types, type);
            if (Boolean.FALSE.equals(config.get("Menu"))) continue;
            var display = section(config, "Display-Item");
            var index = (int) display.get("Slot") - 1;
            assertTrue(positions.add(index), "collision at inventory index " + index);
        }
        assertEquals(11, positions.size(), "one page per piece");
    }

    @Test
    void reforgedChecksTheWornStacksIdentityInEitherHandBeforeRolling() {
        record Stack(String id) {}
        var held = new Stack("stack");
        var identicalCopy = new Stack("stack");
        var other = new Stack("other");
        assertEquals(held, identicalCopy);

        assertTrue(ToolEnchantLogic.isHeldStack(held, held, other));
        assertTrue(ToolEnchantLogic.isHeldStack(held, other, held));
        assertFalse(ToolEnchantLogic.isHeldStack(identicalCopy, held, other));
        assertFalse(ToolEnchantLogic.isHeldStack(identicalCopy, other, held));
        assertFalse(ToolEnchantLogic.isHeldStack(null, null, other));
        assertFalse(ToolEnchantLogic.isHeldStack(null, other, null));
        assertFalse(ToolEnchantLogic.isHeldStack(other, held, identicalCopy));

        assertTrue(ToolEnchantLogic.reforgedMayRoll(false, true, false, false, true, true));
        assertFalse(ToolEnchantLogic.reforgedMayRoll(true, true, false, false, true, true));
        assertFalse(ToolEnchantLogic.reforgedMayRoll(false, false, false, false, true, true));
        assertFalse(ToolEnchantLogic.reforgedMayRoll(false, true, true, false, true, true));
        assertFalse(ToolEnchantLogic.reforgedMayRoll(false, true, false, true, true, true));
        assertFalse(ToolEnchantLogic.reforgedMayRoll(false, true, false, false, false, true));
        assertFalse(ToolEnchantLogic.reforgedMayRoll(false, true, false, false, true, false));
    }

    @Test
    void toolAndUtilityEnchantsUseExpectedYamlTypes() throws IOException {
        for (String toolEnchant : List.of("Telepathy", "Haste", "Oxygenate", "Magnet", "Skilling")) {
            assertEquals("Tool", enchant(toolEnchant).get("Enchantment-Type"), toolEnchant);
        }
        assertEquals("Damaged-Items", enchant("Hell Forged").get("Enchantment-Type"));
    }

    @Test
    void reforgedWearHandlerUsesHighestPriorityAndIgnoresCancelled() throws NoSuchMethodException {
        var handler = ToolEnchantments.class
                .getMethod("onReforgedWear", PlayerItemDamageEvent.class)
                .getAnnotation(EventHandler.class);
        assertNotNull(handler);
        assertEquals(EventPriority.HIGHEST, handler.priority());
        assertTrue(handler.ignoreCancelled());
    }

    @Test
    void fuseHasNoChanceSystem() throws IOException {
        assertFalse(enchant("Fuse").containsKey("Chance-System"));
    }

    @Test
    void fuseUsesOnlyTheExistingBlastDropSeam() throws IOException {
        var picks = source(PICKS);
        var blast = between(picks, "public void onBlastBreak(", "public void onVeinMinerBreak(");
        assertInOrder(blast, "massBlockBreakCheck(player, blockList)", "CEnchantments.FUSE",
                "isOwnedByCurrentRegion(block.getLocation())", "breakBlastBlock(player, block, currentItem, blockList, fuse)",
                "blastSmelting.set(new ToolEnchantLogic.FuseBinding<>(blastBlocks))", "this.methods.playerBreakBlock(", "finally");
        var vein = between(picks, "public void onVeinMinerBreak(", "private boolean massBlockBreakCheck(");
        assertFalse(vein.contains("breakBlastBlock"));
    }

    @Test
    void fuseUsesAutoSmeltMappingAtOriginalAmountWithoutRollingAutoSmelt() throws IOException {
        var drops = between(source(PICKS), "public void onDropAlter(", "public void onExperience(");
        assertInOrder(drops, "isOreBlock(", "blast.matches(event, event.getBlock())",
                "getOreDrop(drop, drop.getAmount())", "return; // Fuse", "EnchantUtils.isEventActive(CEnchantments.AUTOSMELT",
                "getOreDrop(drop, drop.getAmount() + amountToAdd)");
        var fuse = between(drops, "final ToolEnchantLogic.FuseBinding", "return; // Fuse");
        assertFalse(fuse.contains("chanceSuccessful"));
        assertFalse(fuse.contains("isEventActive"));
    }

    @Test
    void obsidianDestroyerWhitelistsOnlyPlainObsidian() throws IOException {
        var dig = between(source(PICKS), "public void onObsidianDamage(", "public void onObsidianFinish(");
        assertInOrder(dig, "Bukkit.isOwnedByCurrentRegion(block.getLocation())",
                "block.getType() != Material.OBSIDIAN",
                "enchantment == null", "enchantments.containsKey(enchantment)", "setInstaBreak(true)");
        assertEquals(1, dig.split("Material\\.", -1).length - 1);
        assertFalse(dig.contains("canEnchantItem"));
    }

    @Test
    void obsidianDestroyerRollsOnlyAfterRecordingANewAttempt() throws IOException {
        var dig = between(source(PICKS), "public void onObsidianDamage(", "public void onObsidianFinish(");
        assertInOrder(dig, "this.obsidianAttempts.start(player.getUniqueId(), block)",
                "return;", "EnchantUtils.isEventActive(CEnchantments.OBSIDIAN_DESTROYER");
        assertEquals(1, dig.split("EnchantUtils.isEventActive\\(", -1).length - 1);
    }

    @Test
    void releasingDoesNotPermitAnotherRollButFinishingTheTargetDoes() throws IOException {
        var picks = source(PICKS);
        assertFalse(picks.contains("BlockDamageAbortEvent"));
        var cleanup = between(picks, "public void onObsidianFinish(", "public void onBlockClick(");
        assertInOrder(cleanup, "BlockBreakEvent", "obsidianAttempts.finish(",
                "PlayerChangedWorldEvent", "PlayerTeleportEvent", "PlayerQuitEvent");
        var attempts = new ToolEnchantLogic.DigAttempts<String, String>();
        assertTrue(attempts.start("player", "target"));
        attempts.finish("player", "other");
        assertFalse(attempts.start("player", "target"));
        attempts.finish("player", "target");
        assertTrue(attempts.start("player", "target"));
    }

    @Test
    void protectionCanVetoBothNativeAndBlastBreaksBeforeAnyBlockMutation() throws IOException {
        var picks = source(PICKS);
        assertTrue(picks.contains("event.setInstaBreak(true)"));
        assertFalse(picks.contains("setType("));
        assertFalse(picks.contains("breakNaturally("));
        var manualBreak = between(source("Methods.java"), "public boolean playerBreakBlock(", "private void dropXP(");
        assertInOrder(manualBreak, "new BlockBreakEvent(", "callEvent(blockBreak)", "if (blockBreak.isCancelled()) return true;",
                "block.setType(Material.AIR)");
    }

    private static void assertChanceTable(String name, int base, int increase, List<Integer> expected) throws IOException {
        var entry = enchant(name);
        var chance = section(entry, "Chance-System");
        assertEquals(base, chance.get("Base"));
        assertEquals(increase, chance.get("Increase"));
        assertEquals(expected, IntStream.rangeClosed(1, (int) entry.get("MaxPower"))
                .map(level -> base + increase * (level - 1)).boxed().toList());
        assertTrue(source("api/enums/CEnchantments.java")
                .contains("\"" + name + "\", \"" + entry.get("Enchantment-Type") + "\", " + base + ", " + increase + ")"));
    }

    private static void assertEntry(String name, String tier, String type, int max) throws IOException {
        var entry = enchant(name);
        assertEquals(true, entry.get("Enabled"));
        assertEquals(List.of(tier), entry.get("Categories"));
        assertEquals(type, entry.get("Enchantment-Type"));
        assertEquals(max, entry.get("MaxPower"));
    }

    private static Map<?, ?> enchant(String name) throws IOException {
        return section(section(yaml("Enchantments.yml"), "Enchantments"), name);
    }

    private static List<?> materials(Map<?, ?> types, String name) {
        return (List<?>) section(types, name).get("Enchantable-Items");
    }

    private static Set<String> items(List<String> tiers, String... families) {
        var result = new HashSet<String>();
        for (String tier : tiers) {
            for (String family : families) result.add(tier + "_" + family);
        }
        return result;
    }

    private static void assertMaterials(Map<?, ?> types, String type, Set<String> expected) {
        var actual = materials(types, type);
        assertEquals(expected, new HashSet<>(actual), type);
        assertEquals(expected.size(), actual.size(), type + " has duplicate materials");
    }

    private static Set<String> runtimeMaterials(Predicate<Material> eligible) {
        return Arrays.stream(Material.values()).filter(eligible).map(Material::name).collect(Collectors.toSet());
    }

    private static Map<?, ?> yaml(String name) throws IOException {
        return new Yaml().load(Files.readString(RESOURCES.resolve(name)));
    }

    private static Map<?, ?> section(Map<?, ?> map, Object key) {
        return assertInstanceOf(Map.class, map.get(key));
    }

    private static String source(String file) throws IOException {
        return Files.readString(JAVA.resolve(file));
    }

    private static String between(String source, String start, String end) {
        int from = source.indexOf(start);
        assertTrue(from >= 0, start);
        int to = source.indexOf(end, from + start.length());
        assertTrue(to >= 0, end);
        return source.substring(from, to);
    }

    private static void assertInOrder(String source, String... snippets) {
        int offset = 0;
        for (String snippet : snippets) {
            int found = source.indexOf(snippet, offset);
            assertTrue(found >= 0, snippet);
            offset = found + snippet.length();
        }
    }
}
