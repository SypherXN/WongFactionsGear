package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.Matchup.DetailedResult;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType.Kind;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static dev.sypherxn.customenchantments.sim.OptimizedLoadoutProbe.*;
import static java.nio.file.StandardOpenOption.APPEND;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * One-off per-gear-set study: for each configured set and each of the seven lanes, search the best constrained
 * 9-enchant build with the set held fixed, then round-robin the rank-one builds of all sets inside every lane.
 * Rules and pools mirror {@link ConstrainedLoadoutProbe}; only the gear set is frozen. Gated by GS_RUN / GS_H2H.
 */
class GearsetLoadoutProbe {
    private static final Path PRIOR_FIELDS = root().resolve("reports/optimized-loadouts/fields");
    private static final Path PRIOR_BUILDS = root().resolve(env("GS_PRIOR", "reports/optimized-loadouts-720s"));
    private static final Path RESULT = root().resolve(env("GS_OUT", "reports/optimized-gearsets-720s"));
    private static final Path RESOURCES = root().resolve("paper/src/main/resources");
    private static final int TIME_LIMIT = Integer.parseInt(env("GS_TICKS", "14400"));
    private static final DuelPolicy POLICY = new DuelPolicy(DuelPolicy.DEFAULT.stance(), DuelPolicy.DEFAULT.bow(), TIME_LIMIT);
    private static final int STEPS = Integer.parseInt(env("GS_STEPS", "32")), CLIMB_TRIALS = 48, SELECT_TRIALS = 240;
    private static final int FINAL_TRIALS = Integer.parseInt(env("GS_FINAL", "768")), SHORTLIST = 2;
    private static final int H2H_TRIALS = Integer.parseInt(env("GS_H2H_TRIALS", "768"));
    private static final long CLIMB_SEED = 24020261216L, SELECT_SEED = CLIMB_SEED + 1, FINAL_SEED = CLIMB_SEED + 2;
    private static final long H2H_SEED = CLIMB_SEED + 3;
    private static final int HEAD = 1, FEET = 4;
    private static final Map<String, Integer> ONCE = Map.of("Clarity", 3, "Obsidianshield", 1, "Overload", 5);
    private static final Map<String, Integer> FIXED = Map.of("Gears", 3, "Rocket Escape", 3, "Drunk", 3);
    private static final Set<String> BOW_ONLY = Set.of("Heavy", "Arrow Deflect", "Marksman", "Creeper Armor");
    private static final Set<String> NOT_BOW = Set.of("Armored", "Tank", "Valor", "Drunk", "Cyborg", "Voodoo",
            "Poisoned", "Cactus", "Stormcaller", "Molten", "Wither", "Enlightened", "Diminish", "Crouch", "Dodge",
            "Death God", "Blood Lust", "Intimidate", "Acid Rain", "Radiant", "Destruction", "Plague Carrier", "Quickdraw");
    /** Cheap lanes first so partial results cover as many lanes as possible. */
    private static final List<Lane> ORDER = List.of(AA, AS, SA, SS, G_AXE, G_SWORD, G_BOW);
    private final SimTuning tuning = SimTuning.load(RESOURCES).withCeSlotCap(CAP);
    private final SetupSpace space = new SetupSpace(tuning);
    private final List<String> sets = tuning.gearSetIds().stream().sorted().toList();

    GearsetLoadoutProbe() throws IOException {}

    private boolean allowed(Lane lane, int item, String name) {
        if (EnchantAudit.INERT.containsKey(name) || EnchantAudit.EXCLUDED.containsKey(name)
                || ONCE.containsKey(name) || FIXED.containsKey(name)) return false;
        if (name.equals("Blizzard") || name.equals("Sand Storm") || (name.equals("Hell Forged") && item == 0)) return false;
        if (lane.bow()) return !NOT_BOW.contains(name);
        return !BOW_ONLY.contains(name)
                && !(lane.target() == Kind.SWORD && (name.equals("Tank") || name.equals("Barbarian")))
                && !(lane.target() == Kind.AXE && (name.equals("Armored") || name.equals("Insanity")))
                && !(name.equals("Valor") && lane.own().kind() != Kind.SWORD);
    }

    private List<List<String>> pools(Lane lane) {
        Setup blank = candVanilla(new Setup(new Weapon(lane.own())));
        List<Setup> neighbors = space.neighbors(blank);
        return IntStream.range(0, 5).mapToObj(idx -> neighbors.stream()
                .map(s -> item(s, idx)).filter(m -> m.size() == 1).map(m -> m.keySet().iterator().next())
                .filter(name -> allowed(lane, idx, name)).distinct().sorted().toList()).toList();
    }

    private boolean speed(Setup s) {
        return space.gearEffects(s).potions().stream().anyMatch(p -> p.type().equals("SPEED") && p.level() > 0);
    }

    private Map<String, Integer> fixed(Lane lane, Setup s, int idx) {
        if (idx == HEAD && !lane.bow()) return Map.of("Drunk", FIXED.get("Drunk"));
        if (idx != FEET) return Map.of();
        return speed(s) ? Map.of("Rocket Escape", FIXED.get("Rocket Escape"))
                : Map.of("Rocket Escape", FIXED.get("Rocket Escape"), "Gears", FIXED.get("Gears"));
    }

    private static <V> V pick(List<V> choices, SplittableRandom rng) {
        return choices.get(rng.nextInt(choices.size()));
    }

    private static List<String> optional(Map<String, Integer> enchants) {
        return enchants.keySet().stream().filter(k -> !ONCE.containsKey(k) && !FIXED.containsKey(k)).toList();
    }

    private static boolean supported(Map<String, Integer> enchants, String name) {
        return switch (name) {
            case "Deep Wounds", "Devour" -> enchants.containsKey("Bleed");
            case "Virus" -> enchants.containsKey("Poison Shot") || enchants.containsKey("Venom");
            default -> true;
        };
    }

    private void fill(Map<String, Integer> enchants, List<String> pool, SplittableRandom rng) {
        while (enchants.size() > CAP) enchants.remove(pick(optional(enchants), rng));
        enchants.keySet().removeIf(k -> !supported(enchants, k));
        while (enchants.size() < CAP) {
            List<String> free = pool.stream().filter(k -> !enchants.containsKey(k))
                    .filter(k -> supported(enchants, k)).toList();
            if (free.isEmpty()) throw new IllegalStateException("pruned item cannot fill " + CAP + " slots: " + pool);
            String add = pick(free, rng);
            enchants.put(add, tuning.enchant(add).maxLevel());
        }
    }

    /** Adapts any seed to the fixed target set (required boots enchants follow the set's Speed). */
    private Setup repair(Lane lane, String set, Setup seed, List<List<String>> pools, SplittableRandom rng) {
        Setup s = candVanilla(seed.withGearSet(set));
        List<Map<String, Integer>> maps = IntStream.range(0, 5)
                .<Map<String, Integer>>mapToObj(i -> new TreeMap<>()).toList();
        for (int idx = 0; idx < maps.size(); idx++) {
            Map<String, Integer> enchants = maps.get(idx);
            for (String name : pools.get(idx)) {
                Integer original = item(s, idx).get(name);
                if (original != null) enchants.put(name, original);
            }
            enchants.putAll(fixed(lane, s, idx));
        }
        for (String name : ONCE.keySet().stream().sorted().toList()) {
            List<Integer> worn = IntStream.rangeClosed(1, FEET).filter(i -> item(s, i).containsKey(name)).boxed().toList();
            int idx = worn.isEmpty() ? 1 + rng.nextInt(FEET) : pick(worn, rng);
            maps.get(idx).put(name, ONCE.get(name));
        }
        Setup result = s;
        for (int idx = 0; idx < maps.size(); idx++) {
            fill(maps.get(idx), pools.get(idx), rng);
            result = withItem(result, idx, maps.get(idx));
        }
        return checked(lane, set, result, pools);
    }

    /** Same moves as the constrained probe minus the gear-set swap: the set never changes. */
    private Setup neighbor(Lane lane, String set, Setup s, List<List<String>> pools, SplittableRandom rng) {
        int roll = 12 + rng.nextInt(88);
        int idx = rng.nextInt(5);
        if (roll < 20 && idx > 0) {
            var from = new TreeMap<>(item(s, idx));
            List<String> movable = from.keySet().stream().filter(ONCE::containsKey).toList();
            if (!movable.isEmpty()) {
                int dest = 1 + (idx - 1 + 1 + rng.nextInt(FEET - 1)) % FEET;
                var to = new TreeMap<>(item(s, dest));
                String name = pick(movable, rng);
                to.put(name, from.remove(name));
                fill(to, pools.get(dest), rng);
                fill(from, pools.get(idx), rng);
                return checked(lane, set, withItem(withItem(s, dest, to), idx, from), pools);
            }
        }
        var enchants = new TreeMap<>(item(s, idx));
        String drop = pick(optional(enchants), rng);
        if (roll < 43) {
            int max = tuning.enchant(drop).maxLevel(), level = enchants.get(drop);
            enchants.put(drop, level == 1 ? Math.min(2, max) : level == max ? max - 1 : level + (rng.nextBoolean() ? 1 : -1));
        } else {
            List<String> free = pools.get(idx).stream().filter(k -> !enchants.containsKey(k)).toList();
            if (!free.isEmpty()) {
                String add = pick(free, rng);
                int max = tuning.enchant(add).maxLevel();
                enchants.remove(drop);
                enchants.put(add, rng.nextInt(4) == 0 ? 1 + rng.nextInt(max) : max);
            }
        }
        if (enchants.keySet().stream().anyMatch(k -> !supported(enchants, k))) return s;
        return checked(lane, set, withItem(s, idx, enchants), pools);
    }

    private Setup checked(Lane lane, String set, Setup s, List<List<String>> pools) {
        space.validate(s);
        assertTrue(space.fullSlots(s), "all five items must carry nine distinct CEs");
        assertEquals(set, s.gearSet());
        assertEquals(lane.own(), s.weapon().type());
        assertEquals(candVanilla(s), s);
        assertTrue(s.armor().values().stream().noneMatch(p -> p.material() == ArmorMaterial.DIAMOND));
        assertTrue(s.armor().values().stream().allMatch(p -> p.material() == ArmorMaterial.GEAR_SET));
        var weapon = item(s, 0);
        assertTrue(weapon.keySet().stream().allMatch(k -> supported(weapon, k)));
        for (int idx = 0; idx < pools.size(); idx++) {
            var required = fixed(lane, s, idx);
            var actual = item(s, idx);
            assertEquals(CAP, actual.size());
            assertTrue(actual.entrySet().containsAll(required.entrySet()), "missing max-level placement: " + required);
            for (String name : actual.keySet()) {
                assertTrue(required.containsKey(name) || (idx > 0 && ONCE.containsKey(name))
                        || pools.get(idx).contains(name), "disallowed on " + lane.id() + " item " + idx + ": " + name);
                if ("Rage".equals(name)) assertTrue(idx == 0 && lane.own().kind() == Kind.SWORD);
            }
        }
        // Gears exactly once on boots, and only when the set does not grant Speed.
        assertEquals(!speed(s), item(s, FEET).containsKey("Gears"));
        for (int idx = 0; idx < 5; idx++) if (idx != FEET) assertFalse(item(s, idx).containsKey("Gears"));
        assertEquals(!lane.bow(), item(s, HEAD).containsKey("Drunk"));
        ONCE.forEach((name, level) -> assertEquals(List.of(level), s.armor().values().stream()
                .map(p -> p.enchants().get(name)).filter(Objects::nonNull).toList(), name));
        return s;
    }

    private record Score(int worst, int total, DetailedResult[] cells) {}
    private record Candidate(Setup setup, String source) {}
    private record RankedCandidate(Candidate candidate, Score score) {}
    private static final Comparator<Score> RANK = Comparator.comparingInt(Score::worst).thenComparingInt(Score::total);

    private static int points(DetailedResult result) {
        return 2 * result.rate().winsA() + result.rate().draws();
    }

    private static long trialSeed(long phaseSeed, Opp opp) {
        return phaseSeed + (opp.kind() + "/" + opp.name()).hashCode();
    }

    private Score evaluate(Matchup matchup, Setup s, List<Opp> field, int trials, long seed, int[] order, int threshold) {
        DetailedResult[] cells = new DetailedResult[field.size()];
        int worst = 2 * trials, total = 0;
        for (int i : order) {
            Opp opp = field.get(i);
            var r = matchup.runDetailed(s, opp.s(), trials, trialSeed(seed, opp));
            cells[i] = r;
            worst = Math.min(worst, points(r));
            if (worst < threshold) return null; // no remaining opponent can raise the minimum
            total += points(r);
        }
        return new Score(worst, total, cells);
    }

    private List<RankedCandidate> rank(Matchup matchup, List<Candidate> candidates, List<Opp> field, int trials, long seed) {
        return candidates.stream().map(c -> new RankedCandidate(c,
                        evaluate(matchup, c.setup(), field, trials, seed, natural(field.size()), 0)))
                .sorted(Comparator.comparing(RankedCandidate::score, RANK).reversed()).toList();
    }

    private Candidate climb(Lane lane, String set, Matchup matchup, Candidate start, List<Opp> field,
                            List<List<String>> pools, SplittableRandom rng) {
        Setup best = start.setup();
        Score score = evaluate(matchup, best, field, CLIMB_TRIALS, CLIMB_SEED, natural(field.size()), 0);
        int[] order = natural(field.size());
        Set<Setup> seen = new LinkedHashSet<>();
        seen.add(best);
        for (int attempt = 0, visited = 0; attempt < 4 * STEPS && visited < STEPS; attempt++) {
            Setup next = neighbor(lane, set, best, pools, rng);
            if (!seen.add(next)) continue;
            visited++;
            Score newer = evaluate(matchup, next, field, CLIMB_TRIALS, CLIMB_SEED, order, score.worst());
            if (newer != null && RANK.compare(newer, score) >= 0) {
                best = next;
                score = newer;
                order = IntStream.range(0, field.size()).boxed()
                        .sorted(Comparator.comparingInt(i -> points(newer.cells()[i]))).mapToInt(i -> i).toArray();
            }
        }
        return new Candidate(best, start.source() + "-climb");
    }

    private List<Opp> priorField(Lane lane, boolean holdout) throws IOException {
        String file = holdout ? "holdout-" + lane.cat() + "-h2.yml" : "field-" + lane.cat() + "-r2.yml";
        return ScenarioIO.readField(PRIOR_FIELDS.resolve(file), tuning).entries().stream()
                .filter(e -> lane.target() == null || e.setup().weapon().type().kind() == lane.target())
                .map(e -> new Opp(e.name(), e.setup(), holdout ? "holdout" : "train")).toList();
    }

    private static String row(Object... values) {
        return String.join("\t", Stream.of(values).map(Object::toString).toList()) + "\n";
    }

    private static long elapsed(long startNs) {
        return (System.nanoTime() - startNs) / 1_000_000_000;
    }

    private void replay(Path file, Path opponent, DetailedResult result, long seed, int threads) {
        var buffer = new ByteArrayOutputStream();
        try (var log = new PrintStream(buffer)) {
            int status = SimMain.run(new String[]{"matchup", "--a", file.toString(), "--b", opponent.toString(),
                    "--trials", Integer.toString(FINAL_TRIALS), "--seed", Long.toString(seed),
                    "--time-limit", Integer.toString(TIME_LIMIT), "--ce-slot-cap", "9", "--threads", Integer.toString(threads)},
                    log, log, RESOURCES);
            assertEquals(0, status, buffer::toString);
            var r = result.rate();
            assertTrue(buffer.toString().contains("Wins A: " + r.winsA() + ", Wins B: " + r.winsB() + ", Draws: " + r.draws()),
                    buffer::toString);
        }
    }

    private void writeCombo(Lane lane, String set, Matchup matchup, List<Opp> field, List<RankedCandidate> finalists,
                            List<List<String>> pools) throws IOException {
        Opp replayOpp = field.get(0);
        Path opponent = RESULT.resolve("replay/" + lane.id() + "-opponent.yml");
        if (!Files.exists(opponent)) ScenarioIO.writeSetup(opponent, replayOpp.name(), replayOpp.s(), POLICY);
        for (int i = 0; i < finalists.size(); i++) {
            var finalist = finalists.get(i);
            String name = set + "-" + lane.id() + "-rank" + (i + 1);
            Path p = RESULT.resolve("builds/" + name + ".yml");
            ScenarioIO.writeSetup(p, name, finalist.candidate().setup(), POLICY);
            var reloaded = ScenarioIO.readScenario(p, tuning);
            assertEquals(POLICY, reloaded.policy());
            assertEquals(finalist.candidate().setup(), checked(lane, set, reloaded.setup(), pools));
            var score = finalist.score();
            replay(p, opponent, score.cells()[0], trialSeed(FINAL_SEED, replayOpp), matchup.threads());
            int hardest = 0, draws = 0, timeouts = 0;
            for (int j = 0; j < field.size(); j++) {
                var cell = score.cells()[j];
                var r = cell.rate();
                Opp opp = field.get(j);
                if (points(cell) < points(score.cells()[hardest])) hardest = j;
                draws += r.draws();
                timeouts += cell.timeouts();
                Files.writeString(RESULT.resolve("score-matrix.tsv"), row(lane.id(), set, i + 1, opp.kind(), opp.name(),
                        opp.s().weapon().type().kind(), trialSeed(FINAL_SEED, opp), FINAL_TRIALS, r.winsA(), r.winsB(),
                        r.draws(), cell.timeouts(), r.scoreA(), r.pDraw()), APPEND);
            }
            double n = (double) FINAL_TRIALS * field.size();
            Files.writeString(RESULT.resolve("finalists-summary.tsv"), row(lane.id(), set, i + 1,
                    finalist.candidate().source(), score.worst() / (2.0 * FINAL_TRIALS), field.get(hardest).name(),
                    score.total() / (2 * n), draws / n, timeouts / n, "ok", true), APPEND);
        }
    }

    @Test
    void constraintsSurviveRepairsAndNeighborsForEverySet() {
        assertEquals(Set.of("grinder", "phantom", "ranger", "traveller", "yeti", "yijki"), Set.copyOf(sets));
        assertEquals(Set.of("phantom", "ranger"), sets.stream()
                .filter(id -> speed(candVanilla(new Setup(new Weapon(G_SWORD.own()))).withGearSet(id)))
                .collect(java.util.stream.Collectors.toSet()));
        for (Lane lane : ALL) {
            var pools = pools(lane);
            var rng = new SplittableRandom(lane.id().hashCode());
            for (String set : sets) {
                Setup s = repair(lane, set, new Setup(new Weapon(lane.own())), pools, rng);
                for (int j = 0; j < 32; j++) s = neighbor(lane, set, s, pools, rng);
                assertEquals(set, s.gearSet());
            }
        }
    }

    private static boolean wanted(String env, String id) {
        String v = System.getenv(env);
        return v == null || v.isBlank() || Set.of(v.split(",")).contains(id);
    }

    @Test
    void study() throws IOException {
        boolean search = "1".equals(System.getenv("GS_RUN"));
        boolean h2h = search || "1".equals(System.getenv("GS_H2H"));
        assumeTrue(h2h, "set GS_RUN=1 (search + head-to-head) or GS_H2H=1 (head-to-head only)");
        EnchantAudit.validate(tuning);
        long startNs = System.nanoTime();
        var matchup = new Matchup(tuning, POLICY, new CombatResolver(), Integer.parseInt(env("GS_THREADS", "32")));
        Files.createDirectories(RESULT.resolve("builds"));
        Files.createDirectories(RESULT.resolve("replay"));
        if (search) search(matchup);
        if (h2h) headToHead(matchup);
        Files.writeString(RESULT.resolve("runtime.tsv"), row("total-this-run", "-", elapsed(startNs), "-", "-"), APPEND);
    }

    private void init(Path file, String header) throws IOException {
        if (!"1".equals(System.getenv("GS_RESUME")) || !Files.exists(file)) Files.writeString(file, header);
    }

    private void search(Matchup matchup) throws IOException {
        init(RESULT.resolve("finalists-summary.tsv"), row("lane", "set", "rank", "source", "worst", "worstOpponent",
                "mean", "drawFraction", "timeoutFraction", "audit", "cliReplay"));
        init(RESULT.resolve("score-matrix.tsv"), row("lane", "set", "rank", "field", "opponent", "opponentWeapon", "seed",
                "trials", "W", "L", "D", "timeouts", "score", "drawFraction"));
        init(RESULT.resolve("runtime.tsv"), row("lane", "set", "seconds", "trainOpponents", "holdoutOpponents"));
        Files.writeString(RESULT.resolve("pools.tsv"), row("lane", "item", "allowedOptional", "required"));
        for (Lane lane : ALL) {
            var pools = pools(lane);
            for (int i = 0; i < pools.size(); i++) {
                String required = i == 0 ? "" : "Clarity III, Obsidianshield I, Overload V (each on exactly one armor item)";
                if (i == HEAD && !lane.bow()) required += "; Drunk III";
                if (i == FEET) required += "; Rocket Escape III; Gears III unless set grants Speed";
                Files.writeString(RESULT.resolve("pools.tsv"), row(lane.id(), i == 0 ? "weapon"
                        : Setup.ArmorSlot.values()[i - 1], String.join(", ", pools.get(i)), required), APPEND);
            }
        }
        for (Lane lane : ORDER) {
            if (!wanted("GS_LANES", lane.id())) continue;
            var train = priorField(lane, false);
            var hold = priorField(lane, true);
            assertFalse(train.isEmpty());
            assertFalse(hold.isEmpty());
            var field = Stream.concat(train.stream(), hold.stream()).toList();
            var pools = pools(lane);
            for (String set : sets) {
                if (!wanted("GS_SETS", set)) continue;
                if ("1".equals(System.getenv("GS_RESUME")) && Files.exists(RESULT.resolve("builds/" + set + "-" + lane.id() + "-rank"
                        + SHORTLIST + ".yml"))) continue;
                long comboStart = System.nanoTime();
                var rng = new SplittableRandom(CLIMB_SEED + (set + "/" + lane.id()).hashCode());
                var starts = new ArrayList<Candidate>();
                for (int r = 1; r <= 2; r++) {
                    String name = lane.id() + "-rank" + r;
                    Setup prior = ScenarioIO.readSetup(PRIOR_BUILDS.resolve(name + ".yml"), tuning);
                    starts.add(new Candidate(repair(lane, set, prior, pools, rng), name + "-adapted"));
                }
                starts.add(new Candidate(repair(lane, set, new Setup(new Weapon(lane.own())), pools, rng), "random"));
                var candidates = new ArrayList<>(starts);
                for (Candidate s : starts) candidates.add(climb(lane, set, matchup, s, train, pools, rng));
                var seen = new LinkedHashSet<Setup>();
                candidates.removeIf(c -> !seen.add(c.setup()));
                var shortlisted = rank(matchup, candidates, train, SELECT_TRIALS, SELECT_SEED).stream().limit(SHORTLIST)
                        .map(RankedCandidate::candidate).toList();
                var finalists = rank(matchup, shortlisted, field, FINAL_TRIALS, FINAL_SEED);
                writeCombo(lane, set, matchup, field, finalists, pools);
                Files.writeString(RESULT.resolve("runtime.tsv"), row(lane.id(), set, elapsed(comboStart), train.size(),
                        hold.size()), APPEND);
                System.out.println("done " + lane.id() + "/" + set + " in " + elapsed(comboStart) + "s, "
                        + finalists.size() + " finalists");
            }
        }
    }

    private void headToHead(Matchup matchup) throws IOException {
        Path matrix = RESULT.resolve("h2h-matrix.tsv");
        Files.writeString(matrix, row("lane", "A", "B", "seed", "trials", "fwdW", "fwdL", "fwdD", "fwdTimeouts",
                "revW(B first)", "revL", "revD", "revTimeouts", "scoreA", "drawFraction", "verdict"));
        Files.writeString(RESULT.resolve("lane-standings.tsv"), row("lane", "set", "fieldWorst", "fieldMean",
                "fieldDraw", "fieldRank", "h2hPoints", "h2hWins", "h2hLosses", "h2hNearTies", "h2hRank"));
        Map<String, String[]> rankOne = new java.util.HashMap<>();
        for (String line : Files.readAllLines(RESULT.resolve("finalists-summary.tsv")).stream().skip(1).toList()) {
            String[] c = line.split("\t");
            if (c[2].equals("1")) rankOne.put(c[0] + "/" + c[1], c);
        }
        double decisive = 1.96 * 0.5 / Math.sqrt(2.0 * H2H_TRIALS);
        for (Lane lane : ORDER) {
            var pools = pools(lane);
            Map<String, Setup> builds = new TreeMap<>();
            for (String set : sets) {
                Path p = RESULT.resolve("builds/" + set + "-" + lane.id() + "-rank1.yml");
                if (!Files.exists(p)) continue;
                builds.put(set, checked(lane, set, ScenarioIO.readSetup(p, tuning), pools));
            }
            if (builds.size() < sets.size()) {
                System.out.println("skip h2h for incomplete lane " + lane.id());
                continue;
            }
            Map<String, double[]> tally = new TreeMap<>(); // points, wins, losses, nearTies
            sets.forEach(s -> tally.put(s, new double[4]));
            for (int i = 0; i < sets.size(); i++) {
                for (int j = i + 1; j < sets.size(); j++) {
                    String a = sets.get(i), b = sets.get(j);
                    long seed = H2H_SEED + (lane.id() + "/" + a + "/" + b).hashCode();
                    var fwd = matchup.runDetailed(builds.get(a), builds.get(b), H2H_TRIALS, seed);
                    var rev = matchup.runDetailed(builds.get(b), builds.get(a), H2H_TRIALS, seed);
                    double score = (fwd.rate().scoreA() + 1 - rev.rate().scoreA()) / 2;
                    double draw = (fwd.rate().pDraw() + rev.rate().pDraw()) / 2;
                    String verdict = Math.abs(score - 0.5) < decisive ? "near-tie" : score > 0.5 ? a : b;
                    var f = fwd.rate();
                    var r = rev.rate();
                    Files.writeString(matrix, row(lane.id(), a, b, seed, H2H_TRIALS, f.winsA(), f.winsB(), f.draws(),
                            fwd.timeouts(), r.winsA(), r.winsB(), r.draws(), rev.timeouts(), score, draw, verdict), APPEND);
                    tally.get(a)[0] += score;
                    tally.get(b)[0] += 1 - score;
                    if (verdict.equals("near-tie")) {
                        tally.get(a)[3]++;
                        tally.get(b)[3]++;
                    } else {
                        tally.get(verdict)[1]++;
                        tally.get(verdict.equals(a) ? b : a)[2]++;
                    }
                }
            }
            List<String> byField = sets.stream().sorted(Comparator
                    .comparingDouble((String s) -> Double.parseDouble(rankOne.get(lane.id() + "/" + s)[4]))
                    .thenComparingDouble(s -> Double.parseDouble(rankOne.get(lane.id() + "/" + s)[6])).reversed()).toList();
            List<String> byH2h = sets.stream().sorted(Comparator
                    .comparingDouble((String s) -> tally.get(s)[1] - tally.get(s)[2])
                    .thenComparingDouble(s -> tally.get(s)[0]).reversed()).toList();
            for (String set : sets) {
                String[] c = rankOne.get(lane.id() + "/" + set);
                var t = tally.get(set);
                Files.writeString(RESULT.resolve("lane-standings.tsv"), row(lane.id(), set, c[4], c[6], c[7],
                        byField.indexOf(set) + 1, t[0], (int) t[1], (int) t[2], (int) t[3], byH2h.indexOf(set) + 1), APPEND);
            }
        }
    }
}
