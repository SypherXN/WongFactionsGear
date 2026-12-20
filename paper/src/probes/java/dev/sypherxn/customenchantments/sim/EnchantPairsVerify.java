package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantPairsData.Kind;
import dev.sypherxn.customenchantments.sim.EnchantPairsData.Var;
import dev.sypherxn.customenchantments.sim.EnchantPairsMatrix.Cell;
import dev.sypherxn.customenchantments.sim.EnchantPairsMatrix.Mx;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ForkJoinPool;

import static dev.sypherxn.customenchantments.sim.EnchantPairsData.*;

/** Static audits, matrix symmetry/transpose checks, replay sampling, coverage and armor-slot sensitivity. */
final class EnchantPairsVerify {
    private EnchantPairsVerify() {}

    static String pp(double v) { return String.format(Locale.ROOT, "%.2f", v * 100); }

    static void verify() throws IOException {
        final StringBuilder rep = new StringBuilder();
        final Map<String, Mx> lanes = EnchantPairsMatrix.loadAll();

        // ---------- enumeration and legality audit
        int illegal = 0, duplicates = 0, badShape = 0, badNames = 0;
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            final Set<String> seen = new HashSet<>();
            final List<Var> vs = variants(t);
            if (!vs.get(0).none()) badShape++;
            for (final Var v : vs) {
                if (!seen.add(v.label())) duplicates++;
                if (v.none()) continue;
                if (v.e1().equals(v.e2())) badShape++;
                if (!SetupSpace.roster().contains(v.e1()) || !SetupSpace.roster().contains(v.e2())) badNames++;
                if (EnchantAudit.INERT.containsKey(v.e1()) || EnchantAudit.INERT.containsKey(v.e2())) badNames++;
                if (EnchantAudit.EXCLUDED.containsKey(v.e1()) || EnchantAudit.EXCLUDED.containsKey(v.e2())) badNames++;
                if (v.e1().equals("Hell Forged") || v.e2().equals("Hell Forged")) {
                    if (v.kind() == Kind.WEAPON_PAIR) badShape++;
                }
                if (!legal(build(t, v))) illegal++;
                if (v.max1() != T.enchant(v.e1()).maxLevel() || v.max2() != T.enchant(v.e2()).maxLevel()) badShape++;
            }
            final int w = WEAPON_ENCHANTS.get(t).size();
            final long wp = variants(t).stream().filter(v -> v.kind() == Kind.WEAPON_PAIR).count();
            final long ap = variants(t).stream().filter(v -> v.kind() == Kind.ARMOR_PAIR).count();
            if (wp != (long) w * (w - 1) / 2) badShape++;
            if (ap != ARMOR_PAIRS.size()) badShape++;
        }
        // recompute armor pairs from scratch
        final List<String> armorNames = new ArrayList<>(ARMOR_SLOTS.keySet());
        int expectedArmorPairs = 0;
        final Map<String, Integer> slotDist = new LinkedHashMap<>();
        for (final ArmorSlot s : ArmorSlot.values()) slotDist.put(s.name(), 0);
        for (int a = 0; a < armorNames.size(); a++) for (int b = a + 1; b < armorNames.size(); b++) {
            boolean shared = false;
            for (final ArmorSlot s : ArmorSlot.values()) if (ARMOR_SLOTS.get(armorNames.get(a)).contains(s) && ARMOR_SLOTS.get(armorNames.get(b)).contains(s)) shared = true;
            if (shared) expectedArmorPairs++;
        }
        for (final Var v : ARMOR_PAIRS) slotDist.merge(v.slot().name(), 1, Integer::sum);
        if (expectedArmorPairs != ARMOR_PAIRS.size()) badShape++;
        final StringBuilder counts = new StringBuilder("metric\tvalue\n");
        counts.append("testableRoster\t").append(testableNames().size()).append('\n');
        counts.append("armorEnchants\t").append(ARMOR_SLOTS.size()).append('\n');
        counts.append("armorPairs\t").append(ARMOR_PAIRS.size()).append('\n');
        counts.append("armorPairsExpected\t").append(expectedArmorPairs).append('\n');
        for (final var e : slotDist.entrySet()) counts.append("armorPairsSlot_").append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        for (final WeaponType t : List.of(SWORD, AXE, BOW)) {
            counts.append("weapon_").append(key(t)).append("_weaponEnchants\t").append(WEAPON_ENCHANTS.get(t).size()).append('\n');
            counts.append("weapon_").append(key(t)).append("_weaponPairs\t")
                    .append(variants(t).stream().filter(v -> v.kind() == Kind.WEAPON_PAIR).count()).append('\n');
            counts.append("weapon_").append(key(t)).append("_variants\t").append(variants(t).size()).append('\n');
            counts.append("weapon_").append(key(t)).append("_singleRefs\t").append(referenceSingles(t).size()).append('\n');
        }
        counts.append("illegalPairs\t").append(illegal).append('\n');
        counts.append("duplicateLabels\t").append(duplicates).append('\n');
        counts.append("badShape\t").append(badShape).append('\n');
        counts.append("badOrUnmodeledNames\t").append(badNames).append('\n');
        Files.writeString(OUT.resolve("pair-counts-audit.tsv"), counts.toString());
        rep.append("enumeration audit: illegal=").append(illegal).append(" duplicates=").append(duplicates)
                .append(" badShape=").append(badShape).append(" badNames=").append(badNames).append('\n');

        // coverage audit
        final StringBuilder cov = new StringBuilder("enchant\titemType\tmaxLevel\tstatus\tweaponPairOccurrences\tarmorPairOccurrences\treason_or_note\n");
        for (final String n : new TreeSet<>(T.enchantNames())) {
            final var en = T.enchant(n);
            int wpc = 0, apc = 0;
            for (final Var v : ALL_PAIRS.values()) {
                if (n.equals(v.e1()) || n.equals(v.e2())) {
                    if (v.kind() == Kind.WEAPON_PAIR) wpc++; else apc++;
                }
            }
            final String status, note;
            if (EnchantAudit.EXCLUDED.containsKey(n)) { status = "out-of-model"; note = EnchantAudit.EXCLUDED.get(n); }
            else if (EnchantAudit.INERT.containsKey(n)) { status = "inert-in-duel"; note = EnchantAudit.INERT.get(n); }
            else if (SetupSpace.roster().contains(n)) {
                status = (wpc + apc) > 0 ? "tested-in-pairs" : "modeled-but-no-legal-pair";
                String nn = EnchantAudit.NOTES.getOrDefault(n, "");
                if (n.equals("Voodoo")) nn = (nn + " LOW CONFIDENCE: Weakness -4 damage per level is assumed.").trim();
                if (n.equals("Hell Forged")) nn = (nn + " Armor-only; weapon use not modeled.").trim();
                note = nn;
            } else { status = "unaccounted"; note = ""; }
            cov.append(String.join("\t", n, en.itemType(), Integer.toString(en.maxLevel()), status,
                    Integer.toString(wpc), Integer.toString(apc), note.trim())).append('\n');
        }
        Files.writeString(OUT.resolve("coverage-audit.tsv"), cov.toString());

        // ---------- matrix structural, symmetry, transpose and baseline-trial checks
        final Map<String, int[]> idx = new HashMap<>();
        for (int k = 0; k < 1; k++) {}
        int ln = 0;
        for (final String line : Files.readAllLines(OUT.resolve("matrix-index.tsv"))) {
            if (ln++ == 0) continue;
            final String[] f = line.split("\t");
            idx.put(f[0], new int[]{Integer.parseInt(f[8]), Integer.parseInt(f[9]), Integer.parseInt(f[10])});
        }
        for (final String id : EnchantPairsMatrix.ALL_IDS) {
            final Mx m = lanes.get(id);
            final int[] tv = idx.get(id);
            final int nCell = tv[0], nBase = tv[1], nMir = tv[2];
            long badN = 0, badSym = 0, badTr = 0;
            for (int i = 0; i < m.no; i++) for (int j = 0; j < m.np; j++) {
                final int exp = (i == 0 && j == 0) ? nMir : (i == 0 || j == 0) ? nBase : nCell;
                if (m.n(i, j) != exp) badN++;
                if (EnchantPairsMatrix.sym(id) && i != j) {
                    if (m.n(i, j) != m.n(j, i) || Math.abs(m.s(i, j) + m.s(j, i) - 1.0) > 2e-5) badSym++;
                }
            }
            if (id.equals("as")) {
                final Mx sa = lanes.get("sa");
                for (int i = 0; i < m.no; i++) for (int j = 0; j < m.np; j++) {
                    if (m.n(i, j) != sa.n(j, i) || Math.abs(m.s(i, j) + sa.s(j, i) - 1.0) > 2e-5) badTr++;
                }
            }
            rep.append("matrix ").append(id).append(": ").append(m.no).append('x').append(m.np)
                    .append(" cells=").append((long) m.no * m.np).append(" trialPatternMismatch=").append(badN)
                    .append(" mirrorSymmetryMismatch=").append(badSym).append(" transposeMismatch=").append(badTr).append('\n');
        }

        // ---------- replay sample: computed cells rerun with same seed and exact counts
        int checked = 0, replayBad = 0, scoreBad = 0;
        final java.util.SplittableRandom rnd = new java.util.SplittableRandom(20261219L);
        final int perLane = Integer.parseInt(OptimizedLoadoutProbe.env("EP_VERIFY_SAMPLE", "80"));
        for (final String id : EnchantPairsMatrix.COMPUTED_IDS) {
            final var s = EnchantPairsMatrix.loadScratch(id);
            final Mx m = lanes.get(id);
            final List<Var> own = m.own, opp = m.opp;
            for (int t = 0; t < perLane; t++) {
                final int k = rnd.nextInt(s.T);
                final int i, j;
                if (s.sym) {
                    int kk = k;
                    int ii = 0;
                    while (kk >= s.np - ii) { kk -= s.np - ii; ii++; }
                    i = ii; j = ii + kk;
                } else { i = k / s.np; j = k % s.np; }
                final Setup a = build(m.ownW, own.get(i)), b = build(m.oppW, opp.get(j));
                final int n = s.n[k];
                final WinRate r = MU.run(a, b, n, SetupSearch.matchupSeed(SEED, a, b));
                if (r.winsA() != s.w[k] || r.winsB() != s.l[k] || r.draws() != s.d[k]) replayBad++;
                final Cell c = new Cell(s.n[k], s.w[k], s.l[k], s.d[k]);
                if (m.n(i, j) != n || Math.abs(m.s(i, j) - c.score()) > 1e-5) scoreBad++;
                checked++;
            }
        }
        rep.append("replay sample: ").append(checked).append(" computed cells rerun with stored trials and same seed; exactCountMismatch=")
                .append(replayBad).append(" matrixScoreMismatch=").append(scoreBad).append('\n');

        // ---------- write verification file
        Files.writeString(OUT.resolve("matrix-verification.txt"), rep.toString());
        log("verify: " + rep.toString().trim());
        slotSensitivity();
    }

    static Setup buildArmorPairOn(WeaponType t, Var p, ArmorSlot slot) {
        final Map<String, Integer> m = new java.util.TreeMap<>();
        m.put(p.e1(), p.max1());
        m.put(p.e2(), p.max2());
        return SP.validate(OptimizedLoadoutProbe.withItem(base(t), 1 + slot.ordinal(), m));
    }

    record SlotTask(String pair, String scenario, String slot, Setup a, Setup b) {}

    static void slotSensitivity() throws IOException {
        final List<Var> generic = new ArrayList<>();
        for (final Var v : ARMOR_PAIRS) {
            if (ARMOR_SLOTS.get(v.e1()).size() == 4 && ARMOR_SLOTS.get(v.e2()).size() == 4) generic.add(v);
        }
        final List<Var> sample = new ArrayList<>();
        final int want = Math.min(Integer.parseInt(OptimizedLoadoutProbe.env("EP_SLOT_PAIRS", "12")), generic.size());
        for (int k = 0; k < want; k++) sample.add(generic.get((int) Math.round(k * (double) (generic.size() - 1) / Math.max(1, want - 1))));
        final Var oppPair = generic.get(generic.size() - 1);
        final Setup plain = base(SWORD);
        final Setup oppSetup = build(SWORD, oppPair);
        final int n = Integer.parseInt(OptimizedLoadoutProbe.env("EP_SLOT_N", "512"));
        final List<SlotTask> tasks = new ArrayList<>();
        for (final Var p : sample) {
            for (final ArmorSlot sl : ArmorSlot.values()) {
                final Setup a = buildArmorPairOn(SWORD, p, sl);
                if (!legal(a)) throw new IllegalStateException("slot sample illegal " + p.label() + " on " + sl);
                tasks.add(new SlotTask(p.label(), "vsPlain", sl.name(), a, plain));
                tasks.add(new SlotTask(p.label(), "vs" + oppPair.label(), sl.name(), a, oppSetup));
            }
        }
        final Map<String, Double> scores = new java.util.concurrent.ConcurrentHashMap<>();
        final long t0 = System.nanoTime();
        final ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            pool.submit(() -> tasks.parallelStream().forEach(t -> {
                final WinRate r = MU.run(t.a(), t.b(), n, SetupSearch.matchupSeed(SEED + 999L, t.a(), t.b()));
                scores.put(t.pair() + "|" + t.scenario() + "|" + t.slot(), r.scoreA());
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        final StringBuilder sb = new StringBuilder("pair\tscenario\tHEAD\tCHEST\tLEGS\tFEET\tspread_pp\tsePerSlot_pp\tmaterial\n");
        for (final Var p : sample) {
            for (final String sc : List.of("vsPlain", "vs" + oppPair.label())) {
                final double[] v = new double[4];
                double seMax = 0;
                for (int s = 0; s < 4; s++) {
                    v[s] = scores.get(p.label() + "|" + sc + "|" + ArmorSlot.values()[s].name());
                    seMax = Math.max(seMax, Math.sqrt(Math.max(0.02, Math.min(0.98, v[s])) * (1 - Math.max(0.02, Math.min(0.98, v[s]))) / n));
                }
                double mn = 1, mx = 0;
                for (final double x : v) { mn = Math.min(mn, x); mx = Math.max(mx, x); }
                final double spread = (mx - mn) * 100;
                final boolean material = spread > Math.max(8.0, 4.0 * seMax * 100);
                sb.append(String.join("\t", p.label(), sc, pp(v[0]), pp(v[1]), pp(v[2]), pp(v[3]),
                        String.format(Locale.ROOT, "%.2f", spread), String.format(Locale.ROOT, "%.2f", seMax * 100),
                        material ? "yes" : "no")).append('\n');
            }
        }
        Files.writeString(OUT.resolve("slot-sensitivity.tsv"), sb.toString());
        log("slot sensitivity: " + sample.size() + " generic pairs x 4 slots x 2 scenarios x " + n + " trials in "
                + (System.nanoTime() - t0) / 1_000_000_000L + "s");
    }
}
