package dev.sypherxn.customenchantments.sim.data;

import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupSpaceTest {

    private static SimTuning tuning;
    private static SetupSpace space;

    @BeforeAll
    static void loadShipped() throws Exception {
        tuning = SimTuning.load(Path.of("src/main/resources"));
        space = new SetupSpace(tuning);
    }

    @Test
    void activeCapChecksWeaponAndEveryArmorSlotSeparately() {
        final Setup seed = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
        final Setup dense = space.fitSlots(seed, true, new SplittableRandom(7));
        final var base = new SetupSpace(tuning.withCeSlotCap(9));
        rejected("weapon.enchants: exceeds configured CE slot cap 9", () -> base.validate(dense));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            rejected("armor." + slot + ".enchants: exceeds configured CE slot cap 9",
                    () -> base.validate(seed.withPiece(slot, dense.armor().get(slot))));
        }
        final Setup capped = base.fitSlots(dense, false, new SplittableRandom(7));
        assertTrue(base.fullSlots(capped)); // 45 enchants total, not a cap of 9 on the whole fighter
        assertEquals(capped, base.fitSlots(dense, false, new SplittableRandom(7)));
        base.neighbors(capped).forEach(base::validate);
    }

    @Test
    void setupCopiesAllMapsAndComparesByEquipment() {
        final var levels = new HashMap<>(Map.of("Rage", 1));
        final var pieces = new HashMap<>(Map.of(ArmorSlot.HEAD, new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, levels)));
        final Setup original = new Setup(new Weapon(WeaponType.DIAMOND_SWORD, 1, levels), pieces, null);
        final Setup copy = new Setup(original.weapon(), original.armor(), null);
        levels.put("Rage", 2);
        pieces.clear();
        final Setup candidate = copy.withWeapon(new Weapon(WeaponType.DIAMOND_SWORD, 1, levels))
                .withPiece(ArmorSlot.HEAD, null);
        assertEquals(1, original.weapon().enchants().get("Rage"));
        assertEquals(1, original.armor().get(ArmorSlot.HEAD).enchants().get("Rage"));
        assertEquals(original, copy);
        assertEquals(0, original.compareTo(copy));
        assertNotEquals(original, candidate);
        assertEquals(-Integer.signum(candidate.compareTo(original)), Integer.signum(original.compareTo(candidate)));
        assertThrows(UnsupportedOperationException.class, () -> original.weapon().enchants().clear());
        assertThrows(UnsupportedOperationException.class, () -> original.armor().clear());
    }

    @Test
    void rageIsSwordOnlyInBundledTuningAndSetupValidation() {
        assertEquals("Sword", tuning.enchant("Rage").itemType());
        space.validate(setup(WeaponType.NETHERITE_SWORD, "Rage", 6));
        rejected("weapon.enchants.Rage: illegal item type",
                () -> space.validate(setup(WeaponType.NETHERITE_AXE, "Rage", 6)));
    }

    @Test
    void rejectsOutOfScopeEquipmentAndLevelsWithTheOffendingField() {
        rejected("weapon.enchants.Overdraw", () -> space.validate(setup(WeaponType.DIAMOND_SWORD, "Overdraw", 1)));
        rejected("weapon.enchants.Execute", () -> space.validate(setup(WeaponType.NETHERITE_AXE, "Execute", 1)));
        rejected("weapon.enchants.Pummel", () -> space.validate(setup(WeaponType.NETHERITE_AXE, "Pummel", 1)));
        rejected("weapon.enchants.Execute", () -> space.validate(setup(WeaponType.DIAMOND_SWORD,
                "Execute", tuning.enchant("Execute").maxLevel() + 1)));
        final var overCap = new HashMap<String, Integer>();
        for (int i = 0; i <= tuning.ceSlotCap(); i++) overCap.put("enchant " + i, 1);
        rejected("weapon.enchants: exceeds configured CE slot cap", () ->
                space.validate(new Setup(new Weapon(WeaponType.DIAMOND_SWORD, 0, overCap))));
        space.validateMatchup(new Setup(new Weapon(WeaponType.NETHERITE_AXE)),
                new Setup(new Weapon(WeaponType.BOW)));
        space.validateMatchup(new Setup(new Weapon(WeaponType.BOW)),
                new Setup(new Weapon(WeaponType.NETHERITE_SWORD)));
    }

    @Test
    void fourMatchingPiecesEnableOnlyTheSelectedSetAndNeighborsStayLegal() {
        final Setup bare = new Setup(new Weapon(WeaponType.BOW));
        final Setup ranger = space.validate(bare.withGearSet("ranger"));
        final Setup incomplete = ranger.withPiece(ArmorSlot.HEAD, null);
        rejected("gearSet.ranger", () -> space.validate(incomplete));
        assertEquals(tuning.gearSet("ranger"), space.gearEffects(ranger));
        assertEquals(tuning.gearSet("phantom"), space.gearEffects(bare.withGearSet("phantom")));
        assertEquals(0.0, space.gearEffects(bare).damageDealtPp());
        assertEquals(0.0, space.gearEffects(bare).damageTakenPp());
        assertEquals(0.0, space.gearEffects(bare).bowDamageDealtPp());
        assertEquals(24.0, ranger.armorPoints());
        assertEquals(16.0, ranger.toughness());
        assertTrue(space.neighbors(ranger).contains(ranger.withGearSet("yeti")));

        final Setup sword = setup(WeaponType.DIAMOND_SWORD, "Execute", 1).withGearSet("yeti");
        final var neighbors = space.neighbors(sword);
        assertTrue(neighbors.contains(setup(WeaponType.NETHERITE_SWORD, "Execute", 1).withGearSet("yeti")));
        assertTrue(neighbors.contains(setup(WeaponType.DIAMOND_SWORD, "Execute", 2).withGearSet("yeti")));
        assertTrue(neighbors.contains(new Setup(new Weapon(WeaponType.DIAMOND_SWORD)).withGearSet("yeti")));
        assertFalse(neighbors.stream().anyMatch(next -> next.weapon().type().kind() == WeaponType.Kind.AXE));
        for (final Setup source : new Setup[]{sword, ranger, bare, new Setup(new Weapon(WeaponType.DIAMOND_AXE))}) {
            final var generated = space.neighbors(source);
            assertFalse(generated.isEmpty());
            assertEquals(generated.size(), generated.stream().distinct().count());
            generated.forEach(next -> space.validateMatchup(source, next));
        }
    }

    private static Setup setup(final WeaponType type, final String name, final int level) {
        return new Setup(new Weapon(type, 0, Map.of(name, level)));
    }

    private static void rejected(final String key, final Runnable action) {
        final var ex = assertThrows(IllegalArgumentException.class, action::run);
        assertTrue(ex.getMessage().contains(key), ex::getMessage);
    }
}
