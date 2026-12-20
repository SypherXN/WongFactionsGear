package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Static setup, pair universe, legality and build helpers for the enchant-pair study probe. */
final class EnchantPairsData {
    private EnchantPairsData() {}

    static final Path ROOT = OptimizedLoadoutProbe.root();
    static final Path OUT = ROOT.resolve(OptimizedLoadoutProbe.env("EP_OUT", "reports/enchant-pairs-netherite-720s"));
    static final Path SCRATCH = ROOT.resolve(OptimizedLoadoutProbe.env("EP_SCRATCH", "build/ep-scratch"));
    static final int THREADS = Integer.parseInt(OptimizedLoadoutProbe.env("EP_THREADS", "30"));
    static final int TICKS = 14400;
    static final int CAP = 9;
    static final int N_CELL = Integer.parseInt(OptimizedLoadoutProbe.env("EP_N", "16"));
    static final int N_BASE_ROWCOL = Integer.parseInt(OptimizedLoadoutProbe.env("EP_NBASE", "128"));
    static final int N_BASE_MIRROR = Integer.parseInt(OptimizedLoadoutProbe.env("EP_NMIRROR", "1024"));
    static final int N_REF = Integer.parseInt(OptimizedLoadoutProbe.env("EP_NREF", Integer.toString(N_CELL)));
    static final long SEED = 20261219L;

    static final WeaponType SWORD = WeaponType.NETHERITE_SWORD;
    static final WeaponType AXE = WeaponType.NETHERITE_AXE;
    static final WeaponType BOW = WeaponType.BOW;
    static final DuelPolicy POL = new DuelPolicy(DuelPolicy.DEFAULT.stance(), DuelPolicy.DEFAULT.bow(), TICKS);

    static SimTuning T;
    static SetupSpace SP;
    static Matchup MU;
    static PrintWriter LOG;

    enum Kind { NONE, WEAPON_PAIR, ARMOR_PAIR }

    /** A pair variant on one weapon class: none, two weapon enchants on the weapon, or two armor enchants on one slot. */
    record Var(String label, Kind kind, String e1, String e2, ArmorSlot slot, String weaponKey, int max1, int max2) {
        boolean none() { return kind == Kind.NONE; }
    }

    /** A single-enchant reference placed on the same item/slot as a pair's enchants (weapon or one armor slot). */
    record Single(String label, String name, boolean armor, ArmorSlot slot, String weaponKey, int maxLevel) {}

    static final Var NONE = new Var("none", Kind.NONE, null, null, null, null, 0, 0);

    static final Map<WeaponType, List<Var>> VARIANTS = new EnumMap<>(WeaponType.class);
    static final Map<WeaponType, List<Single>> SINGLES = new EnumMap<>(WeaponType.class);
    static final Map<WeaponType, List<String>> WEAPON_ENCHANTS = new EnumMap<>(WeaponType.class);
    static final Map<String, List<ArmorSlot>> ARMOR_SLOTS = new LinkedHashMap<>();
    static final List<Var> ARMOR_PAIRS = new ArrayList<>();
    static final Map<String, Var> ALL_PAIRS = new LinkedHashMap<>();
    static final List<Single> ARMOR_SINGLES = new ArrayList<>();
    static final Map<String, Single> ALL_SINGLES = new LinkedHashMap<>();
    static boolean universeBuilt;

    static synchronized void init() throws IOException {
        Files.createDirectories(SCRATCH);
        Files.createDirectories(OUT);
        Files.createDirectories(OUT.resolve("matrix"));
        LOG = new PrintWriter(Files.newBufferedWriter(SCRATCH.resolve("log.txt"), StandardOpenOption.CREATE, StandardOpenOption.APPEND), true);
        T = SimTuning.load(ROOT.resolve("paper/src/main/resources")).withCeSlotCap(CAP);
        SP = new SetupSpace(T);
        EnchantAudit.validate(T);
        MU = new Matchup(T, POL, new CombatResolver(), 1);
        buildUniverse();
    }

    static synchronized void log(String s) {
        final String line = java.time.LocalTime.now().withNano(0) + " " + s;
        System.out.println(line);
        if (LOG != null) LOG.println(line);
    }

    static Setup base(WeaponType t) {
        final int fa = t.kind() == WeaponType.Kind.SWORD ? 4 : 0;
        final int flame = t.kind() == WeaponType.Kind.BOW ? 3 : 0;
        final Map<ArmorSlot, ArmorPiece> armor = new EnumMap<>(ArmorSlot.class);
        for (final ArmorSlot s : ArmorSlot.values()) armor.put(s, new ArmorPiece(ArmorMaterial.NETHERITE, 6, 0, 0, 5, Map.of()));
        return SP.validate(new Setup(new Weapon(t, 7, fa, flame, Map.of()), armor, null));
    }

    static boolean legal(Setup s) {
        try {
            SP.validate(s);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String key(WeaponType t) {
        return switch (t.kind()) {
            case SWORD -> "sword";
            case AXE -> "axe";
            case BOW -> "bow";
        };
    }

    static boolean weaponLegal(WeaponType t, String name) {
        if (name.equals("Hell Forged")) return false; // armor-only in this study
        return legal(OptimizedLoadoutProbe.withItem(base(t), 0, Map.of(name, 1)));
    }

    static List<ArmorSlot> armorSlots(String name) {
        final List<ArmorSlot> out = new ArrayList<>();
        final Setup b = base(SWORD);
        for (int i = 1; i <= 4; i++) if (legal(OptimizedLoadoutProbe.withItem(b, i, Map.of(name, 1)))) out.add(ArmorSlot.values()[i - 1]);
        return out;
    }

    static List<String> testableNames() {
        final TreeSet<String> out = new TreeSet<>();
        for (final String n : SetupSpace.roster()) if (!EnchantAudit.INERT.containsKey(n)) out.add(n);
        return List.copyOf(out);
    }

    static String singleLabel(WeaponType t, Var p) {
        return p.kind() == Kind.WEAPON_PAIR ? key(t) + ":" + p.e1() + "@weapon" : p.e1() + "@" + p.slot().name();
    }

    static String single2Label(WeaponType t, Var p) {
        return p.kind() == Kind.WEAPON_PAIR ? key(t) + ":" + p.e2() + "@weapon" : p.e2() + "@" + p.slot().name();
    }

    static Setup build(WeaponType t, Var v) {
        Setup s = base(t);
        if (v.none()) return s;
        final Map<String, Integer> m = new java.util.TreeMap<>();
        m.put(v.e1(), v.max1());
        m.put(v.e2(), v.max2());
        final int idx = v.kind() == Kind.WEAPON_PAIR ? 0 : 1 + v.slot().ordinal();
        return SP.validate(OptimizedLoadoutProbe.withItem(s, idx, m));
    }

    static Setup buildSingle(WeaponType t, Single s) {
        final Map<String, Integer> m = Map.of(s.name(), s.maxLevel());
        final int idx = s.armor() ? 1 + s.slot().ordinal() : 0;
        return SP.validate(OptimizedLoadoutProbe.withItem(base(t), idx, m));
    }

    static List<Var> variants(WeaponType t) {
        if (!universeBuilt) throw new IllegalStateException("universe not built");
        return VARIANTS.get(t);
    }

    static List<Single> referenceSingles(WeaponType t) {
        if (!universeBuilt) throw new IllegalStateException("universe not built");
        return SINGLES.get(t);
    }

    static void buildUniverse() {
        if (universeBuilt) return;
        final List<String> names = testableNames();
        ARMOR_SLOTS.clear();
        ARMOR_SINGLES.clear();
        ALL_SINGLES.clear();
        for (final String n : names) {
            final List<ArmorSlot> slots = armorSlots(n);
            if (!slots.isEmpty()) {
                ARMOR_SLOTS.put(n, slots);
                for (final ArmorSlot sl : slots) {
                    final String lbl = n + "@" + sl.name();
                    final Single single = new Single(lbl, n, true, sl, null, T.enchant(n).maxLevel());
                    ARMOR_SINGLES.add(single);
                    ALL_SINGLES.put(lbl, single);
                }
            }
        }
        ARMOR_PAIRS.clear();
        ALL_PAIRS.clear();
        final List<String> armorNames = new ArrayList<>(ARMOR_SLOTS.keySet());
        for (int a = 0; a < armorNames.size(); a++) {
            for (int b = a + 1; b < armorNames.size(); b++) {
                final String e1 = armorNames.get(a), e2 = armorNames.get(b);
                ArmorSlot chosen = null;
                for (final ArmorSlot sl : ArmorSlot.values()) {
                    if (ARMOR_SLOTS.get(e1).contains(sl) && ARMOR_SLOTS.get(e2).contains(sl)) { chosen = sl; break; }
                }
                if (chosen == null) continue;
                final String label = e1 + "+" + e2 + "@" + chosen.name();
                final Var v = new Var(label, Kind.ARMOR_PAIR, e1, e2, chosen, null,
                        T.enchant(e1).maxLevel(), T.enchant(e2).maxLevel());
                if (!legal(build(SWORD, v))) throw new IllegalStateException("illegal armor pair " + label);
                ARMOR_PAIRS.add(v);
                ALL_PAIRS.put(label, v);
            }
        }
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            final List<String> weaponNames = new ArrayList<>();
            for (final String n : names) if (weaponLegal(t, n)) weaponNames.add(n);
            WEAPON_ENCHANTS.put(t, List.copyOf(weaponNames));
            final List<Var> vars = new ArrayList<>();
            vars.add(NONE);
            for (int a = 0; a < weaponNames.size(); a++) {
                for (int b = a + 1; b < weaponNames.size(); b++) {
                    final String e1 = weaponNames.get(a), e2 = weaponNames.get(b);
                    final String label = key(t) + ":" + e1 + "+" + e2 + "@weapon";
                    final Var v = new Var(label, Kind.WEAPON_PAIR, e1, e2, null, key(t),
                            T.enchant(e1).maxLevel(), T.enchant(e2).maxLevel());
                    if (!legal(build(t, v))) throw new IllegalStateException("illegal weapon pair " + label);
                    vars.add(v);
                    ALL_PAIRS.put(label, v);
                }
            }
            vars.addAll(ARMOR_PAIRS);
            VARIANTS.put(t, List.copyOf(vars));

            final Map<String, Single> needed = new LinkedHashMap<>();
            for (final Var v : vars) {
                if (v.none()) continue;
                if (v.kind() == Kind.WEAPON_PAIR) {
                    for (final String n : List.of(v.e1(), v.e2())) {
                        final String lbl = key(t) + ":" + n + "@weapon";
                        final Single s = new Single(lbl, n, false, null, key(t), T.enchant(n).maxLevel());
                        needed.put(lbl, s);
                        ALL_SINGLES.put(lbl, s);
                    }
                } else {
                    for (final String n : List.of(v.e1(), v.e2())) {
                        final String lbl = n + "@" + v.slot().name();
                        needed.put(lbl, ALL_SINGLES.get(lbl));
                    }
                }
            }
            final List<Single> sorted = new ArrayList<>(needed.values());
            sorted.sort(java.util.Comparator.comparing(Single::label));
            for (final Single s : sorted) if (!legal(buildSingle(t, s))) throw new IllegalStateException("illegal single " + s.label());
            SINGLES.put(t, List.copyOf(sorted));
        }
        universeBuilt = true;
        ALL_PAIRS.clear();
        final TreeSet<String> labels = new TreeSet<>();
        for (final List<Var> vs : VARIANTS.values()) for (final Var v : vs) if (!v.none()) labels.add(v.label());
        for (final String lbl : labels) {
            for (final List<Var> vs : VARIANTS.values()) {
                Var found = null;
                for (final Var v : vs) if (v.label().equals(lbl)) { found = v; break; }
                if (found != null) { ALL_PAIRS.put(lbl, found); break; }
            }
        }
    }

    static long cellCount(WeaponType own, WeaponType opp, boolean sym) {
        final long n = variants(own).size(), m = variants(opp).size();
        return sym ? n * (n + 1) / 2 : n * m;
    }

    static void writePlan() throws IOException {
        log("universe: " + "sword variants=" + variants(SWORD).size() + " weaponEnch=" + WEAPON_ENCHANTS.get(SWORD).size()
                + " axe variants=" + variants(AXE).size() + " weaponEnch=" + WEAPON_ENCHANTS.get(AXE).size()
                + " bow variants=" + variants(BOW).size() + " weaponEnch=" + WEAPON_ENCHANTS.get(BOW).size()
                + " armorEnchants=" + ARMOR_SLOTS.size() + " armorPairs=" + ARMOR_PAIRS.size());
        log("singles refs: sword=" + SINGLES.get(SWORD).size() + " axe=" + SINGLES.get(AXE).size() + " bow=" + SINGLES.get(BOW).size());
        final long ss = cellCount(SWORD, SWORD, true), sa = cellCount(SWORD, AXE, false),
                aa = cellCount(AXE, AXE, true), bb = cellCount(BOW, BOW, true);
        log("computed cells: ss=" + ss + " sa=" + sa + " aa=" + aa + " bb=" + bb + " total=" + (ss + sa + aa + bb));
        final StringBuilder pv = new StringBuilder("weapon\tlabel\ttype\tenchant1\tenchant2\titem\tslot\tmaxLevel1\tmaxLevel2\n");
        final StringBuilder defs = new StringBuilder("pair\ttype\tenchant1\tenchant2\titem\tslot\tmaxLevel1\tmaxLevel2\n");
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            for (final Var v : variants(t)) {
                pv.append(t).append('\t').append(v.label()).append('\t').append(v.kind()).append('\t')
                        .append(v.none() ? "" : v.e1()).append('\t').append(v.none() ? "" : v.e2()).append('\t')
                        .append(v.none() ? "" : v.kind() == Kind.WEAPON_PAIR ? "weapon:" + key(t) : "armor").append('\t')
                        .append(v.none() || v.slot() == null ? "" : v.slot().name()).append('\t')
                        .append(v.max1()).append('\t').append(v.max2()).append('\n');
            }
        }
        for (final Var v : ALL_PAIRS.values()) {
            defs.append(v.label()).append('\t').append(v.kind()).append('\t').append(v.e1()).append('\t').append(v.e2()).append('\t')
                    .append(v.kind() == Kind.WEAPON_PAIR ? "weapon:" + v.weaponKey() : "armor").append('\t')
                    .append(v.slot() == null ? "" : v.slot().name()).append('\t').append(v.max1()).append('\t').append(v.max2()).append('\n');
        }
        Files.writeString(OUT.resolve("pair-variants.tsv"), pv.toString());
        Files.writeString(OUT.resolve("pair-definitions.tsv"), defs.toString());
        final StringBuilder idx = new StringBuilder("weapon\tweaponEnchants\tweaponPairs\tarmorPairs\tnone\ttotalVariants\tselfCellsComputed\tcrossSACellsComputed\n");
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            final int wp = WEAPON_ENCHANTS.get(t).size() * (WEAPON_ENCHANTS.get(t).size() - 1) / 2;
            idx.append(t).append('\t').append(WEAPON_ENCHANTS.get(t).size()).append('\t').append(wp).append('\t').append(ARMOR_PAIRS.size())
                    .append("\t1\t").append(variants(t).size()).append('\t')
                    .append(cellCount(t, t, true)).append('\t').append(t == SWORD ? cellCount(SWORD, AXE, false) : "").append('\n');
        }
        Files.writeString(OUT.resolve("pair-index.tsv"), idx.toString());
    }
}
