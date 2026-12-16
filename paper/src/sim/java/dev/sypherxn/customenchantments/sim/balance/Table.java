package dev.sypherxn.customenchantments.sim.balance;

import java.util.List;
import java.util.Locale;

/** A rectangular result: written in full as TSV and, optionally trimmed, as a markdown table. */
record Table(String file, String title, String note, List<String> header, List<List<String>> rows) {

    static String f4(final double value) { return String.format(Locale.ROOT, "%.4f", value); }

    static String signed(final double value) { return String.format(Locale.ROOT, "%+.4f", value); }

    String tsv() {
        final StringBuilder out = new StringBuilder(String.join("\t", header)).append('\n');
        for (final List<String> row : rows) out.append(String.join("\t", row)).append('\n');
        return out.toString();
    }

    String markdown(final int maxRows) {
        final StringBuilder out = new StringBuilder("### ").append(title).append("\n\n");
        if (!note.isBlank()) out.append(note).append("\n\n");
        out.append("| ").append(String.join(" | ", header)).append(" |\n");
        out.append("|").append(" --- |".repeat(header.size())).append('\n');
        final int shown = Math.min(rows.size(), maxRows);
        for (int i = 0; i < shown; i++) out.append("| ").append(String.join(" | ", rows.get(i))).append(" |\n");
        if (shown < rows.size()) {
            out.append("\n_").append(rows.size() - shown).append(" more rows in `").append(file).append("`._\n");
        }
        return out.append('\n').toString();
    }
}
