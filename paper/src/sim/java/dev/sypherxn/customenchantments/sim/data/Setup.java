package dev.sypherxn.customenchantments.sim.data;

import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Immutable fighter equipment. Validate against the run's tuning with {@link SetupSpace}. */
public record Setup(Weapon weapon, Map<ArmorSlot, ArmorPiece> armor, String gearSet) implements Comparable<Setup> {

    public enum WeaponType {
        DIAMOND_SWORD(7, Kind.SWORD), NETHERITE_SWORD(8, Kind.SWORD),
        DIAMOND_AXE(9, Kind.AXE), NETHERITE_AXE(10, Kind.AXE), BOW(6, Kind.BOW);

        public enum Kind { SWORD, AXE, BOW }
        private final double damage;
        private final Kind kind;

        WeaponType(final double damage, final Kind kind) {
            this.damage = damage;
            this.kind = kind;
        }

        public double damage() { return damage; }
        public Kind kind() { return kind; }
    }

    /** Vanilla level means Sharpness for melee and Power for bows. */
    public record Weapon(WeaponType type, int vanillaLevel, int fireAspect, int flame, Map<String, Integer> enchants) {
        public Weapon {
            Objects.requireNonNull(type, "weapon.type");
            enchants = sorted(enchants);
        }

        public Weapon(final WeaponType type, final int vanillaLevel, final int fireAspect, final Map<String, Integer> enchants) {
            this(type, vanillaLevel, fireAspect, 0, enchants);
        }

        public Weapon(final WeaponType type, final int vanillaLevel, final Map<String, Integer> enchants) {
            this(type, vanillaLevel, 0, 0, enchants);
        }

        public Weapon(final WeaponType type) { this(type, 0, 0, 0, Map.of()); }
    }

    public enum ArmorSlot {
        HEAD(3, 4), CHEST(8, 9), LEGS(6, 7), FEET(3, 4);

        private final int vanillaArmor;
        private final int setArmor;

        ArmorSlot(final int vanillaArmor, final int setArmor) {
            this.vanillaArmor = vanillaArmor;
            this.setArmor = setArmor;
        }

        double armor(final ArmorMaterial material) {
            return material == ArmorMaterial.GEAR_SET ? setArmor : vanillaArmor;
        }
    }

    public enum ArmorMaterial {
        DIAMOND(2), NETHERITE(3), GEAR_SET(4);

        private final int toughness;

        ArmorMaterial(final int toughness) { this.toughness = toughness; }
    }

    /** {@code unbreaking} is the vanilla Unbreaking level on the piece (0..5 once validated). */
    public record ArmorPiece(ArmorMaterial material, int protection, int projectileProtection, int thorns,
                             int unbreaking, Map<String, Integer> enchants) {
        public ArmorPiece {
            Objects.requireNonNull(material, "armor.material");
            enchants = sorted(enchants);
        }

        public ArmorPiece(final ArmorMaterial material, final int protection, final int projectileProtection,
                          final int thorns, final Map<String, Integer> enchants) {
            this(material, protection, projectileProtection, thorns, 0, enchants);
        }

        public ArmorPiece(final ArmorMaterial material, final int protection, final int projectileProtection,
                          final Map<String, Integer> enchants) {
            this(material, protection, projectileProtection, 0, 0, enchants);
        }

        public ArmorPiece(final ArmorMaterial material) { this(material, 0, 0, 0, 0, Map.of()); }

        public ArmorPiece withMaterial(final ArmorMaterial choice) {
            return new ArmorPiece(choice, protection, projectileProtection, thorns, unbreaking, enchants);
        }

        public ArmorPiece withProtection(final int level) {
            return new ArmorPiece(material, level, projectileProtection, thorns, unbreaking, enchants);
        }

        public ArmorPiece withProjectileProtection(final int level) {
            return new ArmorPiece(material, protection, level, thorns, unbreaking, enchants);
        }

        public ArmorPiece withThorns(final int level) {
            return new ArmorPiece(material, protection, projectileProtection, level, unbreaking, enchants);
        }

        public ArmorPiece withUnbreaking(final int level) {
            return new ArmorPiece(material, protection, projectileProtection, thorns, level, enchants);
        }

        public ArmorPiece withEnchants(final Map<String, Integer> changed) {
            return new ArmorPiece(material, protection, projectileProtection, thorns, unbreaking, changed);
        }
    }

    public Setup {
        Objects.requireNonNull(weapon, "weapon");
        final var copy = new EnumMap<ArmorSlot, ArmorPiece>(ArmorSlot.class);
        copy.putAll(Map.copyOf(armor));
        armor = Collections.unmodifiableMap(copy);
    }

    public Setup(final Weapon weapon) { this(weapon, Map.of(), null); }

    public boolean bow() { return weapon.type.kind() == WeaponType.Kind.BOW; }

    public Setup withWeapon(final Weapon choice) { return new Setup(choice, armor, gearSet); }

    /** Keeps every piece but drops the set bonus (a set needs all four pieces). */
    public Setup withoutSetBonus() { return new Setup(weapon, armor, null); }

    public Setup withPiece(final ArmorSlot slot, final ArmorPiece piece) {
        final var pieces = new EnumMap<ArmorSlot, ArmorPiece>(ArmorSlot.class);
        pieces.putAll(armor);
        if (piece == null) pieces.remove(slot);
        else pieces.put(slot, piece);
        return new Setup(weapon, pieces, gearSet);
    }

    /** Equips all four pieces of a set; removing a set leaves ordinary netherite armor. */
    public Setup withGearSet(final String id) {
        if (Objects.equals(gearSet, id)) return this;
        final var pieces = new EnumMap<ArmorSlot, ArmorPiece>(ArmorSlot.class);
        final var material = id == null ? ArmorMaterial.NETHERITE : ArmorMaterial.GEAR_SET;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var previous = armor.get(slot);
            pieces.put(slot, previous == null ? new ArmorPiece(material) : previous.withMaterial(material));
        }
        return new Setup(weapon, pieces, id);
    }

    public double armorPoints() {
        return armor.entrySet().stream().mapToDouble(entry -> entry.getKey().armor(entry.getValue().material)).sum();
    }

    public double toughness() { return armor.values().stream().mapToDouble(piece -> piece.material.toughness).sum(); }
    public int protection() { return armor.values().stream().mapToInt(ArmorPiece::protection).sum(); }
    public int projectileProtection() { return armor.values().stream().mapToInt(ArmorPiece::projectileProtection).sum(); }

    private static Map<String, Integer> sorted(final Map<String, Integer> enchants) {
        return Collections.unmodifiableMap(new TreeMap<>(Map.copyOf(enchants)));
    }

    @Override
    public int compareTo(final Setup other) {
        int order = weapon.type.compareTo(other.weapon.type);
        if (order == 0) order = Integer.compare(weapon.vanillaLevel, other.weapon.vanillaLevel);
        if (order == 0) order = Integer.compare(weapon.fireAspect, other.weapon.fireAspect);
        if (order == 0) order = Integer.compare(weapon.flame, other.weapon.flame);
        if (order == 0) order = compareEnchants(weapon.enchants, other.weapon.enchants);
        if (order == 0) order = Comparator.nullsFirst(Comparator.<String>naturalOrder()).compare(gearSet, other.gearSet);
        if (order != 0) return order;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var a = armor.get(slot);
            final var b = other.armor.get(slot);
            if (a == null || b == null) order = Boolean.compare(a != null, b != null);
            else {
                order = a.material.compareTo(b.material);
                if (order == 0) order = Integer.compare(a.protection, b.protection);
                if (order == 0) order = Integer.compare(a.projectileProtection, b.projectileProtection);
                if (order == 0) order = Integer.compare(a.thorns, b.thorns);
                if (order == 0) order = Integer.compare(a.unbreaking, b.unbreaking);
                if (order == 0) order = compareEnchants(a.enchants, b.enchants);
            }
            if (order != 0) return order;
        }
        return 0;
    }

    private static int compareEnchants(final Map<String, Integer> a, final Map<String, Integer> b) {
        final var left = a.entrySet().iterator();
        final var right = b.entrySet().iterator();
        while (left.hasNext() && right.hasNext()) {
            final var x = left.next();
            final var y = right.next();
            final int name = x.getKey().compareTo(y.getKey());
            if (name != 0) return name;
            final int level = Integer.compare(x.getValue(), y.getValue());
            if (level != 0) return level;
        }
        return Boolean.compare(left.hasNext(), right.hasNext());
    }
}
