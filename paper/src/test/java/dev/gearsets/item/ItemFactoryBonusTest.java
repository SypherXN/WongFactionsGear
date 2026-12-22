package dev.gearsets.item;

import dev.gearsets.config.GearSet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Presentation and stat-table checks for a set piece. Uses the package-private lore and stats
 * helpers so no live item or potion registry is needed; potion naming takes the type key directly.
 */
class ItemFactoryBonusTest {

    private static final TextColor SET_COLOR = TextColor.fromHexString("#9BE7FF");

    @Test
    void explainsEveryConfiguredEffectInSetColour() {
        GearSet set = set(new GearSet.Effects(10.0, 10.0, 20.0, 25.0, 2.0, 2.0, 30.0, List.of()));

        List<String> lines = plain(ItemFactory.lore(set));

        assertEquals(List.of(
                "Yeti Set Bonus",
                "Wear all 4 pieces to activate:",
                "+10% damage to players",
                "-10% damage from entity hits",
                "-20% knockback taken",
                "+25% damage to mobs",
                "+30% damage with bow arrows (not crossbows)",
                "2× mob XP",
                "2× common mob loot"), lines);
        assertTrue(lines.get(2).contains("players"));
        assertFalse(lines.stream().anyMatch(line -> line.contains("crossbow damage")));
    }

    @Test
    void attributeModifierKeysAreUniquePerSlot() {
        List<EquipmentSlot> slots = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (String stat : List.of("armor", "armor_toughness", "knockback_resistance")) {
            for (EquipmentSlot slot : slots) {
                assertTrue(keys.add(ItemFactory.modifierKey(stat, slot)), stat + " key repeats for " + slot);
            }
        }
        assertEquals(12, keys.size());
        assertEquals("armor_head", ItemFactory.modifierKey("armor", EquipmentSlot.HEAD));
    }

    @Test
    void headingAndBonusLinesUseTheSetColourAndAreNotItalic() {
        GearSet set = set(new GearSet.Effects(10.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of()));

        List<Component> lore = ItemFactory.lore(set);

        assertEquals(SET_COLOR, lore.get(0).color());
        assertEquals(SET_COLOR, lore.get(2).color());
        assertEquals(NamedTextColor.GRAY, lore.get(1).color());
        for (Component line : lore) {
            assertEquals(TextDecoration.State.FALSE,
                    line.decoration(TextDecoration.ITALIC), plain(line));
        }
    }

    @Test
    void neutralEffectsAreOmittedEntirely() {
        GearSet set = set(new GearSet.Effects(0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of()));

        assertTrue(ItemFactory.lore(set).isEmpty());
    }

    @Test
    void hugeFiniteDamageKeepsItsValueInsteadOfSaturatingAtLongMax() {
        GearSet set = set(new GearSet.Effects(1.0e20, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of()));

        assertEquals(List.of(
                "Yeti Set Bonus",
                "Wear all 4 pieces to activate:",
                "+1.0E20% damage to players"), plain(ItemFactory.lore(set)));
        assertFalse(plain(ItemFactory.lore(set)).stream()
                .anyMatch(line -> line.contains("9223372036854775807")));
    }

    @Test
    void fractionalPercentagesAndReducedMultipliersKeepTheirValue() {
        GearSet set = set(new GearSet.Effects(12.5, 7.5, 2.5, 0.0, 0.5, 1.5, 0.0, List.of()));

        assertEquals(List.of(
                "Yeti Set Bonus",
                "Wear all 4 pieces to activate:",
                "+12.5% damage to players",
                "-7.5% damage from entity hits",
                "-2.5% knockback taken",
                "0.5× mob XP",
                "1.5× common mob loot"), plain(ItemFactory.lore(set)));
    }

    @Test
    void potionTextShowsTheConfiguredLevelNotTheAmplifier() {
        assertEquals("Speed I", ItemFactory.potionText("speed", 0));
        assertEquals("Speed IV", ItemFactory.potionText("speed", 3));
        assertEquals("Jump Boost II", ItemFactory.potionText("jump_boost", 1));
        assertEquals("Fire Resistance CCLVI", ItemFactory.potionText("fire_resistance", 255));
    }

    @Test
    void issueStatsMatchTheDocumentedNetheritePlusBaseline() {
        assertStats(EquipmentSlot.HEAD, 4, 480);
        assertStats(EquipmentSlot.CHEST, 9, 680);
        assertStats(EquipmentSlot.LEGS, 7, 640);
        assertStats(EquipmentSlot.FEET, 4, 560);
    }

    /** Exact values, so neither a drift below netherite nor an accidental leather add-on can pass. */
    private static void assertStats(EquipmentSlot slot, int armor, int durability) {
        ItemFactory.ArmorStats stats = ItemFactory.statsFor(slot);
        assertEquals(armor, stats.armor(), slot + " armor");
        assertEquals(4.0, stats.toughness(), slot + " toughness");
        assertEquals(0.15, stats.knockbackResistance(), slot + " knockback");
        assertEquals(durability, stats.maxDurability(), slot + " durability");
    }

    @Test
    void weaponLoreShowsEveryConfiguredEffectInSetColour() {
        Map<String, Integer> enchantments = new LinkedHashMap<>();
        enchantments.put("life_steal", 3);
        enchantments.put("wither_touch", 1);
        LinkedHashSet<String> suppressed = new LinkedHashSet<>();
        suppressed.add("shield_wall");
        suppressed.add("guard_up");
        GearSet.WeaponEffects effects = new GearSet.WeaponEffects(
                12.5, 7.5, 10.0, List.of(), enchantments, suppressed, 25.0);
        GearSet set = set(new GearSet.Effects(0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of()));

        List<Component> lore = ItemFactory.weaponLore(set, weapon(effects));

        assertEquals(List.of(
                "Yeti Weapon Bonus",
                "Requires full Yeti armor set:",
                "+12.5% damage to players",
                "+7.5% damage to mobs",
                "-10% damage from entity hits",
                "Life Steal III",
                "Wither Touch I",
                "Suppresses Shield Wall",
                "Suppresses Guard Up",
                "Ignores 25% damage reduction"), plain(lore));
        assertEquals(SET_COLOR, lore.get(0).color());
        assertEquals(NamedTextColor.GRAY, lore.get(1).color());
        assertEquals(SET_COLOR, lore.get(2).color());
        for (Component line : lore) {
            assertEquals(TextDecoration.State.FALSE,
                    line.decoration(TextDecoration.ITALIC), plain(line));
        }
    }

    @Test
    void weaponLoreIsEmptyWhenNoEffectsAreActive() {
        GearSet set = set(new GearSet.Effects(0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of()));
        GearSet.WeaponEffects empty = new GearSet.WeaponEffects(
                0.0, 0.0, 0.0, List.of(), Map.of(), java.util.Set.of(), 0.0);

        assertTrue(ItemFactory.weaponLore(set, weapon(empty)).isEmpty());
    }

    @Test
    void armorLoreIsUnchangedByWeaponSupport() {
        GearSet.Weapon weapon = weapon(new GearSet.WeaponEffects(
                12.5, 7.5, 10.0, List.of(), Map.of("life_steal", 3),
                java.util.Set.of("shield_wall"), 25.0));
        GearSet set = set(new GearSet.Effects(10.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of()),
                Map.of("frostbrand", weapon));

        assertEquals(List.of(
                "Yeti Set Bonus",
                "Wear all 4 pieces to activate:",
                "+10% damage to players"), plain(ItemFactory.lore(set)));
    }

    private static GearSet set(GearSet.Effects effects) {
        return set(effects, Map.of());
    }

    private static GearSet set(GearSet.Effects effects, Map<String, GearSet.Weapon> weapons) {
        GearSet.Display display = new GearSet.Display(
                SET_COLOR, false, Particle.DUST, 0, 10, false, true);
        return new GearSet("yeti", "Yeti", Map.of(), effects, display, weapons);
    }

    private static GearSet.Weapon weapon(GearSet.WeaponEffects effects) {
        return new GearSet.Weapon("frostbrand", Material.DIAMOND_SWORD, "Frostbrand", effects);
    }

    private static List<String> plain(List<Component> lore) {
        return lore.stream()
                .map(PlainTextComponentSerializer.plainText()::serialize)
                .toList();
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
