package dev.sypherxn.customenchantments.sim.compare;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.Matchup.DetailedResult;
import dev.sypherxn.customenchantments.sim.combat.Matchup.FighterMetrics;
import dev.sypherxn.customenchantments.sim.combat.Matchup.Stats;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Runs a {@link CompareSpec} against the existing Matchup engine, writes its report and appends the log. */
public final class CompareRun {

    private CompareRun() {}

    private static final String CELL_PREFIX = "candidate\topponent\ttrials\twins\tlosses\tdraws\tpWin\tpDraw\tscore";
    private static final String METRICS_PREFIX = CELL_PREFIX + "\ttimeouts\tdouble_kos";

    private record Sum(String candidate, int opponents, double mean, double worst, Double delta,
                       double meanMinHp, double bestMinHp, double meanDamage) {}
    private record Pair(Setup candidate, Setup opponent) {}

    public static int run(final CompareSpec spec, final Path specPath, final SimTuning baseTuning,
                          final Path resourcesDir, final Path root, final String requestedId, final int threads,
                          final boolean force, final PrintStream out) throws IOException {
        final String specHash = CompareLog.sha256File(specPath);
        final String fingerprint = CompareLog.tuningFingerprint(resourcesDir);
        final List<CompareLog.Entry> entries = CompareLog.read(root);

        if (!force) {
            final CompareLog.Entry match = findMatch(entries, specHash, spec, fingerprint);
            if (match != null) {
                out.println("Comparison");
                out.println("Id: " + match.id());
                out.println("Already compared: identical spec, seed and tuning fingerprint logged " + match.date() + ".");
                out.println("Reusing " + match.output() + " (use --force to rerun).");
                out.println("Headline: " + match.headline());
                return 0;
            }
        }

        final String id = requestedId != null ? requestedId : nextId(spec.name(), root, entries);
        final Path outDir = root.resolve(id);
        if (requestedId != null && !force && (Files.exists(outDir)
                || entries.stream().anyMatch(entry -> entry.id().equals(id)))) {
            throw new IllegalArgumentException("comparison id '" + id
                    + "' already exists; choose another --id or use --force");
        }

        final SimTuning tuning = baseTuning.withCeSlotCap(spec.ceSlotCap());
        final Matchup matchup = new Matchup(tuning, spec.policy(), new CombatResolver(), threads);
        final Setup baselineSetup = spec.baselineSetup();
        final Map<Pair, DetailedResult> cache = new HashMap<>();
        final StringBuilder cells = new StringBuilder(cellHeader()).append('\n');
        final List<Sum> summaries = new ArrayList<>();
        long timeouts = 0, doubleKos = 0, kills = 0;
        Double baselineMean = null;
        if (baselineSetup != null) {
            double sum = 0;
            for (final String opponent : spec.opponents()) {
                sum += runCell(matchup, spec, baselineSetup, spec.builds().get(opponent), cache).rate().scoreA();
            }
            baselineMean = sum / spec.opponents().size();
        }
        for (final String candidate : spec.candidates()) {
            final Setup candidateSetup = spec.builds().get(candidate);
            final List<DetailedResult> results = new ArrayList<>();
            for (final String opponent : spec.opponents()) {
                final Setup opponentSetup = spec.builds().get(opponent);
                final DetailedResult result = runCell(matchup, spec, candidateSetup, opponentSetup, cache);
                final WinRate rate = result.rate();
                cells.append(String.join("\t", candidate, opponent, Integer.toString(spec.trialsFor(candidateSetup, opponentSetup)),
                        Integer.toString(rate.winsA()), Integer.toString(rate.winsB()), Integer.toString(rate.draws()),
                        fmt(rate.pWinA()), fmt(rate.pDraw()), fmt(rate.scoreA())))
                        .append('\t').append(result.timeouts()).append('\t').append(result.doubleKos());
                appendMetrics(cells, result.a());
                appendMetrics(cells, result.b());
                cells.append('\n');
                results.add(result);
                timeouts += result.timeouts();
                doubleKos += result.doubleKos();
                kills += (long) rate.winsA() + rate.winsB() + 2L * result.doubleKos();
            }
            final double mean = results.stream().mapToDouble(r -> r.rate().scoreA()).average().orElseThrow();
            final double worst = results.stream().mapToDouble(r -> r.rate().scoreA()).min().orElseThrow();
            final Double delta = baselineMean == null ? null : mean - baselineMean;
            summaries.add(new Sum(candidate, results.size(), mean, worst, delta,
                    results.stream().mapToDouble(r -> r.a().minOpponentHp().mean()).average().orElseThrow(),
                    results.stream().mapToDouble(r -> r.a().minOpponentHp().min()).min().orElseThrow(),
                    results.stream().mapToDouble(r -> r.a().damageDealt().mean()).average().orElseThrow()));
        }
        final List<String> headline = headline(summaries, spec.baseline(), baselineMean);
        summaries.stream().min(Comparator.comparingDouble(Sum::meanMinHp)
                .thenComparing(Comparator.comparingDouble(Sum::meanDamage).reversed())).ifPresent(row ->
                headline.add(String.format(Locale.ROOT, "Closeness %s: mean min opponent HP %.2f%%, best %.2f%%; mean damage %.2f HP.",
                        row.candidate(), 100 * row.meanMinHp(), 100 * row.bestMinHp(), row.meanDamage())));
        headline.add("Cell totals: " + timeouts + " timeouts, " + doubleKos + " double KOs, " + kills + " kills.");
        final String headlineLine = String.join(" | ", headline);

        Files.createDirectories(outDir);
        final Path cellsPath = outDir.resolve("cells.tsv");
        final Path summaryPath = outDir.resolve("summary.tsv");
        final Path readmePath = outDir.resolve("README.md");
        Files.writeString(cellsPath, cells, StandardCharsets.UTF_8);
        writeSummary(summaryPath, summaries);
        final String date = LocalDate.now().toString();
        final String[] git = CompareLog.gitInfo();
        final String policyText = ScenarioIO.policySummary(spec.policy());
        writeReadme(readmePath, spec, id, date, specPath, specHash, policyText, baselineMean, summaries,
                headline, fingerprint, git);
        final CompareLog.Entry entry = new CompareLog.Entry(id, date, "run",
                cleanPath(specPath), specHash, summaryText(spec), policyText,
                Integer.toString(spec.trials()), Integer.toString(spec.baselineTrials()),
                Integer.toString(spec.mirrorTrials()), Long.toString(spec.seed()),
                Integer.toString(spec.ceSlotCap()), git[0], git[1], fingerprint, cleanPath(outDir),
                headlineLine);
        CompareLog.append(root, entry);

        out.println("Comparison");
        out.println("Id: " + id);
        out.println("Name: " + spec.name());
        out.println("Spec: " + cleanPath(specPath) + " (sha256 " + specHash + ")");
        out.println("Policy: " + policyText);
        out.println("CE slots per item: " + spec.ceSlotCap() + " (base " + baseTuning.ceBaseSlotCap()
                + ", Slot Crystal max " + baseTuning.ceMaxSlotCap() + ")");
        out.println("Trials: " + spec.trials() + " ordinary, " + spec.baselineTrials() + " baseline row/col, "
                + spec.mirrorTrials() + " baseline mirror");
        out.println("Seed: " + spec.seed());
        if (spec.baseline() == null) {
            out.println("Baseline: none");
        } else {
            out.printf(Locale.ROOT, "Baseline: %s (mean score %.6f)%n", spec.baseline(), baselineMean);
        }
        out.println("Candidate summary:");
        for (final Sum row : summaries) {
            out.printf(Locale.ROOT, "  %s: mean=%.6f worst=%.6f delta=%s%n", row.candidate(), row.mean(), row.worst(),
                    row.delta() == null ? "n/a" : String.format(Locale.ROOT, "%+.6f", row.delta()));
        }
        out.println("Headline:");
        for (final String line : headline) out.println("  " + line);
        out.println("Output: " + cleanPath(outDir));
        out.println("Log: " + cleanPath(root.resolve("LOG.tsv")));
        out.println("Files: cells.tsv, summary.tsv, README.md");
        out.println("Model: " + ScenarioIO.MODEL_VERSION);
        return 0;
    }

    private static CompareLog.Entry findMatch(final List<CompareLog.Entry> entries, final String specHash,
                                              final CompareSpec spec, final String fingerprint) throws IOException {
        for (final CompareLog.Entry entry : entries.reversed()) {
            if (entry.backfilled()) continue;
            if (entry.specHash().equals(specHash)
                    && entry.seed().equals(Long.toString(spec.seed()))
                    && entry.ceSlotCap().equals(Integer.toString(spec.ceSlotCap()))
                    && entry.tuningFingerprint().equals(fingerprint)
                    && hasMetrics(Path.of(entry.output()))) {
                return entry;
            }
        }
        return null;
    }

    private static boolean hasMetrics(final Path output) throws IOException {
        final Path cells = output.resolve("cells.tsv");
        if (!Files.isRegularFile(cells) || !Files.isRegularFile(output.resolve("summary.tsv"))) return false;
        try (var reader = Files.newBufferedReader(cells, StandardCharsets.UTF_8)) {
            return cellHeader().equals(reader.readLine());
        }
    }

    private static DetailedResult runCell(final Matchup matchup, final CompareSpec spec, final Setup candidate,
                                          final Setup opponent, final Map<Pair, DetailedResult> cache) {
        final Pair key = new Pair(candidate, opponent);
        return cache.computeIfAbsent(key, ignored -> matchup.runDetailed(candidate, opponent,
                spec.trialsFor(candidate, opponent), SetupSearch.matchupSeed(spec.seed(), candidate, opponent)));
    }

    private static String cellHeader() {
        final StringBuilder out = new StringBuilder(METRICS_PREFIX);
        for (final String side : List.of("candidate", "opponent")) {
            for (final String metric : List.of("min_opponent_hp", "damage_dealt", "timeout_hp", "kill_ticks")) {
                for (final String stat : List.of("mean", "min", "max")) {
                    out.append('\t').append(side).append('_').append(metric).append('_').append(stat);
                }
            }
        }
        return out.toString();
    }

    private static void appendMetrics(final StringBuilder out, final FighterMetrics metrics) {
        for (final Stats s : List.of(metrics.minOpponentHp(), metrics.damageDealt(), metrics.timeoutHp(), metrics.killTicks())) {
            if (s.count() == 0) out.append("\t\t\t");
            else out.append('\t').append(fmt(s.mean())).append('\t').append(fmt(s.min())).append('\t').append(fmt(s.max()));
        }
    }

    private static void writeSummary(final Path path, final List<Sum> summaries) throws IOException {
        final StringBuilder out = new StringBuilder("candidate\topponents\tmean_score\tworst_score\tdelta_vs_baseline"
                + "\tmean_min_opponent_hp\tbest_min_opponent_hp\tmean_damage_dealt\n");
        for (final Sum row : summaries) {
            out.append(row.candidate()).append('\t').append(row.opponents()).append('\t')
                    .append(fmt(row.mean())).append('\t').append(fmt(row.worst())).append('\t')
                    .append(row.delta() == null ? "" : fmt(row.delta())).append('\t')
                    .append(fmt(row.meanMinHp())).append('\t').append(fmt(row.bestMinHp())).append('\t')
                    .append(fmt(row.meanDamage())).append('\n');
        }
        Files.writeString(path, out.toString(), StandardCharsets.UTF_8);
    }

    private static void writeReadme(final Path path, final CompareSpec spec, final String id, final String date,
                                    final Path specPath, final String specHash, final String policyText,
                                    final Double baselineMean, final List<Sum> summaries, final List<String> headline,
                                    final String fingerprint, final String[] git) throws IOException {
        final StringBuilder out = new StringBuilder();
        out.append("# Comparison: ").append(spec.name()).append("\n\n");
        out.append("- id: ").append(id).append('\n');
        out.append("- date: ").append(date).append('\n');
        out.append("- model: ").append(ScenarioIO.MODEL_VERSION).append('\n');
        out.append("- spec: `").append(cleanPath(specPath)).append("` (sha256 `").append(specHash).append("`)\n");
        out.append("- policy: ").append(policyText).append('\n');
        out.append("- trials: ").append(spec.trials()).append(" ordinary, ").append(spec.baselineTrials())
                .append(" baseline row/col, ").append(spec.mirrorTrials()).append(" baseline mirror; seed ")
                .append(spec.seed()).append("; CE slot cap ").append(spec.ceSlotCap()).append('\n');
        if (spec.baseline() == null) {
            out.append("- baseline: none\n");
        } else {
            out.append(String.format(Locale.ROOT, "- baseline: %s (mean score %.6f)%n", spec.baseline(), baselineMean));
        }
        out.append("- git: ").append(git[0]).append(" (dirty: ").append(git[1]).append(")\n");
        out.append("- tuning fingerprint: ").append(fingerprint).append("\n\n");

        out.append("## Headline\n\n");
        for (final String line : headline) out.append("- ").append(line).append('\n');
        out.append('\n');

        out.append("## Candidate summary\n\n");
        out.append("| candidate | mean score | worst score | delta vs baseline |\n");
        out.append("| --- | ---: | ---: | ---: |\n");
        for (final Sum row : summaries) {
            out.append("| ").append(row.candidate()).append(" | ").append(fmt(row.mean())).append(" | ")
                    .append(fmt(row.worst())).append(" | ")
                    .append(row.delta() == null ? "n/a" : String.format(Locale.ROOT, "%+.6f", row.delta()))
                    .append(" |\n");
        }
        out.append('\n');

        out.append("## Builds\n\n");
        for (final Map.Entry<String, Setup> entry : spec.builds().entrySet()) {
            out.append("- ").append(buildLine(entry.getKey(), entry.getValue())).append('\n');
        }
        out.append('\n');

        out.append("## Files\n\n");
        out.append("- `cells.tsv`: outcome counts and mean/min/max closeness for both sides. HP fractions exclude absorption; damage includes actual absorption spent. Timeout HP is that side's own HP; kill time is in ticks. Empty fields mean no timeouts or kills.\n");
        out.append("- `summary.tsv`: per-candidate mean and worst score, baseline score delta (when given), equally weighted cell means for min opponent HP and damage, and the lowest opponent HP fraction reached in any trial.\n");
        Files.writeString(path, out.toString(), StandardCharsets.UTF_8);
    }

    private static String buildLine(final String name, final Setup setup) {
        int enchants = setup.weapon().enchants().size();
        int pieces = 0;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final ArmorPiece piece = setup.armor().get(slot);
            if (piece != null) {
                pieces++;
                enchants += piece.enchants().size();
            }
        }
        return name + ": weapon=" + setup.weapon().type().name()
                + " level=" + setup.weapon().vanillaLevel()
                + " gear-set=" + (setup.gearSet() == null ? "none" : setup.gearSet())
                + " armor-pieces=" + pieces
                + " enchants=" + enchants;
    }

    private static String summaryText(final CompareSpec spec) {
        return "name=" + spec.name() + "; builds=" + spec.builds().size() + "; candidates="
                + String.join(",", spec.candidates()) + "; opponents=" + String.join(",", spec.opponents())
                + "; baseline=" + (spec.baseline() == null ? "none" : spec.baseline());
    }

    private static List<String> headline(final List<Sum> summaries, final String baselineName,
                                         final Double baselineMean) {
        final List<String> lines = new ArrayList<>();
        if (summaries.isEmpty()) return lines;
        Sum best = summaries.get(0);
        for (final Sum row : summaries) if (row.mean() > best.mean()) best = row;
        lines.add(String.format(Locale.ROOT, "Best %s: mean %.6f, worst %.6f vs %d opponents.",
                best.candidate(), best.mean(), best.worst(), best.opponents()));
        if (baselineName != null && baselineMean != null) {
            lines.add(String.format(Locale.ROOT, "Baseline %s: mean %.6f; %s delta %+.6f.",
                    baselineName, baselineMean, best.candidate(), best.mean() - baselineMean));
        }
        return lines;
    }

    private static String nextId(final String name, final Path root, final List<CompareLog.Entry> entries) {
        final String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        final String slug = slug(name);
        final String base = slug.isEmpty() ? stamp : stamp + "-" + slug;
        String id = base;
        int suffix = 2;
        while (Files.exists(root.resolve(id)) || idExists(entries, id)) {
            id = base + "-" + suffix++;
        }
        return id;
    }

    private static boolean idExists(final List<CompareLog.Entry> entries, final String id) {
        for (final CompareLog.Entry entry : entries) {
            if (entry.id().equals(id)) return true;
        }
        return false;
    }

    private static String slug(final String name) {
        final String lower = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        final String trimmed = lower.replaceAll("^-+|-+$", "");
        return trimmed.length() > 40 ? trimmed.substring(0, 40).replaceAll("-+$", "") : trimmed;
    }

    private static String fmt(final double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    private static String cleanPath(final Path path) {
        return path.toString().replace('\\', '/');
    }
}
