package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantPairsData.Var;
import dev.sypherxn.customenchantments.sim.EnchantPairsMatrix.Cell;
import dev.sypherxn.customenchantments.sim.EnchantPairsMatrix.Mx;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.CopyOnWriteArrayList;

import static dev.sypherxn.customenchantments.sim.EnchantPairsData.*;

/** Difference-in-differences pair counters, top interaction list and high-trial retests. */
final class EnchantPairsCounters {
    private EnchantPairsCounters() {}

    static String f4(double v) { return String.format(Locale.ROOT, "%.4f", v); }
    static String pp(double v) { return String.format(Locale.ROOT, "%.2f", v * 100); }

    record Interaction(String lane, String pair, String opp, double sEF, double sENone, double sNoneF, double sNoneNone,
                       double did, double se, double z) {
        double absDid() { return Math.abs(did); }
    }

    static int gid(Map<String, Integer> ids, String label) {
        final Integer i = ids.get(label);
        if (i == null) throw new IllegalStateException("label not in global pair list: " + label);
        return i;
    }

    static void analyze() throws IOException {
        final Map<String, Mx> lanes = EnchantPairsMatrix.loadAll();
        final List<Var> globals = new ArrayList<>(ALL_PAIRS.values());
        final int N = globals.size();
        final Map<String, Integer> ids = new HashMap<>();
        for (int i = 0; i < N; i++) ids.put(globals.get(i).label(), i);
        final double[] didSum = new double[N * N];
        final byte[] count = new byte[N * N];
        final float[] minAbsZ = new float[N * N];
        java.util.Arrays.fill(minAbsZ, Float.MAX_VALUE);
        final int topCap = Integer.parseInt(OptimizedLoadoutProbe.env("EP_TOPCAP", "2000"));
        final PriorityQueue<Interaction> top = new PriorityQueue<>(Comparator.comparingDouble(Interaction::absDid));
        final long t0 = System.nanoTime();
        long scanned = 0;
        for (final String id : EnchantPairsMatrix.ALL_IDS) {
            final Mx m = lanes.get(id);
            final double noneNone = m.s(0, 0);
            final double varNN = m.var(0, 0);
            final double sPnoneBase = noneNone;
            for (int i = 1; i < m.no; i++) {
                final int gi = gid(ids, m.own.get(i).label());
                final double sPN = m.s(i, 0);
                final double vPN = m.var(i, 0);
                final int rowBase = gi * N;
                for (int j = 1; j < m.np; j++) {
                    final int gj = gid(ids, m.opp.get(j).label());
                    final double sNF = m.s(0, j);
                    final double sEF = m.s(i, j);
                    final double did = (sEF - sNF) - (sPN - sPnoneBase);
                    final double se = Math.sqrt(m.var(i, j) + m.var(0, j) + vPN + varNN);
                    final double z = se == 0 ? 0 : did / se;
                    final int idx = rowBase + gj;
                    didSum[idx] += did;
                    count[idx]++;
                    final float az = (float) Math.abs(z);
                    if (az < minAbsZ[idx]) minAbsZ[idx] = az;
                    if (Math.abs(z) >= 3.0) {
                        final double ad = Math.abs(did);
                        if (top.size() < topCap || ad > top.peek().absDid()) {
                            top.add(new Interaction(id, m.own.get(i).label(), m.opp.get(j).label(), sEF, sPN, sNF, noneNone, did, se, z));
                            if (top.size() > topCap) top.poll();
                        }
                    }
                    scanned++;
                }
            }
            log("counters scanned lane " + id + " total=" + scanned + " " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
        }
        final StringBuilder cb = new StringBuilder("pair\tdirection\trank\tother\tmeanDidPP\tlanesObserved\tminAbsZ\n");
        for (int gi = 0; gi < N; gi++) {
            final List<int[]> best = new ArrayList<>(), worst = new ArrayList<>();
            final List<Double> bestV = new ArrayList<>(), worstV = new ArrayList<>();
            for (int gj = 0; gj < N; gj++) {
                final int idx = gi * N + gj;
                if (count[idx] == 0) continue;
                final double mean = didSum[idx] / (count[idx] & 0xff);
                if (mean > 0) insertTop(best, bestV, gj, mean, 8, true);
                else if (mean < 0) insertTop(worst, worstV, gj, mean, 8, false);
            }
            final String p = globals.get(gi).label();
            for (int k = 0; k < best.size(); k++) {
                final int gj = best.get(k)[0], idx = gi * N + gj;
                cb.append(String.join("\t", p, "counters", Integer.toString(k + 1), globals.get(gj).label(),
                        pp(didSum[idx] / (count[idx] & 0xff)), Integer.toString(count[idx] & 0xff),
                        String.format(Locale.ROOT, "%.1f", minAbsZ[idx]))).append('\n');
            }
            for (int k = 0; k < worst.size(); k++) {
                final int gj = worst.get(k)[0], idx = gi * N + gj;
                cb.append(String.join("\t", p, "counteredBy", Integer.toString(k + 1), globals.get(gj).label(),
                        pp(didSum[idx] / (count[idx] & 0xff)), Integer.toString(count[idx] & 0xff),
                        String.format(Locale.ROOT, "%.1f", minAbsZ[idx]))).append('\n');
            }
        }
        Files.writeString(OUT.resolve("pair-counters.tsv"), cb.toString());

        final List<Interaction> sorted = new ArrayList<>(top);
        sorted.sort(Comparator.comparingDouble(Interaction::absDid).reversed());
        final StringBuilder ib = new StringBuilder("lane\tpair\topponentPair\tscorePairOpp\tscorePairNone\tscoreNoneOpp\tscoreNoneNone\tdid\tse\tz\n");
        for (final Interaction x : sorted) {
            ib.append(String.join("\t", x.lane(), x.pair(), x.opp(), f4(x.sEF()), f4(x.sENone()), f4(x.sNoneF()), f4(x.sNoneNone()),
                    f4(x.did()), f4(x.se()), String.format(Locale.ROOT, "%.2f", x.z()))).append('\n');
        }
        Files.writeString(OUT.resolve("pair-interactions-top.tsv"), ib.toString());
        log("counters done: labels=" + N + " interactions=" + scanned + " top=" + sorted.size()
                + " pair-counter rows=" + (cb.toString().split("\n").length - 1));
    }

    static void insertTop(List<int[]> keys, List<Double> vals, int gid, double val, int cap, boolean descending) {
        int pos = 0;
        while (pos < vals.size() && (descending ? vals.get(pos) >= val : vals.get(pos) <= val)) pos++;
        if (pos >= cap) return;
        keys.add(pos, new int[]{gid});
        vals.add(pos, val);
        if (keys.size() > cap) { keys.remove(cap); vals.remove(cap); }
    }

    static WeaponType weaponOfKey(String k) {
        return switch (k) {
            case "sword" -> SWORD;
            case "axe" -> AXE;
            case "bow" -> BOW;
            default -> throw new IllegalArgumentException(k);
        };
    }

    static List<Integer> sampleIndices(int np, int want) {
        final List<Integer> out = new ArrayList<>();
        if (want >= np) { for (int j = 0; j < np; j++) out.add(j); return out; }
        out.add(0);
        for (int k = 1; k < want; k++) {
            final int j = (int) Math.round(k * (double) (np - 1) / (want - 1));
            if (!out.contains(j)) out.add(j);
        }
        return out;
    }

    static double pvar(double score, int n) {
        final double p = Math.min(0.98, Math.max(0.02, score));
        return p * (1 - p) / n;
    }

    static double clampP(double s) { return Math.min(0.98, Math.max(0.02, s)); }

    record PairTask(String pair, String lane, int j, boolean baseline, Setup a, Setup b) {}

    static void retestPairs(Map<String, Mx> lanes, Map<String, Var> defs, Map<String, Double> screenValue) throws IOException {
        final int topN = Integer.parseInt(OptimizedLoadoutProbe.env("EP_RETEST_PAIRS", "15"));
        final int sampleN = Integer.parseInt(OptimizedLoadoutProbe.env("EP_RETEST_SAMPLE", "8"));
        final int nRet = Integer.parseInt(OptimizedLoadoutProbe.env("EP_RETEST_N", "512"));
        final List<double[]> screenRows = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        int i0 = 0;
        for (final String line : Files.readAllLines(OUT.resolve("pair-values.tsv"))) {
            if (i0++ == 0) continue;
            final String[] f = line.split("\t");
            labels.add(f[1]);
            screenRows.add(new double[]{Double.parseDouble(f[9]) / 100.0});
        }
        final java.util.LinkedHashSet<String> pick = new java.util.LinkedHashSet<>();
        for (int k = 0; k < topN && k < labels.size(); k++) pick.add(labels.get(k));
        for (int k = Math.max(0, labels.size() - topN); k < labels.size(); k++) pick.add(labels.get(k));
        final Map<String, List<String>> pairLanes = new java.util.LinkedHashMap<>();
        for (final String p : pick) {
            final Var v = defs.get(p);
            final List<String> ls = new ArrayList<>();
            for (final String id : EnchantPairsMatrix.ALL_IDS) {
                if (v.kind() == EnchantPairsData.Kind.WEAPON_PAIR && !key(EnchantPairsMatrix.ownW(id)).equals(v.weaponKey())) continue;
                if (lanes.get(id).oi.containsKey(p)) ls.add(id);
            }
            pairLanes.put(p, ls);
        }
        final Map<String, PairTask> baseTasks = new java.util.LinkedHashMap<>();
        final List<PairTask> tasks = new ArrayList<>();
        for (final var e : pairLanes.entrySet()) {
            final String p = e.getKey();
            final Var v = defs.get(p);
            for (final String id : e.getValue()) {
                final Mx m = lanes.get(id);
                final List<Var> opp = m.opp;
                for (final int j : sampleIndices(opp.size(), sampleN)) {
                    final String bkey = id + "|" + j;
                    baseTasks.computeIfAbsent(bkey, x -> new PairTask(null, id, j, true,
                            build(EnchantPairsMatrix.ownW(id), NONE), build(EnchantPairsMatrix.oppW(id), opp.get(j))));
                    final Setup a = build(EnchantPairsMatrix.ownW(id), v);
                    final Setup b = build(EnchantPairsMatrix.oppW(id), opp.get(j));
                    tasks.add(new PairTask(p, id, j, false, a, b));
                }
            }
        }
        final List<PairTask> all = new ArrayList<>(baseTasks.values());
        all.addAll(tasks);
        final Map<String, double[]> results = new java.util.concurrent.ConcurrentHashMap<>();
        final long t0 = System.nanoTime();
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> all.parallelStream().forEach(t -> {
                final WinRate r = MU.run(t.a(), t.b(), nRet, SetupSearch.matchupSeed(SEED + 555L, t.a(), t.b()));
                final String key = (t.baseline() ? "B" : "P:" + t.pair()) + "|" + t.lane() + "|" + t.j();
                results.put(key, new double[]{r.scoreA(), r.winsA(), r.winsB(), r.draws()});
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        log("pair values retest: " + tasks.size() + " pair cells + " + baseTasks.size() + " baseline cells x " + nRet
                + " trials in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
        final StringBuilder sb = new StringBuilder("pair\ttype\tscreenValue_pp\tsampleScreenValue_pp\tsampleRetestValue_pp\tdiff_pp\tseDiff_pp\t"
                + "plainScreen_pp\tplainRetest_pp\tretestTrials\tsamplesPerLane\tverdict\n");
        for (final var e : pairLanes.entrySet()) {
            final String p = e.getKey();
            final Var v = defs.get(p);
            final Map<String, double[]> famScreen = new java.util.LinkedHashMap<>(), famRetest = new java.util.LinkedHashMap<>(), famVar = new java.util.LinkedHashMap<>();
            double plainS = 0, plainR = 0; int plainN = 0;
            for (final String id : e.getValue()) {
                final Mx m = lanes.get(id);
                final int i = m.oi.get(p);
                final String fam = key(m.ownW);
                final double[] fs = famScreen.computeIfAbsent(fam, x -> new double[4]);
                final double[] fr = famRetest.computeIfAbsent(fam, x -> new double[4]);
                for (final int j : sampleIndices(m.np, sampleN)) {
                    final double pairScreen = m.s(i, j), baseScreen = m.s(0, j);
                    final double[] pr = results.get("P:" + p + "|" + id + "|" + j);
                    final double[] br = results.get("B|" + id + "|" + j);
                    final double pairRet = pr[0], baseRet = br[0];
                    fs[0] += pairScreen - baseScreen; fs[1]++;
                    fr[0] += pairRet - baseRet; fr[1]++;
                    fs[2] += pvar(pairScreen, m.n(i, j)) + pvar(baseScreen, m.n(0, j));
                    fs[3] += pvar(pairRet, nRet) + pvar(baseRet, nRet);
                    if (j == 0) { plainS += pairScreen - baseScreen; plainR += pairRet - baseRet; plainN++; }
                }
            }
            double sVal = 0, rVal = 0, sVarSum = 0, rVarSum = 0, diffVarSum = 0; int famN = 0;
            for (final String fam : famScreen.keySet()) {
                final double[] fs = famScreen.get(fam), fr = famRetest.get(fam);
                final double sm = fs[0] / fs[1], rm = fr[0] / fr[1];
                sVal += sm; rVal += rm; famN++;
                final double sv = fs[2] / (fs[1] * fs[1]), rv = fs[3] / (fs[1] * fs[1]);
                sVarSum += sv; rVarSum += rv; diffVarSum += sv + rv;
            }
            sVal /= famN; rVal /= famN;
            final double seDiff = Math.sqrt(diffVarSum) / famN;
            final double diff = rVal - sVal;
            final boolean signOk = Math.signum(diff) == 0 || Math.signum(rVal) == Math.signum(sVal);
            final String verdict = signOk && Math.abs(diff) <= Math.max(0.005, 3 * seDiff) ? "stable" : "check";
            sb.append(String.join("\t", p, v.kind().name(), pp(screenValue.get(p) == null ? Double.NaN : screenValue.get(p)),
                    pp(sVal), pp(rVal), pp(diff), pp(seDiff), pp(plainN == 0 ? Double.NaN : plainS / plainN),
                    pp(plainN == 0 ? Double.NaN : plainR / plainN), Integer.toString(nRet), Integer.toString(sampleN), verdict)).append('\n');
        }
        Files.writeString(OUT.resolve("pair-values-retest.tsv"), sb.toString());
    }

    static Var findVar(List<Var> vs, String label) {
        for (final Var v : vs) if (v.label().equals(label)) return v;
        throw new IllegalStateException("missing variant " + label);
    }

    static void retestInteractions() throws IOException {
        final int topK = Integer.parseInt(OptimizedLoadoutProbe.env("EP_RETEST_INTERACTIONS", "60"));
        final int nInt = Integer.parseInt(OptimizedLoadoutProbe.env("EP_RETEST_INT_N", "1024"));
        record Pick(String lane, String pair, String opp, double sEF, double sENone, double sNoneF, double sNoneNone, double did, double se, double z) {}
        final List<Pick> picks = new ArrayList<>();
        final java.util.Set<String> seen = new java.util.HashSet<>();
        final List<String> lines = Files.readAllLines(OUT.resolve("pair-interactions-top.tsv"));
        for (int li = 1; li < lines.size() && picks.size() < topK; li++) {
            final String[] f = lines.get(li).split("\t");
            final String lane = f[0], pair = f[1], opp = f[2];
            final String key = EnchantPairsMatrix.sym(lane) && pair.compareTo(opp) > 0 ? lane + "|" + opp + "|" + pair : lane + "|" + pair + "|" + opp;
            if (!seen.add(key)) continue;
            picks.add(new Pick(lane, pair, opp, Double.parseDouble(f[3]), Double.parseDouble(f[4]), Double.parseDouble(f[5]),
                    Double.parseDouble(f[6]), Double.parseDouble(f[7]), Double.parseDouble(f[8]), Double.parseDouble(f[9])));
        }
        final List<String> out = new CopyOnWriteArrayList<>();
        final long t0 = System.nanoTime();
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> picks.parallelStream().forEach(x -> {
                final WeaponType ow = EnchantPairsMatrix.ownW(x.lane()), owp = EnchantPairsMatrix.oppW(x.lane());
                final Setup a = build(ow, findVar(EnchantPairsMatrix.ownVars(x.lane()), x.pair()));
                final Setup b = build(owp, findVar(EnchantPairsMatrix.oppVars(x.lane()), x.opp()));
                final Setup na = build(ow, NONE), nb = build(owp, NONE);
                final long seed = SEED + 777L;
                final double sEF = MU.run(a, b, nInt, SetupSearch.matchupSeed(seed, a, b)).scoreA();
                final double sEN = MU.run(a, nb, nInt, SetupSearch.matchupSeed(seed, a, nb)).scoreA();
                final double sNF = MU.run(na, b, nInt, SetupSearch.matchupSeed(seed, na, b)).scoreA();
                final double sNN = MU.run(na, nb, nInt, SetupSearch.matchupSeed(seed, na, nb)).scoreA();
                final double did2 = (sEF - sNF) - (sEN - sNN);
                final boolean stable = Math.signum(did2) == Math.signum(x.did()) && Math.abs(did2) >= 0.5 * Math.abs(x.did());
                out.add(String.join("\t", x.lane(), x.pair(), x.opp(), f4(x.sEF()), f4(sEF), Integer.toString(nInt),
                        f4(x.did()), f4(did2), String.format(Locale.ROOT, "%.2f", x.z()), stable ? "stable" : "regressed"));
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        out.sort(Comparator.naturalOrder());
        Files.writeString(OUT.resolve("pair-interactions-retest.tsv"),
                "lane\tpair\topponentPair\tscorePairOppScreen\tscorePairOppRetest\tretestTrials\tdidScreen\tdidRetest\tzScreen\tverdict\n"
                        + String.join("\n", out) + "\n");
        log("interaction retest: " + out.size() + " x 4 cells x " + nInt + " trials in "
                + (System.nanoTime() - t0) / 1_000_000_000L + "s; stable=" + out.stream().filter(s -> s.endsWith("stable")).count());
    }

    static void retest() throws IOException {
        final Map<String, Mx> lanes = EnchantPairsMatrix.loadAll();
        final Map<String, Var> defs = new HashMap<>();
        for (final Var v : ALL_PAIRS.values()) defs.put(v.label(), v);
        final Map<String, Double> screenValue = new HashMap<>();
        for (int i = 0; i < 1; i++) {}
        int k = 0;
        for (final String line : Files.readAllLines(OUT.resolve("pair-values.tsv"))) {
            if (k++ == 0) continue;
            final String[] f = line.split("\t");
            screenValue.put(f[1], Double.parseDouble(f[9]) / 100.0);
        }
        retestPairs(lanes, defs, screenValue);
        retestInteractions();
    }
}
