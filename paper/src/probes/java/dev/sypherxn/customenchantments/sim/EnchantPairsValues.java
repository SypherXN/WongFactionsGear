package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantPairsData.Kind;
import dev.sypherxn.customenchantments.sim.EnchantPairsData.Var;
import dev.sypherxn.customenchantments.sim.EnchantPairsMatrix.Mx;
import dev.sypherxn.customenchantments.sim.EnchantPairsRefs.RefMx;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static dev.sypherxn.customenchantments.sim.EnchantPairsData.*;

/** Pair value ranking and pair synergy (single-enchant placement references) for the pair study. */
final class EnchantPairsValues {
    private EnchantPairsValues() {}

    static final Map<String, List<String>> FAMILY = Map.of(
            "sword", List.of("ss", "sa"), "axe", List.of("as", "aa"), "bow", List.of("bb"));

    static String pp(double v) { return Double.isNaN(v) ? "" : String.format(Locale.ROOT, "%.2f", v * 100); }
    static String f4(double v) { return Double.isNaN(v) ? "" : String.format(Locale.ROOT, "%.4f", v); }

    static String confidence(Var p) {
        final boolean voodoo = "Voodoo".equals(p.e1()) || "Voodoo".equals(p.e2());
        final boolean hell = "Hell Forged".equals(p.e1()) || "Hell Forged".equals(p.e2());
        if (voodoo && hell) return "LOW (Voodoo Weakness -4 dmg/level assumed); Hell Forged armor wear only";
        if (voodoo) return "LOW (Voodoo Weakness -4 dmg/level assumed)";
        if (hell) return "Hell Forged armor wear only; weapon use not modeled";
        return "ok";
    }

    static String item(Var p) {
        return p.kind() == Kind.WEAPON_PAIR ? "weapon:" + p.weaponKey() : "armor";
    }

    static String slot(Var p) {
        return p.slot() == null ? "" : p.slot().name();
    }

    record Row(Var p, double value, double se, Map<String, Double> with, Map<String, Double> vs,
               double plain, double fieldMean, double worst, String worstCell, double vsW, double vsA, String lanes) {}

    static List<Row> computeValues(Map<String, Mx> lanes) {
        final List<Row> rows = new ArrayList<>();
        for (final Var p : ALL_PAIRS.values()) {
            final Map<String, double[]> famAcc = new LinkedHashMap<>(); // sumD, sumVar, count
            final Map<String, double[]> vsAcc = new LinkedHashMap<>(); // sumLaneDelta, laneCount
            double plainSum = 0; int plainN = 0; double rawSum = 0; int rawN = 0;
            double worst = 2; String worstCell = "";
            double wSum = 0; long wN = 0; double aSum = 0; long aN = 0;
            final List<String> laneIds = new ArrayList<>();
            for (final String id : EnchantPairsMatrix.ALL_IDS) {
                final Mx m = lanes.get(id);
                final Integer i = m.oi.get(p.label());
                if (i == null) continue;
                laneIds.add(id);
                final String famKey = key(m.ownW);
                final double[] fa = famAcc.computeIfAbsent(famKey, x -> new double[3]);
                double laneD = 0, laneV = 0;
                for (int j = 0; j < m.np; j++) {
                    final double d = m.s(i, j) - m.s(0, j);
                    laneD += d;
                    laneV += m.var(i, j) + m.var(0, j);
                    fa[0] += d;
                    fa[1] += m.var(i, j) + m.var(0, j);
                    fa[2]++;
                    rawSum += m.s(i, j); rawN++;
                    if (m.s(i, j) < worst) { worst = m.s(i, j); worstCell = id + ":" + m.opp.get(j).label(); }
                    if (j > 0) {
                        if (m.opp.get(j).kind() == Kind.WEAPON_PAIR) { wSum += d; wN++; }
                        else { aSum += d; aN++; }
                    }
                }
                laneD /= m.np;
                final double[] va = vsAcc.computeIfAbsent(key(m.oppW), x -> new double[2]);
                va[0] += laneD; va[1]++;
                plainSum += m.s(i, 0) - m.s(0, 0); plainN++;
            }
            final Map<String, Double> with = new LinkedHashMap<>(), vs = new LinkedHashMap<>();
            double valSum = 0, valVar = 0; int fam = 0;
            for (final var e : famAcc.entrySet()) {
                final double[] a = e.getValue();
                final double delta = a[0] / a[2];
                with.put(e.getKey(), delta);
                valSum += delta;
                valVar += a[1] / (a[2] * a[2]);
                fam++;
            }
            for (final var e : vsAcc.entrySet()) vs.put(e.getKey(), e.getValue()[0] / e.getValue()[1]);
            rows.add(new Row(p, valSum / fam, Math.sqrt(valVar) / fam, with, vs, plainSum / plainN, rawSum / rawN,
                        worst, worstCell, wN == 0 ? Double.NaN : wSum / wN, aN == 0 ? Double.NaN : aSum / aN,
                    String.join(",", laneIds)));
        }
        rows.sort(Comparator.comparingDouble(Row::value).reversed());
        return rows;
    }

    static String valuesHeader() {
        return "rank\tpair\ttype\tenchant1\tenchant2\titem\tslot\tmaxLevel1\tmaxLevel2\tvalue_pp\tse_pp\twithSword_pp\twithAxe_pp\twithBow_pp\t"
                + "vsSword_pp\tvsAxe_pp\tvsBow_pp\tplainDelta_pp\tfieldMeanScore\tworstScore\tworstCell\t"
                + "vsWeaponPairOpps_pp\tvsArmorPairOpps_pp\tbestWeapon\tworstWeapon\tlanes\tconfidence\n";
    }

    static String valuesLine(int rank, Row r) {
        final Var p = r.p();
        final String bestW = r.with().entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
        final String worstW = r.with().entrySet().stream().min(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
        return String.join("\t", Integer.toString(rank), p.label(), p.kind().name(), p.e1(), p.e2(), item(p), slot(p),
                Integer.toString(p.max1()), Integer.toString(p.max2()), pp(r.value()), pp(r.se()),
                pp(r.with().getOrDefault("sword", Double.NaN)), pp(r.with().getOrDefault("axe", Double.NaN)),
                pp(r.with().getOrDefault("bow", Double.NaN)), pp(r.vs().getOrDefault("sword", Double.NaN)),
                pp(r.vs().getOrDefault("axe", Double.NaN)), pp(r.vs().getOrDefault("bow", Double.NaN)),
                pp(r.plain()), f4(r.fieldMean()), f4(r.worst()), r.worstCell(), pp(r.vsW()), pp(r.vsA()),
                bestW, worstW, r.lanes(), confidence(p)) + "\n";
    }

    record Syn(Var p, double syn, double se, Map<String, Double> withSyn,
               double pairDelta, double s1Delta, double s2Delta, String single1, String single2) {}

    static List<Syn> computeSynergy(Map<String, Mx> lanes, Map<String, RefMx> refs) {
        final List<Syn> rows = new ArrayList<>();
        for (final Var p : ALL_PAIRS.values()) {
            final Map<String, double[]> fam = new LinkedHashMap<>(); // synSum, synVar, pairSum, s1Sum, s2Sum, n
            for (final String id : EnchantPairsMatrix.ALL_IDS) {
                final Mx m = lanes.get(id);
                final Integer i = m.oi.get(p.label());
                if (i == null) continue;
                final RefMx r = refs.get("ref-" + id);
                final String l1 = singleLabel(m.ownW, p), l2 = single2Label(m.ownW, p);
                final Integer r1 = r.oi.get(l1), r2 = r.oi.get(l2);
                if (r1 == null || r2 == null) throw new IllegalStateException("missing single ref " + l1 + " / " + l2 + " in ref-" + id);
                if (r.np != m.np) throw new IllegalStateException("ref opp size mismatch " + id);
                final double[] a = fam.computeIfAbsent(key(m.ownW), x -> new double[6]);
                for (int j = 0; j < m.np; j++) {
                    final double base = m.s(0, j);
                    final double pd = m.s(i, j) - base;
                    final double s1d = r.s(r1, j) - base;
                    final double s2d = r.s(r2, j) - base;
                    final double sc = pd - s1d - s2d;
                    a[0] += sc;
                    a[1] += m.var(i, j) + r.var(r1, j) + r.var(r2, j) + m.var(0, j);
                    a[2] += pd;
                    a[3] += s1d;
                    a[4] += s2d;
                    a[5]++;
                }
            }
            final Map<String, Double> withSyn = new LinkedHashMap<>();
            double synSum = 0, synVar = 0, pSum = 0, s1Sum = 0, s2Sum = 0;
            int famN = 0;
            for (final var e : fam.entrySet()) {
                final double[] a = e.getValue();
                final double s = a[0] / a[5];
                withSyn.put(e.getKey(), s);
                synSum += s;
                synVar += a[1] / (a[5] * a[5]);
                pSum += a[2] / a[5];
                s1Sum += a[3] / a[5];
                s2Sum += a[4] / a[5];
                famN++;
            }
            rows.add(new Syn(p, synSum / famN, Math.sqrt(synVar) / famN, withSyn, pSum / famN, s1Sum / famN, s2Sum / famN,
                    singleLabel(p.kind() == Kind.WEAPON_PAIR ? (p.weaponKey().equals("sword") ? SWORD : p.weaponKey().equals("axe") ? AXE : BOW) : SWORD, p),
                    single2Label(p.kind() == Kind.WEAPON_PAIR ? (p.weaponKey().equals("sword") ? SWORD : p.weaponKey().equals("axe") ? AXE : BOW) : SWORD, p)));
        }
        rows.sort(Comparator.comparingDouble(Syn::syn).reversed());
        return rows;
    }

    static void analyze() throws IOException {
        final Map<String, Mx> lanes = EnchantPairsMatrix.loadAll();
        final List<Row> rows = computeValues(lanes);
        final StringBuilder sb = new StringBuilder(valuesHeader());
        final StringBuilder wsb = new StringBuilder(valuesHeader()), asb = new StringBuilder(valuesHeader());
        int rank = 1, wr = 1, ar = 1;
        for (final Row r : rows) {
            final String line = valuesLine(rank++, r);
            sb.append(line);
            if (r.p().kind() == Kind.WEAPON_PAIR) wsb.append(valuesLine(wr++, r));
            else asb.append(valuesLine(ar++, r));
        }
        Files.writeString(OUT.resolve("pair-values.tsv"), sb.toString());
        Files.writeString(OUT.resolve("pair-values-weapon.tsv"), wsb.toString());
        Files.writeString(OUT.resolve("pair-values-armor.tsv"), asb.toString());
        log("values done: " + rows.size() + " pairs; top=" + rows.get(0).p().label() + " " + pp(rows.get(0).value())
                + "pp; bottom=" + rows.get(rows.size() - 1).p().label() + " " + pp(rows.get(rows.size() - 1).value()) + "pp");

        final Map<String, RefMx> refs = EnchantPairsRefs.loadAll();
        final List<Syn> syns = computeSynergy(lanes, refs);
        final StringBuilder ssb = new StringBuilder("rank\tpair\ttype\tenchant1\tenchant2\titem\tslot\tmaxLevel1\tmaxLevel2\t"
                + "synergy_pp\tse_pp\twithSword_syn_pp\twithAxe_syn_pp\twithBow_syn_pp\tpairDelta_pp\tsingle1Delta_pp\tsingle2Delta_pp\t"
                + "single1\tsingle2\tconfidence\n");
        int srank = 1;
        for (final Syn s : syns) {
            final Var p = s.p();
            ssb.append(String.join("\t", Integer.toString(srank++), p.label(), p.kind().name(), p.e1(), p.e2(), item(p), slot(p),
                    Integer.toString(p.max1()), Integer.toString(p.max2()), pp(s.syn()), pp(s.se()),
                    pp(s.withSyn().getOrDefault("sword", Double.NaN)), pp(s.withSyn().getOrDefault("axe", Double.NaN)),
                    pp(s.withSyn().getOrDefault("bow", Double.NaN)), pp(s.pairDelta()), pp(s.s1Delta()), pp(s.s2Delta()),
                    s.single1(), s.single2(), confidence(p))).append('\n');
        }
        Files.writeString(OUT.resolve("pair-synergy.tsv"), ssb.toString());
        log("synergy done: " + syns.size() + " pairs; top=" + syns.get(0).p().label() + " " + pp(syns.get(0).syn())
                + "pp; bottom=" + syns.get(syns.size() - 1).p().label() + " " + pp(syns.get(syns.size() - 1).syn()) + "pp");
    }
}
