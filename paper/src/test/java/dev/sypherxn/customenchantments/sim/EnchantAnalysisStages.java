package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.Cell;
import dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.Ctx;
import dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.Var;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.sypherxn.customenchantments.sim.EnchantAnalysisProbe.*;

/** Matrix loading and stage dispatch for the enchant study (see EnchantAnalysisProbe). */
final class EnchantAnalysisStages {
    private EnchantAnalysisStages() {}

    /** One lane's full own-by-opponent matrix, from the own fighter's perspective. */
    static final class Mx {
        final String id;
        final WeaponType ownW, oppW;
        final List<Var> own, opp;
        final Cell[][] c;
        final Map<String, Integer> oi = new HashMap<>(), pj = new HashMap<>();
        final String[][] src;

        Mx(String id, WeaponType ownW, WeaponType oppW, List<Var> own, List<Var> opp) {
            this.id = id;
            this.ownW = ownW;
            this.oppW = oppW;
            this.own = own;
            this.opp = opp;
            c = new Cell[own.size()][opp.size()];
            src = new String[own.size()][opp.size()];
            for (int i = 0; i < own.size(); i++) oi.put(own.get(i).label(), i);
            for (int j = 0; j < opp.size(); j++) pj.put(opp.get(j).label(), j);
        }

        double s(int i, int j) { return c[i][j].score(); }
        double var(int i, int j) {
            final double p = Math.min(0.98, Math.max(0.02, s(i, j)));
            return p * (1 - p) / c[i][j].n();
        }
    }

    static Map<String, String> files = new LinkedHashMap<>();

    static List<Var> sv, av, bv;

    static void saveVariants(List<Var> s, List<Var> a, List<Var> b) throws IOException {
        sv = s;
        av = a;
        bv = b;
        final StringBuilder sb = new StringBuilder("weapon\tlabel\tname\tplacement\tmaxLevel\tarmorSlots\n");
        for (final var e : Map.of("sword", s, "axe", a, "bow", b).entrySet()) {
            for (final Var v : e.getValue()) {
                if (v.none()) continue;
                sb.append(e.getKey()).append('\t').append(v.label()).append('\t').append(v.name()).append('\t')
                        .append(v.armor() ? "armor(all legal slots)" : "weapon").append('\t').append(T.enchant(v.name()).maxLevel()).append('\t')
                        .append(v.armor() ? armorSlots(v.name()) : "-").append('\n');
            }
        }
        Files.writeString(OUT.resolve("variants.tsv"), sb.toString());
    }

    static void ensureVariants() {
        if (sv == null) {
            sv = variants(SWORD);
            av = variants(AXE);
            bv = variants(BOW);
        }
    }

    static Mx load(Ctx c, List<Var> own, List<Var> opp) throws IOException {
        final Mx m = new Mx(c.id(), c.own(), c.opp(), own, opp);
        for (final String line : Files.readAllLines(cellFile(c))) {
            final String[] f = line.split("\t");
            final Integer i = m.oi.get(f[0]), j = m.pj.get(f[1]);
            final Cell cell = new Cell(Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5]));
            m.c[i][j] = cell;
            m.src[i][j] = "computed";
            if (c.sym() && !i.equals(j)) {
                m.c[j][i] = cell.flip();
                m.src[j][i] = "mirror-derived";
            }
        }
        for (int i = 0; i < m.c.length; i++) for (int j = 0; j < m.c[i].length; j++) {
            if (m.c[i][j] == null) throw new IllegalStateException(c.id() + " missing cell " + own.get(i).label() + " vs " + opp.get(j).label());
        }
        return m;
    }

    /** Axe-vs-sword is the exact transpose of sword-vs-axe (Matchup canonicalises physical order). */
    static Mx transpose(Mx sa, String id) {
        final Mx m = new Mx(id, sa.oppW, sa.ownW, sa.opp, sa.own);
        for (int i = 0; i < m.c.length; i++) for (int j = 0; j < m.c[i].length; j++) {
            m.c[i][j] = sa.c[j][i].flip();
            m.src[i][j] = "transpose-derived";
        }
        return m;
    }

    static Map<String, Mx> lanes() throws IOException {
        ensureVariants();
        final Map<String, Mx> out = new LinkedHashMap<>();
        out.put("ss", load(SS, sv, sv));
        final Mx sa = load(SA, sv, av);
        out.put("sa", sa);
        out.put("as", transpose(sa, "as"));
        out.put("aa", load(AA, av, av));
        out.put("bb", load(BB, bv, bv));
        return out;
    }

    static void writeMatrices(Map<String, Mx> lanes) throws IOException {
        Files.createDirectories(OUT.resolve("matrix"));
        final StringBuilder idx = new StringBuilder("lane\townWeapon\toppWeapon\townVariants\toppVariants\tcells\tcomputedCells\ttotalTrials\ttrialsPerCell\tbaselineRowColTrials\tmirrorTrials\n");
        for (final Mx m : lanes.values()) {
            final StringBuilder sb = new StringBuilder("lane\tcandidate\topponent\tn\tW\tL\tD\tscore\tdrawFraction\tsource\n");
            long trials = 0;
            int computed = 0;
            for (int i = 0; i < m.own.size(); i++) for (int j = 0; j < m.opp.size(); j++) {
                final Cell x = m.c[i][j];
                sb.append(m.id).append('\t').append(m.own.get(i).label()).append('\t').append(m.opp.get(j).label()).append('\t')
                        .append(x.tsv()).append('\t').append(String.format("%.5f\t%.5f", x.score(), x.d() / (double) x.n())).append('\t').append(m.src[i][j]).append('\n');
                if (m.src[i][j].equals("computed") || m.src[i][j].equals("transpose-derived") && false) { trials += x.n(); computed++; }
            }
            final boolean tr = m.id.equals("as");
            idx.append(m.id).append('\t').append(m.ownW).append('\t').append(m.oppW).append('\t').append(m.own.size()).append('\t').append(m.opp.size())
                    .append('\t').append(m.own.size() * m.opp.size()).append('\t').append(tr ? "0 (transpose of sa)" : computed).append('\t')
                    .append(tr ? 0 : trials).append('\t').append(N_CELL).append('\t').append(N_BASE_ROWCOL).append('\t').append(N_BASE_MIRROR).append('\n');
            Files.writeString(OUT.resolve("matrix/" + m.id + ".tsv"), sb.toString());
        }
        Files.writeString(OUT.resolve("matrix-index.tsv"), idx.toString());
    }

    static void run(String stage) throws IOException {
        switch (stage) {
            case "analyze" -> EnchantValues.analyze();
            case "retest" -> EnchantValues.retest();
            case "verify" -> EnchantValues.verify();
            case "variants" -> {
                ensureVariants();
                saveVariants(sv, av, bv);
            }
            case "combo" -> EnchantCombos.run();
            case "final" -> EnchantCombos.finalize_();
            case "audit" -> EnchantCombos.auditAll();
            case "h2h" -> EnchantCombos.h2h();
            default -> throw new IllegalArgumentException(stage);
        }
    }

    static List<Var> placeholder() { return new ArrayList<>(); }
}
