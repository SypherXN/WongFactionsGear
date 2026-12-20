package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.Var;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.*;

/** Phase 2: bounded greedy search from the plain baseline against each lane's complete single-enchant field. */
final class EnchantCombos {
    private EnchantCombos() {}

    static final long P2 = 20261218L;
    static final int A = Integer.parseInt(OptimizedLoadoutProbe.env("EA_A", "24"));
    static final int K = Integer.parseInt(OptimizedLoadoutProbe.env("EA_K", "30"));
    static final int B = Integer.parseInt(OptimizedLoadoutProbe.env("EA_B", "160"));
    static final int FINAL_N = Integer.parseInt(OptimizedLoadoutProbe.env("EA_FINAL", "768"));
    static final int CURVE_N = Integer.parseInt(OptimizedLoadoutProbe.env("EA_CURVE", "256"));
    static final int ALTS = Integer.parseInt(OptimizedLoadoutProbe.env("EA_ALTS", "2"));
    static final int MAXSTEPS = Integer.parseInt(OptimizedLoadoutProbe.env("EA_MAXSTEPS", "45"));
    static final double EPS = Double.parseDouble(OptimizedLoadoutProbe.env("EA_EPS", "0.002"));
    static final List<String> LANE_IDS = List.of(OptimizedLoadoutProbe.env("EA_LANES", "gsword,gaxe,gbow,ss,sa,as,aa").split(","));
    /** Round 1 = single-enchant field only; round 2 (stress) adds every round-1 champion build to the field. */
    static final int ROUND = Integer.parseInt(OptimizedLoadoutProbe.env("EA_ROUND", "1"));
    static final Path COMBOS = OUT.resolve(ROUND == 1 ? "combos-single" : "combos-stress");
    static final Path ROUND1 = OUT.resolve("combos-single");

    record Lane(String id, WeaponType own, List<Setup> opps, List<String> labels) {}

    static List<Path> champions() throws IOException {
        try (Stream<Path> st = Files.list(ROUND1)) { return st.filter(f -> f.toString().endsWith(".yml")).sorted().toList(); }
    }

    record Stat(double mean, double cvar, double worst, String worstOpp, double draw, double f) {}

    static Lane lane(String id) {
        final WeaponType own = id.equals("gbow") ? BOW : id.startsWith("gaxe") || id.startsWith("a") ? AXE : SWORD;
        final List<WeaponType> opp = switch (id) {
            case "gsword", "gaxe" -> List.of(SWORD, AXE);
            case "gbow" -> List.of(BOW);
            case "ss", "as" -> List.of(SWORD);
            default -> List.of(AXE);
        };
        final List<Setup> setups = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (final WeaponType w : opp) for (final Var v : variants(w)) {
            setups.add(build(w, v));
            labels.add((w == BOW ? "bow" : w == SWORD ? "sword" : "axe") + ":" + v.label());
        }
        if (ROUND > 1) {
            try {
                for (final Path p : champions()) {
                    final Setup c = ScenarioIO.readSetup(p, T);
                    if (!opp.contains(c.weapon().type())) continue;
                    setups.add(c);
                    labels.add("champ:" + p.getFileName().toString().replace(".yml", ""));
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
        return new Lane(id, own, setups, labels);
    }

    static boolean idxLegal(WeaponType own, int idx, String name) {
        if (idx == 0) return !name.equals("Hell Forged") && weaponLegal(own, name);
        return armorSlots(name).contains(ArmorSlot.values()[idx - 1]);
    }

    static List<Map.Entry<Integer, String>> pool(WeaponType own) {
        final List<Map.Entry<Integer, String>> out = new ArrayList<>();
        for (int idx = 0; idx < 5; idx++) for (final String n : testableNames()) if (idxLegal(own, idx, n)) out.add(Map.entry(idx, n));
        return out;
    }

    static Setup with(Setup s, int idx, String name) {
        final Map<String, Integer> m = new TreeMap<>(OptimizedLoadoutProbe.item(s, idx));
        m.put(name, T.enchant(name).maxLevel());
        return SP.validate(OptimizedLoadoutProbe.withItem(s, idx, m));
    }

    static WinRate[][] evalMany(List<Setup> cs, Lane lane, int trials, long seedBase) {
        final WinRate[][] out = new WinRate[cs.size()][lane.opps().size()];
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> IntStream.range(0, cs.size() * lane.opps().size()).parallel().forEach(k -> {
                final int c = k / lane.opps().size(), o = k % lane.opps().size();
                out[c][o] = MU.run(cs.get(c), lane.opps().get(o), trials, seedBase + 7919L * o);
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        return out;
    }

    static Stat stat(WinRate[] r, Lane lane) {
        final double[] sc = Arrays.stream(r).mapToDouble(WinRate::scoreA).toArray();
        final double[] sorted = sc.clone();
        Arrays.sort(sorted);
        final int low = (int) Math.ceil(0.1 * sorted.length);
        final double cvar = Arrays.stream(sorted, 0, low).average().orElse(0);
        final double mean = Arrays.stream(sc).average().orElse(0);
        int wi = 0;
        for (int i = 1; i < sc.length; i++) if (sc[i] < sc[wi]) wi = i;
        final double draw = Arrays.stream(r).mapToDouble(w -> w.draws() / (double) w.trials()).average().orElse(0);
        return new Stat(mean, cvar, sc[wi], lane.labels().get(wi), draw, 0.5 * mean + 0.5 * cvar);
    }

    record Step(int step, int idx, String name, Stat s, Setup setup) {}

    static List<Step> greedy(Lane lane, Set<String> bannedFirst, String tag) {
        Setup cur = base(lane.own());
        final List<Step> traj = new ArrayList<>();
        final List<Map.Entry<Integer, String>> pool = pool(lane.own());
        final long t0 = System.nanoTime();
        for (int step = 1; step <= MAXSTEPS; step++) {
            final List<Setup> cands = new ArrayList<>();
            final List<Map.Entry<Integer, String>> keys = new ArrayList<>();
            for (final var e : pool) {
                if (OptimizedLoadoutProbe.item(cur, e.getKey()).containsKey(e.getValue()) || OptimizedLoadoutProbe.item(cur, e.getKey()).size() >= CAP) continue;
                if (bannedFirst.contains(e.getValue())) continue;
                cands.add(with(cur, e.getKey(), e.getValue()));
                keys.add(e);
            }
            if (cands.isEmpty()) break;
            final long seedA = P2 + 1_000_003L * step, seedB = P2 + 500_000_000L + 1_000_003L * step;
            final WinRate[][] ra = evalMany(cands, lane, A, seedA);
            final double[] fa = new double[cands.size()];
            for (int i = 0; i < fa.length; i++) fa[i] = stat(ra[i], lane).f();
            final List<Integer> order = IntStream.range(0, fa.length).boxed().sorted(Comparator.comparingDouble((Integer i) -> fa[i]).reversed()).limit(K).toList();
            final List<Setup> finalists = new ArrayList<>();
            for (final int i : order) finalists.add(cands.get(i));
            finalists.add(cur);
            final WinRate[][] rb = evalMany(finalists, lane, B, seedB);
            final Stat curS = stat(rb[finalists.size() - 1], lane);
            int best = 0;
            Stat bestS = stat(rb[0], lane);
            for (int i = 1; i < order.size(); i++) {
                final Stat s = stat(rb[i], lane);
                if (s.f() > bestS.f()) { best = i; bestS = s; }
            }
            if (bestS.f() <= curS.f() + EPS) {
                log(tag + " step " + step + " stop: best f=" + String.format("%.4f", bestS.f()) + " vs cur " + String.format("%.4f", curS.f()));
                break;
            }
            cur = finalists.get(best);
            final var key = keys.get(order.get(best));
            traj.add(new Step(step, key.getKey(), key.getValue(), bestS, cur));
            log(tag + " step " + step + " +" + key.getValue() + " @" + (key.getKey() == 0 ? "weapon" : ArmorSlot.values()[key.getKey() - 1]) + " f=" + String.format("%.4f", bestS.f())
                    + " mean=" + String.format("%.4f", bestS.mean()) + " cvar=" + String.format("%.4f", bestS.cvar()) + " [" + (System.nanoTime() - t0) / 1_000_000_000L + "s]");
        }
        return traj;
    }

    static String itemName(int idx) { return idx == 0 ? "weapon" : ArmorSlot.values()[idx - 1].name().toLowerCase(); }

    static String sum(Setup s) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) sb.append(itemName(i)).append('=').append(OptimizedLoadoutProbe.item(s, i)).append(i < 4 ? "; " : "");
        return sb.toString();
    }

    static void run() throws IOException {
        Files.createDirectories(COMBOS);
        for (final String id : LANE_IDS) {
            final long t0 = System.nanoTime();
            final Lane lane = lane(id);
            log("combo lane " + id + " opponents=" + lane.opps().size() + " pool=" + pool(lane.own()).size() + " A=" + A + " K=" + K + " B=" + B + " alts=" + ALTS);
            final StringBuilder prog = new StringBuilder(), summ = new StringBuilder(), vs = new StringBuilder();
            prog.append("lane\tvariant\tstep\titem\tenchant\tmeanB\tcvar10B\tworstB\tfB\tmeanFresh\tcvar10Fresh\tworstFresh\tworstOppFresh\tdrawFresh\tfreshTrialsPerOpp\n");
            final Setup plain = base(lane.own());
            final Stat baseS = stat(evalMany(List.of(plain), lane, FINAL_N, P2 + 900_000_000L)[0], lane);
            final Set<String> banned = new java.util.HashSet<>();
            for (int alt = 0; alt <= ALTS; alt++) {
                final String tag = id + (alt == 0 ? "-best" : "-alt" + alt);
                final List<Step> traj = greedy(lane, new java.util.HashSet<>(banned), tag);
                if (traj.isEmpty()) continue;
                for (int i = 0; i < 5; i++) banned.addAll(OptimizedLoadoutProbe.item(traj.get(traj.size() - 1).setup(), i).keySet());
                // fresh-seed score curve of every prefix
                final List<Setup> prefixes = new ArrayList<>(traj.stream().map(Step::setup).toList());
                final WinRate[][] fr = evalMany(prefixes, lane, CURVE_N, P2 + 800_000_000L);
                for (int i = 0; i < traj.size(); i++) {
                    final Step s = traj.get(i);
                    final Stat f = stat(fr[i], lane);
                    prog.append(String.join("\t", id, tag, Integer.toString(s.step()), itemName(s.idx()), s.name(), f4(s.s().mean()), f4(s.s().cvar()), f4(s.s().worst()), f4(s.s().f()),
                            f4(f.mean()), f4(f.cvar()), f4(f.worst()), f.worstOpp(), f4(f.draw()), Integer.toString(CURVE_N))).append('\n');
                }
                final Setup fin = traj.get(traj.size() - 1).setup();
                final String name = id + (alt == 0 ? "-best" : "-alt" + alt);
                ScenarioIO.writeSetup(COMBOS.resolve(name + ".yml"), name, fin, POL);
                final WinRate[] w = evalMany(List.of(fin), lane, FINAL_N, P2 + 900_000_000L)[0];
                final Stat fs = stat(w, lane);
                final Setup first = traj.get(0).setup();
                final Stat s1 = stat(evalMany(List.of(first), lane, FINAL_N, P2 + 900_000_000L)[0], lane);
                int count = 0;
                for (int i = 0; i < 5; i++) count += OptimizedLoadoutProbe.item(fin, i).size();
                summ.append(String.join("\t", id, name, Integer.toString(count), f4(fs.mean()), f4(fs.worst()), fs.worstOpp(), f4(fs.cvar()), f4(fs.draw()), f4(baseS.mean()), f4(baseS.worst()), f4(baseS.draw()),
                        traj.get(0).name() + "@" + itemName(traj.get(0).idx()), f4(s1.mean()), f4(s1.worst()), Integer.toString(traj.size()), Integer.toString(lane.opps().size()), Integer.toString(FINAL_N),
                        (traj.size() >= MAXSTEPS ? "step cap " + MAXSTEPS + " (not 9/item)" : "stopped: no improvement"), f4(avg(w, lane, false)), f4(avg(w, lane, true)), f4(champWorst(w, lane)), sum(fin))).append('\n');
                if (alt == 0) for (int o = 0; o < lane.opps().size(); o++) {
                    vs.append(String.join("\t", id, lane.labels().get(o), Integer.toString(FINAL_N), Integer.toString(w[o].winsA()), Integer.toString(w[o].winsB()), Integer.toString(w[o].draws()), f4(w[o].scoreA()))).append('\n');
                }
            }
            Files.writeString(COMBOS.resolve("progression-" + id + ".tsv"), prog.toString());
            Files.writeString(COMBOS.resolve("summary-" + id + ".tsv"), summ.toString());
            Files.writeString(COMBOS.resolve("vs-field-" + id + ".tsv"), vs.toString());
            Files.writeString(COMBOS.resolve("runtime-" + id + ".txt"), (System.nanoTime() - t0) / 1_000_000_000L + "\n");
            log("combo lane " + id + " done in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
        }
    }

    static String f4(double v) { return String.format("%.4f", v); }

    static double avg(WinRate[] w, Lane lane, boolean champ) {
        return IntStream.range(0, w.length).filter(i -> lane.labels().get(i).startsWith("champ:") == champ).mapToDouble(i -> w[i].scoreA()).average().orElse(Double.NaN);
    }

    static double champWorst(WinRate[] w, Lane lane) {
        return IntStream.range(0, w.length).filter(i -> lane.labels().get(i).startsWith("champ:")).mapToDouble(i -> w[i].scoreA()).min().orElse(Double.NaN);
    }

    /** Head-to-head of every champion build (both rounds), same bow/melee category, fixed seed. */
    static void h2h() throws IOException {
        final List<Path> files = new ArrayList<>();
        for (final String d : List.of("combos-single", "combos-stress")) {
            if (!Files.exists(OUT.resolve(d))) continue;
            try (Stream<Path> st = Files.list(OUT.resolve(d))) { st.filter(f -> f.toString().endsWith(".yml")).sorted().forEach(files::add); }
        }
        final List<Setup> setups = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (final Path p : files) {
            setups.add(ScenarioIO.readSetup(p, T));
            names.add(p.getParent().getFileName() + "/" + p.getFileName().toString().replace(".yml", ""));
        }
        final List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) for (int j = i + 1; j < files.size(); j++) if (setups.get(i).bow() == setups.get(j).bow()) pairs.add(new int[]{i, j});
        final List<String> rows = new java.util.concurrent.CopyOnWriteArrayList<>();
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> pairs.parallelStream().forEach(p -> {
                final WinRate r = MU.run(setups.get(p[0]), setups.get(p[1]), 768, P2 + 31L * p[0] + 1_000_003L * p[1]);
                rows.add(String.join("\t", names.get(p[0]), names.get(p[1]), "768", Integer.toString(r.winsA()), Integer.toString(r.winsB()), Integer.toString(r.draws()), f4(r.scoreA()), f4(r.pDraw())));
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        rows.sort(java.util.Comparator.naturalOrder());
        Files.writeString(OUT.resolve("combo-h2h.tsv"), "A\tB\tn\tW\tL\tD\tscoreA\tdrawFraction\n" + String.join("\n", rows) + "\n");
        log("h2h rows=" + rows.size());
    }

    /** Concatenates per-lane partial files into the report-level tables. */
    static void finalize_() throws IOException {
        final String sh = "lane\tcombo\tenchants\tmeanScore\tworstScore\tworstOpponent\tcvar10\tdrawFraction\tbaselineMean\tbaselineWorst\tbaselineDraw\tbestSingleAdd\tbestSingleMean\tbestSingleWorst\tgreedySteps\tfieldSize\ttrialsPerOpp\tstopReason\tsingleEnchantFieldMean\tchampionFieldMean\tchampionFieldWorst\tbuild\n";
        final StringBuilder s = new StringBuilder(sh), p = new StringBuilder(), v = new StringBuilder("lane\topponent\tn\tW\tL\tD\tscore\n");
        for (final String id : List.of("gsword", "gaxe", "gbow", "ss", "sa", "as", "aa")) {
            final Path ps = COMBOS.resolve("summary-" + id + ".tsv");
            if (!Files.exists(ps)) continue;
            s.append(Files.readString(ps));
            final String pr = Files.readString(COMBOS.resolve("progression-" + id + ".tsv"));
            p.append(p.length() == 0 ? pr : pr.substring(pr.indexOf('\n') + 1));
            v.append(Files.readString(COMBOS.resolve("vs-field-" + id + ".tsv")));
        }
        final String pre = ROUND == 1 ? "combo-" : "combo-stress-";
        Files.writeString(OUT.resolve(pre + "summary.tsv"), s.toString());
        Files.writeString(OUT.resolve(pre + "progression.tsv"), p.toString());
        Files.writeString(OUT.resolve(pre + "vs-field.tsv"), v.toString());
    }

    /** Reloads every combo YAML and checks legality, caps, vanilla loadout and the no-requirements baseline. */
    static void auditAll() throws IOException {
        final StringBuilder sb = new StringBuilder("file\tlane\tstatus\tweaponCE\thead\tchest\tlegs\tfeet\tproblems\n");
        final List<Path> files;
        final List<Path> acc = new ArrayList<>();
        for (final String d : List.of("combos-single", "combos-stress")) {
            if (!Files.exists(OUT.resolve(d))) continue;
            try (Stream<Path> st = Files.list(OUT.resolve(d))) { st.filter(f -> f.toString().endsWith(".yml")).sorted().forEach(acc::add); }
        }
        files = acc;
        for (final Path f : files) {
            final String lane = f.getFileName().toString().split("-")[0];
            final List<String> bad = new ArrayList<>();
            Setup s = null;
            try {
                s = ScenarioIO.readSetup(f, T);
                SP.validate(s);
            } catch (RuntimeException e) {
                bad.add("invalid: " + e.getMessage());
            }
            final int[] n = new int[5];
            if (s != null) {
                final WeaponType want = lane.equals("gbow") ? BOW : lane.startsWith("a") || lane.equals("gaxe") ? AXE : SWORD;
                if (s.weapon().type() != want) bad.add("weapon " + s.weapon().type());
                if (s.weapon().vanillaLevel() != 7) bad.add("sharpness/power " + s.weapon().vanillaLevel());
                if (s.weapon().fireAspect() != (want == SWORD ? 4 : 0) || s.weapon().flame() != (want == BOW ? 3 : 0)) bad.add("fire aspect/flame");
                if (s.gearSet() != null) bad.add("gear set " + s.gearSet());
                if (s.armor().size() != 4) bad.add("armor pieces " + s.armor().size());
                for (final var e : s.armor().entrySet()) {
                    final var p = e.getValue();
                    if (p.material() != Setup.ArmorMaterial.NETHERITE || p.protection() != 6 || p.unbreaking() != 5 || p.thorns() != 0 || p.projectileProtection() != 0) bad.add(e.getKey() + " vanilla");
                }
                for (int i = 0; i < 5; i++) {
                    final Map<String, Integer> m = OptimizedLoadoutProbe.item(s, i);
                    n[i] = m.size();
                    if (m.size() > CAP) bad.add("item " + i + " over cap");
                    for (final var e : m.entrySet()) {
                        if (e.getValue() != T.enchant(e.getKey()).maxLevel()) bad.add(e.getKey() + " not max level");
                        if (dev.sypherxn.customenchantments.sim.data.EnchantAudit.INERT.containsKey(e.getKey())) bad.add(e.getKey() + " inert");
                        if (i == 0 && e.getKey().equals("Hell Forged")) bad.add("Hell Forged on weapon");
                    }
                }
                final var reload = ScenarioIO.readScenario(f, T);
                if (!reload.policy().equals(POL)) bad.add("policy differs");
            }
            sb.append(String.join("\t", f.getParent().getFileName() + "/" + f.getFileName(), lane, bad.isEmpty() ? "ok" : "FAIL", Integer.toString(n[0]), Integer.toString(n[1]), Integer.toString(n[2]),
                    Integer.toString(n[3]), Integer.toString(n[4]), String.join("; ", bad))).append('\n');
        }
        Files.writeString(OUT.resolve("combo-audit.tsv"), sb.toString());
        log("audit wrote " + files.size() + " rows; failures=" + sb.toString().lines().filter(l -> l.contains("\tFAIL\t")).count());
    }
}
