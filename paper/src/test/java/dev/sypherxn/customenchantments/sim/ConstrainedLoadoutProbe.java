package dev.sypherxn.customenchantments.sim;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.Matchup.DetailedResult;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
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

/** This study's constraints are intentionally separate from the general-purpose simulator search. */
class ConstrainedLoadoutProbe {
    private static final Path PRIOR = root().resolve("reports/optimized-loadouts");
    private static final Path RESULT = root().resolve(env("OL240_OUT", "reports/optimized-loadouts-240s"));
    private static final Path RESOURCES = root().resolve("paper/src/main/resources");
    private static final int TIME_LIMIT = Integer.parseInt(env("OL240_TICKS", "4800"));
    private static final DuelPolicy POLICY = new DuelPolicy(DuelPolicy.DEFAULT.stance(), DuelPolicy.DEFAULT.bow(), TIME_LIMIT);
    private static final int STEPS = 48, CLIMB_TRIALS = 48, SELECT_TRIALS = 240, FINAL_TRIALS = 768;
    private static final long CLIMB_SEED = 24020261216L, SELECT_SEED = CLIMB_SEED + 1, FINAL_SEED = CLIMB_SEED + 2;
    private static final int HEAD = 1, FEET = 4;
    private static final Map<String, Integer> ONCE = Map.of("Clarity", 3, "Obsidianshield", 1, "Overload", 5);
    private static final Map<String, Integer> FIXED = Map.of("Gears", 3, "Rocket Escape", 3, "Drunk", 3);
    private static final Set<String> BOW_ONLY = Set.of("Heavy", "Arrow Deflect", "Marksman", "Creeper Armor");
    private static final Set<String> NOT_BOW = Set.of("Armored", "Tank", "Valor", "Drunk", "Cyborg", "Voodoo",
            "Poisoned", "Cactus", "Stormcaller", "Molten", "Wither", "Enlightened", "Diminish", "Crouch", "Dodge",
            "Death God", "Blood Lust", "Intimidate", "Acid Rain", "Radiant", "Destruction", "Plague Carrier", "Quickdraw");
    private final SimTuning tuning = SimTuning.load(RESOURCES).withCeSlotCap(CAP);
    private final SetupSpace space = new SetupSpace(tuning);
    private final List<String> sets = Stream.concat(Stream.of((String) null), tuning.gearSetIds().stream().sorted()).toList();

    ConstrainedLoadoutProbe() throws IOException {}

    private boolean allowed(Lane lane, int item, String name) {
        if (EnchantAudit.INERT.containsKey(name) || EnchantAudit.EXCLUDED.containsKey(name)
                || ONCE.containsKey(name) || FIXED.containsKey(name)) return false; // mandatory slots handled separately
        // The simulator tracks worn armor durability only.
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

    private Setup repair(Lane lane, Setup seed, List<List<String>> pools, SplittableRandom rng) {
        Setup s = candVanilla(seed);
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
        return checked(lane, result, pools);
    }

    private Setup neighbor(Lane lane, Setup s, List<List<String>> pools, SplittableRandom rng) {
        int roll = rng.nextInt(100);
        int idx = rng.nextInt(5);
        if (roll < 12) {
            Setup changed = s.withGearSet(pick(sets, rng));
            if (speed(s) == speed(changed)) return checked(lane, changed, pools);
            var boots = new TreeMap<>(item(changed, FEET));
            boots.remove("Gears");
            boots.putAll(fixed(lane, changed, FEET));
            fill(boots, pools.get(FEET), rng);
            return checked(lane, withItem(changed, FEET, boots), pools);
        }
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
                return checked(lane, withItem(withItem(s, dest, to), idx, from), pools);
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
        return checked(lane, withItem(s, idx, enchants), pools);
    }

    private Setup checked(Lane lane, Setup s, List<List<String>> pools) {
        space.validate(s);
        assertTrue(space.fullSlots(s), "all five items must carry nine distinct CEs");
        assertEquals(lane.own(), s.weapon().type());
        assertEquals(candVanilla(s), s);
        assertTrue(s.armor().values().stream().noneMatch(p -> p.material() == ArmorMaterial.DIAMOND));
        var weapon = item(s, 0);
        assertTrue(weapon.keySet().stream().allMatch(k -> supported(weapon, k)));
        for (int idx = 0; idx < pools.size(); idx++) {
            var required = fixed(lane, s, idx);
            var actual = item(s, idx);
            assertTrue(actual.entrySet().containsAll(required.entrySet()), "missing max-level placement: " + required);
            for (String name : actual.keySet()) {
                assertTrue(required.containsKey(name) || (idx > 0 && ONCE.containsKey(name))
                        || pools.get(idx).contains(name), "disallowed on " + lane.id() + " item " + idx + ": " + name);
                if ("Rage".equals(name)) assertTrue(idx == 0 && lane.own().kind() == Kind.SWORD);
            }
        }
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

    private Candidate climb(Lane lane, Matchup matchup, Candidate start, List<Opp> field,
                            List<List<String>> pools, SplittableRandom rng) {
        Setup best = start.setup();
        Score score = evaluate(matchup, best, field, CLIMB_TRIALS, CLIMB_SEED, natural(field.size()), 0);
        int[] order = natural(field.size());
        Set<Setup> seen = new LinkedHashSet<>();
        seen.add(best);
        for (int attempt = 0, visited = 0; attempt < 4 * STEPS && visited < STEPS; attempt++) {
            Setup next = neighbor(lane, best, pools, rng);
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
        return ScenarioIO.readField(PRIOR.resolve("fields").resolve(file), tuning).entries().stream()
                .filter(e -> lane.target() == null || e.setup().weapon().type().kind() == lane.target())
                .map(e -> new Opp(e.name(), e.setup(), holdout ? "holdout" : "train")).toList();
    }

    private static String row(Object... values) {
        return String.join("\t", Stream.of(values).map(Object::toString).toList()) + "\n";
    }

    private void replay(Path file, Path opponent, DetailedResult result, long seed, int threads) {
        var buffer = new ByteArrayOutputStream();
        try (var log = new PrintStream(buffer)) {
            int status = SimMain.run(new String[]{"matchup", "--a", file.toString(), "--b", opponent.toString(),
                    "--trials", Integer.toString(FINAL_TRIALS), "--seed", Long.toString(seed),
                    "--time-limit", Integer.toString(TIME_LIMIT), "--ce-slot-cap", "9", "--threads", Integer.toString(threads)}, log, log, RESOURCES);
            assertEquals(0, status, buffer::toString);
            var r = result.rate();
            assertTrue(buffer.toString().contains("Wins A: " + r.winsA() + ", Wins B: " + r.winsB() + ", Draws: " + r.draws()),
                    buffer::toString);
        }
    }

    private void writeLane(Lane lane, Matchup matchup, List<Opp> field, List<RankedCandidate> finalists,
                           List<List<String>> pools) throws IOException {
        Opp replayOpp = field.get(0);
        Path opponent = RESULT.resolve("replay/" + lane.id() + "-opponent.yml");
        ScenarioIO.writeSetup(opponent, replayOpp.name(), replayOpp.s(), POLICY);
        for (int i = 0; i < finalists.size(); i++) {
            var finalist = finalists.get(i);
            String name = lane.id() + "-rank" + (i + 1);
            Path p = RESULT.resolve(name + ".yml");
            ScenarioIO.writeSetup(p, name, finalist.candidate().setup(), POLICY);
            var reloaded = ScenarioIO.readScenario(p, tuning);
            assertEquals(POLICY, reloaded.policy());
            assertEquals(finalist.candidate().setup(), checked(lane, reloaded.setup(), pools));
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
                Files.writeString(RESULT.resolve("score-matrix.tsv"), row(lane.id(), i + 1, opp.kind(), opp.name(),
                        opp.s().weapon().type().kind(), trialSeed(FINAL_SEED, opp), FINAL_TRIALS, r.winsA(), r.winsB(),
                        r.draws(), cell.timeouts(), r.scoreA(), r.pDraw()), APPEND);
            }
            double n = (double) FINAL_TRIALS * field.size();
            Files.writeString(RESULT.resolve("finalists-summary.tsv"), row(lane.id(), i + 1, finalist.candidate().source(),
                    Objects.toString(reloaded.setup().gearSet(), "none"), score.worst() / (2.0 * FINAL_TRIALS),
                    field.get(hardest).name(), score.total() / (2 * n), draws / n, timeouts / n, "ok", true), APPEND);
        }
    }

    @Test
    void constraintsSurviveRepairsAndNeighbors() {
        assertEquals(1200, DuelPolicy.DEFAULT.timeLimitTicks());
        assertEquals(Set.of("phantom", "ranger"), tuning.gearSetIds().stream()
                .filter(id -> speed(candVanilla(new Setup(new Weapon(G_SWORD.own()))).withGearSet(id)))
                .collect(java.util.stream.Collectors.toSet()));
        for (Lane lane : ALL) {
            var pools = pools(lane);
            assertFalse(pools.get(0).contains("Hell Forged"));
            assertTrue(pools.get(HEAD).contains("Hell Forged"));
            if (lane.own().kind() == Kind.AXE) {
                assertEquals(lane.target() != Kind.SWORD, pools.get(0).contains("Barbarian"));
                assertEquals(lane.target() != Kind.AXE, pools.get(0).contains("Insanity"));
            }
            var rng = new SplittableRandom(lane.id().hashCode());
            for (String set : sets) {
                Setup s = repair(lane, new Setup(new Weapon(lane.own())).withGearSet(set), pools, rng);
                assertEquals(!speed(s), item(s, FEET).containsKey("Gears"));
                assertEquals(!lane.bow(), item(s, HEAD).containsKey("Drunk"));
                for (int j = 0; j < 32; j++) s = neighbor(lane, s, pools, rng);
            }
        }
    }

    @Test
    void study() throws IOException {
        assumeTrue("1".equals(System.getenv("OL240_RUN")), "set OL240_RUN=1 to run the seven lanes");
        EnchantAudit.validate(tuning);
        long startNs = System.nanoTime();
        int threads = Integer.parseInt(env("OL240_THREADS", "16"));
        var matchup = new Matchup(tuning, POLICY, new CombatResolver(), threads);
        Files.createDirectories(RESULT.resolve("replay"));
        Files.writeString(RESULT.resolve("finalists-summary.tsv"),
                row("lane", "rank", "source", "set", "worst", "worstOpponent", "mean", "drawFraction", "timeoutFraction",
                        "audit", "cliReplay"));
        Files.writeString(RESULT.resolve("score-matrix.tsv"),
                row("lane", "rank", "field", "opponent", "opponentWeapon", "seed", "trials", "W", "L", "D", "timeouts",
                        "score", "drawFraction"));
        Files.writeString(RESULT.resolve("pools.tsv"), row("lane", "item", "allowedOptional", "required"));
        Files.writeString(RESULT.resolve("runtime.tsv"), row("lane", "seconds", "trainOpponents", "holdoutOpponents"));
        for (Lane lane : ALL) {
            long laneStart = System.nanoTime();
            var train = priorField(lane, false);
            var hold = priorField(lane, true);
            assertFalse(train.isEmpty());
            assertFalse(hold.isEmpty());
            var field = Stream.concat(train.stream(), hold.stream()).toList();
            var pools = pools(lane);
            for (int i = 0; i < pools.size(); i++) {
                String required = i == 0 ? "" : "Clarity III, Obsidianshield I, Overload V (each on exactly one armor item)";
                if (i == HEAD && !lane.bow()) required += "; Drunk III";
                if (i == FEET) required += "; Rocket Escape III; Gears III unless set grants Speed";
                Files.writeString(RESULT.resolve("pools.tsv"), row(lane.id(), i == 0 ? "weapon" : ArmorSlot.values()[i - 1],
                        String.join(", ", pools.get(i)), required), APPEND);
            }

            var rng = new SplittableRandom(CLIMB_SEED + lane.id().hashCode());
            var starts = new ArrayList<Candidate>();
            for (int r = 1; r <= 3; r++) {
                String name = lane.id() + "-rank" + r;
                Setup prior = ScenarioIO.readSetup(PRIOR.resolve(name + ".yml"), tuning);
                starts.add(new Candidate(repair(lane, prior, pools, rng), name + "-repaired"));
            }
            var blank = new Setup(new Weapon(lane.own())).withGearSet(pick(sets, rng));
            starts.add(new Candidate(repair(lane, blank, pools, rng), "random"));
            var candidates = new ArrayList<>(starts);
            for (Candidate s : starts) candidates.add(climb(lane, matchup, s, train, pools, rng));
            var seen = new LinkedHashSet<Setup>();
            candidates.removeIf(c -> !seen.add(c.setup()));
            var shortlisted = rank(matchup, candidates, train, SELECT_TRIALS, SELECT_SEED).stream().limit(3)
                    .map(RankedCandidate::candidate).toList();
            writeLane(lane, matchup, field, rank(matchup, shortlisted, field, FINAL_TRIALS, FINAL_SEED), pools);
            Files.writeString(RESULT.resolve("runtime.tsv"), row(lane.id(), elapsed(laneStart), train.size(), hold.size()), APPEND);
        }
        var sword = ScenarioIO.readSetup(RESULT.resolve("gsword-rank1.yml"), tuning);
        var axe = ScenarioIO.readSetup(RESULT.resolve("gaxe-rank1.yml"), tuning);
        var headToHead = matchup.runDetailed(sword, axe, FINAL_TRIALS, FINAL_SEED);
        var r = headToHead.rate();
        Files.writeString(RESULT.resolve("melee-head-to-head.tsv"),
                row("A", "B", "seed", "trials", "W", "L", "D", "timeouts", "scoreA", "drawFraction")
                        + row("gsword-rank1", "gaxe-rank1", FINAL_SEED, FINAL_TRIALS, r.winsA(), r.winsB(), r.draws(),
                        headToHead.timeouts(), r.scoreA(), r.pDraw()));
        Files.writeString(RESULT.resolve("runtime.tsv"), row("total", elapsed(startNs), "-", "-"), APPEND);
    }

    private static long elapsed(long startNs) {
        return (System.nanoTime() - startNs) / 1_000_000_000;
    }
}
