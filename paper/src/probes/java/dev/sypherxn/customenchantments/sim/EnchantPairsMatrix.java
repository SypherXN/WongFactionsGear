package dev.sypherxn.customenchantments.sim;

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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static dev.sypherxn.customenchantments.sim.EnchantPairsData.*;

/** Pair-vs-pair lane cell computation, scratch streaming, gzipped matrix output and loading. */
final class EnchantPairsMatrix {
    private EnchantPairsMatrix() {}

    record Cell(int n, int w, int l, int d) {
        double score() { return (w + 0.5 * d) / n; }
        Cell flip() { return new Cell(n, l, w, d); }
        double var() {
            final double p = Math.min(0.98, Math.max(0.02, score()));
            return p * (1 - p) / n;
        }
        String tsv() { return n + "\t" + w + "\t" + l + "\t" + d; }
    }

    static final List<String> COMPUTED_IDS = List.of("ss", "sa", "aa", "bb");
    static final List<String> ALL_IDS = List.of("ss", "sa", "as", "aa", "bb");

    static WeaponType ownW(String id) {
        return switch (id) {
            case "ss", "sa" -> SWORD;
            case "as", "aa" -> AXE;
            case "bb" -> BOW;
            default -> throw new IllegalArgumentException(id);
        };
    }

    static WeaponType oppW(String id) {
        return switch (id) {
            case "ss" -> SWORD;
            case "sa" -> AXE;
            case "as" -> SWORD;
            case "aa" -> AXE;
            case "bb" -> BOW;
            default -> throw new IllegalArgumentException(id);
        };
    }

    static boolean sym(String id) { return id.equals("ss") || id.equals("aa") || id.equals("bb"); }

    static List<Var> ownVars(String id) { return variants(ownW(id)); }

    static List<Var> oppVars(String id) { return variants(oppW(id)); }

    static int index(String id, int i, int j) {
        final int np = oppVars(id).size();
        if (sym(id)) {
            final int a = Math.min(i, j), b = Math.max(i, j);
            return a * np - a * (a - 1) / 2 + (b - a);
        }
        return i * np + j;
    }

    static long taskCount(String id) {
        final int no = ownVars(id).size(), np = oppVars(id).size();
        return sym(id) ? (long) no * (no + 1) / 2 : (long) no * np;
    }

    static int trialsFor(String id, int i, int j) {
        if (i == 0 && j == 0) return N_BASE_MIRROR;
        if (i == 0 || j == 0) return N_BASE_ROWCOL;
        return N_CELL;
    }

    static Path scratchFile(String id) { return SCRATCH.resolve("pair-" + id + ".tsv"); }

    static Path matrixFile(String id) { return OUT.resolve("matrix/" + id + ".tsv.gz"); }

    static int[] mappingI, mappingJ;

    static final class Scratch {
        final String id;
        final int no, np, T;
        final int[] n, w, l, d;
        final boolean sym;
        Scratch(String id) {
            this.id = id;
            this.no = ownVars(id).size();
            this.np = oppVars(id).size();
            this.sym = sym(id);
            this.T = (int) taskCount(id);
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

    static Scratch loadScratch(String id) throws IOException {
        final Scratch s = new Scratch(id);
        final Path f = scratchFile(id);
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

    static void fillMapping(Scratch s) {
        mappingI = new int[s.T];
        mappingJ = new int[s.T];
        if (s.sym) {
            int k = 0;
            for (int i = 0; i < s.no; i++) for (int j = i; j < s.np; j++) { mappingI[k] = i; mappingJ[k] = j; k++; }
        } else {
            int k = 0;
            for (int i = 0; i < s.no; i++) for (int j = 0; j < s.np; j++) { mappingI[k] = i; mappingJ[k] = j; k++; }
        }
    }

    static void computeLane(String id) throws IOException {
        final Scratch s = loadScratch(id);
        final int already = s.done();
        if (already == s.T) { log("compute " + id + " complete (" + s.T + " cells)"); return; }
        fillMapping(s);
        final List<Var> own = ownVars(id), opp = oppVars(id);
        log("compute " + id + " cells=" + s.T + " cached=" + already + " todo=" + (s.T - already));
        final AtomicInteger finished = new AtomicInteger();
        final long t0 = System.nanoTime();
        final int[] mi = mappingI, mj = mappingJ;
        try (PrintWriter pw = new PrintWriter(new BufferedWriter(new OutputStreamWriter(
                Files.newOutputStream(scratchFile(id), StandardOpenOption.CREATE, StandardOpenOption.APPEND), StandardCharsets.UTF_8), 1 << 16))) {
            final ForkJoinPool pool = new ForkJoinPool(THREADS);
            try {
                pool.submit(() -> java.util.stream.IntStream.range(0, s.T).filter(k -> s.n[k] == 0).parallel().forEach(k -> {
                    final int i = mi[k], j = mj[k];
                    final Setup a = build(ownW(id), own.get(i)), b = build(oppW(id), opp.get(j));
                    final int trials = trialsFor(id, i, j);
                    final WinRate r = MU.run(a, b, trials, SetupSearch.matchupSeed(SEED, a, b));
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
                        log("compute " + id + " " + done + "/" + (s.T - already) + " " + el + "s " + (done * (long) N_CELL / el) + " duels/s(screen)");
                    }
                })).get();
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                pool.shutdown();
            }
        }
        log("compute " + id + " done in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
    }

    static String score5(double v) { return String.valueOf(Math.round(v * 100000.0) / 100000.0); }

    static void writeMatrix(String id) throws IOException {
        final List<Var> own = ownVars(id), opp = oppVars(id);
        final int no = own.size(), np = opp.size();
        final Scratch s = id.equals("as") ? null : loadScratch(id);
        final Scratch sa = id.equals("as") ? loadScratch("sa") : null;
        final long t0 = System.nanoTime();
        try (PrintWriter pw = new PrintWriter(new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(
                new BufferedOutputStream(Files.newOutputStream(matrixFile(id)), 1 << 16), 1 << 16), StandardCharsets.UTF_8), 1 << 16))) {
            pw.println("lane\tcandidate\topponent\tn\tW\tL\tD\tscore\tdrawFraction\tsource");
            for (int i = 0; i < no; i++) {
                for (int j = 0; j < np; j++) {
                    final Cell cell;
                    final String source;
                    if (id.equals("as")) {
                        final int k = index("sa", j, i);
                        cell = new Cell(sa.n[k], sa.l[k], sa.w[k], sa.d[k]);
                        source = "transpose-derived";
                    } else if (sym(id) && j < i) {
                        final int k = index(id, j, i);
                        cell = new Cell(s.n[k], s.l[k], s.w[k], s.d[k]);
                        source = "mirror-derived";
                    } else {
                        final int k = index(id, i, j);
                        cell = new Cell(s.n[k], s.w[k], s.l[k], s.d[k]);
                        source = "computed";
                    }
                    pw.println(id + "\t" + own.get(i).label() + "\t" + opp.get(j).label() + "\t" + cell.tsv() + "\t"
                            + score5(cell.score()) + "\t" + score5(cell.d() / (double) cell.n()) + "\t" + source);
                }
            }
        }
        log("write matrix/" + id + ".tsv.gz in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
    }

    static void writeAllMatrices() throws IOException {
        final StringBuilder idx = new StringBuilder("lane\townWeapon\toppWeapon\townVariants\toppVariants\tcells\tcomputedCells\ttotalTrials\ttrialsPerCell\tbaselineRowColTrials\tmirrorTrials\trefTrials\tmasterSeed\n");
        for (final String id : ALL_IDS) {
            writeMatrix(id);
            final int no = ownVars(id).size(), np = oppVars(id).size();
            final long cells = (long) no * np;
            if (id.equals("as")) {
                idx.append(id).append('\t').append(ownW(id)).append('\t').append(oppW(id)).append('\t').append(no).append('\t').append(np)
                        .append('\t').append(cells).append("\t0 (transpose of sa)\t0\t").append(N_CELL).append('\t').append(N_BASE_ROWCOL)
                        .append('\t').append(N_BASE_MIRROR).append('\t').append(N_REF).append('\t').append(SEED).append('\n');
                continue;
            }
            final Scratch s = loadScratch(id);
            long trials = 0;
            int computed = 0;
            for (int k = 0; k < s.T; k++) if (s.n[k] > 0) { trials += s.n[k]; computed++; }
            idx.append(id).append('\t').append(ownW(id)).append('\t').append(oppW(id)).append('\t').append(no).append('\t').append(np)
                    .append('\t').append(cells).append('\t').append(computed).append('\t').append(trials).append('\t').append(N_CELL)
                    .append('\t').append(N_BASE_ROWCOL).append('\t').append(N_BASE_MIRROR).append('\t').append(N_REF)
                    .append('\t').append(SEED).append('\n');
        }
        Files.writeString(OUT.resolve("matrix-index.tsv"), idx.toString());
    }

    // ------------------------------------------------------------------ loaded matrix
    static final class Mx {
        final String id;
        final WeaponType ownW, oppW;
        final List<Var> own, opp;
        final boolean sym;
        final Map<String, Integer> oi = new HashMap<>(), pj = new HashMap<>();
        final int no, np;
        final double[] sc;
        final int[] n;
        Mx(String id, List<Var> own, List<Var> opp) {
            this.id = id;
            this.ownW = EnchantPairsMatrix.ownW(id);
            this.oppW = oppW(id);
            this.own = own;
            this.opp = opp;
            this.sym = sym(id);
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

    static Mx loadMatrix(String id) throws IOException {
        final Mx m = new Mx(id, ownVars(id), oppVars(id));
        final long t0 = System.nanoTime();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new GZIPInputStream(
                new BufferedInputStream(Files.newInputStream(matrixFile(id)), 1 << 16), 1 << 16), StandardCharsets.UTF_8), 1 << 16)) {
            String line = br.readLine();
            if (line == null) throw new IOException("empty matrix " + id);
            while ((line = br.readLine()) != null) {
                final String[] f = line.split("\t");
                final Integer i = m.oi.get(f[1]), j = m.pj.get(f[2]);
                if (i == null || j == null) throw new IllegalStateException("unknown label in " + id + ": " + f[1] + " / " + f[2]);
                final int idx = i * m.np + j;
                m.n[idx] = Integer.parseInt(f[3]);
                m.sc[idx] = Double.parseDouble(f[7]);
            }
        }
        for (int x = 0; x < m.n.length; x++) if (m.n[x] <= 0) throw new IllegalStateException("matrix " + id + " has missing/zero cell at index " + x);
        log("loaded matrix/" + id + " " + m.no + "x" + m.np + " in " + (System.nanoTime() - t0) / 1_000_000_000L + "s");
        return m;
    }

    static Map<String, Mx> loadAll() throws IOException {
        final Map<String, Mx> out = new java.util.LinkedHashMap<>();
        for (final String id : ALL_IDS) out.put(id, loadMatrix(id));
        return out;
    }
}
