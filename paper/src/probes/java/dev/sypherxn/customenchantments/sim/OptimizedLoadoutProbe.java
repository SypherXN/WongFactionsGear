package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.FieldEntry;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One-off research harness for the "optimized 9-enchant loadout" study (reports/optimized-loadouts).
 * It only runs when OL_STAGE is set, never touches production sim code, and reads the sim through its public API.
 * Stages (comma separated): fields, climb0, br, climb1, spec, final.
 */
class OptimizedLoadoutProbe {

    // ---------------------------------------------------------------- configuration
    static final Path ROOT = root();
    static final Path SCRATCH = Path.of(env("OL_SCRATCH", ROOT.resolve("build/ol-scratch").toString()));
    static final Path OUT = ROOT.resolve("reports/optimized-loadouts");
    static final int THREADS = Integer.parseInt(env("OL_THREADS", "16"));
    static final int B0 = Integer.parseInt(env("OL_B0", "160"));
    static final int B1 = Integer.parseInt(env("OL_B1", "160"));
    static final int B2 = Integer.parseInt(env("OL_B2", "140"));
    static final int BR_BUDGET = Integer.parseInt(env("OL_BR", "120"));
    static final int N_CLIMB = Integer.parseInt(env("OL_NCLIMB", "250"));
    static final double MAX_MIN = Double.parseDouble(env("OL_MAXMIN", "25"));
    static final long SEED = Long.parseLong(env("OL_SEED", "20261216"));
    static final long SELECT_SEED = SEED + 1;
    static final long HOLD_SEED = SEED + 2;
    static final long FRESH_SEED = SEED + 4;
    static final long SENS_SEED = SEED + 5;
    static final Set<String> REACTIVE = Set.of("Voodoo", "Poisoned", "Cactus", "Stormcaller", "Enlightened", "Wither", "Molten");
    static final int CAP = 9;
    /** Which training field the final stage uses (r1 = pass 1, r2 = double-oracle pass 2). */
    static final int ROUND = Integer.parseInt(env("OL_ROUND", "1"));
    static final String HOLD = env("OL_HOLD", "");
    /** Lite final: no re-climb sweeps (repair-only Voodoo check). */
    static final boolean LITE = env("OL_LITE", "0").equals("1");

    static SimTuning T;
    static SetupSpace SP;
    static Matchup MU;
    static PrintWriter LOG;
    static final DuelPolicy POL = DuelPolicy.DEFAULT;

    record Opp(String name, Setup s, String kind) {}
    record Lane(String id, WeaponType own, Setup.WeaponType.Kind target, String cat) {
        boolean bow() { return cat.equals("bow"); }
    }
    record Ev(double worst, String worstOpp, double mean, double[] sc, WinRate[] wr, boolean rejected) {
        double f() { return worst + 0.1 * mean; }
    }
    record Ranked(Setup s, Ev ev, String name) {}

    static final Lane G_SWORD = new Lane("gsword", WeaponType.NETHERITE_SWORD, null, "melee");
    static final Lane G_AXE = new Lane("gaxe", WeaponType.NETHERITE_AXE, null, "melee");
    static final Lane G_BOW = new Lane("gbow", WeaponType.BOW, null, "bow");
    static final Lane SS = new Lane("ss", WeaponType.NETHERITE_SWORD, WeaponType.Kind.SWORD, "melee");
    static final Lane SA = new Lane("sa", WeaponType.NETHERITE_SWORD, WeaponType.Kind.AXE, "melee");
    static final Lane AS = new Lane("as", WeaponType.NETHERITE_AXE, WeaponType.Kind.SWORD, "melee");
    static final Lane AA = new Lane("aa", WeaponType.NETHERITE_AXE, WeaponType.Kind.AXE, "melee");
    static final List<Lane> GENERALISTS = List.of(G_SWORD, G_AXE, G_BOW);
    static final List<Lane> ALL = List.of(G_SWORD, G_AXE, G_BOW, SS, SA, AS, AA);

    static String env(String k, String d) {
        final String v = System.getenv(k);
        return v == null || v.isBlank() ? d : v;
    }

    static Path root() {
        final Path cwd = Path.of("").toAbsolutePath();
        return cwd.getFileName().toString().equals("paper") ? cwd.getParent() : cwd;
    }

    @Test
    void run() throws Exception {
        final String stages = System.getenv("OL_STAGE");
        Assumptions.assumeTrue(stages != null && !stages.isBlank(), "set OL_STAGE to run the probe");
        init();
        try {
            for (final String st : stages.split(",")) {
                log("=== stage " + st.trim() + " threads=" + THREADS + " maxHeapMB=" + Runtime.getRuntime().maxMemory() / 1_000_000);
                switch (st.trim()) {
                    case "fields" -> fields();
                    case "climb0" -> climbStage(0);
                    case "br" -> br();
                    case "climb1" -> climbStage(1);
                    case "spec" -> spec();
                    case "final" -> finalStage();
                    case "smoke" -> smoke();
                    case "r2" -> r2();
                    default -> throw new IllegalArgumentException(st);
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

    static void init() throws IOException {
        Files.createDirectories(SCRATCH.resolve("cand"));
        Files.createDirectories(OUT);
        LOG = new PrintWriter(Files.newBufferedWriter(SCRATCH.resolve("log.txt"), StandardOpenOption.CREATE, StandardOpenOption.APPEND), true);
        T = SimTuning.load(ROOT.resolve("paper/src/main/resources")).withCeSlotCap(CAP);
        SP = new SetupSpace(T);
        MU = new Matchup(T, POL, new CombatResolver(), THREADS);
    }

    static synchronized void log(String s) {
        final String line = java.time.LocalTime.now().withNano(0) + " " + s;
        System.out.println(line);
        if (LOG != null) LOG.println(line);
    }

    // ---------------------------------------------------------------- build parsing / vanilla helpers
    static Map<String, Integer> parseEnchants(String s) {
        final Map<String, Integer> m = new TreeMap<>();
        final int a = s.indexOf('{');
        if (a < 0) return m;
        final String body = s.substring(a + 1, s.lastIndexOf('}')).trim();
        if (body.isEmpty()) return m;
        for (final String part : body.split(", ")) {
            final int eq = part.lastIndexOf('=');
            m.put(part.substring(0, eq).trim(), Integer.parseInt(part.substring(eq + 1).trim()));
        }
        return m;
    }

    static Setup parseBuild(String s) {
        final String[] seg = s.split("; ");
        final String[] wt = seg[0].split("\\{")[0].trim().split(" ");
        int lvl = 0, fa = 0, flame = 0;
        for (int i = 1; i + 1 < wt.length; i += 2) {
            switch (wt[i]) {
                case "lvl" -> lvl = Integer.parseInt(wt[i + 1]);
                case "fire-aspect" -> fa = Integer.parseInt(wt[i + 1]);
                case "flame" -> flame = Integer.parseInt(wt[i + 1]);
                default -> throw new IllegalArgumentException(seg[0]);
            }
        }
        final Weapon weapon = new Weapon(WeaponType.valueOf(wt[0]), lvl, fa, flame, parseEnchants(seg[0]));
        final String set = seg[1].substring(4);
        final Map<ArmorSlot, ArmorPiece> armor = new EnumMap<>(ArmorSlot.class);
        for (int i = 2; i < seg.length; i++) {
            final String[] parts = seg[i].split(" ", 2);
            final ArmorSlot slot = ArmorSlot.valueOf(parts[0].toUpperCase());
            final String[] tk = parts[1].split("\\{")[0].trim().split(" ");
            int p = 0, pp = 0, th = 0, un = 0;
            for (int j = 1; j < tk.length; j++) {
                if (tk[j].startsWith("PP")) pp = Integer.parseInt(tk[j].substring(2));
                else if (tk[j].startsWith("P")) p = Integer.parseInt(tk[j].substring(1));
                else if (tk[j].startsWith("T")) th = Integer.parseInt(tk[j].substring(1));
                else if (tk[j].startsWith("U")) un = Integer.parseInt(tk[j].substring(1));
            }
            armor.put(slot, new ArmorPiece(ArmorMaterial.valueOf(tk[0]), p, pp, th, un, parseEnchants(parts[1])));
        }
        return SP.validate(new Setup(weapon, armor, set.equals("none") ? null : set));
    }

    /** Rows of reports/balance/field.tsv for a category (the exact previous opponents). */
    static List<Opp> balanceField(String category) throws IOException {
        final List<Opp> out = new ArrayList<>();
        for (final String line : Files.readAllLines(ROOT.resolve("reports/balance/field.tsv")).subList(1, 23)) {
            final String[] c = line.split("\t");
            if (c[0].equals(category)) out.add(new Opp(c[1], parseBuild(c[2]), "train"));
        }
        return out;
    }

    static Setup tweak(Setup s, Integer lvl, Integer fa, Integer flame, Integer prot, Integer pp, Integer thorns, Integer unb) {
        final Weapon w = s.weapon();
        Setup r = s.withWeapon(new Weapon(w.type(), lvl == null ? w.vanillaLevel() : lvl, fa == null ? w.fireAspect() : fa,
                flame == null ? w.flame() : flame, w.enchants()));
        for (final ArmorSlot sl : ArmorSlot.values()) {
            ArmorPiece p = r.armor().get(sl);
            if (p == null) p = new ArmorPiece(s.gearSet() == null ? ArmorMaterial.NETHERITE : ArmorMaterial.GEAR_SET);
            r = r.withPiece(sl, new ArmorPiece(p.material(), prot == null ? p.protection() : prot, pp == null ? p.projectileProtection() : pp,
                    thorns == null ? p.thorns() : thorns, unb == null ? p.unbreaking() : unb, p.enchants()));
        }
        return r;
    }

    static int faFor(Setup s) { return s.weapon().type().kind() == WeaponType.Kind.SWORD ? 4 : 0; }
    static int flameFor(Setup s) { return s.weapon().type().kind() == WeaponType.Kind.BOW ? 3 : 0; }

    /** Agreed max vanilla for our candidates: Prot VI, Unbreaking V, Sharpness/Power VII, Fire Aspect IV / Flame III, no Thorns/PP. */
    static Setup candVanilla(Setup s) { return tweak(s, 7, faFor(s), flameFor(s), 6, 0, 0, 5); }

    /** Opponents get the same max vanilla but keep their own Thorns (conservative). */
    static Setup oppVanilla(Setup s) { return tweak(s, 7, faFor(s), flameFor(s), 6, 0, null, 5); }

    static Setup withItem(Setup s, int idx, Map<String, Integer> m) {
        if (idx == 0) {
            final Weapon w = s.weapon();
            return s.withWeapon(new Weapon(w.type(), w.vanillaLevel(), w.fireAspect(), w.flame(), m));
        }
        final ArmorSlot sl = ArmorSlot.values()[idx - 1];
        return s.withPiece(sl, s.armor().get(sl).withEnchants(m));
    }

    static Map<String, Integer> item(Setup s, int idx) {
        return idx == 0 ? s.weapon().enchants() : s.armor().get(ArmorSlot.values()[idx - 1]).enchants();
    }

    static boolean has(Setup s, Set<String> names) {
        for (int i = 0; i < 5; i++) for (final String n : item(s, i).keySet()) if (names.contains(n)) return true;
        return false;
    }

    static Setup purge(Setup s, Set<String> banned, SplittableRandom rnd) {
        if (banned.isEmpty() || !has(s, banned)) return s;
        Setup cur = s;
        for (int t = 0; t < 200; t++) {
            Setup r = cur;
            for (int i = 0; i < 5; i++) {
                final Map<String, Integer> m = new TreeMap<>(item(r, i));
                m.keySet().removeAll(banned);
                r = withItem(r, i, m);
            }
            r = SP.fitSlots(r, true, rnd);
            if (!has(r, banned)) return r;
            cur = r;
        }
        throw new IllegalStateException("cannot purge");
    }

    static Setup forceEnchant(Setup s, int idx, String name, int level, Set<String> keep) {
        final Map<String, Integer> m = new TreeMap<>(item(s, idx));
        if (!m.containsKey(name) && m.size() >= CAP) {
            final String drop = m.keySet().stream().filter(k -> !keep.contains(k) && !k.equals(name)).findFirst().orElseThrow();
            m.remove(drop);
        }
        m.put(name, level);
        return SP.validate(withItem(s, idx, m));
    }

    /** Defensive counter: the matching weapon-type defense on all four pieces plus Ender Walker on boots. */
    static Setup counter(Setup s, String... defenses) {
        final Set<String> keep = new java.util.HashSet<>(Arrays.asList(defenses));
        keep.add("Ender Walker");
        keep.add("Feign Death");
        Setup r = s;
        for (int idx = 1; idx <= 4; idx++) {
            for (final String d : defenses) r = forceEnchant(r, idx, d, T.enchant(d).maxLevel(), keep);
        }
        return forceEnchant(r, 4, "Ender Walker", T.enchant("Ender Walker").maxLevel(), keep);
    }

    static Setup randomFull(WeaponType type, SplittableRandom rnd, Set<String> banned) {
        Setup s = SP.fitSlots(new Setup(new Weapon(type)), true, rnd);
        final List<String> ids = T.gearSetIds().stream().sorted().toList();
        final int pick = rnd.nextInt(ids.size() + 1);
        if (pick < ids.size()) s = s.withGearSet(ids.get(pick));
        return purge(candVanilla(s), banned, rnd);
    }

    // ---------------------------------------------------------------- IO
    static void save(Path path, String name, Setup s) throws IOException {
        Files.createDirectories(path.getParent());
        ScenarioIO.writeSetup(path, name, s, POL);
    }

    static Setup load(Path p) throws IOException { return ScenarioIO.readSetup(p, T); }

    static void saveField(Path p, String name, List<Opp> opps) throws IOException {
        ScenarioIO.writeField(p, name, opps.stream().map(o -> new FieldEntry(o.name(), o.s())).toList(), POL);
    }

    static List<Opp> loadField(Path p, String kind) throws IOException {
        return ScenarioIO.readField(p, T).entries().stream().map(e -> new Opp(e.name(), e.setup(), kind)).toList();
    }

    static Path fieldPath(String cat, int round) { return SCRATCH.resolve("field-" + cat + "-r" + round + ".yml"); }
    static Path holdPath(String cat) { return SCRATCH.resolve("holdout-" + cat + HOLD + ".yml"); }

    static List<Opp> laneField(Lane lane, int round) throws IOException {
        final List<Opp> all = loadField(fieldPath(lane.cat(), round), "train");
        if (lane.target() == null) return all;
        return all.stream().filter(o -> o.s().weapon().type().kind() == lane.target()).toList();
    }

    static List<Opp> laneHoldout(Lane lane) throws IOException {
        final List<Opp> all = loadField(holdPath(lane.cat()), "holdout");
        if (lane.target() == null) return all;
        return all.stream().filter(o -> o.s().weapon().type().kind() == lane.target()).toList();
    }

    // ---------------------------------------------------------------- evaluation
    static WinRate match(Setup c, Setup o, int n, long seed, boolean satCut) {
        final long s = SetupSearch.matchupSeed(seed, c, o);
        if (satCut && n > 150) {
            final WinRate q = MU.run(c, o, 100, s ^ 0x9E3779B97F4A7C15L);
            if (q.winsA() == 100) return new WinRate(n, 0, 0);
            if (q.winsB() == 100) return new WinRate(0, n, 0);
            if (q.draws() == 100) return new WinRate(0, 0, n);
        }
        return MU.run(c, o, n, s);
    }

    static Ev eval(Setup c, List<Opp> field, int n, long seed, boolean satCut, double rejectF, int[] order) {
        final double[] sc = new double[field.size()];
        final WinRate[] wr = new WinRate[field.size()];
        double worst = 2.0;
        String worstOpp = "";
        for (final int k : order) {
            wr[k] = match(c, field.get(k).s(), n, seed, satCut);
            sc[k] = wr[k].scoreA();
            if (sc[k] < worst) { worst = sc[k]; worstOpp = field.get(k).name(); }
            if (worst + 0.1 < rejectF) return new Ev(worst, worstOpp, worst, sc, wr, true);
        }
        return new Ev(worst, worstOpp, Arrays.stream(sc).average().orElse(0), sc, wr, false);
    }

    static int[] natural(int n) { return java.util.stream.IntStream.range(0, n).toArray(); }

    static int[] hardestFirst(double[] sc) {
        return java.util.stream.IntStream.range(0, sc.length).boxed()
                .sorted(Comparator.comparingDouble(i -> Double.isNaN(sc[i]) ? 0.5 : sc[i])).mapToInt(i -> i).toArray();
    }

    static List<Ranked> rank(List<Ranked> in, List<Opp> field, int n, long seed) {
        final List<Ranked> out = new ArrayList<>();
        for (final Ranked r : in) {
            out.add(new Ranked(r.s(), eval(r.s(), field, n, seed, false, Double.NEGATIVE_INFINITY, natural(field.size())), r.name()));
        }
        out.sort(Comparator.comparingDouble((Ranked r) -> r.ev().worst()).thenComparingDouble(r -> r.ev().mean()).reversed());
        return out;
    }

    // ---------------------------------------------------------------- mutation
    static boolean sameShape(Setup a, Setup b) {
        final Weapon wa = a.weapon(), wb = b.weapon();
        if (wa.type() != wb.type() || wa.vanillaLevel() != wb.vanillaLevel() || wa.fireAspect() != wb.fireAspect() || wa.flame() != wb.flame()) return false;
        if (wa.enchants().size() != wb.enchants().size()) return false;
        for (final ArmorSlot sl : ArmorSlot.values()) {
            final ArmorPiece x = a.armor().get(sl), y = b.armor().get(sl);
            if (x == null || y == null) return false;
            if (x.protection() != y.protection() || x.projectileProtection() != y.projectileProtection() || x.thorns() != y.thorns()
                    || x.unbreaking() != y.unbreaking() || x.enchants().size() != y.enchants().size()) return false;
            if (y.material() == ArmorMaterial.DIAMOND) return false;
        }
        return true;
    }

    static Setup propose(Setup cur, SplittableRandom rnd, Set<String> banned) {
        for (int attempt = 0; attempt < 80; attempt++) {
            final int roll = rnd.nextInt(100);
            final Setup next = roll < 60 ? swap(cur, rnd, banned) : step(cur, rnd, banned, roll >= 92);
            if (next != null && !next.equals(cur)) return next;
        }
        return null;
    }

    static Setup step(Setup cur, SplittableRandom rnd, Set<String> banned, boolean gearSetOnly) {
        final List<Setup> opts = SP.neighbors(cur).stream().filter(n -> sameShape(cur, n))
                .filter(n -> !has(n, banned))
                .filter(n -> gearSetOnly == !java.util.Objects.equals(n.gearSet(), cur.gearSet()) || (!gearSetOnly && java.util.Objects.equals(n.gearSet(), cur.gearSet())))
                .toList();
        return opts.isEmpty() ? null : opts.get(rnd.nextInt(opts.size()));
    }

    static Setup swap(Setup cur, SplittableRandom rnd, Set<String> banned) {
        final int idx = rnd.nextInt(5);
        final Map<String, Integer> have = item(cur, idx);
        final List<String> keys = new ArrayList<>(have.keySet());
        final String drop = keys.get(rnd.nextInt(keys.size()));
        final Map<String, Integer> reduced = new TreeMap<>(have);
        reduced.remove(drop);
        final Setup removed = withItem(cur, idx, reduced);
        final Set<String> pool = new java.util.TreeSet<>();
        for (final Setup nb : SP.neighbors(removed)) {
            final Map<String, Integer> m = item(nb, idx);
            if (m.size() == CAP) for (final String k : m.keySet()) if (!reduced.containsKey(k)) pool.add(k);
        }
        pool.remove(drop);
        pool.removeAll(banned);
        pool.removeAll(have.keySet());
        if (pool.isEmpty()) return null;
        final String add = new ArrayList<>(pool).get(rnd.nextInt(pool.size()));
        final int max = T.enchant(add).maxLevel();
        reduced.put(add, rnd.nextInt(100) < 75 ? max : 1 + rnd.nextInt(max));
        return SP.validate(withItem(cur, idx, reduced));
    }

    // ---------------------------------------------------------------- hill-climb
    record Climb(Setup best, Ev ev, int evals) {}

    static Climb climb(String label, Setup start, List<Opp> field, int budget, int n, long seed, Set<String> banned) {
        final long t0 = System.nanoTime();
        final SplittableRandom rnd = new SplittableRandom(seed * 31 + 7);
        Setup cur = purge(start, banned, rnd);
        Ev curEv = eval(cur, field, n, seed, true, Double.NEGATIVE_INFINITY, natural(field.size()));
        Setup best = cur;
        Ev bestEv = curEv;
        int[] order = hardestFirst(curEv.sc());
        int evals = 1;
        int accepted = 0;
        while (evals < budget) {
            if ((System.nanoTime() - t0) / 6e10 > MAX_MIN) { log(label + " time limit hit at " + evals); break; }
            final Setup next = propose(cur, rnd, banned);
            if (next == null) break;
            final Ev ev = eval(next, field, n, seed, true, curEv.f(), order);
            evals++;
            if (!ev.rejected() && ev.f() >= curEv.f()) {
                cur = next;
                curEv = ev;
                accepted++;
                order = hardestFirst(ev.sc());
                if (ev.f() > bestEv.f()) { best = next; bestEv = ev; }
            }
            if (evals % 20 == 0) log(label + " eval " + evals + " accepted=" + accepted + " cur worst=" + fmt(curEv.worst()) + " mean=" + fmt(curEv.mean())
                    + " best worst=" + fmt(bestEv.worst()) + " mean=" + fmt(bestEv.mean()) + " [" + (System.nanoTime() - t0) / 1_000_000_000L + "s heapUsedMB="
                    + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1_000_000 + "]");
        }
        log(label + " DONE best worst=" + fmt(bestEv.worst()) + " (" + bestEv.worstOpp() + ") mean=" + fmt(bestEv.mean()) + " evals=" + evals);
        return new Climb(best, bestEv, evals);
    }

    static String fmt(double d) { return String.format("%.4f", d); }

    // ---------------------------------------------------------------- stages
    static void fields() throws IOException {
        for (final String cat : List.of("melee", "bow")) {
            final List<Opp> base = balanceField(cat.equals("melee") ? "melee-full-cap" : "bow-full-cap");
            final List<Opp> f = new ArrayList<>();
            for (final Opp o : base) {
                f.add(new Opp(o.name() + "-asis", o.s(), "train"));
                f.add(new Opp(o.name() + "-max", oppVanilla(o.s()), "train"));
            }
            if (cat.equals("melee")) {
                final Setup yijki = oppVanilla(base.stream().filter(o -> o.name().equals("sword-yijki")).findFirst().orElseThrow().s());
                final Setup trav = oppVanilla(base.stream().filter(o -> o.name().equals("axe-traveller")).findFirst().orElseThrow().s());
                f.add(new Opp("ctr-armored-sword-yijki", counter(yijki, "Armored"), "train"));
                f.add(new Opp("ctr-tank-axe-traveller", counter(trav, "Tank"), "train"));
            } else {
                final Setup sniper = oppVanilla(base.stream().filter(o -> o.name().equals("bow-sniper")).findFirst().orElseThrow().s());
                f.add(new Opp("ctr-deflect-bow-sniper", counter(sniper, "Arrow Deflect", "Heavy"), "train"));
            }
            saveField(fieldPath(cat, 0), "train-" + cat + "-r0", f);
            // holdout opponents: never used while searching
            final SplittableRandom rnd = new SplittableRandom(HOLD_SEED + cat.hashCode());
            final List<Opp> h = new ArrayList<>();
            final Path expMelee = ROOT.resolve("reports/balance/search-melee-best.yml");
            final Path expBow = ROOT.resolve("reports/balance/search-bow-best.yml");
            if (cat.equals("melee")) {
                for (int i = 0; i < 3; i++) h.add(new Opp("rand-sword-" + i, oppVanilla(randomFull(WeaponType.NETHERITE_SWORD, rnd, Set.of())), "holdout"));
                for (int i = 0; i < 3; i++) h.add(new Opp("rand-axe-" + i, oppVanilla(randomFull(WeaponType.NETHERITE_AXE, rnd, Set.of())), "holdout"));
                h.add(new Opp("hold-armored-sword", counter(oppVanilla(randomFull(WeaponType.NETHERITE_SWORD, rnd, Set.of())), "Armored"), "holdout"));
                h.add(new Opp("hold-tank-axe", counter(oppVanilla(randomFull(WeaponType.NETHERITE_AXE, rnd, Set.of())), "Tank"), "holdout"));
                final Setup exp = load(expMelee);
                h.add(new Opp("balance-export-axe-asis", exp, "holdout"));
                h.add(new Opp("balance-export-axe-max", oppVanilla(exp), "holdout"));
            } else {
                for (int i = 0; i < 4; i++) h.add(new Opp("rand-bow-" + i, oppVanilla(randomFull(WeaponType.BOW, rnd, Set.of())), "holdout"));
                h.add(new Opp("hold-deflect-bow", counter(oppVanilla(randomFull(WeaponType.BOW, rnd, Set.of())), "Arrow Deflect", "Heavy"), "holdout"));
                final Setup exp = load(expBow);
                h.add(new Opp("balance-export-bow-asis", exp, "holdout"));
                h.add(new Opp("balance-export-bow-max", oppVanilla(exp), "holdout"));
            }
            saveField(holdPath(cat), "holdout-" + cat, h);
            log(cat + " field r0 size=" + f.size() + " holdout size=" + h.size());
        }
    }

    static List<Setup> starts(Lane lane, int round, List<Opp> prevField) throws IOException {
        final List<Setup> out = new ArrayList<>();
        final SplittableRandom rnd = new SplittableRandom(SEED + 99 * lane.id().hashCode() + round);
        if (round == 0) {
            final List<Opp> tmpl = balanceField(lane.bow() ? "bow-full-cap" : "melee-full-cap");
            for (final Opp o : tmpl) {
                if (o.s().weapon().type() != lane.own()) continue;
                if (lane.bow() && (o.name().equals("bow-blast") || o.name().equals("bow-sniper"))) continue;
                out.add(candVanilla(o.s()));
            }
            if (lane == G_AXE) out.add(candVanilla(load(ROOT.resolve("reports/balance/search-melee-best.yml"))));
            if (lane == G_BOW) out.add(candVanilla(load(ROOT.resolve("reports/balance/search-bow-best.yml"))));
            if (lane == G_SWORD) out.add(randomFull(lane.own(), rnd, Set.of()));
            out.add(randomFull(lane.own(), rnd, Set.of()));
        } else {
            final List<Ranked> pool = candPool(lane, "r" + (round - 1));
            final List<Ranked> top = rank(pool, prevField, 500, SELECT_SEED);
            for (int i = 0; i < Math.min(2, top.size()); i++) out.add(top.get(i).s());
            out.add(randomFull(lane.own(), rnd, Set.of()));
        }
        return out;
    }

    static List<Ranked> candPool(Lane lane, String tag) throws IOException {
        final List<Ranked> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(SCRATCH.resolve("cand"))) {
            for (final Path p : files.sorted().toList()) {
                final String n = p.getFileName().toString();
                if (n.startsWith(lane.id() + "-" + (tag == null ? "" : tag))) out.add(new Ranked(load(p), null, n));
            }
        }
        return out;
    }

    static void climbStage(int round) throws IOException {
        for (final Lane lane : GENERALISTS) {
            final List<Opp> field = laneField(lane, round);
            final List<Opp> prev = round == 0 ? field : laneField(lane, round - 1);
            final List<Setup> st = starts(lane, round, prev);
            for (int k = 0; k < st.size(); k++) {
                final String label = lane.id() + "-r" + round + "-s" + k;
                if (Files.exists(SCRATCH.resolve("cand/" + label + ".yml"))) { log(label + " exists, skipping"); continue; }
                final Climb c = climb(label, st.get(k), field, round == 0 ? B0 : (lane.bow() ? B1 / 2 : B1), N_CLIMB, SEED + 1000L * lane.id().hashCode() % 100000 + 100 * round + k, Set.of());
                save(SCRATCH.resolve("cand/" + label + ".yml"), label, c.best());
            }
        }
    }

    static void br() throws IOException {
        for (final String cat : List.of("melee", "bow")) {
            final List<Opp> f = new ArrayList<>(loadField(fieldPath(cat, 0), "train"));
            final List<Lane> lanes = cat.equals("melee") ? List.of(G_SWORD, G_AXE) : List.of(G_BOW);
            for (final Lane lane : lanes) {
                final List<Ranked> top = rank(candPool(lane, "r0"), laneField(lane, 0), 600, SELECT_SEED);
                final Setup champ = top.get(0).s();
                log("br champion " + lane.id() + " = " + top.get(0).name() + " worst=" + fmt(top.get(0).ev().worst()) + " mean=" + fmt(top.get(0).ev().mean()));
                final List<WeaponType> types = cat.equals("melee") ? List.of(WeaponType.NETHERITE_SWORD, WeaponType.NETHERITE_AXE) : List.of(WeaponType.BOW);
                for (final WeaponType t : types) {
                    final SplittableRandom rnd = new SplittableRandom(SEED + 5 + t.ordinal() + lane.id().hashCode());
                    final Setup start = randomFull(t, rnd, Set.of());
                    final String label = "br-" + lane.id() + "-" + t.name().toLowerCase();
                    final Climb c = climb(label, start, List.of(new Opp(lane.id() + "-champ", champ, "train")), BR_BUDGET, 250, SEED + 700 + t.ordinal(), Set.of());
                    f.add(new Opp(label, oppVanilla(c.best()), "train"));
                }
            }
            saveField(fieldPath(cat, 1), "train-" + cat + "-r1", f);
            log(cat + " field r1 size=" + f.size());
        }
    }

    static void spec() throws IOException {
        // specialists start from the generalist pool of the same weapon (best by re-eval) plus one random start
        for (final Lane lane : List.of(SS, SA, AS, AA)) {
            final List<Opp> field = laneField(lane, 1);
            final Lane g = lane.own() == WeaponType.NETHERITE_SWORD ? G_SWORD : G_AXE;
            final List<Ranked> top = rank(candPool(g, null), field, 500, SELECT_SEED);
            final List<Setup> st = new ArrayList<>(List.of(top.get(0).s(), randomFull(lane.own(), new SplittableRandom(SEED + 41 + lane.id().hashCode()), Set.of())));
            for (int k = 0; k < st.size(); k++) {
                final String label = lane.id() + "-r2-s" + k;
                final Climb c = climb(label, st.get(k), field, B2, N_CLIMB, SEED + 3000 + 17L * lane.id().hashCode() % 1000 + k, Set.of());
                save(SCRATCH.resolve("cand/" + label + ".yml"), label, c.best());
            }
            // the generalist pool itself competes for specialist rank too
            for (final Ranked r : top.subList(0, Math.min(3, top.size()))) save(SCRATCH.resolve("cand/" + lane.id() + "-r2-g" + r.name()), lane.id() + "-from-" + r.name(), r.s());
        }
    }

    static void smoke() throws IOException {
        final List<Opp> f = balanceField("melee-full-cap");
        final Setup a = candVanilla(f.get(1).s());
        final long t0 = System.nanoTime();
        int n = 0;
        for (final Opp o : f) { final WinRate r = MU.run(a, oppVanilla(o.s()), 2000, 5); n += 2000; log("smoke vs " + o.name() + " " + r + " score=" + fmt(r.scoreA())); }
        log("smoke trials/s=" + (long) (n / ((System.nanoTime() - t0) / 1e9)));
        log("audit " + audit(a, true));
        final SplittableRandom rnd = new SplittableRandom(1);
        final Setup r = randomFull(WeaponType.NETHERITE_AXE, rnd, REACTIVE);
        log("random axe banned-purged: " + desc(r));
        Setup cur = a;
        final long t1 = System.nanoTime();
        for (int i = 0; i < 40; i++) { final Setup nx = propose(cur, rnd, Set.of()); if (nx != null) { SP.validate(nx); cur = nx; } }
        log("40 proposals ms=" + (System.nanoTime() - t1) / 1_000_000 + " audit " + audit(cur, true));
    }

    /** Greedy slot-by-slot replacement of banned enchants by the best legal substitute (max level) on the given field. */
    static Setup repair(Setup w, Set<String> banned, List<Opp> field) {
        Setup cur = w;
        for (int idx = 0; idx < 5; idx++) {
            for (final String b : new ArrayList<>(item(cur, idx).keySet())) {
                if (!banned.contains(b)) continue;
                final Map<String, Integer> reduced = new TreeMap<>(item(cur, idx));
                reduced.remove(b);
                final Setup removed = withItem(cur, idx, reduced);
                final Set<String> pool = new java.util.TreeSet<>();
                for (final Setup nb : SP.neighbors(removed)) {
                    final Map<String, Integer> m = item(nb, idx);
                    if (m.size() == CAP) for (final String k : m.keySet()) if (!reduced.containsKey(k)) pool.add(k);
                }
                pool.removeAll(banned);
                Setup bestS = null;
                double bestF = -1;
                for (final String add : pool) {
                    final Map<String, Integer> m = new TreeMap<>(reduced);
                    m.put(add, T.enchant(add).maxLevel());
                    final Setup cand = withItem(cur, idx, m);
                    final Ev ev = eval(cand, field, 160, SELECT_SEED + 11, true, Double.NEGATIVE_INFINITY, natural(field.size()));
                    if (ev.f() > bestF) { bestF = ev.f(); bestS = cand; }
                }
                log("repair item " + idx + ": " + b + " -> " + item(bestS, idx).keySet().stream().filter(k -> !reduced.containsKey(k)).toList() + " f=" + fmt(bestF));
                cur = bestS;
            }
        }
        return cur;
    }

    /** Double-oracle round 2: bigger training field (old holdouts + pass-1 finalists), fresh holdout h2, longer climbs. */
    static void r2() throws IOException {
        final Path p1 = OUT.resolve("pass1");
        final int b3 = Integer.parseInt(env("OL_B3", "600"));
        for (final String cat : List.of("melee", "bow")) {
            final List<Opp> f = new ArrayList<>(loadField(fieldPath(cat, 1), "train"));
            for (final Opp o : loadField(SCRATCH.resolve("holdout-" + cat + ".yml"), "train")) f.add(new Opp("oldhold-" + o.name(), o.s(), "train"));
            for (final Lane lane : ALL) if (lane.cat().equals(cat)) f.add(new Opp("fin1-" + lane.id(), load(p1.resolve(lane.id() + "-rank1.yml")), "train"));
            saveField(fieldPath(cat, 2), "train-" + cat + "-r2", f);
            final SplittableRandom rnd = new SplittableRandom(HOLD_SEED + 500 + cat.hashCode());
            final List<Opp> h = new ArrayList<>();
            if (cat.equals("melee")) {
                for (int i = 0; i < 3; i++) h.add(new Opp("h2-rand-sword-" + i, oppVanilla(randomFull(WeaponType.NETHERITE_SWORD, rnd, Set.of())), "holdout"));
                for (int i = 0; i < 3; i++) h.add(new Opp("h2-rand-axe-" + i, oppVanilla(randomFull(WeaponType.NETHERITE_AXE, rnd, Set.of())), "holdout"));
                h.add(new Opp("h2-armored-sword", counter(oppVanilla(randomFull(WeaponType.NETHERITE_SWORD, rnd, Set.of())), "Armored"), "holdout"));
                h.add(new Opp("h2-tank-axe", counter(oppVanilla(randomFull(WeaponType.NETHERITE_AXE, rnd, Set.of())), "Tank"), "holdout"));
                // unseen adversaries: best responses climbed against the pass-1 generalist winners
                for (final Lane g : List.of(G_SWORD, G_AXE)) {
                    final Setup champ = load(p1.resolve(g.id() + "-rank1.yml"));
                    for (final WeaponType t : List.of(WeaponType.NETHERITE_SWORD, WeaponType.NETHERITE_AXE)) {
                        final String label = "h2-br-" + g.id() + "-" + t.name().toLowerCase();
                        final Climb c = climb(label, randomFull(t, rnd, Set.of()), List.of(new Opp(g.id() + "-pass1", champ, "x")), BR_BUDGET, 250, SEED + 9100 + t.ordinal() + g.id().hashCode() % 100, Set.of());
                        h.add(new Opp(label, oppVanilla(c.best()), "holdout"));
                    }
                }
            } else {
                for (int i = 0; i < 4; i++) h.add(new Opp("h2-rand-bow-" + i, oppVanilla(randomFull(WeaponType.BOW, rnd, Set.of())), "holdout"));
                h.add(new Opp("h2-deflect-bow", counter(oppVanilla(randomFull(WeaponType.BOW, rnd, Set.of())), "Arrow Deflect", "Heavy"), "holdout"));
                final Setup champ = load(p1.resolve("gbow-rank1.yml"));
                final Climb c = climb("h2-br-gbow", randomFull(WeaponType.BOW, rnd, Set.of()), List.of(new Opp("gbow-pass1", champ, "x")), BR_BUDGET, 250, SEED + 9200, Set.of());
                h.add(new Opp("h2-br-gbow", oppVanilla(c.best()), "holdout"));
            }
            saveField(SCRATCH.resolve("holdout-" + cat + "-h2.yml"), "holdout-" + cat + "-h2", h);
            log(cat + " field r2 size=" + f.size() + " holdout h2 size=" + h.size());
        }
        for (final Lane lane : ALL) {
            final List<Opp> field = laneField(lane, 2);
            final List<Setup> st = new ArrayList<>();
            for (int r = 1; r <= 2; r++) st.add(load(p1.resolve(lane.id() + "-rank" + r + ".yml")));
            if (lane == G_AXE) st.add(candVanilla(load(ROOT.resolve("reports/balance/search-melee-best.yml"))));
            if (lane == G_BOW) st.add(candVanilla(load(ROOT.resolve("reports/balance/search-bow-best.yml"))));
            if (lane.target() != null) st.add(load(p1.resolve((lane.own() == WeaponType.NETHERITE_SWORD ? "gsword" : "gaxe") + "-rank1.yml")));
            st.add(randomFull(lane.own(), new SplittableRandom(SEED + 300 + lane.id().hashCode()), Set.of()));
            for (int k = 0; k < st.size(); k++) {
                final String label = lane.id() + "-r4-s" + k;
                if (Files.exists(SCRATCH.resolve("cand/" + label + ".yml"))) { log(label + " exists, skipping"); continue; }
                final Climb c = climb(label, st.get(k), field, lane.bow() ? b3 / 2 : (lane.target() != null ? b3 * 2 / 3 : b3), N_CLIMB,
                        SEED + 7000 + 13L * lane.id().hashCode() % 1000 + k, Set.of());
                save(SCRATCH.resolve("cand/" + label + ".yml"), label, c.best());
            }
        }
    }

    // ---------------------------------------------------------------- audit / description
    static String desc(Setup s) {
        final Weapon w = s.weapon();
        final StringBuilder b = new StringBuilder(w.type() + " lvl " + w.vanillaLevel() + (w.fireAspect() > 0 ? " fa" + w.fireAspect() : "")
                + (w.flame() > 0 ? " flame" + w.flame() : "") + " " + w.enchants() + "; set=" + (s.gearSet() == null ? "none" : s.gearSet()));
        for (final ArmorSlot sl : ArmorSlot.values()) {
            final ArmorPiece p = s.armor().get(sl);
            b.append("; ").append(sl.name().toLowerCase()).append(" P").append(p.protection()).append(" U").append(p.unbreaking())
                    .append(p.thorns() > 0 ? " T" + p.thorns() : "").append(p.projectileProtection() > 0 ? " PP" + p.projectileProtection() : "")
                    .append(' ').append(p.enchants());
        }
        return b.toString();
    }

    static String audit(Setup s, boolean candidateVanilla) {
        final List<String> problems = new ArrayList<>();
        try {
            SP.validate(s);
        } catch (RuntimeException e) {
            problems.add("invalid: " + e.getMessage());
        }
        if (s.weapon().enchants().size() != CAP) problems.add("weapon count " + s.weapon().enchants().size());
        if (s.armor().size() != 4) problems.add("armor pieces " + s.armor().size());
        for (final ArmorSlot sl : ArmorSlot.values()) {
            final ArmorPiece p = s.armor().get(sl);
            if (p == null) continue;
            if (p.enchants().size() != CAP) problems.add(sl + " count " + p.enchants().size());
            if (p.material() == ArmorMaterial.DIAMOND) problems.add(sl + " diamond");
            if (candidateVanilla && (p.protection() != 6 || p.unbreaking() != 5)) problems.add(sl + " vanilla " + p.protection() + "/" + p.unbreaking());
        }
        if (s.weapon().enchants().containsKey("Rage") && s.weapon().type().kind() != WeaponType.Kind.SWORD) problems.add("Rage on non-sword");
        for (int i = 1; i <= 4; i++) if (item(s, i).containsKey("Rage")) problems.add("Rage on armor");
        if (candidateVanilla && s.weapon().vanillaLevel() != 7) problems.add("weapon vanilla " + s.weapon().vanillaLevel());
        return problems.isEmpty() ? "ok" : String.join(", ", problems);
    }

    // ---------------------------------------------------------------- final stage
    static final List<String> MATRIX = new ArrayList<>();
    static final List<String> SENS = new ArrayList<>();

    static void matrixRows(String lane, String cand, List<Opp> opps, Ev ev, int n) {
        for (int i = 0; i < opps.size(); i++) {
            final WinRate r = ev.wr()[i];
            final boolean sat = r.winsA() == n || r.winsB() == n || r.draws() == n;
            MATRIX.add(String.join("\t", lane, cand, opps.get(i).kind(), opps.get(i).name(), Integer.toString(n),
                    Integer.toString(r.winsA()), Integer.toString(r.winsB()), Integer.toString(r.draws()),
                    fmt(r.scoreA()), fmt(r.draws() / (double) n), sat ? "SATURATED" : "-"));
        }
    }

    static void finalStage() throws IOException {
        final Map<Lane, List<Ranked>> selected = new LinkedHashMap<>();
        final Map<Lane, List<Opp>> trainField = new LinkedHashMap<>();
        for (final Lane lane : ALL) {
            final List<Opp> field = laneField(lane, ROUND);
            trainField.put(lane, field);
            final List<Ranked> pool = new ArrayList<>();
            for (final Path p : Files.list(SCRATCH.resolve("cand")).sorted().toList()) {
                final String n = p.getFileName().toString();
                final boolean generalistSource = n.startsWith(lane.id() + "-");
                final boolean specialist = lane.target() != null;
                // generalists feed specialist lanes only through the spec stage's re-saved copies
                if (generalistSource) pool.add(new Ranked(load(p), null, n));
            }
            if (lane.target() != null && lane.own() == WeaponType.NETHERITE_SWORD) {
                for (final Ranked r : candPool(G_SWORD, null)) pool.add(new Ranked(r.s(), null, "g:" + r.name()));
            } else if (lane.target() != null) {
                for (final Ranked r : candPool(G_AXE, null)) pool.add(new Ranked(r.s(), null, "g:" + r.name()));
            }
            // de-duplicate identical setups
            final List<Ranked> uniq = new ArrayList<>();
            for (final Ranked r : pool) if (uniq.stream().noneMatch(u -> u.s().equals(r.s()))) uniq.add(r);
            final List<Ranked> ranked = rank(uniq, field, 1500, SELECT_SEED);
            selected.put(lane, ranked.subList(0, Math.min(3, ranked.size())));
            log("SELECT " + lane.id() + " pool=" + uniq.size() + " top: " + ranked.stream().limit(3)
                    .map(r -> r.name() + " w=" + fmt(r.ev().worst()) + " m=" + fmt(r.ev().mean())).collect(Collectors.joining(" | ")));
        }

        final Map<Lane, List<Ranked>> finals = new LinkedHashMap<>();
        for (final Lane lane : ALL) {
            final List<Opp> opps = new ArrayList<>(trainField.get(lane));
            opps.addAll(laneHoldout(lane));
            // cross-play: other lanes' selected best builds whose weapon family this lane is meant to face
            for (final Lane other : ALL) {
                if (other == lane || !other.cat().equals(lane.cat())) continue;
                if (lane.target() != null && other.own().kind() != lane.target()) continue;
                final Ranked top = selected.get(other).get(0);
                opps.add(new Opp("cross-" + other.id(), top.s(), "cross"));
            }
            final List<Opp> own = new ArrayList<>();
            final List<Ranked> rows = new ArrayList<>();
            for (final Ranked r : selected.get(lane)) {
                final List<Opp> o2 = new ArrayList<>(opps);
                for (final Ranked q : selected.get(lane)) if (q != r) o2.add(new Opp("cross-self-" + q.name(), q.s(), "cross"));
                final Ev ev = eval(r.s(), o2, 4000, FRESH_SEED, false, Double.NEGATIVE_INFINITY, natural(o2.size()));
                matrixRows(lane.id(), r.name(), o2, ev, 4000);
                rows.add(new Ranked(r.s(), ev, r.name()));
                log("FRESH " + lane.id() + " " + r.name() + " worst=" + fmt(ev.worst()) + " (" + ev.worstOpp() + ") mean=" + fmt(ev.mean()));
            }
            rows.sort(Comparator.comparingDouble((Ranked r) -> r.ev().worst()).thenComparingDouble(r -> r.ev().mean()).reversed());
            finals.put(lane, rows);
        }
        writeFinalists(finals);
        sensitivity(finals, trainField);
        Files.write(OUT.resolve("score-matrix.tsv"), (String.join("\t", "lane", "candidate", "oppKind", "opponent", "n", "W", "L", "D", "score", "drawFraction", "saturated")
                + "\n" + String.join("\n", MATRIX) + "\n").getBytes());
        Files.write(OUT.resolve("sensitivity.tsv"), (String.join("\t", "lane", "variant", "n", "worst", "worstOpponent", "mean", "h2hScoreVsWinner")
                + "\n" + String.join("\n", SENS) + "\n").getBytes());
    }

    static void writeFinalists(Map<Lane, List<Ranked>> finals) throws IOException {
        final StringBuilder sum = new StringBuilder("lane\trank\tcandidate\tworst\tworstOpponent\tmean\taudit\treloadReproduces\tbuild\n");
        for (final var e : finals.entrySet()) {
            int rank = 1;
            for (final Ranked r : e.getValue()) {
                final Path p = OUT.resolve(e.getKey().id() + "-rank" + rank + ".yml");
                save(p, e.getKey().id() + " rank " + rank, r.s());
                final Setup back = load(p);
                final Opp probe = new Opp("probe", e.getValue().get(0).s(), "x");
                final boolean same = back.equals(r.s())
                        && MU.run(back, probe.s(), 300, 77).equals(MU.run(r.s(), probe.s(), 300, 77));
                sum.append(String.join("\t", e.getKey().id(), Integer.toString(rank), r.name(), fmt(r.ev().worst()), r.ev().worstOpp(), fmt(r.ev().mean()),
                        audit(r.s(), true), Boolean.toString(same), desc(r.s()))).append('\n');
                rank++;
            }
        }
        Files.writeString(OUT.resolve("finalists-summary.tsv"), sum.toString());
    }

    static void sensitivity(Map<Lane, List<Ranked>> finals, Map<Lane, List<Opp>> train) throws IOException {
        for (final Lane lane : ALL) {
            final Setup w = finals.get(lane).get(0).s();
            final List<Opp> opps = new ArrayList<>(train.get(lane));
            opps.addAll(laneHoldout(lane));
            final int n = 1500;
            final Map<String, Setup> variants = new LinkedHashMap<>();
            variants.put("winner", w);
            variants.put("set=none", w.withGearSet(null));
            for (final String id : T.gearSetIds().stream().sorted().toList()) variants.put("set=" + id, w.withGearSet(id));
            variants.put("prot6->4", tweak(w, null, null, null, 4, null, null, null));
            variants.put("unbreaking5->0", tweak(w, null, null, null, null, null, null, 0));
            variants.put("weaponLvl7->5", tweak(w, 5, null, null, null, null, null, null));
            if (lane.own().kind() == WeaponType.Kind.SWORD) variants.put("fireAspect4->0", tweak(w, null, 0, null, null, null, null, null));
            if (lane.bow()) {
                variants.put("flame3->0", tweak(w, null, null, 0, null, null, null, null));
                variants.put("projProt6 (prot6+pp6)", tweak(w, null, null, null, null, 6, null, null));
                variants.put("projProt6 instead of prot6", tweak(w, null, null, null, 0, 6, null, null));
            }
            variants.put("thorns5 on all", tweak(w, null, null, null, null, null, 5, null));
            final SplittableRandom rnd = new SplittableRandom(SEED + 8 + lane.id().hashCode());
            if (lane.target() == null) {
                // reactive-effect sensitivity: re-climb with the suspect effects banned
                final Set<String> ban = REACTIVE;
                if (!LITE) {
                    final Setup rep = repair(w, ban, train.get(lane));
                    variants.put("repaired no-reactive (slot-by-slot swap, no re-climb)", rep);
                    final Climb c = climb(lane.id() + "-no-reactive", rep, train.get(lane), B2 / 2, N_CLIMB, SEED + 5000 + lane.id().hashCode() % 1000, ban);
                    variants.put("repaired+climbed no-reactive " + ban.stream().sorted().toList(), c.best());
                    save(OUT.resolve(lane.id() + "-no-reactive.yml"), lane.id() + " no reactive", c.best());
                }
                if (has(w, Set.of("Voodoo"))) {
                    final Setup repV = repair(w, Set.of("Voodoo"), train.get(lane));
                    variants.put("repaired no-Voodoo (slot-by-slot swap, no re-climb)", repV);
                    save(OUT.resolve(lane.id() + "-no-voodoo-repaired.yml"), lane.id() + " no voodoo (repair only)", repV);
                    if (!LITE) {
                        final Climb v = climb(lane.id() + "-no-voodoo", repV, train.get(lane), B2 / 2, N_CLIMB, SEED + 6000 + lane.id().hashCode() % 1000, Set.of("Voodoo"));
                        variants.put("repaired+climbed no-Voodoo", v.best());
                        save(OUT.resolve(lane.id() + "-no-voodoo.yml"), lane.id() + " no voodoo", v.best());
                    }
                } else {
                    log(lane.id() + " winner has no Voodoo; no-Voodoo variant not needed");
                }
            }
            for (final var e : variants.entrySet()) {
                final Ev ev = eval(e.getValue(), opps, n, SENS_SEED, false, Double.NEGATIVE_INFINITY, natural(opps.size()));
                final WinRate h2h = e.getKey().equals("winner") ? new WinRate(0, 0, n) : MU.run(e.getValue(), w, n, SENS_SEED + 1);
                SENS.add(String.join("\t", lane.id(), e.getKey(), Integer.toString(n), fmt(ev.worst()), ev.worstOpp(), fmt(ev.mean()), fmt(h2h.scoreA())));
                log("SENS " + lane.id() + " " + e.getKey() + " worst=" + fmt(ev.worst()) + " mean=" + fmt(ev.mean()) + " h2h=" + fmt(h2h.scoreA()));
            }
        }
        // overall melee: the two generalist winners on one shared opponent set + head to head
        final Setup sw = finals.get(G_SWORD).get(0).s();
        final Setup ax = finals.get(G_AXE).get(0).s();
        final List<Opp> shared = new ArrayList<>(train.get(G_SWORD));
        shared.addAll(laneHoldout(G_SWORD));
        for (final var pair : List.of(Map.entry("gsword", sw), Map.entry("gaxe", ax))) {
            final Ev ev = eval(pair.getValue(), shared, 4000, FRESH_SEED + 1, false, Double.NEGATIVE_INFINITY, natural(shared.size()));
            matrixRows("melee-overall:" + pair.getKey(), "rank1", shared, ev, 4000);
            log("OVERALL " + pair.getKey() + " worst=" + fmt(ev.worst()) + " (" + ev.worstOpp() + ") mean=" + fmt(ev.mean()));
        }
        final WinRate hh = MU.run(sw, ax, 4000, FRESH_SEED + 2);
        MATRIX.add(String.join("\t", "melee-overall:h2h", "gsword-rank1", "cross", "gaxe-rank1", "4000", Integer.toString(hh.winsA()),
                Integer.toString(hh.winsB()), Integer.toString(hh.draws()), fmt(hh.scoreA()), fmt(hh.draws() / 4000.0),
                hh.winsA() == 4000 || hh.winsB() == 4000 || hh.draws() == 4000 ? "SATURATED" : "-"));
        log("H2H sword-G vs axe-G W/L/D " + hh);
    }
}
