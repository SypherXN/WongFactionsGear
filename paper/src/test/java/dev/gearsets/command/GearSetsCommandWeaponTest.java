package dev.gearsets.command;

import dev.gearsets.config.GearSet;
import dev.gearsets.service.GearSetsService;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure resolution, completion and diagnostic helpers behind /gearsets give and debug. */
class GearSetsCommandWeaponTest {

    private static final GearSet WITH_WEAPONS = set(true);
    private static final GearSet WITHOUT_WEAPONS = set(false);

    @Test
    void defaultAndAllGiveArmorOnlyInHeadToFeetOrder() {
        for (String arg : new String[]{null, "all", "ALL"}) {
            GearSetsCommand.GiveSelection selection = GearSetsCommand.resolveGive(WITH_WEAPONS, arg);
            assertNull(selection.error());
            assertEquals(List.of("Yeti Helmet", "Yeti Chestplate", "Yeti Leggings", "Yeti Boots"),
                    selection.pieces().stream().map(GearSet.Piece::name).toList());
            assertTrue(selection.weapons().isEmpty(), "all stays armor-only for backward compatibility");
        }
    }

    @Test
    void fullGivesArmorAndEveryWeaponInDeclarationOrder() {
        GearSetsCommand.GiveSelection selection = GearSetsCommand.resolveGive(WITH_WEAPONS, "full");

        assertNull(selection.error());
        assertEquals(4, selection.pieces().size());
        assertEquals(List.of("frostbrand", "icebreaker"),
                selection.weapons().stream().map(GearSet.Weapon::id).toList());
    }

    @Test
    void fullOnAWeaponlessSetIsJustTheArmor() {
        GearSetsCommand.GiveSelection selection = GearSetsCommand.resolveGive(WITHOUT_WEAPONS, "full");

        assertNull(selection.error());
        assertEquals(4, selection.pieces().size());
        assertTrue(selection.weapons().isEmpty());
        assertFalse(selection.label().contains("weapons"), "armor-only wording");
        assertEquals(GearSetsCommand.resolveGive(WITHOUT_WEAPONS, "all").label(), selection.label());
    }

    @Test
    void weaponTagWithoutWeaponValueIsReportedAsUntagged() {
        assertTrue(reason(WITH_WEAPONS, tag("yeti", null), Material.DIAMOND_SWORD).contains("no weapon tags"));
    }

    @Test
    void pieceNamesAndAliasesResolveToThatSinglePiece() {
        assertEquals("Yeti Helmet", single(WITH_WEAPONS, "head").pieces().get(0).name());
        assertEquals("Yeti Helmet", single(WITH_WEAPONS, "Helmet").pieces().get(0).name());
        assertEquals("Yeti Chestplate", single(WITH_WEAPONS, "chest").pieces().get(0).name());
        assertEquals("Yeti Leggings", single(WITH_WEAPONS, "pants").pieces().get(0).name());
        assertEquals("Yeti Boots", single(WITH_WEAPONS, "boots").pieces().get(0).name());
        assertTrue(single(WITH_WEAPONS, "head").weapons().isEmpty());
        assertEquals("Yeti Helmet", single(WITH_WEAPONS, "head").label());
    }

    @Test
    void weaponIdResolvesCaseInsensitivelyToOnlyThatWeapon() {
        GearSetsCommand.GiveSelection selection = GearSetsCommand.resolveGive(WITH_WEAPONS, "FrostBrand");

        assertNull(selection.error());
        assertTrue(selection.pieces().isEmpty());
        assertEquals(List.of("frostbrand"), selection.weapons().stream().map(GearSet.Weapon::id).toList());
        assertEquals("Frostbrand", selection.label());
    }

    @Test
    void unknownArgumentListsPiecesAndConfiguredWeapons() {
        GearSetsCommand.GiveSelection selection = GearSetsCommand.resolveGive(WITH_WEAPONS, "sword");

        assertNotNull(selection.error());
        assertTrue(selection.pieces().isEmpty() && selection.weapons().isEmpty());
        assertTrue(selection.error().contains("'sword'"));
        for (String valid : List.of("all", "full", "head", "chest", "legs", "feet", "frostbrand", "icebreaker")) {
            assertTrue(selection.error().contains(valid), "error lists " + valid + ": " + selection.error());
        }
    }

    @Test
    void unknownArgumentOnAWeaponlessSetMentionsNoWeapons() {
        String error = GearSetsCommand.resolveGive(WITHOUT_WEAPONS, "sword").error();

        assertNotNull(error);
        assertFalse(error.contains("weapon:"), error);
        assertTrue(error.contains("head, chest, legs or feet"), error);
    }

    @Test
    void weaponIdOfAnotherSetDoesNotResolve() {
        assertNotNull(GearSetsCommand.resolveGive(WITHOUT_WEAPONS, "frostbrand").error());
    }

    @Test
    void suggestionsAddFullAndWeaponIdsOnlyForSetsWithWeapons() {
        assertEquals(List.of("all", "head", "chest", "legs", "feet"),
                GearSetsCommand.giveSuggestions(WITHOUT_WEAPONS));
        assertEquals(List.of("all", "head", "chest", "legs", "feet"), GearSetsCommand.giveSuggestions(null));
        assertEquals(List.of("all", "head", "chest", "legs", "feet", "full", "frostbrand", "icebreaker"),
                GearSetsCommand.giveSuggestions(WITH_WEAPONS));
    }

    @Test
    void inactiveReasonExplainsEachFailureInTheOrderTheServiceChecks() {
        assertTrue(reason(WITH_WEAPONS, null, null).contains("empty"));
        assertTrue(reason(WITH_WEAPONS, null, Material.AIR).contains("empty"));
        assertTrue(reason(WITH_WEAPONS, null, Material.DIAMOND_SWORD).contains("no weapon tags"));
        assertTrue(reason(null, tag("yeti", "frostbrand"), Material.DIAMOND_SWORD).contains("no full armor set"));
        assertTrue(reason(WITHOUT_WEAPONS, tag("yeti", "frostbrand"), Material.DIAMOND_SWORD).contains("has no weapons"));
        assertTrue(reason(WITH_WEAPONS, tag("other", "frostbrand"), Material.DIAMOND_SWORD)
                .contains("belongs to set other, active set is yeti"));
        assertTrue(reason(WITH_WEAPONS, tag(null, "frostbrand"), Material.DIAMOND_SWORD).contains("belongs to set"));
        assertTrue(reason(WITH_WEAPONS, tag("yeti", " "), Material.DIAMOND_SWORD).contains("no id"));
        assertTrue(reason(WITH_WEAPONS, tag("yeti", "ghost"), Material.DIAMOND_SWORD).contains("unknown weapon id ghost"));
        String material = reason(WITH_WEAPONS, tag("yeti", "frostbrand"), Material.IRON_SWORD);
        assertTrue(material.contains("IRON_SWORD") && material.contains("DIAMOND_SWORD"), material);
    }

    private static GearSetsCommand.GiveSelection single(GearSet set, String arg) {
        GearSetsCommand.GiveSelection selection = GearSetsCommand.resolveGive(set, arg);
        assertNull(selection.error(), arg);
        assertEquals(1, selection.pieces().size(), arg);
        return selection;
    }

    private static String reason(GearSet active, GearSetsService.WeaponTag tag, Material material) {
        return GearSetsCommand.inactiveWeaponReason(active, tag, material);
    }

    private static GearSetsService.WeaponTag tag(String set, String weapon) {
        return new GearSetsService.WeaponTag(set, weapon);
    }

    private static GearSet set(boolean weapons) {
        Map<EquipmentSlot, GearSet.Piece> pieces = new LinkedHashMap<>();
        pieces.put(EquipmentSlot.FEET, new GearSet.Piece(EquipmentSlot.FEET, Material.DIAMOND_BOOTS, "Yeti Boots"));
        pieces.put(EquipmentSlot.LEGS, new GearSet.Piece(EquipmentSlot.LEGS, Material.DIAMOND_LEGGINGS, "Yeti Leggings"));
        pieces.put(EquipmentSlot.CHEST, new GearSet.Piece(EquipmentSlot.CHEST, Material.DIAMOND_CHESTPLATE, "Yeti Chestplate"));
        pieces.put(EquipmentSlot.HEAD, new GearSet.Piece(EquipmentSlot.HEAD, Material.DIAMOND_HELMET, "Yeti Helmet"));
        GearSet.Effects effects = new GearSet.Effects(0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, List.of());
        GearSet.Display display = new GearSet.Display(
                TextColor.fromHexString("#9BE7FF"), false, Particle.DUST, 0, 10, false, true);
        Map<String, GearSet.Weapon> configured = new LinkedHashMap<>();
        if (weapons) {
            GearSet.WeaponEffects none = new GearSet.WeaponEffects(
                    0.0, 0.0, 0.0, List.of(), Map.of(), Set.of(), 0.0);
            configured.put("frostbrand", new GearSet.Weapon("frostbrand", Material.DIAMOND_SWORD, "Frostbrand", none));
            configured.put("icebreaker", new GearSet.Weapon("icebreaker", Material.DIAMOND_AXE, "Icebreaker", none));
        }
        return new GearSet("yeti", "Yeti", pieces, effects, display, configured);
    }
}
