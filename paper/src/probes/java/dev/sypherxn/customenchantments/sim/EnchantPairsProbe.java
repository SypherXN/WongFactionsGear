package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantPairsData.Var;
import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.sypherxn.customenchantments.sim.EnchantPairsData.*;

/**
 * One-off research harness for reports/enchant-pairs-netherite-720s. Gated: it only runs when EP_STAGE is set.
 * Reads the simulator through its public API and changes no production code.
 * Stages (comma separated): plan, smoke, compute, refs, write, analyze, counters, retest, verify.
 */
class EnchantPairsProbe {

    @Test
    void run() throws Exception {
        final String stages = System.getenv("EP_STAGE");
        Assumptions.assumeTrue(stages != null && !stages.isBlank(), "set EP_STAGE to run the probe");
        init();
        try {
            for (final String st : stages.split(",")) {
                log("=== stage " + st.trim() + " threads=" + THREADS + " mode=" + OptimizedLoadoutProbe.env("EP_MODE", "")
                        + " N=" + N_CELL + " NBASE=" + N_BASE_ROWCOL + " NMIRROR=" + N_BASE_MIRROR + " NREF=" + N_REF);
                switch (st.trim()) {
                    case "plan" -> writePlan();
                    case "smoke" -> smoke();
                    case "compute" -> {
                        for (final String id : EnchantPairsMatrix.COMPUTED_IDS) EnchantPairsMatrix.computeLane(id);
                        EnchantPairsMatrix.writeAllMatrices();
                    }
                    case "write" -> EnchantPairsMatrix.writeAllMatrices();
                    case "refs" -> EnchantPairsRefs.computeAll();
                    case "analyze" -> EnchantPairsValues.analyze();
                    case "counters" -> EnchantPairsCounters.analyze();
                    case "retest" -> EnchantPairsCounters.retest();
                    case "verify" -> EnchantPairsVerify.verify();
                    default -> throw new IllegalArgumentException("unknown EP_STAGE " + st);
                }
            }
        } catch (Throwable t) {
            final java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            log("FAILED: " + sw);
            throw t;
        } finally {
            if (LOG != null) LOG.close();
        }
    }

    static void smoke() throws IOException {
        final List<Var> sv = variants(SWORD);
        final int cells = Integer.parseInt(OptimizedLoadoutProbe.env("EP_SMOKE_CELLS", "120"));
        final int trials = N_CELL;
        final List<int[]> pairs = new ArrayList<>();
        final java.util.SplittableRandom rnd = new java.util.SplittableRandom(424242L);
        for (int k = 0; k < cells; k++) {
            final int i = 1 + rnd.nextInt(sv.size() - 1), j = 1 + rnd.nextInt(sv.size() - 1);
            pairs.add(new int[]{i, j});
        }
        final AtomicInteger done = new AtomicInteger();
        final long t0 = System.nanoTime();
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> pairs.parallelStream().forEach(p -> {
                final Setup a = build(SWORD, sv.get(p[0])), b = build(SWORD, sv.get(p[1]));
                MU.run(a, b, trials, SetupSearch.matchupSeed(SEED, a, b));
                done.incrementAndGet();
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        final double el = (System.nanoTime() - t0) / 1e9;
        final long duels = (long) cells * trials;
        final double rate = duels / el;
        final long matrixCells = EnchantPairsMatrix.taskCount("ss") + EnchantPairsMatrix.taskCount("sa")
                + EnchantPairsMatrix.taskCount("aa") + EnchantPairsMatrix.taskCount("bb");
        final long refCells = EnchantPairsRefs.LANES.stream().mapToLong(l ->
                (long) referenceSingles(l.own()).size() * variants(l.opp()).size()).sum();
        final long matrixDuels = matrixCells * trials + (long) 2500 * (N_BASE_ROWCOL - N_CELL);
        final long refDuels = refCells * N_REF;
        final String msg = String.format(java.util.Locale.ROOT,
                "smoke: %d cells x %d trials = %d duels in %.2fs = %.0f duels/s; matrixCells=%d (~%d duels, %.1f min) refCells=%d (~%d duels, %.1f min) totalProjected=%.1f min",
                cells, trials, duels, el, rate, matrixCells, matrixDuels, matrixDuels / rate / 60.0,
                refCells, refDuels, refDuels / rate / 60.0, (matrixDuels + refDuels) / rate / 60.0);
        log(msg);
        Files.writeString(SCRATCH.resolve("smoke.txt"), msg + "\n");
        final WinRate mir = new Matchup(T, POL, new CombatResolver(), THREADS)
                .run(base(SWORD), base(SWORD), 20000, 99);
        log("plain sword mirror n=20000 scoreA=" + mir.scoreA() + " " + mir);
        final WinRate cross = new Matchup(T, POL, new CombatResolver(), THREADS)
                .run(base(SWORD), base(AXE), 20000, 99);
        log("plain sword vs plain axe n=20000 scoreA=" + cross.scoreA() + " " + cross);
        final List<Var> axeVars = variants(AXE);
        Var bleedDevour = null;
        for (final Var v : axeVars) if (v.label().equals("axe:Bleed+Devour@weapon")) bleedDevour = v;
        log("axe Bleed+Devour pair: " + (bleedDevour == null ? "NOT FOUND" : bleedDevour.label() + " setupValid=" + legal(build(AXE, bleedDevour))));
        final Var first = sv.get(1), second = sv.get(2);
        final Setup a = build(SWORD, first), b = build(SWORD, second);
        final long seed = SetupSearch.matchupSeed(SEED, a, b);
        final WinRate aa = MU.run(a, b, 1024, seed);
        final WinRate bb = MU.run(b, a, 1024, seed);
        log("swap-orientation same-seed check: " + aa + " vs " + bb + " flipEqual="
                + (aa.winsA() == bb.winsB() && aa.winsB() == bb.winsA() && aa.draws() == bb.draws()));
    }
}
