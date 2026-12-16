package dev.sypherxn.customenchantments.sim.data;

import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Shared setup validator and one-step search mutations for the duel roster. */
public final class SetupSpace {

    private static final int MAX_WEAPON_VANILLA_LEVEL = 7;
    private static final int MAX_ARMOR_VANILLA_LEVEL = 6;
    private static final int MAX_FIRE_ASPECT_LEVEL = 4;
    private static final int MAX_FLAME_LEVEL = 3;
    private static final int MAX_THORNS_LEVEL = 5;
    /** Vanilla Unbreaking III plus the server's two extra levels. */
    public static final int MAX_UNBREAKING_LEVEL = 5;

    // Intentional allowlist: utility, positional chase, allies and extra targets are not a duel model.
    private static final List<String> ROSTER = List.of(
            "Rage", "Fast Turn", "Assassin", "Enrage", "Greatsword", "Execute", "Thundering Blow",
            "Double Strike", "Paralyze", "Poison", "Block", "Inversion", "Lifesteal", "Vampire",
            "Rekt", "Berserk", "Blacksmith", "Anti Gank", "Barbarian", "Insanity", "Rogue",
            "Devour", "Bleed", "Deep Wounds", "Blessed",
            "Venom", "Overdraw", "Piercing", "Sniper", "Longbow", "Multi Arrow", "Boom", "Lightning",
            "Infernal", "Explosive", "Hellfire", "Poison Shot", "Unfocus", "Arrow Lifesteal",
            "Pacify", "Virus", "Quickdraw", "Arrow Break",
            "Armored", "Tank", "Heavy", "Valor", "Aegis", "Creeper Armor", "Diminish", "Crouch", "Dodge",
            "Death God", "Feign Death", "Hulk", "Marksman", "Deathbringer", "Drunk", "Cyborg", "Cactus",
            "Stormcaller", "Molten", "Poisoned", "Wither", "Voodoo", "Tenacity", "Bulwark", "Last Stand",
            "Undying", "Curse", "Ender Walker", "Rocket Escape", "Arrow Deflect", "Enlightened", "Blood Lust",
            "Overload", "Obsidianshield", "Ninja", "Blight", "Hardened", "Demon Forged", "Disintegrate",
            "Eagle Eye", "Angelic", "Implants", "Ender Shift", "Destruction", "Plague Carrier",
            "Nursery", "Protection", "Hell Forged", "Blizzard", "Acid Rain", "Sand Storm", "Radiant", "Intimidate",
            "Clarity", "Gears");

    // Accept for exact loadout entry/reload without changing existing random fills or search candidates.
    private static final List<String> EXPLICIT_ONLY = List.of("Clarity", "Gears");

    private static final SimTuning.GearSet NO_SET = new SimTuning.GearSet(0.0, 0.0, 0.0, 0.0, List.of());

    private final SimTuning tuning;

    public SetupSpace(final SimTuning tuning) {
        this.tuning = Objects.requireNonNull(tuning, "tuning");
        // Missing roster entries are configuration errors, not silently unavailable candidates.
        ROSTER.forEach(tuning::enchant);
    }

    /** The explicit v1 combat setup allowlist (including accepted inert enchants), in stable order. */
    public static List<String> roster() {
        return ROSTER;
    }

    public Setup validate(final Setup setup) {
        final var weapon = setup.weapon();
        level("weapon." + (setup.bow() ? "power" : "sharpness"), weapon.vanillaLevel(), 0, MAX_WEAPON_VANILLA_LEVEL);
        level("weapon.fireAspect", weapon.fireAspect(), 0,
                weapon.type().kind() == WeaponType.Kind.SWORD ? MAX_FIRE_ASPECT_LEVEL : 0);
        level("weapon.flame", weapon.flame(), 0,
                weapon.type().kind() == WeaponType.Kind.BOW ? MAX_FLAME_LEVEL : 0);
        validateEnchants("weapon", weapon.enchants(), type -> allowsWeapon(type, weapon.type()));
        for (final var entry : setup.armor().entrySet()) {
            final String field = "armor." + entry.getKey();
            final ArmorPiece piece = entry.getValue();
            level(field + ".protection", piece.protection(), 0, MAX_ARMOR_VANILLA_LEVEL);
            level(field + ".projectileProtection", piece.projectileProtection(), 0, MAX_ARMOR_VANILLA_LEVEL);
            level(field + ".thorns", piece.thorns(), 0, MAX_THORNS_LEVEL);
            level(field + ".unbreaking", piece.unbreaking(), 0, MAX_UNBREAKING_LEVEL);
            validateEnchants(field, piece.enchants(), type -> allowsArmor(type, entry.getKey()));
        }
        gearEffects(setup);
        return setup;
    }

    public void validateMatchup(final Setup a, final Setup b) {
        if (a.bow() != b.bow()) throw new IllegalArgumentException("matchup.weapon: melee-vs-bow is not supported (a sword or axe cannot face a bow)");
        validate(a);
        validate(b);
    }

    public SimTuning.GearSet gearEffects(final Setup setup) {
        if (setup.gearSet() == null) {
            if (setup.armor().values().stream().anyMatch(piece -> piece.material() == ArmorMaterial.GEAR_SET)) {
                throw new IllegalArgumentException("gearSet: set pieces require a selected set");
            }
            return NO_SET;
        }
        if (setup.armor().size() != ArmorSlot.values().length
                || setup.armor().values().stream().anyMatch(piece -> piece.material() != ArmorMaterial.GEAR_SET)) {
            throw new IllegalArgumentException("gearSet." + setup.gearSet() + ": requires all four set pieces");
        }
        return tuning.gearSet(setup.gearSet());
    }

    private void validateEnchants(final String field, final Map<String, Integer> enchants, final Predicate<String> typeFits) {
        if (enchants.size() > tuning.ceSlotCap()) {
            throw new IllegalArgumentException(field + ".enchants: exceeds configured CE slot cap " + tuning.ceSlotCap());
        }
        for (final var entry : enchants.entrySet()) {
            final String name = entry.getKey();
            final String key = field + ".enchants." + name;
            if (!ROSTER.contains(name)) throw new IllegalArgumentException(key + ": unmodeled enchantment");
            final var enchant = tuning.enchant(name);
            if (!enchant.enabled()) throw new IllegalArgumentException(key + ": disabled enchantment");
            if (!typeFits.test(enchant.itemType())) throw new IllegalArgumentException(key + ": illegal item type");
            level(key, entry.getValue(), 1, enchant.maxLevel());
        }
    }

    private static void level(final String key, final int level, final int min, final int max) {
        if (level < min || level > max) throw new IllegalArgumentException(key + ": level must be in [" + min + ", " + max + "]");
    }

    private static boolean allowsWeapon(final String type, final WeaponType weapon) {
        return switch (type) {
            case "Sword", "Sword-with-Copper" -> weapon.kind() == WeaponType.Kind.SWORD;
            case "Axe" -> weapon.kind() == WeaponType.Kind.AXE;
            case "Bow" -> weapon.kind() == WeaponType.Kind.BOW;
            case "Sword-and-Axe" -> weapon.kind() != WeaponType.Kind.BOW;
            case "Weapons", "Sword-Axe-and-Bow", "Weapons-and-Tools", "Damaged-Items" -> true;
            default -> false;
        };
    }

    private static boolean allowsArmor(final String type, final ArmorSlot slot) {
        return switch (type) {
            case "Armor", "Damaged-Items" -> true;
            case "Helmet" -> slot == ArmorSlot.HEAD;
            case "Chestplate" -> slot == ArmorSlot.CHEST;
            case "Leggings" -> slot == ArmorSlot.LEGS;
            case "Boots" -> slot == ArmorSlot.FEET;
            case "Helmet-and-Boots" -> slot == ArmorSlot.HEAD || slot == ArmorSlot.FEET;
            default -> false;
        };
    }

    public boolean fullSlots(final Setup setup) {
        final int cap = tuning.ceSlotCap();
        return setup.weapon().enchants().size() == cap && setup.armor().size() == ArmorSlot.values().length
                && setup.armor().values().stream().allMatch(piece -> piece.enchants().size() == cap);
    }

    /** Fits balance templates to the active cap; regular setup validation never drops or adds enchants. */
    public Setup fitSlots(final Setup setup, final boolean fill, final SplittableRandom random) {
        final Weapon weapon = setup.weapon();
        final var levels = fitSlots(weapon.enchants(), type -> allowsWeapon(type, weapon.type()), fill, random);
        Setup fitted = levels == weapon.enchants() ? setup
                : setup.withWeapon(new Weapon(weapon.type(), weapon.vanillaLevel(), weapon.fireAspect(), weapon.flame(), levels));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final ArmorPiece existing = setup.armor().get(slot);
            if (existing == null && !fill) continue;
            final ArmorPiece piece = existing == null ? new ArmorPiece(ArmorMaterial.NETHERITE) : existing;
            final var armorLevels = fitSlots(piece.enchants(), type -> allowsArmor(type, slot), fill, random);
            if (existing == null || armorLevels != piece.enchants()) fitted = fitted.withPiece(slot, piece.withEnchants(armorLevels));
        }
        if (fill && !fullSlots(fitted)) {
            throw new IllegalArgumentException("not enough legal roster enchants to fill CE slot cap "
                    + tuning.ceSlotCap() + " on every item of " + weapon.type());
        }
        return validate(fitted);
    }

    private Map<String, Integer> fitSlots(final Map<String, Integer> existing, final Predicate<String> typeFits,
                                          final boolean fill, final SplittableRandom random) {
        final int cap = tuning.ceSlotCap();
        if (existing.size() <= cap && (!fill || existing.size() == cap)) return existing;
        final Map<String, Integer> result = new HashMap<>(existing);
        if (result.size() > cap) {
            final List<String> keys = new ArrayList<>(existing.keySet());
            Collections.shuffle(keys, new Random(random.nextLong()));
            keys.subList(cap, keys.size()).forEach(result::remove);
        } else {
            final List<String> pool = new ArrayList<>();
            for (final String name : ROSTER) {
                final var enchant = tuning.enchant(name);
                if (!EXPLICIT_ONLY.contains(name) && !existing.containsKey(name) && enchant.enabled()
                        && typeFits.test(enchant.itemType())) pool.add(name);
            }
            Collections.shuffle(pool, new Random(random.nextLong()));
            for (final String name : pool) {
                result.put(name, tuning.enchant(name).maxLevel());
                if (result.size() == cap) break;
            }
        }
        return result;
    }

    public List<Setup> neighbors(final Setup setup) {
        validate(setup);
        final List<Setup> result = new ArrayList<>();
        final Weapon weapon = setup.weapon();
        for (final WeaponType type : WeaponType.values()) {
            if (type == weapon.type() || (type.kind() == WeaponType.Kind.BOW) != setup.bow()) continue;
            if (weapon.fireAspect() > 0 && type.kind() != WeaponType.Kind.SWORD) continue;
            if (weapon.flame() > 0 && type.kind() != WeaponType.Kind.BOW) continue;
            if (weapon.enchants().keySet().stream().allMatch(name -> allowsWeapon(tuning.enchant(name).itemType(), type))) {
                result.add(setup.withWeapon(new Weapon(type, weapon.vanillaLevel(), weapon.fireAspect(), weapon.flame(), weapon.enchants())));
            }
        }
        adjacent(weapon.vanillaLevel(), MAX_WEAPON_VANILLA_LEVEL, changed ->
                result.add(setup.withWeapon(new Weapon(weapon.type(), changed, weapon.fireAspect(), weapon.flame(), weapon.enchants()))));
        if (weapon.type().kind() == WeaponType.Kind.SWORD) {
            adjacent(weapon.fireAspect(), MAX_FIRE_ASPECT_LEVEL, changed ->
                    result.add(setup.withWeapon(new Weapon(weapon.type(), weapon.vanillaLevel(), changed, weapon.flame(), weapon.enchants()))));
        }
        if (weapon.type().kind() == WeaponType.Kind.BOW) {
            adjacent(weapon.flame(), MAX_FLAME_LEVEL, changed ->
                    result.add(setup.withWeapon(new Weapon(weapon.type(), weapon.vanillaLevel(), weapon.fireAspect(), changed, weapon.enchants()))));
        }
        mutateEnchants(weapon.enchants(), type -> allowsWeapon(type, weapon.type()), changed ->
                result.add(setup.withWeapon(new Weapon(weapon.type(), weapon.vanillaLevel(), weapon.fireAspect(), weapon.flame(), changed))));

        for (final ArmorSlot slot : ArmorSlot.values()) {
            final ArmorPiece piece = setup.armor().get(slot);
            if (setup.gearSet() == null) {
                for (final ArmorMaterial material : List.of(ArmorMaterial.DIAMOND, ArmorMaterial.NETHERITE)) {
                    if (piece == null) result.add(setup.withPiece(slot, new ArmorPiece(material)));
                    else if (material != piece.material()) result.add(setup.withPiece(slot, piece.withMaterial(material)));
                }
            }
            if (piece != null) {
                adjacent(piece.protection(), MAX_ARMOR_VANILLA_LEVEL, changed ->
                        result.add(setup.withPiece(slot, piece.withProtection(changed))));
                adjacent(piece.projectileProtection(), MAX_ARMOR_VANILLA_LEVEL, changed ->
                        result.add(setup.withPiece(slot, piece.withProjectileProtection(changed))));
                adjacent(piece.thorns(), MAX_THORNS_LEVEL, changed ->
                        result.add(setup.withPiece(slot, piece.withThorns(changed))));
                adjacent(piece.unbreaking(), MAX_UNBREAKING_LEVEL, changed ->
                        result.add(setup.withPiece(slot, piece.withUnbreaking(changed))));
                mutateEnchants(piece.enchants(), type -> allowsArmor(type, slot), changed ->
                        result.add(setup.withPiece(slot, piece.withEnchants(changed))));
            }
        }
        tuning.gearSetIds().stream().sorted().filter(id -> !id.equals(setup.gearSet()))
                .forEach(id -> result.add(setup.withGearSet(id)));
        if (setup.gearSet() != null) result.add(setup.withGearSet(null));
        return List.copyOf(result);
    }

    private static void adjacent(final int current, final int max, final java.util.function.IntConsumer add) {
        if (current > 0) add.accept(current - 1);
        if (current < max) add.accept(current + 1);
    }

    private void mutateEnchants(final Map<String, Integer> enchants, final Predicate<String> typeFits,
                                final Consumer<Map<String, Integer>> add) {
        for (final String name : ROSTER) {
            final var enchant = tuning.enchant(name);
            if (!enchant.enabled() || !typeFits.test(enchant.itemType())) continue;
            final int current = enchants.getOrDefault(name, 0);
            if (current > 0) {
                add.accept(changed(enchants, name, 0));
                if (current > 1) add.accept(changed(enchants, name, current - 1));
                if (current < enchant.maxLevel()) add.accept(changed(enchants, name, current + 1));
            } else if (enchants.size() < tuning.ceSlotCap()) {
                if (!EXPLICIT_ONLY.contains(name)) add.accept(changed(enchants, name, 1));
            }
        }
    }

    private static Map<String, Integer> changed(final Map<String, Integer> previous, final String name, final int level) {
        final var copy = new HashMap<>(previous);
        if (level == 0) copy.remove(name);
        else copy.put(name, level);
        return copy;
    }
}
