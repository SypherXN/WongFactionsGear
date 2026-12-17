package dev.sypherxn.customenchantments.sim;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.sim.balance.BalanceAnalysis;
import dev.sypherxn.customenchantments.sim.balance.BalanceConfig;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.Parallel;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.compare.CompareLog;
import dev.sypherxn.customenchantments.sim.compare.CompareRun;
import dev.sypherxn.customenchantments.sim.compare.CompareSpec;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.Field;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.FieldEntry;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.PolicyPatch;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.Scenario;
import dev.sypherxn.customenchantments.sim.search.SearchConfig;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;
import dev.sypherxn.customenchantments.sim.search.SearchResult;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Command line entry point for the standalone seeded combat simulator. */
public final class SimMain {

    private static final String USAGE = """
            usage:
              matchup --a <setup.yml> --b <setup.yml> --trials <N> --seed <S>
                      [--stance STANDING|CROUCHING] [--time-limit <ticks>] [--max-combo <1-4>]
                      [--threads <n>] [--ce-slot-cap <n>] [--durability on|off]
                      [--armor-impact-rank <0-20>] [--armor-impact-chance <0-100>]
                      [--bow-range <blocks>] [--bow-interval-ticks <ticks>]
                      [--bow-full-draw-ticks <ticks>] [--bow-hold-ticks <ticks>]
                      [--bow-aim UNIFORM|HEAD|BODY] [--bow-main-hit ALWAYS_HIT|MISS]
              search --field <field.yml> --strategy random|hill-climb|both
                     --budget <N> --trials <N> --seed <S> --out <best.yml>
                     [--start <setup.yml>] [--threads <n>] [--ce-slot-cap <n>]
              balance [--out <dir>] [--trials <N>] [--seed <S>] [--threads <n>]
                      [--search-budget <N>] [--search-trials <N>] [--pair-trials <N>] [--examples <dir>] [--ce-slot-cap <n>]
              compare --spec <compare.yml> [--id <id>] [--root <dir>] [--threads <n>]
                      [--ce-slot-cap <n>] [--force]
              compare-log [--root <dir>]
            """;

    private SimMain() {}

    public static void main(final String[] args) {
        final int status = run(args, System.out, System.err);
        if (status != 0) System.exit(status);
    }

    public static int run(final String[] args, final PrintStream out, final PrintStream err) {
        try {
            return run(args, out, err, findResourcesDir());
        } catch (Exception ex) {
            err.println("error: " + message(ex));
            return 2;
        }
    }

    public static int run(final String[] args, final PrintStream out, final PrintStream err, final Path resourcesDir) {
        try {
            if (args == null || args.length == 0) {
                err.println("error: missing subcommand (expected matchup, search, balance, compare or compare-log)");
                err.println(USAGE);
                return 2;
            }
            final String command = args[0];
            if (!Set.of("matchup", "search", "balance", "compare", "compare-log", "log").contains(command)) {
                err.println("error: unknown subcommand '" + command
                        + "' (expected matchup, search, balance, compare or compare-log)");
                err.println(USAGE);
                return 2;
            }
            final SimTuning tuning = SimTuning.load(resourcesDir);
            return switch (command) {
                case "matchup" -> matchup(args, out, tuning);
                case "search" -> search(args, out, tuning);
                case "balance" -> balance(args, out, tuning);
                case "compare" -> compare(args, out, tuning, resourcesDir);
                case "compare-log", "log" -> compareLog(args, out, resourcesDir);
                default -> throw new IllegalStateException(command);
            };
        } catch (Exception ex) {
            err.println("error: " + message(ex));
            return 2;
        }
    }

    private static int matchup(final String[] args, final PrintStream out, final SimTuning defaults) throws IOException {
        final Map<String, String> options = parseOptions(args, Set.of(
                "a", "b", "trials", "seed", "stance", "time-limit", "bow-range", "bow-interval-ticks",
                "bow-full-draw-ticks", "bow-hold-ticks", "bow-aim", "bow-main-hit", "max-combo", "threads",
                "durability", "armor-impact-rank", "armor-impact-chance", "ce-slot-cap"));
        final SimTuning tuning = slotCap(options, defaults, defaults.ceMaxSlotCap());
        final int threads = parseThreads(options);
        final String aPath = required(options, "a");
        final String bPath = required(options, "b");
        final int trials = parseIntegerOption(required(options, "trials"), "--trials", 1, Integer.MAX_VALUE);
        final long seed = parseLongOption(required(options, "seed"), "--seed");
        final PolicyPatch cli = ScenarioIO.policyPatchFromOptions(options.get("stance"), options.get("time-limit"),
                options.get("bow-range"), options.get("bow-interval-ticks"), options.get("bow-full-draw-ticks"),
                options.get("bow-hold-ticks"), options.get("bow-aim"), options.get("bow-main-hit"),
                options.get("max-combo"), options.get("durability"), options.get("armor-impact-rank"),
                options.get("armor-impact-chance"));

        final Scenario a = ScenarioIO.readScenario(Path.of(aPath), tuning);
        final Scenario b = ScenarioIO.readScenario(Path.of(bPath), tuning);
        final DuelPolicy policy = cli.apply(a.patch().merge(b.patch()).apply(DuelPolicy.DEFAULT));
        final SetupSpace space = new SetupSpace(tuning);
        space.validateMatchup(a.setup(), b.setup());

        final var result = new Matchup(tuning, policy, new CombatResolver(), threads)
                .runDetailed(a.setup(), b.setup(), trials, seed);
        final WinRate rate = result.rate();
        printHeader(out, "Matchup");
        out.println("A: " + a.name());
        out.println("B: " + b.name());
        out.println("Trials: " + trials);
        out.println("Seed: " + seed);
        out.println("Time cap: " + policy.timeLimitTicks() + " ticks");
        out.println("Policy: " + ScenarioIO.policySummary(policy));
        printSlotCap(out, tuning);
        out.println("Inactive conditional effects: " + ScenarioIO.conditionalSummary(policy));
        out.println("Wins A: " + rate.winsA() + ", Wins B: " + rate.winsB() + ", Draws: " + rate.draws());
        out.println("Losses A: " + rate.winsB() + ", Losses B: " + rate.winsA());
        out.printf(Locale.ROOT, "Rates: pWinA=%.6f pWinB=%.6f pDraw=%.6f scoreA=%.6f scoreB=%.6f%n",
                rate.pWinA(), rate.pWinB(), rate.pDraw(), rate.scoreA(), rate.scoreB());
        out.printf(Locale.ROOT, "Result: winsA=%d lossesA=%d draws=%d winsB=%d lossesB=%d pWinA=%.6f pWinB=%.6f pDraw=%.6f scoreA=%.6f scoreB=%.6f%n",
                rate.winsA(), rate.winsB(), rate.draws(), rate.winsB(), rate.winsA(),
                rate.pWinA(), rate.pWinB(), rate.pDraw(), rate.scoreA(), rate.scoreB());
        printModel(out);
        out.printf(Locale.ROOT, "Draw split: timeouts=%d doubleKOs=%d%n", result.timeouts(), result.doubleKos());
        printFighterMetrics(out, "A", result.a());
        printFighterMetrics(out, "B", result.b());
        return 0;
    }

    private static void printFighterMetrics(final PrintStream out, final String side, final Matchup.FighterMetrics metrics) {
        out.printf(Locale.ROOT, "Closeness %s (mean/min/max): minOpponentHp=%s damageDealt=%s timeoutHp=%s killTicks=%s%n",
                side, formatStats(metrics.minOpponentHp()), formatStats(metrics.damageDealt()),
                formatStats(metrics.timeoutHp()), formatStats(metrics.killTicks()));
    }

    private static String formatStats(final Matchup.Stats stats) {
        return stats.count() == 0 ? "n/a" : String.format(Locale.ROOT, "%.6f/%.6f/%.6f",
                stats.mean(), stats.min(), stats.max());
    }

    private static int balance(final String[] args, final PrintStream out, final SimTuning defaults) throws IOException {
        final Map<String, String> options = parseOptions(args, Set.of(
                "out", "trials", "seed", "threads", "search-budget", "search-trials", "pair-trials", "examples", "ce-slot-cap"));
        final SimTuning tuning = slotCap(options, defaults, defaults.ceBaseSlotCap());
        final int threads = parseThreads(options);
        final int trials = options.containsKey("trials")
                ? parseIntegerOption(options.get("trials"), "--trials", 1, Integer.MAX_VALUE) : BalanceConfig.DEFAULT_TRIALS;
        final long seed = options.containsKey("seed") ? parseLongOption(options.get("seed"), "--seed") : BalanceConfig.DEFAULT_SEED;
        final int budget = options.containsKey("search-budget")
                ? parseIntegerOption(options.get("search-budget"), "--search-budget", 0, Integer.MAX_VALUE)
                : BalanceConfig.DEFAULT_SEARCH_BUDGET;
        final int searchTrials = options.containsKey("search-trials")
                ? parseIntegerOption(options.get("search-trials"), "--search-trials", 1, Integer.MAX_VALUE)
                : BalanceConfig.DEFAULT_SEARCH_TRIALS;
        final int pairTrials = options.containsKey("pair-trials")
                ? parseIntegerOption(options.get("pair-trials"), "--pair-trials", 0, Integer.MAX_VALUE)
                : BalanceConfig.DEFAULT_PAIR_TRIALS;
        final Path examples = options.containsKey("examples") ? Path.of(options.get("examples"))
                : Files.isDirectory(Path.of("paper", "sim-examples")) ? Path.of("paper", "sim-examples") : Path.of("sim-examples");
        final Path dir = Path.of(options.getOrDefault("out", "reports/balance"));
        final var config = new BalanceConfig(trials, seed, threads, budget, searchTrials, pairTrials, examples, dir);
        printHeader(out, "Balance");
        out.println("Trials per matchup: " + trials);
        out.println("Seed: " + seed);
        out.println("Search budget: " + budget + " (trials " + searchTrials + ")");
        out.println("Pair trials per matchup: " + pairTrials);
        out.println("Examples: " + examples);
        printSlotCap(out, tuning);
        BalanceAnalysis.run(tuning, config, out);
        out.println("Report written to " + dir.resolve("report.md"));
        printModel(out);
        return 0;
    }

    private static int search(final String[] args, final PrintStream out, final SimTuning defaults) throws IOException {
        final Map<String, String> options = parseOptions(args, Set.of(
                "field", "strategy", "budget", "trials", "seed", "start", "out", "threads", "ce-slot-cap"));
        final SimTuning tuning = slotCap(options, defaults, defaults.ceMaxSlotCap());
        final int threads = parseThreads(options);
        final Path fieldPath = Path.of(required(options, "field"));
        final Strategy strategy = parseStrategy(options.getOrDefault("strategy", "both"));
        final int budget = parseIntegerOption(required(options, "budget"), "--budget", 1, Integer.MAX_VALUE);
        final int trials = parseIntegerOption(required(options, "trials"), "--trials", 1, Integer.MAX_VALUE);
        final long seed = parseLongOption(required(options, "seed"), "--seed");
        final Path outPath = Path.of(required(options, "out"));
        final Field field = ScenarioIO.readField(fieldPath, tuning);
        final Setup start = options.containsKey("start")
                ? ScenarioIO.readSetup(Path.of(options.get("start")), tuning) : null;
        final SearchConfig config = new SearchConfig(strategy, budget, trials, seed,
                field.entries().stream().map(FieldEntry::setup).toList(), start, field.policy(), threads);
        final SearchResult result = SetupSearch.run(new SetupSpace(tuning), config,
                SetupSearch.matchups(tuning, field.policy(), threads));
        ScenarioIO.writeSetup(outPath, "best", result.best(), field.policy());

        printHeader(out, "Search");
        out.println("Strategy: " + strategy.name());
        out.println("Budget: " + budget);
        out.println("Trials per matchup: " + trials);
        out.println("Seed: " + seed);
        out.println("Field: " + field.name() + " (" + field.entries().size() + " setups)");
        out.println("Policy: " + ScenarioIO.policySummary(field.policy()));
        printSlotCap(out, tuning);
        out.println("Inactive conditional effects: " + ScenarioIO.conditionalSummary(field.policy()));
        out.printf(Locale.ROOT, "Worst-case score: %.6f%n", result.score());
        out.println("Evaluations: " + result.evaluations());
        out.println("Steps: " + result.steps());
        out.println("Best setup: " + summarize(result.best()));
        out.println("Opponents:");
        for (int i = 0; i < field.entries().size(); i++) {
            final FieldEntry entry = field.entries().get(i);
            final WinRate rate = result.opponents().get(i).rate();
            out.printf(Locale.ROOT, "  vs %s: winsA=%d lossesA=%d draws=%d winsB=%d lossesB=%d pWinA=%.6f pWinB=%.6f pDraw=%.6f scoreA=%.6f%n",
                    entry.name(), rate.winsA(), rate.winsB(), rate.draws(), rate.winsB(), rate.winsA(),
                    rate.pWinA(), rate.pWinB(), rate.pDraw(), rate.scoreA());
        }
        out.println("Best setup written.");
        printModel(out);
        return 0;
    }

    private static int compare(final String[] args, final PrintStream out, final SimTuning defaults,
                               final Path resourcesDir) throws IOException {
        final Map<String, String> options = parseOptions(args,
                Set.of("spec", "id", "root", "threads", "ce-slot-cap", "force"), Set.of("force"));
        final int threads = parseThreads(options);
        final Path specPath = Path.of(required(options, "spec"));
        final Path root = Path.of(options.getOrDefault("root", "reports/comparisons"));
        final String requestedId = options.containsKey("id") ? options.get("id") : null;
        if (requestedId != null && !requestedId.matches("[A-Za-z0-9][A-Za-z0-9._-]*")) {
            throw new IllegalArgumentException("invalid --id '" + requestedId
                    + "' (expected letters, digits, '.', '_' or '-')");
        }
        final Integer capOverride = options.containsKey("ce-slot-cap")
                ? parseIntegerOption(options.get("ce-slot-cap"), "--ce-slot-cap", 0, defaults.ceMaxSlotCap()) : null;
        final boolean force = options.containsKey("force") && parseFlag(options.get("force"));
        final CompareSpec spec = CompareSpec.read(specPath, defaults, capOverride);
        return CompareRun.run(spec, specPath, defaults, resourcesDir, root, requestedId, threads, force, out);
    }

    private static int compareLog(final String[] args, final PrintStream out, final Path resourcesDir)
            throws IOException {
        final Map<String, String> options = parseOptions(args, Set.of("root"));
        final Path root = Path.of(options.getOrDefault("root", "reports/comparisons"));
        final String current = CompareLog.tuningFingerprint(resourcesDir);
        final List<CompareLog.Entry> entries = CompareLog.read(root);
        out.println("Comparison log: " + root.resolve("LOG.tsv").toString().replace('\\', '/'));
        out.println("Current tuning fingerprint: " + current);
        if (entries.isEmpty()) {
            out.println("No comparisons logged.");
            return 0;
        }
        int stale = 0;
        int known = 0;
        for (final CompareLog.Entry entry : entries) {
            final String flag;
            if (!entry.fingerprintKnown()) {
                flag = "n/a";
            } else {
                known++;
                if (entry.tuningFingerprint().equals(current)) {
                    flag = "ok";
                } else {
                    flag = "STALE";
                    stale++;
                }
            }
            out.println("[" + flag + "] id=" + entry.id()
                    + " | date=" + entry.date()
                    + " | status=" + entry.status()
                    + " | spec=" + entry.spec()
                    + " | trials=" + entry.trials() + "/" + entry.baselineTrials() + "/" + entry.mirrorTrials()
                    + " | seed=" + entry.seed()
                    + " | fingerprint=" + entry.tuningFingerprint()
                    + " | output=" + entry.output());
            out.println("    " + entry.headline());
        }
        out.println("Entries: " + entries.size() + ", fingerprinted: " + known + ", stale: " + stale);
        return 0;
    }

    private static boolean parseFlag(final String raw) {
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes" -> true;
            case "false", "off", "no" -> false;
            default -> throw new IllegalArgumentException("expected true or false but found '" + raw + "'");
        };
    }

    private static String summarize(final Setup setup) {
        int enchantCount = setup.weapon().enchants().size();
        int pieces = 0;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final ArmorPiece piece = setup.armor().get(slot);
            if (piece != null) {
                pieces++;
                enchantCount += piece.enchants().size();
            }
        }
        return "weapon=" + setup.weapon().type().name()
                + " level=" + setup.weapon().vanillaLevel()
                + " gear-set=" + (setup.gearSet() == null ? "none" : setup.gearSet())
                + " armor-pieces=" + pieces
                + " enchants=" + enchantCount;
    }

    private static void printHeader(final PrintStream out, final String title) {
        out.println(title);
    }

    private static void printModel(final PrintStream out) {
        out.println("Model: " + ScenarioIO.MODEL_VERSION);
        out.println("Roster: " + String.join(", ", SetupSpace.roster()));
    }

    private static SimTuning slotCap(final Map<String, String> options, final SimTuning tuning, final int fallback) {
        final String raw = options.get("ce-slot-cap");
        return tuning.withCeSlotCap(raw == null ? fallback
                : parseIntegerOption(raw, "--ce-slot-cap", 0, tuning.ceMaxSlotCap()));
    }

    private static void printSlotCap(final PrintStream out, final SimTuning tuning) {
        out.println("CE slots per item: " + tuning.ceSlotCap() + " (base " + tuning.ceBaseSlotCap()
                + ", Slot Crystal max " + tuning.ceMaxSlotCap() + ")");
    }

    /** {@code --threads}: worker count (default: available processors). Never changes a result. */
    private static int parseThreads(final Map<String, String> options) {
        final String raw = options.get("threads");
        return raw == null ? Parallel.defaultThreads() : parseIntegerOption(raw, "--threads", 1, Parallel.MAX_THREADS);
    }

    private static Strategy parseStrategy(final String raw) {
        final String normalized = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "random" -> Strategy.RANDOM;
            case "hill-climb", "hill_climb" -> Strategy.HILL_CLIMB;
            case "both" -> Strategy.BOTH;
            default -> throw new IllegalArgumentException("invalid --strategy '" + raw
                    + "' (expected random|hill-climb|both)");
        };
    }

    private static Map<String, String> parseOptions(final String[] args, final Set<String> allowed) {
        return parseOptions(args, allowed, Set.of());
    }

    /** Boolean flags may be written bare ({@code --force}), as {@code --force=true}, or with a following value. */
    private static Map<String, String> parseOptions(final String[] args, final Set<String> allowed,
                                                    final Set<String> flags) {
        final Map<String, String> options = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            final String arg = args[i];
            if (!arg.startsWith("--") || arg.length() == 2) {
                throw new IllegalArgumentException("unexpected argument '" + arg + "'");
            }
            final String key;
            final String value;
            final int equals = arg.indexOf('=');
            if (equals >= 0) {
                key = arg.substring(2, equals);
                value = arg.substring(equals + 1);
            } else {
                key = arg.substring(2);
                if (flags.contains(key) && (i + 1 >= args.length || args[i + 1].startsWith("--"))) {
                    value = "true";
                } else {
                    if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                        throw new IllegalArgumentException("option --" + key + " requires a value");
                    }
                    value = args[++i];
                }
            }
            if (!allowed.contains(key)) throw new IllegalArgumentException("unknown option --" + key);
            if (options.putIfAbsent(key, value) != null) throw new IllegalArgumentException("duplicate option --" + key);
        }
        return options;
    }

    private static String required(final Map<String, String> options, final String key) {
        final String value = options.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("missing required option --" + key);
        return value;
    }

    private static int parseIntegerOption(final String raw, final String name, final int min, final int max) {
        try {
            final long value = Long.parseLong(raw.trim());
            if (value < min || value > max) {
                throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "]");
            }
            return (int) value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(name + " must be an integer, got '" + raw + "'");
        }
    }

    private static long parseLongOption(final String raw, final String name) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(name + " must be an integer, got '" + raw + "'");
        }
    }

    private static Path findResourcesDir() {
        final Path[] candidates = {Path.of("paper", "src", "main", "resources"), Path.of("src", "main", "resources")};
        for (final Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("Enchantments.yml"))) return candidate;
        }
        throw new IllegalStateException("cannot locate simulator resources: run from the repository root or the paper module");
    }

    private static String message(final Exception ex) {
        final String text = ex.getMessage();
        return text == null || text.isBlank() ? ex.getClass().getSimpleName() : text;
    }

    /** Kept for the early build-probe test; it calls the real shared Strength helper. */
    static double strengthProbe() {
        return StrengthDamage.strengthDamage(10.0, 2, 1.0);
    }
}
