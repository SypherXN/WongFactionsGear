package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One-off research harness for reports/enchant-analysis-netherite-720s. Gated: it only runs when EA_STAGE is set.
 * It reads the simulator through its public API and changes no production code.
 * Stages (comma separated): list, smoke, p1, analyze, retest, combo.
 */
class EnchantAnalysisProbe {

    // ------------------------------------------------------------------ configuration
    static final Path ROOT = OptimizedLoadoutProbe.root();
    static final Path OUT = ROOT.resolve(OptimizedLoadoutProbe.env("EA_OUT", "reports/enchant-analysis-netherite-720s"));
    static final Path BASE = ROOT.resolve(OptimizedLoadoutProbe.env("EA_BASE", "reports/enchant-analysis-netherite-720s-rerun"));
    static final Path SCRATCH = ROOT.resolve(OptimizedLoadoutProbe.env("EA_SCRATCH", "build/ea-scratch"));
    /** Incremental p1: comma-separated enchant names whose cells are re-simulated; all other cells are reused from BASE. */
    static final java.util.Set<String> ONLY = onlyNames();
    static final int THREADS = Integer.parseInt(OptimizedLoadoutProbe.env("EA_THREADS", "30"));
    static final int TICKS = 14400;
    static final int CAP = 9;
    static final int N_CELL = Integer.parseInt(OptimizedLoadoutProbe.env("EA_N", "64"));
    static final int N_BASE_ROWCOL = Integer.parseInt(OptimizedLoadoutProbe.env("EA_NBASE", "256"));
    static final int N_BASE_MIRROR = Integer.parseInt(OptimizedLoadoutProbe.env("EA_NMIRROR", "1024"));
    static final long P1_SEED = 20261217L;

    static SimTuning T;
    static SetupSpace SP;
    static Matchup MU;
    static PrintWriter LOG;
    static final DuelPolicy POL = new DuelPolicy(DuelPolicy.DEFAULT.stance(), DuelPolicy.DEFAULT.bow(), TICKS);

    /** One thing a fighter can carry: nothing, or one enchant at max level on its weapon or on every legal armor slot. */
    record Var(String label, String name, boolean armor) {
        boolean none() { return name == null; }
    }
    static final Var NONE = new Var("none", null, false);

    /** A fixed own-weapon vs opponent-weapon context. Symmetric contexts compute each unordered pair once. */
    record Ctx(String id, WeaponType own, WeaponType opp) {
        boolean sym() { return own == opp; }
    }
    static final WeaponType SWORD = WeaponType.NETHERITE_SWORD, AXE = WeaponType.NETHERITE_AXE, BOW = WeaponType.BOW;
    static final Ctx SS = new Ctx("ss", SWORD, SWORD), SA = new Ctx("sa", SWORD, AXE), AA = new Ctx("aa", AXE, AXE),
            BB = new Ctx("bb", BOW, BOW);
    static final List<Ctx> COMPUTED = List.of(SS, SA, AA, BB);

    // ------------------------------------------------------------------ setup helpers
    static void init() throws IOException {
        Files.createDirectories(SCRATCH);
        Files.createDirectories(OUT);
        LOG = new PrintWriter(Files.newBufferedWriter(SCRATCH.resolve("log.txt"), StandardOpenOption.CREATE, StandardOpenOption.APPEND), true);
        T = SimTuning.load(ROOT.resolve("paper/src/main/resources")).withCeSlotCap(CAP);
        SP = new SetupSpace(T);
        EnchantAudit.validate(T);
        MU = new Matchup(T, POL, new CombatResolver(), 1);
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

    static boolean weaponLegal(WeaponType t, String name) {
        return legal(OptimizedLoadoutProbe.withItem(base(t), 0, Map.of(name, 1)));
    }

    static List<ArmorSlot> armorSlots(String name) {
        final List<ArmorSlot> out = new ArrayList<>();
        final Setup b = base(SWORD);
        for (int i = 1; i <= 4; i++) if (legal(OptimizedLoadoutProbe.withItem(b, i, Map.of(name, 1)))) out.add(ArmorSlot.values()[i - 1]);
        return out;
    }

    /** Names the sim can test: on the roster, not inert (audit), not accepted-only (Clarity/Gears are inert). */
    static List<String> testableNames() {
        final TreeSet<String> out = new TreeSet<>();
        for (final String n : SetupSpace.roster()) if (!EnchantAudit.INERT.containsKey(n)) out.add(n);
        return List.copyOf(out);
    }

    /** Single-enchant variants for a weapon type, 'none' first. Hell Forged is armor-only (weapons do not wear). */
    static List<Var> variants(WeaponType t) {
        final List<Var> out = new ArrayList<>();
        out.add(NONE);
        for (final String n : testableNames()) {
            final boolean w = weaponLegal(t, n) && !n.equals("Hell Forged");
            final boolean a = !armorSlots(n).isEmpty();
            if (w && a) {
                out.add(new Var(n + "@weapon", n, false));
                out.add(new Var(n + "@armor", n, true));
            } else if (w) out.add(new Var(n, n, false));
            else if (a) out.add(new Var(n, n, true));
        }
        return out;
    }

    static Setup build(WeaponType t, Var v) {
        Setup s = base(t);
        if (v.none()) return s;
        final int max = T.enchant(v.name()).maxLevel();
        if (!v.armor()) return SP.validate(OptimizedLoadoutProbe.withItem(s, 0, Map.of(v.name(), max)));
        for (final ArmorSlot slot : armorSlots(v.name())) s = OptimizedLoadoutProbe.withItem(s, 1 + slot.ordinal(), Map.of(v.name(), max));
        return SP.validate(s);
    }

    // ------------------------------------------------------------------ phase 1 matrix
    /** Counts of the first fighter's perspective for one cell. */
    record Cell(int n, int w, int l, int d) {
        double score() { return (w + 0.5 * d) / n; }
        Cell flip() { return new Cell(n, l, w, d); }
        String tsv() { return n + "\t" + w + "\t" + l + "\t" + d; }
    }

    static int cellTrials(int i, int j) {
        if (i == 0 && j == 0) return N_BASE_MIRROR;
        return i == 0 || j == 0 ? N_BASE_ROWCOL : N_CELL;
    }

    static Path cellFile(Ctx c) { return SCRATCH.resolve("p1-" + c.id() + ".tsv"); }

    static java.util.Set<String> onlyNames() {
        final String s = System.getenv("EA_ONLY");
        if (s == null || s.isBlank()) return java.util.Set.of();
        final TreeSet<String> out = new TreeSet<>();
        for (final String p : s.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    static boolean involves(String label) {
        if (label.equals("none")) return false;
        final int k = label.indexOf('@');
        return ONLY.contains(k < 0 ? label : label.substring(0, k));
    }

    static boolean affectedRow(String candidate, String opponent) {
        return involves(candidate) || involves(opponent) || (candidate.equals("none") && opponent.equals("none"));
    }

    /** Incremental p1: seed the scratch cell file with base computed cells that do not involve an EA_ONLY enchant. */
    static void seedFromBase(Ctx c) throws IOException {
        final Path base = BASE.resolve("matrix").resolve(c.id() + ".tsv");
        if (!Files.exists(base)) throw new IllegalStateException("EA_BASE matrix missing: " + base);
        final Path file = cellFile(c);
        final List<String> seeded = new ArrayList<>();
        int reused = 0;
        final List<String> lines = Files.readAllLines(base);
        for (int k = 1; k < lines.size(); k++) {
            final String[] f = lines.get(k).split("\t");
            if (!f[9].equals("computed") || affectedRow(f[1], f[2])) continue;
            seeded.add(f[1] + "\t" + f[2] + "\t" + f[3] + "\t" + f[4] + "\t" + f[5] + "\t" + f[6]);
            reused++;
        }
        int kept = 0;
        if (Files.exists(file)) {
            for (final String line : Files.readAllLines(file)) {
                final String[] f = line.split("\t");
                if (affectedRow(f[0], f[1])) {
                    seeded.add(line);
                    kept++;
                }
            }
        }
        Files.createDirectories(SCRATCH);
        Files.writeString(file, seeded.isEmpty() ? "" : String.join("\n", seeded) + "\n");
        log("ctx " + c.id() + " incremental: reused=" + reused + " from base, kept=" + kept + " affected from scratch");
    }

    /** Computes (or resumes) every needed cell of one context; returns cells keyed "own|opp" labels (own perspective). */
    static Map<String, Cell> computeContext(Ctx c, List<Var> own, List<Var> opp) throws IOException {
        if (!ONLY.isEmpty()) seedFromBase(c);
        final Map<String, Cell> done = new HashMap<>();
        final Path file = cellFile(c);
        if (Files.exists(file)) {
            for (final String line : Files.readAllLines(file)) {
                final String[] f = line.split("\t");
                done.put(f[0] + "|" + f[1], new Cell(Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5])));
            }
        }
        record Task(int i, int j) {}
        final List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < own.size(); i++) {
            for (int j = c.sym() ? i : 0; j < opp.size(); j++) {
                if (!done.containsKey(own.get(i).label() + "|" + opp.get(j).label())) tasks.add(new Task(i, j));
            }
        }
        log("ctx " + c.id() + " own=" + own.size() + " opp=" + opp.size() + " cached=" + done.size() + " todo=" + tasks.size());
        final AtomicInteger finished = new AtomicInteger();
        final long t0 = System.nanoTime();
        final Map<String, Cell> fresh = new java.util.concurrent.ConcurrentHashMap<>();
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND))) {
            final ForkJoinPool pool = new ForkJoinPool(THREADS);
            try {
                pool.submit(() -> tasks.parallelStream().forEach(t -> {
                    final Setup a = build(c.own(), own.get(t.i())), b = build(c.opp(), opp.get(t.j()));
                    final int n = cellTrials(t.i(), t.j());
                    final WinRate r = MU.run(a, b, n, SetupSearch.matchupSeed(P1_SEED, a, b));
                    final Cell cell = new Cell(n, r.winsA(), r.winsB(), r.draws());
                    final String key = own.get(t.i()).label() + "|" + opp.get(t.j()).label();
                    fresh.put(key, cell);
                    synchronized (pw) {
                        pw.println(own.get(t.i()).label() + "\t" + opp.get(t.j()).label() + "\t" + cell.tsv());
                        pw.flush();
                    }
                    final int k = finished.incrementAndGet();
                    if (k % 250 == 0) log("ctx " + c.id() + " " + k + "/" + tasks.size() + " " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
                })).get();
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                pool.shutdown();
            }
        }
        done.putAll(fresh);
        log("ctx " + c.id() + " done in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
        return done;
    }

    // ------------------------------------------------------------------ stages
    @Test
    void run() throws Exception {
        final String stages = System.getenv("EA_STAGE");
        Assumptions.assumeTrue(stages != null && !stages.isBlank(), "set EA_STAGE to run the probe");
        init();
        try {
            for (final String st : stages.split(",")) {
                log("=== stage " + st.trim() + " threads=" + THREADS);
                switch (st.trim()) {
                    case "list" -> list();
                    case "smoke" -> smoke();
                    case "p1" -> p1();
                    default -> EnchantAnalysisStages.run(st.trim());
                }
            }
        } catch (Throwable t) {
            final java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            log("FAILED: " + sw);
            throw t;
        } finally {
            LOG.close();
        }
    }

    static void list() {
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            final List<Var> v = variants(t);
            log(t + " variants=" + v.size() + " " + v.stream().map(Var::label).toList());
        }
        final TreeMap<String, String> types = new TreeMap<>();
        for (final String n : SetupSpace.roster()) types.put(n, T.enchant(n).itemType() + " max=" + T.enchant(n).maxLevel() + " enabled=" + T.enchant(n).enabled());
        log("types " + types);
    }

    static void smoke() {
        final Setup plain = base(SWORD);
        for (final int n : new int[]{64, 256}) {
            final long t0 = System.nanoTime();
            final WinRate r = MU.run(plain, plain, n, 1);
            log("plain sword mirror n=" + n + " " + r + " in " + (System.nanoTime() - t0) / 1_000_000 + "ms (1 thread)");
        }
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            final long t0 = System.nanoTime();
            final WinRate r = new Matchup(T, POL, new CombatResolver(), THREADS).run(base(t), base(t), 20000, 99);
            log("mirror bias " + t + " n=20000 " + r + " scoreA=" + r.scoreA() + " in " + (System.nanoTime() - t0) / 1_000_000 + "ms");
        }
        {
            final WinRate r = new Matchup(T, POL, new CombatResolver(), THREADS).run(base(SWORD), base(AXE), 20000, 99);
            log("plain sword vs plain axe n=20000 " + r + " scoreA=" + r.scoreA());
        }
        for (final String name : List.of("Lifesteal", "Armored", "Voodoo", "Poison", "Dodge")) {
            final Var v = new Var(name, name, name.equals("Armored") || name.equals("Dodge") || name.equals("Voodoo"));
            final Setup s = build(SWORD, v);
            final long t0 = System.nanoTime();
            final WinRate r = MU.run(s, plain, 64, 3);
            log(name + " vs plain 64 " + r + " in " + (System.nanoTime() - t0) / 1_000_000 + "ms");
        }
    }

    static void p1() throws IOException {
        final List<Var> vs = variants(SWORD), va = variants(AXE), vb = variants(BOW);
        log("variants sword=" + vs.size() + " axe=" + va.size() + " bow=" + vb.size());
        if (!ONLY.isEmpty()) {
            if (OUT.toAbsolutePath().normalize().equals(BASE.toAbsolutePath().normalize()))
                throw new IllegalArgumentException("EA_OUT must not be EA_BASE in incremental mode");
            for (final String n : ONLY) if (!testableNames().contains(n)) throw new IllegalArgumentException("EA_ONLY enchant is not testable: " + n);
            log("incremental EA_ONLY=" + ONLY + " base=" + BASE + " out=" + OUT);
        }
        EnchantAnalysisStages.saveVariants(vs, va, vb);
        computeContext(SS, vs, vs);
        computeContext(SA, vs, va);
        computeContext(AA, va, va);
        computeContext(BB, vb, vb);
    }
}
