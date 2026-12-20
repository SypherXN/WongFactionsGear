package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantPairsData.Single;
import dev.sypherxn.customenchantments.sim.EnchantPairsData.Var;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static dev.sypherxn.customenchantments.sim.EnchantPairsData.*;

/** Single-enchant reference rows placed on the same item/slot as pair enchants, scored against each lane's pair field. */
final class EnchantPairsRefs {
    private EnchantPairsRefs() {}

    record RefLane(String id, String baseLane, WeaponType own, WeaponType opp) {}

    static final List<RefLane> LANES = List.of(
            new RefLane("ref-ss", "ss", SWORD, SWORD),
            new RefLane("ref-sa", "sa", SWORD, AXE),
            new RefLane("ref-as", "as", AXE, SWORD),
            new RefLane("ref-aa", "aa", AXE, AXE),
            new RefLane("ref-bb", "bb", BOW, BOW));

    static RefLane lane(String id) {
        for (final RefLane l : LANES) if (l.id.equals(id) || l.baseLane.equals(id)) return l;
        throw new IllegalArgumentException(id);
    }

    static Path scratchFile(String id) { return SCRATCH.resolve(id + ".tsv"); }

    static Path matrixFile(String id) { return OUT.resolve("matrix/" + id + ".tsv.gz"); }

    static final class Scratch {
        final RefLane lane;
        final int no, np, T;
        final int[] n, w, l, d;
        Scratch(RefLane lane) {
            this.lane = lane;
            this.no = referenceSingles(lane.own).size();
            this.np = variants(lane.opp).size();
            this.T = no * np;
            n = new int[T];
            w = new int[T];
            l = new int[T];
            d = new int[T];
        }
        int done() {
            int c = 0;
            for (final int x : n) if (x > 0) c++;
            return c;
        }
    }

    static Scratch loadScratch(RefLane l) throws IOException {
        final Scratch s = new Scratch(l);
        final Path f = scratchFile(l.id);
        if (Files.exists(f)) {
            for (final String line : Files.readAllLines(f)) {
                if (line.isBlank()) continue;
                final String[] p = line.split("\t");
                if (p.length != 5) continue;
                final int k;
                try { k = Integer.parseInt(p[0]); } catch (NumberFormatException e) { continue; }
                if (k < 0 || k >= s.T) continue;
                try {
                    s.n[k] = Integer.parseInt(p[1]);
                    s.w[k] = Integer.parseInt(p[2]);
                    s.l[k] = Integer.parseInt(p[3]);
                    s.d[k] = Integer.parseInt(p[4]);
                } catch (NumberFormatException e) { /* partial trailing line */ }
            }
        }
        return s;
    }

    static void computeLane(RefLane l) throws IOException {
        final Scratch s = loadScratch(l);
        final int already = s.done();
        if (already == s.T) { log("refs " + l.id + " complete (" + s.T + " cells)"); return; }
        final List<Single> own = referenceSingles(l.own);
        final List<Var> opp = variants(l.opp);
        log("refs " + l.id + " singles=" + own.size() + " opp=" + opp.size() + " cells=" + s.T + " cached=" + already + " todo=" + (s.T - already));
        final AtomicInteger finished = new AtomicInteger();
        final long t0 = System.nanoTime();
        try (PrintWriter pw = new PrintWriter(new BufferedWriter(new OutputStreamWriter(
                Files.newOutputStream(scratchFile(l.id), StandardOpenOption.CREATE, StandardOpenOption.APPEND), StandardCharsets.UTF_8), 1 << 16))) {
            final ForkJoinPool pool = new ForkJoinPool(THREADS);
            try {
                pool.submit(() -> java.util.stream.IntStream.range(0, s.T).filter(k -> s.n[k] == 0).parallel().forEach(k -> {
                    final int i = k / s.np, j = k % s.np;
                    final Setup a = buildSingle(l.own, own.get(i)), b = build(l.opp, opp.get(j));
                    final int trials = N_REF;
                    final WinRate r = MU.run(a, b, trials, SetupSearch.matchupSeed(SEED + 101L, a, b));
                    s.n[k] = trials;
                    s.w[k] = r.winsA();
                    s.l[k] = r.winsB();
                    s.d[k] = r.draws();
                    synchronized (pw) {
                        pw.println(k + "\t" + trials + "\t" + r.winsA() + "\t" + r.winsB() + "\t" + r.draws());
                        pw.flush();
                    }
                    final int done = finished.incrementAndGet();
                    if (done % 5000 == 0) {
                        final long el = (System.nanoTime() - t0) / 1_000_000_000L + 1;
                        log("refs " + l.id + " " + done + "/" + (s.T - already) + " " + el + "s " + (done * (long) N_REF / el) + " duels/s");
                    }
                })).get();
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                pool.shutdown();
            }
        }
        log("refs " + l.id + " done in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
    }

    static void writeRefMatrix(RefLane l) throws IOException {
        final Scratch s = loadScratch(l);
        if (s.done() != s.T) throw new IllegalStateException("ref incomplete " + l.id + " " + s.done() + "/" + s.T);
        final List<Single> own = referenceSingles(l.own);
        final List<Var> opp = variants(l.opp);
        final long t0 = System.nanoTime();
        try (PrintWriter pw = new PrintWriter(new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
                new BufferedOutputStream(Files.newOutputStream(matrixFile(l.id)), 1 << 16), 1 << 16), StandardCharsets.UTF_8), 1 << 16))) {
            pw.println("lane\tsingle\topponent\tn\tW\tL\tD\tscore\tsource");
            for (int i = 0; i < s.no; i++) {
                for (int j = 0; j < s.np; j++) {
                    final int k = i * s.np + j;
                    final double score = (s.w[k] + 0.5 * s.d[k]) / s.n[k];
                    pw.println(l.id + "\t" + own.get(i).label() + "\t" + opp.get(j).label() + "\t" + s.n[k] + "\t"
                            + s.w[k] + "\t" + s.l[k] + "\t" + s.d[k] + "\t" + EnchantPairsMatrix.score5(score) + "\tcomputed");
                }
            }
        }
        log("write matrix/" + l.id + ".tsv.gz in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
    }

    static void computeAll() throws IOException {
        for (final RefLane l : LANES) computeLane(l);
        for (final RefLane l : LANES) writeRefMatrix(l);
        final StringBuilder sb = new StringBuilder("lane\tbaseLane\townWeapon\toppWeapon\townSingles\toppVariants\tcells\ttrialsPerCell\tmasterSeed\n");
        for (final RefLane l : LANES) {
            final int no = referenceSingles(l.own).size(), np = variants(l.opp).size();
            sb.append(l.id).append('\t').append(l.baseLane).append('\t').append(l.own).append('\t').append(l.opp).append('\t')
                    .append(no).append('\t').append(np).append('\t').append((long) no * np).append('\t').append(N_REF).append('\t')
                    .append(SEED + 101L).append('\n');
        }
        Files.writeString(OUT.resolve("ref-index.tsv"), sb.toString());
    }

    static final class RefMx {
        final String id, baseLane;
        final WeaponType ownW, oppW;
        final List<Single> own;
        final List<Var> opp;
        final Map<String, Integer> oi = new HashMap<>(), pj = new HashMap<>();
        final int no, np;
        final double[] sc;
        final int[] n;
        RefMx(RefLane l, List<Single> own, List<Var> opp) {
            this.id = l.id;
            this.baseLane = l.baseLane;
            this.ownW = l.own;
            this.oppW = l.opp;
            this.own = own;
            this.opp = opp;
            this.no = own.size();
            this.np = opp.size();
            sc = new double[no * np];
            n = new int[no * np];
            for (int i = 0; i < no; i++) oi.put(own.get(i).label(), i);
            for (int j = 0; j < np; j++) pj.put(opp.get(j).label(), j);
        }
        double s(int i, int j) { return sc[i * np + j]; }
        int n(int i, int j) { return n[i * np + j]; }
        double var(int i, int j) {
            final double p = Math.min(0.98, Math.max(0.02, s(i, j)));
            return p * (1 - p) / n(i, j);
        }
    }

    static RefMx loadMatrix(RefLane l) throws IOException {
        final RefMx m = new RefMx(l, referenceSingles(l.own), variants(l.opp));
        final long t0 = System.nanoTime();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new GZIPInputStream(
                new BufferedInputStream(Files.newInputStream(matrixFile(l.id)), 1 << 16), 1 << 16), StandardCharsets.UTF_8), 1 << 16)) {
            final String header = br.readLine();
            if (header == null) throw new IOException("empty ref matrix " + l.id);
            String line;
            while ((line = br.readLine()) != null) {
                final String[] f = line.split("\t");
                final Integer i = m.oi.get(f[1]), j = m.pj.get(f[2]);
                if (i == null || j == null) throw new IllegalStateException("unknown label in " + l.id + ": " + f[1] + " / " + f[2]);
                final int idx = i * m.np + j;
                m.n[idx] = Integer.parseInt(f[3]);
                m.sc[idx] = Double.parseDouble(f[7]);
            }
        }
        log("loaded matrix/" + l.id + ".tsv.gz " + m.no + "x" + m.np + " in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
        return m;
    }

    static Map<String, RefMx> loadAll() throws IOException {
        final Map<String, RefMx> out = new LinkedHashMap<>();
        for (final RefLane l : LANES) out.put(l.id, loadMatrix(l));
        return out;
    }

    static List<String> list() {
        final List<String> out = new ArrayList<>();
        for (final RefLane l : LANES) out.add(l.id);
        return out;
    }
}
