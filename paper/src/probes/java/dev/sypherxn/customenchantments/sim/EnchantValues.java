package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.Cell;
import dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.Var;
import dev.sypherxn.customenchantments.sim.EnchantAnalysisStages.Mx;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ForkJoinPool;

import static dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.*;

/** Per-enchant values, counters, coverage table and high-trial retests of the enchant study. */
final class EnchantValues {
    private EnchantValues() {}

    static final Map<String, List<String>> FAMILY_WITH = Map.of("sword", List.of("ss", "sa"), "axe", List.of("as", "aa"), "bow", List.of("bb"));
    static final Map<String, List<String>> FAMILY_VS = Map.of("sword", List.of("ss", "as"), "axe", List.of("sa", "aa"), "bow", List.of("bb"));

    record Pair(String lane, String e, String f, double score, double eNone, double noneF, double noneNone, double did, double se) {
        double z() { return se == 0 ? 0 : did / se; }
    }

    static String pp(double v) { return Double.isNaN(v) ? "" : String.format("%.2f", v * 100); }
    static String f4(double v) { return Double.isNaN(v) ? "" : String.format("%.4f", v); }

    static List<Pair> pairs(Map<String, Mx> lanes) {
        final List<Pair> out = new ArrayList<>();
        for (final Mx m : lanes.values()) {
            final int in = 0, jn = 0;
            for (int i = 1; i < m.own.size(); i++) for (int j = 1; j < m.opp.size(); j++) {
                final double did = (m.s(i, j) - m.s(in, j)) - (m.s(i, jn) - m.s(in, jn));
                final double se = Math.sqrt(m.var(i, j) + m.var(in, j) + m.var(i, jn) + m.var(in, jn));
                out.add(new Pair(m.id, m.own.get(i).label(), m.opp.get(j).label(), m.s(i, j), m.s(i, jn), m.s(in, j), m.s(in, jn), did, se));
            }
        }
        return out;
    }

    /** Mean did of E vs F over the lanes where the pair exists. */
    record Agg(String e, String f, double did, int lanes, double minZ) {}

    static Map<String, Map<String, Agg>> aggregate(List<Pair> ps) {
        final Map<String, double[]> sum = new LinkedHashMap<>();
        for (final Pair p : ps) {
            final double[] a = sum.computeIfAbsent(p.e() + "\t" + p.f(), k -> new double[]{0, 0, 1e9});
            a[0] += p.did();
            a[1]++;
            a[2] = Math.min(a[2], Math.abs(p.z()));
        }
        final Map<String, Map<String, Agg>> byE = new TreeMap<>();
        for (final var e : sum.entrySet()) {
            final String[] k = e.getKey().split("\t");
            byE.computeIfAbsent(k[0], x -> new TreeMap<>()).put(k[1], new Agg(k[0], k[1], e.getValue()[0] / e.getValue()[1], (int) e.getValue()[1], e.getValue()[2]));
        }
        return byE;
    }

    static String top(Map<String, Agg> m, boolean best, int k) {
        if (m == null) return "";
        final Comparator<Agg> cmp = Comparator.comparingDouble(Agg::did);
        final List<Agg> l = new ArrayList<>(m.values());
        l.sort(best ? cmp.reversed() : cmp);
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(k, l.size()); i++) {
            if (best ? l.get(i).did() <= 0.05 : l.get(i).did() >= -0.05) break;
            sb.append(sb.length() > 0 ? "; " : "").append(l.get(i).f()).append(' ').append(String.format("%+.0f", l.get(i).did() * 100));
        }
        return sb.toString();
    }

    static void analyze() throws IOException {
        final Map<String, Mx> lanes = EnchantAnalysisStages.lanes();
        EnchantAnalysisStages.writeMatrices(lanes);
        final List<Pair> ps = pairs(lanes);
        final StringBuilder all = new StringBuilder("lane\tcandidate\topponent\tscoreEF\tscoreEnone\tscoreNoneF\tscoreNoneNone\tdid\tse\tz\n");
        for (final Pair p : ps) all.append(String.join("\t", p.lane(), p.e(), p.f(), f4(p.score()), f4(p.eNone()), f4(p.noneF()), f4(p.noneNone()), f4(p.did()), f4(p.se()), String.format("%.2f", p.z()))).append('\n');
        Files.writeString(OUT.resolve("counters-all-pairs.tsv"), all.toString());
        final Map<String, Map<String, Agg>> agg = aggregate(ps);

        final TreeSet<String> labels = new TreeSet<>();
        for (final Mx m : lanes.values()) for (int i = 1; i < m.own.size(); i++) labels.add(m.own.get(i).label());
        record Row(String label, Var v, double value, double se, Map<String, Double> with, Map<String, Double> vs, double plain, double fieldMean, double worst,
                   String worstOpp, double vsWeapOpps, double vsArmorOpps, String lanes) {}
        final List<Row> rows = new ArrayList<>();
        for (final String label : labels) {
            Var v = null;
            final Map<String, Double> with = new LinkedHashMap<>(), vs = new LinkedHashMap<>();
            double valSum = 0, valVar = 0;
            int fam = 0;
            double plainSum = 0, raw = 0, wSum = 0, aSum = 0;
            int plainN = 0, rawN = 0, wN = 0, aN = 0;
            double worst = 2;
            String worstOpp = "";
            final List<String> legalLanes = new ArrayList<>();
            for (final var f : FAMILY_WITH.entrySet()) {
                double sum = 0, var = 0;
                int n = 0;
                for (final String id : f.getValue()) {
                    final Mx m = lanes.get(id);
                    final Integer i = m.oi.get(label);
                    if (i == null) continue;
                    v = m.own.get(i);
                    for (int j = 0; j < m.opp.size(); j++) {
                        sum += m.s(i, j) - m.s(0, j);
                        var += m.var(i, j) + m.var(0, j);
                        n++;
                    }
                }
                if (n > 0) {
                    with.put(f.getKey(), sum / n);
                    valSum += sum / n;
                    valVar += var / ((double) n * n);
                    fam++;
                }
            }
            for (final var f : FAMILY_VS.entrySet()) {
                double sum = 0;
                int n = 0;
                for (final String id : f.getValue()) {
                    final Mx m = lanes.get(id);
                    final Integer i = m.oi.get(label);
                    if (i == null) continue;
                    double ls = 0;
                    for (int j = 0; j < m.opp.size(); j++) ls += m.s(i, j) - m.s(0, j);
                    sum += ls / m.opp.size();
                    n++;
                }
                if (n > 0) vs.put(f.getKey(), sum / n);
            }
            for (final Mx m : lanes.values()) {
                final Integer i = m.oi.get(label);
                if (i == null) continue;
                legalLanes.add(m.id);
                plainSum += m.s(i, 0) - m.s(0, 0);
                plainN++;
                for (int j = 0; j < m.opp.size(); j++) {
                    raw += m.s(i, j);
                    rawN++;
                    if (m.s(i, j) < worst) { worst = m.s(i, j); worstOpp = m.id + ":" + m.opp.get(j).label(); }
                    if (j > 0) {
                        if (m.opp.get(j).armor()) { aSum += m.s(i, j) - m.s(0, j); aN++; } else { wSum += m.s(i, j) - m.s(0, j); wN++; }
                    }
                }
            }
            rows.add(new Row(label, v, valSum / fam, Math.sqrt(valVar) / fam, with, vs, plainSum / plainN, raw / rawN, worst, worstOpp,
                    wN == 0 ? Double.NaN : wSum / wN, aN == 0 ? Double.NaN : aSum / aN, String.join(",", legalLanes)));
        }
        rows.sort(Comparator.comparingDouble(Row::value).reversed());
        final StringBuilder sb = new StringBuilder("rank\tenchant\tname\tplacement\tmaxLevel\tvalue_pp\tse_pp\twithSword_pp\twithAxe_pp\twithBow_pp\tvsSword_pp\tvsAxe_pp\tvsBow_pp\t"
                + "plainDelta_pp\tfieldMeanScore\tworstScore\tworstCell\tvsWeaponEnchantOpps_pp\tvsArmorEnchantOpps_pp\tbestWeapon\tworstWeapon\tcountersTop\tcounteredByTop\tlanes\tconfidence\n");
        final StringBuilder aff = new StringBuilder("enchant\twithSword_pp\twithAxe_pp\twithBow_pp\tbestOwnWeapon\tvsSword_pp\tvsAxe_pp\tvsBow_pp\thardestOpponentWeapon\n");
        int rank = 1;
        for (final Row r : rows) {
            final String bestW = r.with().entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
            final String worstW = r.with().entrySet().stream().min(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
            final String hardest = r.vs().entrySet().stream().min(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
            final String conf = r.v().name().equals("Voodoo") ? "LOW (Weakness -4 dmg/level is an assumed vanilla rule)"
                    : r.v().name().equals("Hell Forged") ? "armor wear only; weapon use not modeled" : Math.abs(r.value()) < 0.01 && Math.abs(r.plain()) < 0.01 ? "no measurable effect in model" : "ok";
            sb.append(String.join("\t", Integer.toString(rank++), r.label(), r.v().name(), r.v().armor() ? "armor" : "weapon", Integer.toString(T.enchant(r.v().name()).maxLevel()),
                    pp(r.value()), pp(r.se()), pp(r.with().getOrDefault("sword", Double.NaN)), pp(r.with().getOrDefault("axe", Double.NaN)), pp(r.with().getOrDefault("bow", Double.NaN)),
                    pp(r.vs().getOrDefault("sword", Double.NaN)), pp(r.vs().getOrDefault("axe", Double.NaN)), pp(r.vs().getOrDefault("bow", Double.NaN)),
                    pp(r.plain()), f4(r.fieldMean()), f4(r.worst()), r.worstOpp(), pp(r.vsWeapOpps()), pp(r.vsArmorOpps()), bestW, worstW,
                    top(agg.get(r.label()), true, 4), top(agg.get(r.label()), false, 4), r.lanes(), conf)).append('\n');
            aff.append(String.join("\t", r.label(), pp(r.with().getOrDefault("sword", Double.NaN)), pp(r.with().getOrDefault("axe", Double.NaN)), pp(r.with().getOrDefault("bow", Double.NaN)), bestW,
                    pp(r.vs().getOrDefault("sword", Double.NaN)), pp(r.vs().getOrDefault("axe", Double.NaN)), pp(r.vs().getOrDefault("bow", Double.NaN)), hardest)).append('\n');
        }
        Files.writeString(OUT.resolve("enchant-values.tsv"), sb.toString());
        Files.writeString(OUT.resolve("weapon-affinity.tsv"), aff.toString());
        final StringBuilder cb = new StringBuilder("enchant\tdirection\trank\tother\tmeanDidPP\tlanesObserved\tminAbsZ\n");
        for (final var e : agg.entrySet()) {
            for (final boolean best : new boolean[]{true, false}) {
                final List<Agg> l = new ArrayList<>(e.getValue().values());
                final Comparator<Agg> c = Comparator.comparingDouble(Agg::did);
                l.sort(best ? c.reversed() : c);
                for (int k = 0; k < Math.min(8, l.size()); k++) cb.append(String.join("\t", e.getKey(), best ? "counters" : "counteredBy", Integer.toString(k + 1), l.get(k).f(), pp(l.get(k).did()), Integer.toString(l.get(k).lanes()), String.format("%.1f", l.get(k).minZ()))).append('\n');
            }
        }
        Files.writeString(OUT.resolve("counters-by-enchant.tsv"), cb.toString());
        coverage(labels);
        log("analyze done: " + rows.size() + " variants, " + ps.size() + " lane pairs");
    }

    static void coverage(TreeSet<String> labels) throws IOException {
        final StringBuilder sb = new StringBuilder("enchant\titemType\tmaxLevel\tstatus\ttestedVariants\treason_or_note\n");
        for (final String n : new TreeSet<>(T.enchantNames())) {
            final String type = T.enchant(n).itemType();
            final int max = T.enchant(n).maxLevel();
            final List<String> tested = labels.stream().filter(l -> l.equals(n) || l.startsWith(n + "@")).toList();
            String status, note;
            if (EnchantAudit.EXCLUDED.containsKey(n)) { status = "out-of-model"; note = EnchantAudit.EXCLUDED.get(n); }
            else if (EnchantAudit.INERT.containsKey(n)) { status = "inert-in-duel (accepted, not tested)"; note = EnchantAudit.INERT.get(n); }
            else if (SetupSpace.roster().contains(n)) {
                status = tested.isEmpty() ? "modeled-but-no-legal-variant" : "tested";
                note = EnchantAudit.NOTES.getOrDefault(n, "");
                if (n.equals("Voodoo")) note += " LOW CONFIDENCE: Weakness -4 damage per level is an assumed vanilla rule.";
                if (n.equals("Hell Forged")) note += " Damaged-Items type: tested on armor only; weapons do not wear in this sim, so weapon use was not valued.";
            } else { status = "unaccounted"; note = ""; }
            sb.append(String.join("\t", n, type, Integer.toString(max), status, String.join(",", tested), note.trim())).append('\n');
        }
        Files.writeString(OUT.resolve("coverage-audit.tsv"), sb.toString());
    }

    /** Checks matrix completeness and that the mirror/transpose derivations equal real reversed runs. */
    static void verify() throws IOException {
        final Map<String, Mx> lanes = EnchantAnalysisStages.lanes();
        final StringBuilder sb = new StringBuilder();
        final java.util.SplittableRandom rnd = new java.util.SplittableRandom(5);
        int bad = 0, checked = 0;
        for (final Mx m : lanes.values()) {
            long rows = Files.readAllLines(OUT.resolve("matrix/" + m.id + ".tsv")).size() - 1;
            sb.append(m.id).append(": ").append(m.own.size()).append("x").append(m.opp.size()).append(" cells expected=").append((long) m.own.size() * m.opp.size())
                    .append(" rows in file=").append(rows).append(rows == (long) m.own.size() * m.opp.size() ? " OK" : " MISMATCH").append('\n');
            final Mx src = m.id.equals("as") ? lanes.get("sa") : m;
            for (int t = 0; t < 120; t++) {
                final int i = rnd.nextInt(m.own.size()), j = rnd.nextInt(m.opp.size());
                // reproduce the stored computed orientation, then compare the derived cell with a real reversed run
                final Cell stored = m.c[i][j];
                final Setup a = build(m.ownW, m.own.get(i)), b = build(m.oppW, m.opp.get(j));
                final boolean derived = !m.src[i][j].equals("computed");
                final long seed = !derived ? SetupSearch.matchupSeed(P1_SEED, a, b)
                        : SetupSearch.matchupSeed(P1_SEED, b, a);
                final WinRate r = MU.run(a, b, stored.n(), seed);
                final boolean same = derived ? (r.winsA() == stored.w() && r.winsB() == stored.l() && r.draws() == stored.d()) : (r.winsA() == stored.w() && r.winsB() == stored.l() && r.draws() == stored.d());
                checked++;
                if (!same) { bad++; sb.append("  DIFF ").append(m.id).append(' ').append(m.own.get(i).label()).append(" vs ").append(m.opp.get(j).label()).append('\n'); }
            }
        }
        sb.append("spot checks: ").append(checked).append(" (computed cells re-run with the same seed; derived cells re-run in the reversed orientation with the original seed), mismatches=").append(bad).append('\n');
        Files.writeString(OUT.resolve("matrix-verification.txt"), sb.toString());
        log("verify: " + sb);
    }

    /** Re-runs the strongest lane-level counter cells at high trials with a different seed. */
    static void retest() throws IOException {
        final Map<String, Mx> lanes = EnchantAnalysisStages.lanes();
        final List<Pair> ps = pairs(lanes);
        final int top = Integer.parseInt(OptimizedLoadoutProbe.env("EA_RETEST", "400"));
        final List<Pair> pick = new ArrayList<>();
        final List<Pair> sorted = new ArrayList<>(ps);
        sorted.removeIf(p -> !lanes.get(p.lane()).ownW.equals(lanes.get(p.lane()).oppW) && false);
        sorted.removeIf(p -> Math.abs(p.z()) < 3);
        sorted.sort(Comparator.comparingDouble((Pair p) -> Math.abs(p.did())).reversed());
        // symmetric lanes list each unordered pair twice (did is antisymmetric); keep one orientation
        final java.util.Set<String> seen = new java.util.HashSet<>();
        for (final Pair p : sorted) {
            final Mx m = lanes.get(p.lane());
            final boolean sym = m.ownW == m.oppW;
            final String key = p.lane() + "|" + (sym && p.e().compareTo(p.f()) > 0 ? p.f() + "|" + p.e() : p.e() + "|" + p.f());
            if (seen.add(key)) pick.add(p);
            if (pick.size() >= top) break;
        }
        final long seed = P1_SEED + 777;
        final int n = Integer.parseInt(OptimizedLoadoutProbe.env("EA_RETEST_N", "4096"));
        final List<String> out = new java.util.concurrent.CopyOnWriteArrayList<>();
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> pick.parallelStream().forEach(p -> {
                final Mx m = lanes.get(p.lane());
                final Var ve = m.own.get(m.oi.get(p.e())), vf = m.opp.get(m.pj.get(p.f()));
                final Setup a = build(m.ownW, ve), b = build(m.oppW, vf);
                final WinRate r = MU.run(a, b, n, SetupSearch.matchupSeed(seed, a, b));
                final double s2 = r.scoreA();
                final double did2 = (s2 - p.noneF()) - (p.eNone() - p.noneNone());
                final boolean stable = Math.signum(did2) == Math.signum(p.did()) && Math.abs(did2) >= 0.5 * Math.abs(p.did());
                out.add(String.join("\t", p.lane(), p.e(), p.f(), f4(p.score()), f4(s2), Integer.toString(n), f4(p.did()), f4(did2), String.format("%.2f", p.z()), stable ? "stable" : "regressed"));
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        out.sort(Comparator.naturalOrder());
        Files.writeString(OUT.resolve("counters-retest.tsv"), "lane\tcandidate\topponent\tscoreScreen\tscoreRetest\tretestTrials\tdidScreen\tdidRetest\tzScreen\tverdict\n" + String.join("\n", out) + "\n");
        log("retest done: " + out.size() + " pairs, stable=" + out.stream().filter(s -> s.endsWith("stable")).count());
    }
}
