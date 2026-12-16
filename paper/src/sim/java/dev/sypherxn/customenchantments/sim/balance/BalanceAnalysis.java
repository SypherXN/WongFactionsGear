package dev.sypherxn.customenchantments.sim.balance;

import dev.sypherxn.customenchantments.sim.combat.CombatResolver;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.Matchup;
import dev.sypherxn.customenchantments.sim.combat.Parallel;
import dev.sypherxn.customenchantments.sim.combat.WinRate;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.search.SearchConfig;
import dev.sypherxn.customenchantments.sim.search.SearchConfig.Strategy;
import dev.sypherxn.customenchantments.sim.search.SearchResult;
import dev.sypherxn.customenchantments.sim.search.SetupSearch;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.TreeSet;

import static dev.sypherxn.customenchantments.sim.balance.Table.f4;
import static dev.sypherxn.customenchantments.sim.balance.Table.signed;

/**
 * Seeded balance experiments on top of {@link Matchup}: single enchants, ablations, pairs, weapons, sets,
 * vanilla and durability comparisons, and restarted setup search. Thread count only changes runtime.
 */
public final class BalanceAnalysis {

    /** Roster entries with no effect in any legal duel (pinned by CoverageGapsTest), with the reason. */
    static final Map<String, String> NATURALLY_INERT = java.util.Collections.unmodifiableMap(new TreeMap<>(EnchantAudit.INERT));
    /** Modeled entries whose numbers rest on an assumption the repository cannot confirm. */
    static final Map<String, String> LOW_CONFIDENCE = new LinkedHashMap<>();

    static {
        LOW_CONFIDENCE.put("Voodoo", "Weakness at -4 damage per level is vanilla's rule; the server jar's value is unknown");
    }

    private static final int BASE_PROTECTION = 4;
    private static final int BASE_WEAPON_LEVEL = 5;
    private static final double STRONG = 0.10;
    private static final double GOOD = 0.03;
    private static final List<String> MELEE_BUILDS = List.of("sword-phantom", "sword-yijki", "axe-yeti", "axe-traveller");
    private static final List<String> BOW_BUILDS = List.of("bow-sniper", "bow-poison", "bow-blast", "bow-tank");

    enum Wielder {
        SWORD(WeaponType.NETHERITE_SWORD, false), AXE(WeaponType.NETHERITE_AXE, false), BOW(WeaponType.BOW, true);

        final WeaponType type;
        final boolean bow;

        Wielder(final WeaponType type, final boolean bow) {
            this.type = type;
            this.bow = bow;
        }
    }

    record Score(double overall, double worst, int worstIndex, double[] perOpponent, double se) {}

    record Candidate(String enchant, int level, Wielder wielder, String placement, Setup setup) {}

    record ImpactRow(Candidate candidate, String itemType, Score score, Score baseline, double delta, double deltaSe,
                     double logitDelta) {
        boolean significant() { return Math.abs(delta) > 1.96 * deltaSe; }

        /** Win rates this close to 0 or 1 cannot rank effects: the raw delta is capped by the ceiling. */
        boolean saturated() { return score.overall >= SATURATED || score.overall <= 1.0 - SATURATED; }
    }

    private static final double SATURATED = 0.98;

    /** Log-odds of a win rate, clipped half a trial from 0 and 1, so near-certain wins still rank. */
    private double logit(final double p) { return logit(p, config.trials()); }

    private static double logit(final double p, final int trials) {
        final double eps = 0.5 / trials;
        final double c = Math.min(1.0 - eps, Math.max(eps, p));
        return Math.log(c / (1.0 - c));
    }

    private final SimTuning tuning;
    private final BalanceConfig config;
    private final SetupSpace space;
    private final Matchup matchup;
    private final PrintStream log;
    private final Map<String, Long> timings = new LinkedHashMap<>();
    private final List<Table> tables = new ArrayList<>();
    private record TimeoutRow(String experiment, String a, String b, Matchup.DetailedResult result) {
        double rate() { return (double) result.timeouts() / result.rate().trials(); }
    }
    private final List<TimeoutRow> timeouts = new ArrayList<>();
    /** Report sections in display order, each a list of bullet lines. */
    private final Map<String, List<String>> findings = new LinkedHashMap<>();

    private void finding(final String section, final String line) {
        findings.computeIfAbsent(section, k -> new ArrayList<>()).add(line);
    }

    /** The four sample builds per category: strong, fully enchanted opponents (ablation, matrices, search). */
    private List<Setup> meleeField;
    private List<Setup> bowField;
    private List<Setup> fullMelee;
    private List<Setup> fullBow;
    private List<String> meleeNames;
    private List<String> bowNames;
    /** Sample builds ranked by mean matrix win rate, strongest first: the restart points of the search. */
    private final List<Integer> meleeRanked = new ArrayList<>();
    private final List<Integer> bowRanked = new ArrayList<>();
    /** Isolated and pair experiments use plain opponents to avoid a near-zero floor against sample builds. */
    private List<Setup> meleePlain;
    private List<Setup> bowPlain;
    private static final List<WeaponType> MELEE_WEAPONS = List.of(WeaponType.NETHERITE_SWORD, WeaponType.NETHERITE_AXE);
    private static final List<String> MELEE_PLAIN_NAMES = List.of("netherite-sword", "netherite-axe");
    private static final List<String> BOW_PLAIN_NAMES = List.of("bow-power5", "bow-power5-projectile-prot", "bow-power7", "bow-power3-diamond");

    private BalanceAnalysis(final SimTuning tuning, final BalanceConfig config, final PrintStream log) {
        this.tuning = tuning;
        this.config = config;
        this.space = new SetupSpace(tuning);
        this.matchup = new Matchup(tuning, DuelPolicy.DEFAULT, new CombatResolver(), config.threads());
        this.log = log;
        for (final String section : List.of("Weapon enchants: sword", "Armor enchants: sword",
                "Weapon enchants: axe", "Armor enchants: axe", "Weapon enchants: bow", "Armor enchants: bow",
                "Enchant totals", "Defensive enchants", "Gear sets (head-to-head, mean win rate against the other sets)",
                "Weapons", "Max vanilla enchants",
                "Durability and Armor Impact", "Gear sets at max vanilla", "Pair synergy", "Counters", "Full-cap loadouts",
                "Setup search")) {
            findings.put(section, new ArrayList<>());
        }
    }

    /** Runs every experiment and writes the report directory. Deterministic for a given config (minus timings). */
    public static Path run(final SimTuning tuning, final BalanceConfig config, final PrintStream log) throws IOException {
        final BalanceAnalysis analysis = new BalanceAnalysis(tuning, config, log);
        analysis.execute();
        return config.out();
    }

    // ---------------------------------------------------------------------------------------------
    // Orchestration
    // ---------------------------------------------------------------------------------------------

    private void execute() throws IOException {
        Files.createDirectories(config.out());
        loadFields();
        timed("roster audit", this::rosterAudit);
        timed("baselines", this::baselines);
        final List<ImpactRow> impact = new ArrayList<>();
        timed("enchant impact", () -> impact.addAll(enchantImpact()));
        timed("defensive enchants", this::defensiveImpact);
        timed("enchant ablation", this::ablation);
        timed("gear sets", this::gearSets);
        timed("weapons", this::weapons);
        timed("build matrices", this::buildMatrices);
        timed("full-cap loadouts", this::fullCapLoadouts);
        timed("max vanilla", this::maxVanilla);
        timed("durability", this::durabilityStudy);
        timed("gear sets at max vanilla", this::gearSetsAtMax);
        if (config.pairTrials() > 0) {
            timed("pair synergy", this::pairSynergy);
            timed("piece counts", this::pieceCounts);
        }
        if (config.searchBudget() > 0) timed("setup search", this::search);
        timeoutTable();
        summarize(impact);
        write();
    }

    private void timed(final String name, final ThrowingRunnable body) throws IOException {
        final long start = System.nanoTime();
        body.run();
        final long millis = (System.nanoTime() - start) / 1_000_000L;
        timings.put(name, millis);
        log.println("balance: " + name + " done in " + millis + " ms");
    }

    @FunctionalInterface
    private interface ThrowingRunnable { void run() throws IOException; }

    // ---------------------------------------------------------------------------------------------
    // Setups
    // ---------------------------------------------------------------------------------------------

    private static Setup armored(final Setup setup, final ArmorMaterial material) {
        Setup result = setup;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(material, BASE_PROTECTION, 0, Map.of()));
        }
        return result;
    }

    /** Netherite armor with Protection IV on every piece, no CE enchants, no gear set. */
    private static Setup baseline(final WeaponType type) {
        return armored(new Setup(new Weapon(type, BASE_WEAPON_LEVEL, Map.of())), ArmorMaterial.NETHERITE);
    }

    private static Setup baseline(final Wielder wielder) { return baseline(wielder.type); }

    private static Setup withSet(final Wielder wielder, final String set) {
        if (set == null) return baseline(wielder);
        return armored(new Setup(new Weapon(wielder.type, BASE_WEAPON_LEVEL, Map.of())).withGearSet(set),
                ArmorMaterial.GEAR_SET);
    }

    private void loadFields() throws IOException {
        meleeNames = MELEE_BUILDS;
        bowNames = BOW_BUILDS;
        meleeField = loadSamples(meleeNames, MELEE_WEAPONS);
        bowField = loadSamples(bowNames, List.of(WeaponType.BOW));
        fullMelee = fillSamples(meleeField, meleeNames);
        fullBow = fillSamples(bowField, bowNames);
        meleePlain = MELEE_WEAPONS.stream().map(BalanceAnalysis::baseline).toList();
        bowPlain = List.of(plainBow(5, ArmorMaterial.NETHERITE, 0), plainBow(5, ArmorMaterial.NETHERITE, 4),
                plainBow(7, ArmorMaterial.NETHERITE, 0), plainBow(3, ArmorMaterial.DIAMOND, 0));
        // Max-vanilla opponents: Protection VI, Unbreaking V, Sharpness/Power VII and the weapon's best fire enchant.
        final Gear max = Gear.MAX;
        maxMelee = MELEE_WEAPONS.stream().map(type -> build(type, max, ArmorMaterial.NETHERITE, null)).toList();
        maxBow = List.of(build(WeaponType.BOW, max, ArmorMaterial.NETHERITE, null),
                build(WeaponType.BOW, new Gear(6, 6, 5, 7, true), ArmorMaterial.NETHERITE, null),
                build(WeaponType.BOW, max, ArmorMaterial.DIAMOND, null),
                build(WeaponType.BOW, new Gear(6, 6, 5, 5, false), ArmorMaterial.NETHERITE, null));
    }

    private List<Setup> loadSamples(final List<String> names, final List<WeaponType> allowed) throws IOException {
        final SimTuning sourceTuning = tuning.withCeSlotCap(tuning.ceMaxSlotCap());
        final List<Setup> capped = new ArrayList<>();
        for (final String name : names) {
            final Setup source = ScenarioIO.readSetup(config.examples().resolve(name + ".yml"), sourceTuning);
            if (!allowed.contains(source.weapon().type())) {
                throw new IllegalArgumentException(name + ".yml: balance requires a weapon from " + allowed);
            }
            // Keep the trimmed templates the same when varying the matchup seed.
            capped.add(space.fitSlots(source, false, new SplittableRandom(name.hashCode())));
        }
        return capped;
    }

    private List<Setup> fillSamples(final List<Setup> templates, final List<String> names) {
        final List<Setup> filled = new ArrayList<>();
        for (int i = 0; i < templates.size(); i++) {
            filled.add(space.fitSlots(templates.get(i), true, new SplittableRandom(config.seed() ^ names.get(i).hashCode())));
        }
        return filled;
    }

    /** Vanilla levels of a build; {@code fire} is the weapon's best fire enchant (sword Fire Aspect IV, bow Flame III). */
    private record Gear(int protection, int projectile, int unbreaking, int level, boolean fire) {
        static final Gear BASE = new Gear(BASE_PROTECTION, 0, 0, BASE_WEAPON_LEVEL, false);
        /** Shipped maximums: Protection VI, Unbreaking V, Sharpness/Power VII, Fire Aspect IV, Flame III. */
        static final Gear MAX = new Gear(6, 0, 5, 7, true);
    }

    private static Setup build(final WeaponType type, final Gear gear, final ArmorMaterial material, final String set) {
        final int fireAspect = gear.fire() && type.kind() == WeaponType.Kind.SWORD ? 4 : 0;
        final int flame = gear.fire() && type.kind() == WeaponType.Kind.BOW ? 3 : 0;
        Setup result = new Setup(new Weapon(type, gear.level(), fireAspect, flame, Map.of()));
        if (set != null) result = result.withGearSet(set);
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(set != null ? ArmorMaterial.GEAR_SET : material,
                    gear.protection(), gear.projectile(), 0, gear.unbreaking(), Map.of()));
        }
        return result;
    }

    private List<Setup> maxMelee;
    private List<Setup> maxBow;
    private static final List<String> MAX_MELEE_NAMES = List.of("max-netherite-sword", "max-netherite-axe");
    private static final List<String> MAX_BOW_NAMES = List.of("bow-max", "bow-max-projectile-prot",
            "bow-max-diamond-armor", "bow-power5-max-armor");

    private List<Setup> maxField(final Wielder wielder) { return wielder.bow ? maxBow : maxMelee; }

    private List<String> maxNames(final Wielder wielder) { return wielder.bow ? MAX_BOW_NAMES : MAX_MELEE_NAMES; }

    private static DuelPolicy durabilityPolicy(final boolean durability, final int impactRank) {
        final DuelPolicy base = DuelPolicy.DEFAULT;
        return new DuelPolicy(base.stance(), base.bow(), base.timeLimitTicks(), base.maxCombo(), durability, impactRank,
                base.armorImpactChance());
    }

    private Matchup engine(final DuelPolicy policy) {
        return new Matchup(tuning, policy, new CombatResolver(), config.threads());
    }

    /** The opponents of the isolated experiments (impact, gear sets, weapons): the plain field. */
    private List<Setup> field(final Wielder wielder) { return wielder.bow ? bowPlain : meleePlain; }

    private List<Setup> sampleField(final Wielder wielder) { return wielder.bow ? bowField : meleeField; }

    private List<String> names(final Wielder wielder) { return wielder.bow ? BOW_PLAIN_NAMES : MELEE_PLAIN_NAMES; }

    private List<String> sampleNames(final Wielder wielder) { return wielder.bow ? bowNames : meleeNames; }

    private static Setup plainBow(final int power, final ArmorMaterial material, final int projectile) {
        Setup result = new Setup(new Weapon(WeaponType.BOW, power, Map.of()));
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(material, BASE_PROTECTION, projectile, Map.of()));
        }
        return result;
    }

    private boolean legal(final Setup setup) {
        try {
            space.validate(setup);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static Map<String, Integer> plus(final Map<String, Integer> enchants, final String name, final int level) {
        final Map<String, Integer> copy = new TreeMap<>(enchants);
        copy.put(name, level);
        return copy;
    }

    private static Map<String, Integer> minus(final Map<String, Integer> enchants, final String name) {
        final Map<String, Integer> copy = new TreeMap<>(enchants);
        copy.remove(name);
        return copy;
    }

    private static Setup withWeaponEnchants(final Setup setup, final Map<String, Integer> enchants) {
        final Weapon w = setup.weapon();
        return setup.withWeapon(new Weapon(w.type(), w.vanillaLevel(), w.fireAspect(), w.flame(), enchants));
    }

    private static ArmorPiece withPieceEnchants(final ArmorPiece piece, final Map<String, Integer> enchants) {
        return piece.withEnchants(enchants);
    }

    record Placed(String placement, List<ArmorSlot> slots, Setup setup) {}

    /**
     * Adds the enchant at the given level to {@code base} wherever it is legal: the weapon, else every legal armor
     * slot (or only the first {@code maxPieces} of them, in chest, legs, head, feet order). Null when it fits nowhere.
     */
    private Placed placeOnto(final Setup base, final String enchant, final int level, final int maxPieces) {
        // Held weapons never wear in the simulator, so Damaged-Items enchants are tested where they act: armor.
        final boolean armorPlacement = "Damaged-Items".equals(tuning.enchant(enchant).itemType());
        if (!armorPlacement) {
            final Setup onWeapon = withWeaponEnchants(base, plus(base.weapon().enchants(), enchant, level));
            if (legal(onWeapon)) return new Placed("weapon", List.of(), onWeapon);
        }
        Setup armor = base;
        final List<ArmorSlot> slots = new ArrayList<>();
        for (final ArmorSlot slot : List.of(ArmorSlot.CHEST, ArmorSlot.LEGS, ArmorSlot.HEAD, ArmorSlot.FEET)) {
            final ArmorPiece piece = base.armor().get(slot);
            if (piece == null || slots.size() >= maxPieces) continue;
            final ArmorPiece enchanted = withPieceEnchants(piece, plus(piece.enchants(), enchant, level));
            if (legal(base.withPiece(slot, enchanted))) {
                armor = armor.withPiece(slot, enchanted);
                slots.add(slot);
            }
        }
        if (slots.isEmpty()) return null;
        slots.sort(Comparator.naturalOrder());
        return new Placed("armor:" + String.join("+", slots.stream()
                .map(s -> s.name().toLowerCase(java.util.Locale.ROOT)).toList()), slots, armor);
    }

    /** Places the enchant at max level wherever it is legal: the weapon, else every legal armor slot. */
    private Candidate place(final Wielder wielder, final String enchant, final int level) {
        final Placed placed = placeOnto(baseline(wielder), enchant, level, Integer.MAX_VALUE);
        return placed == null ? null : new Candidate(enchant, level, wielder, placed.placement(), placed.setup());
    }

    // ---------------------------------------------------------------------------------------------
    // Scoring
    // ---------------------------------------------------------------------------------------------

    /** One shared seed per opponent, so every candidate meets the same trial stream (variance reduction). */
    private long opponentSeed(final Setup opponent) {
        return SetupSearch.matchupSeed(config.seed(), opponent, opponent);
    }

    private Score score(final Setup candidate, final List<Setup> field) {
        return score(candidate, field, matchup, config.trials());
    }

    private Score score(final Setup candidate, final List<Setup> field, final Matchup engine, final int trials) {
        final double[] perOpponent = new double[field.size()];
        double variance = 0.0;
        double sum = 0.0;
        double worst = Double.POSITIVE_INFINITY;
        int worstIndex = 0;
        for (int i = 0; i < field.size(); i++) {
            final WinRate rate = engine.run(candidate, field.get(i), trials, opponentSeed(field.get(i)));
            final double p = rate.scoreA();
            perOpponent[i] = p;
            sum += p;
            variance += p * (1.0 - p) / trials;
            if (p < worst) {
                worst = p;
                worstIndex = i;
            }
        }
        return new Score(sum / field.size(), worst, worstIndex, perOpponent, Math.sqrt(variance) / field.size());
    }

    private Score[] scoreAll(final List<Setup> candidates, final List<Setup> field) {
        final Score[] scores = new Score[candidates.size()];
        Parallel.forEach(config.threads(), scores.length, i -> scores[i] = score(candidates.get(i), field));
        return scores;
    }

    private static double deltaSe(final Score a, final Score b) { return Math.sqrt(a.se * a.se + b.se * b.se); }

    private static String verdict(final double delta, final boolean significant) {
        if (!significant) return "n.s.";
        if (delta >= STRONG) return "OP";
        if (delta >= GOOD) return "good";
        if (delta <= -STRONG) return "harmful";
        if (delta <= -GOOD) return "weak";
        return "marginal";
    }

    private static String perOpponent(final List<String> labels, final double[] values, final boolean signedValues) {
        final List<String> parts = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            parts.add(labels.get(i) + "=" + (signedValues ? signed(values[i]) : f4(values[i])));
        }
        return String.join("; ", parts);
    }

    private static String describe(final Setup setup) {
        final StringBuilder out = new StringBuilder();
        final Weapon w = setup.weapon();
        out.append(w.type()).append(" lvl ").append(w.vanillaLevel());
        if (w.flame() > 0) out.append(" flame ").append(w.flame());
        if (w.fireAspect() > 0) out.append(" fire-aspect ").append(w.fireAspect());
        if (!w.enchants().isEmpty()) out.append(' ').append(w.enchants());
        out.append("; set=").append(setup.gearSet() == null ? "none" : setup.gearSet());
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final ArmorPiece piece = setup.armor().get(slot);
            if (piece == null) continue;
            out.append("; ").append(slot.name().toLowerCase(java.util.Locale.ROOT)).append(' ').append(piece.material())
                    .append(" P").append(piece.protection());
            if (piece.projectileProtection() > 0) out.append(" PP").append(piece.projectileProtection());
            if (piece.thorns() > 0) out.append(" T").append(piece.thorns());
            if (piece.unbreaking() > 0) out.append(" U").append(piece.unbreaking());
            if (!piece.enchants().isEmpty()) out.append(' ').append(piece.enchants());
        }
        return out.toString();
    }

    private void add(final Table table) { tables.add(table); }

    // ---------------------------------------------------------------------------------------------
    // 1 + 2: roster audit, baselines
    // ---------------------------------------------------------------------------------------------

    private void rosterAudit() {
        EnchantAudit.validate(tuning);
        final List<List<String>> rows = new ArrayList<>();
        for (final String name : new TreeSet<>(tuning.enchantNames())) {
            final var enchant = tuning.enchant(name);
            final String status = EnchantAudit.EXCLUDED.containsKey(name) ? "out-of-model"
                    : NATURALLY_INERT.containsKey(name) ? "naturally-inert" : "modeled";
            final String confidence = LOW_CONFIDENCE.containsKey(name) ? "LOW" : "normal";
            final String note = EnchantAudit.EXCLUDED.getOrDefault(name, NATURALLY_INERT.getOrDefault(name,
                    LOW_CONFIDENCE.getOrDefault(name, EnchantAudit.NOTES.getOrDefault(name, ""))));
            rows.add(List.of(name, enchant.itemType(), Integer.toString(enchant.maxLevel()), status, confidence, note));
        }
        add(new Table("roster-audit.tsv", "Roster audit",
                tuning.enchantNames().size() + " bundled enchants: " + (SetupSpace.roster().size() - NATURALLY_INERT.size())
                        + " modeled (including documented partial effects), " + NATURALLY_INERT.size() + " naturally inert, "
                        + EnchantAudit.EXCLUDED.size() + " out of model. Voodoo/Weakness is low confidence.",
                List.of("enchant", "itemType", "maxLevel", "status", "confidence", "note"), rows));
    }

    private void baselines() {
        final List<List<String>> fields = new ArrayList<>();
        for (int i = 0; i < meleeField.size(); i++) fields.add(List.of("melee", meleeNames.get(i), describe(meleeField.get(i))));
        for (int i = 0; i < bowField.size(); i++) fields.add(List.of("bow", bowNames.get(i), describe(bowField.get(i))));
        for (int i = 0; i < fullMelee.size(); i++) fields.add(List.of("melee-full-cap", meleeNames.get(i), describe(fullMelee.get(i))));
        for (int i = 0; i < fullBow.size(); i++) fields.add(List.of("bow-full-cap", bowNames.get(i), describe(fullBow.get(i))));
        for (int i = 0; i < meleePlain.size(); i++) fields.add(List.of("melee-plain", MELEE_PLAIN_NAMES.get(i), describe(meleePlain.get(i))));
        for (int i = 0; i < bowPlain.size(); i++) fields.add(List.of("bow-plain", BOW_PLAIN_NAMES.get(i), describe(bowPlain.get(i))));
        add(new Table("field.tsv", "Opponent fields",
                "'plain' opponents (no CE enchants) are the field of the isolated experiments: enchant impact, gear sets "
                         + "and weapons. Samples use the active cap: over-cap items are reduced to a reproducible subset; "
                         + "other items are unchanged. Full-cap variants fill every item to the active cap and form the "
                         + "search field. See the full-cap matrices for those matchups.",
                List.of("category", "name", "build"), fields));

        final List<List<String>> rows = new ArrayList<>();
        for (final Wielder w : Wielder.values()) {
            final Setup base = baseline(w);
            final Score plain = score(base, field(w));
            final Score samples = score(base, sampleField(w));
            rows.add(List.of(w.name(), describe(base), f4(plain.overall), f4(plain.se), f4(plain.worst),
                    names(w).get(plain.worstIndex), perOpponent(names(w), plain.perOpponent, false), f4(samples.overall),
                    perOpponent(sampleNames(w), samples.perOpponent, false)));
        }
        add(new Table("baselines.tsv", "Standardized baselines",
                "Netherite armor, Protection IV on all four pieces, no CE enchants, no gear set; netherite sword or axe "
                        + "Sharpness V, bow Power V; CROUCHING, default policy (max combo 4). Scores are win rates "
                        + "(draw = half). 'overall' is against the plain field; 'vsSamples' is against the four fully "
                        + "enchanted sample builds (a bare baseline loses nearly every duel there).",
                List.of("wielder", "build", "overall", "se", "worst", "worstOpponent", "vsPlain", "overallVsSamples",
                        "vsSamples"), rows));
    }

    // ---------------------------------------------------------------------------------------------
    // 3: enchant impact and ablation
    // ---------------------------------------------------------------------------------------------

    private List<ImpactRow> enchantImpact() {
        final Map<Wielder, Score> baselines = new LinkedHashMap<>();
        for (final Wielder w : Wielder.values()) baselines.put(w, score(baseline(w), field(w)));

        final List<Candidate> candidates = new ArrayList<>();
        for (final String name : SetupSpace.roster()) {
            final int level = tuning.enchant(name).maxLevel();
            for (final Wielder w : Wielder.values()) {
                final Candidate candidate = place(w, name, level);
                if (candidate != null) candidates.add(candidate);
            }
        }
        final Score[] scores = new Score[candidates.size()];
        Parallel.forEach(config.threads(), scores.length,
                i -> scores[i] = score(candidates.get(i).setup(), field(candidates.get(i).wielder())));

        final List<ImpactRow> rows = new ArrayList<>();
        for (int i = 0; i < scores.length; i++) {
            final Candidate c = candidates.get(i);
            final Score base = baselines.get(c.wielder());
            rows.add(new ImpactRow(c, tuning.enchant(c.enchant()).itemType(), scores[i], base,
                    scores[i].overall - base.overall, deltaSe(scores[i], base),
                    logit(scores[i].overall) - logit(base.overall)));
        }

        rows.sort(Comparator.comparing((ImpactRow r) -> r.candidate().wielder())
                .thenComparing(Comparator.comparingDouble(ImpactRow::logitDelta).reversed()));
        final List<List<String>> weaponRows = new ArrayList<>();
        final List<List<String>> armorRows = new ArrayList<>();
        for (final ImpactRow r : rows) {
            final Candidate c = r.candidate();
            final double[] perOppDelta = new double[r.score().perOpponent.length];
            for (int i = 0; i < perOppDelta.length; i++) perOppDelta[i] = r.score().perOpponent[i] - r.baseline().perOpponent[i];
            final String status = NATURALLY_INERT.containsKey(c.enchant()) ? "naturally-inert"
                    : LOW_CONFIDENCE.containsKey(c.enchant()) ? "LOW-CONFIDENCE" : "modeled";
            final List<String> out = List.of(c.enchant(), r.itemType(), Integer.toString(c.level()), c.wielder().name(),
                    c.placement(), status, f4(r.baseline().overall), f4(r.score().overall), signed(r.delta()),
                    f4(r.deltaSe()), verdict(r.delta(), r.significant()), signed(r.logitDelta()),
                    r.saturated() ? "yes" : "no", f4(r.score().worst),
                    names(c.wielder()).get(r.score().worstIndex),
                    perOpponent(names(c.wielder()), r.score().perOpponent, false),
                    perOpponent(names(c.wielder()), perOppDelta, true));
            (isWeaponImpact(r) ? weaponRows : armorRows).add(out);
        }
        final String impactNote = "Each row adds one roster enchant at its max level to the standardized baseline of one "
                + "wielder and fights that category's plain, no-CE opponents (see field.tsv). Weapon enchants are placed on "
                + "the weapon; armor enchants are placed on every legal armor slot. delta is the overall win rate minus the "
                + "same baseline without the enchant; se is a conservative standard error of the delta; verdict: OP >= "
                + "+0.10, good >= +0.03, weak <= -0.03, harmful <= -0.10, all only when |delta| > 1.96 se, else n.s. This "
                + "is a plain field: defensive or counter enchants whose trigger threat is absent (fire, blasts, poison/"
                + "wither, arrows, strong melee pressure) can show n.s. here even though they work; see the Defensive "
                + "enchants section and defensive-impact.tsv for the threat-rich evaluation. A win rate near 1.0 cannot "
                + "rank effects (the raw delta is capped), so 'logitDelta' (change in log-odds, clipped half a trial from "
                + "0 and 1) is the ranking metric and 'saturated' marks rows with overall >= 0.98.";
        final List<String> impactHeader = List.of("enchant", "itemType", "level", "wielder", "placement", "status",
                "baseline", "overall", "delta", "se", "verdict", "logitDelta", "saturated", "worst", "worstOpponent",
                "vsOpponents", "deltaVsOpponents");
        add(new Table("enchant-impact-weapon.tsv", "Enchant impact: weapon enchants", impactNote, impactHeader,
                weaponRows));
        add(new Table("enchant-impact-armor.tsv", "Enchant impact: armor enchants", impactNote, impactHeader, armorRows));
        return rows;
    }

    // ---------------------------------------------------------------------------------------------
    // 3b: defensive enchants against threat-rich opponents
    // ---------------------------------------------------------------------------------------------

    /**
     * Defensive, sustain and counter enchants evaluated on the defender against a same-weapon/same-set attacker
     * that carries a real trigger threat. Both sides start from the standardized baseline (set = none, netherite
     * Protection IV, Sharpness/Power V, no CE); the attacker adds only the named threat and the defender gains
     * one defensive enchant at max level. delta is the defender's win rate change.
     */
    private record Threat(String id, Wielder wielder, String description, Setup attacker, Setup defender) {}

    private static final List<String> DEFENSIVE_ENCHANTS = List.of(
            "Armored", "Tank", "Heavy", "Valor", "Creeper Armor", "Diminish", "Crouch", "Dodge", "Death God",
            "Feign Death", "Bulwark", "Last Stand", "Undying", "Tenacity", "Curse", "Ender Walker", "Rocket Escape",
            "Arrow Deflect", "Enlightened", "Blood Lust", "Overload", "Obsidianshield", "Ninja", "Hardened", "Angelic",
            "Implants", "Ender Shift", "Nursery", "Protection", "Hell Forged", "Blizzard", "Acid Rain", "Sand Storm",
            "Radiant", "Intimidate", "Hulk", "Cactus", "Stormcaller", "Poisoned", "Voodoo", "Wither", "Molten", "Block",
            "Inversion", "Lifesteal", "Vampire", "Blight");

    private Setup threatWeapon(final Setup base, final int fireAspect, final int flame, final Map<String, Integer> enchants) {
        final Weapon w = base.weapon();
        return base.withWeapon(new Weapon(w.type(), w.vanillaLevel(), fireAspect, flame, enchants));
    }

    private List<Threat> defensiveThreats() {
        final List<Threat> threats = new ArrayList<>();
        final Setup swordBase = baseline(Wielder.SWORD);
        final Setup bowBase = baseline(Wielder.BOW);
        final Setup axeBase = baseline(Wielder.AXE);

        threats.add(new Threat("melee-fire", Wielder.SWORD,
                "Sword Fire Aspect I (Sharpness V, netherite P4, no CE)",
                threatWeapon(swordBase, 1, 0, Map.of()), swordBase));
        threats.add(new Threat("bow-fire", Wielder.BOW,
                "Bow Flame III (Power V, netherite P4, no CE)",
                threatWeapon(bowBase, 0, 3, Map.of()), bowBase));
        threats.add(new Threat("bow-arrows", Wielder.BOW,
                "Bow Piercing III (Power V, netherite P4, no CE)",
                threatWeapon(bowBase, 0, 0, Map.of("Piercing", 3)), bowBase));
        threats.add(new Threat("bow-blasts", Wielder.BOW,
                "Bow Infernal III + Explosive V (Power V, netherite P4, no CE)",
                threatWeapon(bowBase, 0, 0, Map.of("Infernal", 3, "Explosive", 5)), bowBase));
        threats.add(new Threat("bow-boom", Wielder.BOW,
                "Bow Boom III (Power V, netherite P4, no CE)",
                threatWeapon(bowBase, 0, 0, Map.of("Boom", 3)), bowBase));
        threats.add(new Threat("bow-poison", Wielder.BOW,
                "Bow Poison Shot II (Power V, netherite P4, no CE)",
                threatWeapon(bowBase, 0, 0, Map.of("Poison Shot", 2)), bowBase));
        final Placed witherThreat = placeOnto(swordBase, "Wither", 1, 1);
        threats.add(new Threat("melee-poison", Wielder.SWORD,
                "Sword Poison I + one Wither I armor piece (Sharpness V, netherite P4)",
                threatWeapon(witherThreat == null ? swordBase : witherThreat.setup(), 0, 0, Map.of("Poison", 1)),
                swordBase));
        threats.add(new Threat("melee-pressure", Wielder.SWORD,
                "Sword Assassin V (Sharpness V, netherite P4, no CE)",
                threatWeapon(swordBase, 0, 0, Map.of("Assassin", 5)), swordBase));
        threats.add(new Threat("axe-pressure", Wielder.AXE,
                "Axe Barbarian IV + Rekt II + Bleed IV + Devour II (Sharpness V, netherite P4, no CE)",
                threatWeapon(axeBase, 0, 0, Map.of("Barbarian", 4, "Rekt", 2, "Bleed", 4, "Devour", 2)), axeBase));
        threats.add(new Threat("melee-healing", Wielder.SWORD,
                "Sword Lifesteal II (Sharpness V, netherite P4, no CE)",
                threatWeapon(swordBase, 0, 0, Map.of("Lifesteal", 2)), swordBase));
        return threats;
    }

    private void defensiveImpact() {
        final List<Threat> threats = defensiveThreats();
        final WinRate[] baselines = new WinRate[threats.size()];
        Parallel.forEach(config.threads(), threats.size(), i -> {
            final Threat threat = threats.get(i);
            baselines[i] = matchup.run(threat.defender(), threat.attacker(), config.trials(),
                    opponentSeed(threat.attacker()));
        });

        record Task(Threat threat, int threatIndex, String enchant, int level, Placed placed) {}
        final List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < threats.size(); i++) {
            final Threat threat = threats.get(i);
            for (final String enchant : DEFENSIVE_ENCHANTS) {
                final Placed placed = placeOnto(threat.defender(), enchant, tuning.enchant(enchant).maxLevel(),
                        Integer.MAX_VALUE);
                if (placed != null) tasks.add(new Task(threat, i, enchant, tuning.enchant(enchant).maxLevel(), placed));
            }
        }
        final WinRate[] rates = new WinRate[tasks.size()];
        Parallel.forEach(config.threads(), tasks.size(), k -> {
            final Task task = tasks.get(k);
            rates[k] = matchup.run(task.placed().setup(), task.threat().attacker(), config.trials(),
                    opponentSeed(task.threat().attacker()));
        });

        final List<List<String>> threatRows = new ArrayList<>();
        final List<List<String>> rows = new ArrayList<>();
        record Insight(String enchant, String threat, double delta, double logitDelta, double base, double score,
                       String placement, boolean significant) {}
        final List<Insight> insights = new ArrayList<>();
        for (int i = 0; i < threats.size(); i++) {
            final Threat threat = threats.get(i);
            final double base = baselines[i].scoreA();
            threatRows.add(List.of(threat.id(), threat.wielder().type.name(), "none", threat.description(),
                    describe(threat.defender()), f4(base), Integer.toString(config.trials())));
        }
        for (int k = 0; k < tasks.size(); k++) {
            final Task task = tasks.get(k);
            final Threat threat = task.threat();
            final double base = baselines[task.threatIndex()].scoreA();
            final double score = rates[k].scoreA();
            final double delta = score - base;
            final double se = Math.sqrt((base * (1.0 - base) + score * (1.0 - score)) / config.trials());
            final boolean significant = Math.abs(delta) > 1.96 * se;
            final double logitDelta = logit(score, config.trials()) - logit(base, config.trials());
            final boolean saturated = base <= 0.02 || base >= 0.98;
            final String status = NATURALLY_INERT.containsKey(task.enchant()) ? "naturally-inert"
                    : LOW_CONFIDENCE.containsKey(task.enchant()) ? "LOW-CONFIDENCE" : "modeled";
            rows.add(List.of(threat.id(), threat.wielder().type.name(), "none", threat.description(), task.enchant(),
                    tuning.enchant(task.enchant()).itemType(), Integer.toString(task.level()), task.placed().placement(),
                    status, f4(base), f4(score), signed(delta), f4(se), verdict(delta, significant),
                    signed(logitDelta), saturated ? "yes" : "no"));
            if (significant) {
                insights.add(new Insight(task.enchant(), threat.id(), delta, logitDelta, base, score,
                        task.placed().placement(), true));
            }
        }
        add(new Table("defensive-threats.tsv", "Defensive threat field definitions",
                "Each row defines one threat-rich opponent. Both fighters use the same weapon and the same gear set "
                        + "(none = netherite Protection IV on every piece, Sharpness/Power V, no other CE). The defender "
                        + "baseline is the standardized setup; the attacker adds only the listed threat.",
                List.of("threat", "weapon", "gearSet", "attackerThreat", "defenderBaseline", "baselineDefenderWinRate",
                        "trials"), threatRows));
        add(new Table("defensive-impact.tsv", "Defensive enchants against threat fields",
                "Defender win rate with one defensive/counter enchant at max level placed on the defender's weapon or "
                        + "every legal armor slot, against the same team-constant (same weapon, same set none) threat "
                        + "attacker as the baseline row for that threat. delta = with enchant minus baseline; se combines "
                        + "the two rate errors; a baseline near 0 or 1 is marked saturatedBaseline. Threat definitions are "
                        + "in defensive-threats.tsv.",
                List.of("threat", "weapon", "gearSet", "attackerThreat", "enchant", "itemType", "level", "placement",
                        "status", "baseline", "withEnchant", "delta", "se", "verdict", "logitDelta", "saturatedBaseline"),
                rows));

        final String section = "Defensive enchants";
        finding(section, "Controlled threat field: every comparison holds the weapon constant (same sword/axe/bow on "
                + "both sides, Sharpness/Power V) and the gear set constant (none = netherite Protection IV on both "
                + "sides); the attacker adds only the listed threat and the defender gains one enchant. Plain-field "
                + "enchant-impact rows stay plain-facing and can read n.s. for these enchants.");
        finding(section, "Crouch is active under the default CROUCHING policy in this field; evaluate it with "
                + "--stance STANDING only if you want it disabled. Ender Shift raises max health and regenerates current health while low. "
                + "Hardened is small (marginal at axe pressure) because "
                + "armor rarely breaks in baseline duels. Armor-wear counters (Disintegrate, Demon Forged, Eagle Eye) "
                + "are not included for the same reason; see durability.tsv.");
        for (int i = 0; i < threats.size(); i++) {
            final Threat threat = threats.get(i);
            final double base = baselines[i].scoreA();
            final List<Insight> own = insights.stream().filter(x -> x.threat().equals(threat.id()))
                    .sorted(Comparator.comparingDouble(Insight::logitDelta).reversed()).toList();
            final String summary = own.isEmpty() ? "no significant defensive gain"
                    : String.join(", ", own.stream().limit(4).map(x -> x.enchant() + " "
                    + signed(x.delta()) + " (" + f4(x.base()) + " -> " + f4(x.score()) + ")").toList());
            finding(section, threat.id() + " [" + threat.wielder().type.name() + ", same set none]: baseline defender "
                    + f4(base) + "; " + summary);
        }
        final Map<String, Insight> bestByEnchant = new LinkedHashMap<>();
        for (final Insight x : insights) {
            bestByEnchant.merge(x.enchant(), x,
                    (a, b) -> a.logitDelta() >= b.logitDelta() ? a : b);
        }
        final List<Insight> best = new ArrayList<>(bestByEnchant.values());
        best.sort(Comparator.comparingDouble(Insight::logitDelta).reversed());
        for (final Insight x : best) {
            finding(section, "best trigger: " + x.enchant() + " vs " + x.threat() + " (" + x.placement() + "): "
                    + signed(x.delta()) + " (" + f4(x.base()) + " -> " + f4(x.score()) + ")");
        }
    }

    private void ablation() {
        record Build(String name, boolean bow, Setup setup) {}
        final List<Build> builds = new ArrayList<>();
        for (int i = 0; i < meleeField.size(); i++) builds.add(new Build(meleeNames.get(i), false, meleeField.get(i)));
        for (int i = 0; i < bowField.size(); i++) builds.add(new Build(bowNames.get(i), true, bowField.get(i)));

        record Task(Build build, String enchant, int level, Setup ablated) {}
        final List<Task> tasks = new ArrayList<>();
        for (final Build build : builds) {
            final Map<String, Integer> present = new TreeMap<>(build.setup().weapon().enchants());
            for (final ArmorPiece piece : build.setup().armor().values()) {
                piece.enchants().forEach((name, level) -> present.merge(name, level, Math::max));
            }
            for (final var entry : present.entrySet()) {
                Setup ablated = withWeaponEnchants(build.setup(), minus(build.setup().weapon().enchants(), entry.getKey()));
                for (final ArmorSlot slot : ArmorSlot.values()) {
                    final ArmorPiece piece = ablated.armor().get(slot);
                    if (piece != null) ablated = ablated.withPiece(slot, withPieceEnchants(piece, minus(piece.enchants(), entry.getKey())));
                }
                tasks.add(new Task(build, entry.getKey(), entry.getValue(), ablated));
            }
        }
        final Score[] full = new Score[builds.size()];
        Parallel.forEach(config.threads(), full.length, i -> full[i] = score(builds.get(i).setup(),
                builds.get(i).bow() ? bowField : meleeField));
        final Score[] ablated = new Score[tasks.size()];
        Parallel.forEach(config.threads(), ablated.length, i -> ablated[i] = score(tasks.get(i).ablated(),
                tasks.get(i).build().bow() ? bowField : meleeField));

        final List<List<String>> rows = new ArrayList<>();
        final Map<String, List<Double>> perEnchant = new TreeMap<>();
        for (int i = 0; i < tasks.size(); i++) {
            final Task t = tasks.get(i);
            final Score f = full[builds.indexOf(t.build())];
            final double delta = f.overall - ablated[i].overall;
            final double se = deltaSe(f, ablated[i]);
            perEnchant.computeIfAbsent(t.enchant(), k -> new ArrayList<>()).add(delta);
            rows.add(List.of(t.build().name(), t.enchant(), Integer.toString(t.level()), f4(f.overall),
                    f4(ablated[i].overall), signed(delta), f4(se), verdict(delta, Math.abs(delta) > 1.96 * se)));
        }
        add(new Table("enchant-ablation.tsv", "Ablation inside the sample builds",
                "Each row removes one enchant (everywhere it appears) from one sample build and fights the same four sample "
                        + "builds (including the unmodified build itself). delta = full build minus ablated build: positive "
                        + "means the enchant helps that build.",
                List.of("build", "enchant", "level", "full", "ablated", "delta", "se", "verdict"), rows));

        final List<List<String>> summary = new ArrayList<>();
        perEnchant.entrySet().stream()
                .sorted(Comparator.comparingDouble((Map.Entry<String, List<Double>> e) -> -mean(e.getValue())))
                .forEach(e -> summary.add(List.of(e.getKey(), Integer.toString(e.getValue().size()),
                        signed(mean(e.getValue())), signed(e.getValue().stream().min(Double::compare).orElse(0.0)),
                        signed(e.getValue().stream().max(Double::compare).orElse(0.0)))));
        add(new Table("enchant-ablation-summary.tsv", "Ablation summary per enchant",
                "Mean, minimum and maximum ablation delta over the sample builds that carry the enchant.",
                List.of("enchant", "builds", "meanDelta", "minDelta", "maxDelta"), summary));
    }

    private static double mean(final List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
    }

    // ---------------------------------------------------------------------------------------------
    // 4: gear sets
    // ---------------------------------------------------------------------------------------------

    private void gearSets() {
        final List<String> sets = new ArrayList<>();
        sets.add(null);
        sets.addAll(new TreeSet<>(tuning.gearSetIds()));
        final List<Setup> candidates = new ArrayList<>();
        final List<Wielder> owners = new ArrayList<>();
        for (final Wielder w : Wielder.values()) {
            for (final String set : sets) {
                candidates.add(withSet(w, set));
                owners.add(w);
            }
        }
        final Score[] scores = new Score[candidates.size()];
        final Score[] vsSamples = new Score[candidates.size()];
        Parallel.forEach(config.threads(), scores.length, i -> {
            scores[i] = score(candidates.get(i), field(owners.get(i)));
            vsSamples[i] = score(candidates.get(i), sampleField(owners.get(i)));
        });

        final List<List<String>> rows = new ArrayList<>();
        final Map<Wielder, Score> none = new HashMap<>();
        final Map<Wielder, Score> control = new HashMap<>();
        for (int i = 0; i < scores.length; i++) {
            if (candidates.get(i).gearSet() == null) none.put(owners.get(i), scores[i]);
            if ("grinder".equals(candidates.get(i).gearSet())) control.put(owners.get(i), scores[i]);
        }
        for (int i = 0; i < scores.length; i++) {
            final Wielder w = owners.get(i);
            final Score base = none.get(w);
            final double delta = scores[i].overall - base.overall;
            rows.add(List.of(w.name(), candidates.get(i).gearSet() == null ? "none" : candidates.get(i).gearSet(),
                    f4(scores[i].overall), signed(delta), signed(scores[i].overall - control.get(w).overall),
                    f4(deltaSe(scores[i], base)),
                    verdict(delta, Math.abs(delta) > 1.96 * deltaSe(scores[i], base)), f4(scores[i].worst),
                    names(w).get(scores[i].worstIndex), perOpponent(names(w), scores[i].perOpponent, false),
                    f4(vsSamples[i].overall), perOpponent(sampleNames(w), vsSamples[i].perOpponent, false)));
        }
        add(new Table("gearsets.tsv", "Gear sets (same weapon per row)",
                "Four set pieces (24 armor, 16 toughness) with Protection IV on each; every comparison holds the weapon "
                        + "constant (sword rows face sword opponents, axe rows axe opponents, bow rows bow opponents, all "
                        + "with the matched weapon and no CE enchants). 'overall' and the delta are against the category's "
                        + "plain opponents; delta is versus the no-set baseline (netherite). Set pieces carry their own "
                        + "armor stats (24 armor / 16 toughness against netherite's 20 / 12), so most of that delta is the "
                        + "stats, not the set's effect. 'deltaVsGrinder' removes it: Grinder's only effects are PvE "
                        + "(unmodeled), which makes it the stats-only control. 'overallVsSamples' is against the four "
                        + "fully enchanted sample builds.",
                List.of("wielder", "set", "overall", "delta", "deltaVsGrinder", "se", "verdict", "worst", "worstOpponent",
                        "vsPlain", "overallVsSamples", "vsSamples"), rows));

        finding("Gear sets (head-to-head, mean win rate against the other sets)",
                "All gear-set matrix comparisons hold the weapon constant: sword vs sword, axe vs axe or bow vs bow, "
                        + "with Protection IV and no CE enchants; only the gear set changes.");
        for (final Wielder w : Wielder.values()) {
            final List<Setup> roster = new ArrayList<>();
            for (final String set : sets) roster.add(withSet(w, set));
            final List<String> labels = sets.stream().map(s -> s == null ? "none" : s).toList();
            final String category = w.name().toLowerCase(Locale.ROOT);
            final double[][] matrix = squareMatrix("gearsets-" + category, labels, roster);
            final List<String> header = new ArrayList<>();
            header.add("set");
            header.addAll(labels);
            header.add("meanVsOthers"); header.add("worstOpponent");
            header.add("bestAgainst");
            add(new Table("gearset-matrix-" + category + ".tsv",
                    "Gear set matrix (" + category + " weapon constant, row set vs column set)",
                    "Both fighters use the same " + category + " weapon build (Sharpness/Power V for its weapon, "
                            + "Protection IV armor, no CE enchants); only the gear set differs. Win rate of the row set "
                            + "against the column set.",
                    header, matrixRows(labels, matrix)));
            matrixFindings("Gear sets (head-to-head, mean win rate against the other sets)",
                    category + " ", labels, matrix);
        }
    }

    private List<List<String>> matrixRows(final List<String> labels, final double[][] matrix) {
        final List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            final List<String> row = new ArrayList<>();
            row.add(labels.get(i));
            int worst = -1;
            int best = -1;
            for (int j = 0; j < labels.size(); j++) {
                row.add(f4(matrix[i][j]));
                if (i == j) continue;
                if (worst < 0 || matrix[i][j] < matrix[i][worst]) worst = j;
                if (best < 0 || matrix[i][j] > matrix[i][best]) best = j;
            }
            row.add(f4(meanVsOthers(matrix, i)));
            row.add(worst < 0 ? "" : labels.get(worst) + " (" + f4(matrix[i][worst]) + ")");
            row.add(best < 0 ? "" : labels.get(best) + " (" + f4(matrix[i][best]) + ")");
            rows.add(row);
        }
        return rows;
    }

    private static double meanVsOthers(final double[][] matrix, final int row) {
        double sum = 0.0;
        for (int j = 0; j < matrix.length; j++) if (j != row) sum += matrix[row][j];
        return matrix.length > 1 ? sum / (matrix.length - 1) : 0.0;
    }

    /** One finding line per row, best mean first, naming each row's counter. */
    private void matrixFindings(final String section, final String prefix, final List<String> labels, final double[][] matrix) {
        final List<Integer> order = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) order.add(i);
        order.sort(Comparator.comparingDouble((Integer i) -> -meanVsOthers(matrix, i)));
        for (final int i : order) {
            int worst = -1;
            for (int j = 0; j < labels.size(); j++) if (j != i && (worst < 0 || matrix[i][j] < matrix[i][worst])) worst = j;
            finding(section, prefix + labels.get(i) + ": mean " + f4(meanVsOthers(matrix, i)) + ", countered by "
                    + labels.get(worst) + " (" + f4(matrix[i][worst]) + ")");
        }
    }

    /** Row-vs-column win rates; the lower triangle is the exact mirror of the upper one. */
    private double[][] squareMatrix(final String experiment, final List<String> labels, final List<Setup> setups) {
        final int n = setups.size();
        final double[][] matrix = new double[n][n];
        final int[][] cells = new int[n * (n + 1) / 2][];
        final TimeoutRow[] records = new TimeoutRow[cells.length];
        int k = 0;
        for (int i = 0; i < n; i++) for (int j = i; j < n; j++) cells[k++] = new int[]{i, j};
        Parallel.forEach(config.threads(), cells.length, c -> {
            final int i = cells[c][0];
            final int j = cells[c][1];
            final var result = matchup.runDetailed(setups.get(i), setups.get(j), config.trials(),
                    SetupSearch.matchupSeed(config.seed(), setups.get(i), setups.get(j)));
            final WinRate rate = result.rate();
            matrix[i][j] = rate.scoreA();
            matrix[j][i] = rate.scoreB();
            records[c] = new TimeoutRow(experiment, labels.get(i), labels.get(j), result);
        });
        timeouts.addAll(List.of(records));
        return matrix;
    }

    // ---------------------------------------------------------------------------------------------
    // 5: weapons
    // ---------------------------------------------------------------------------------------------

    private void weapons() {
        final List<WeaponType> types = List.of(WeaponType.NETHERITE_SWORD, WeaponType.NETHERITE_AXE, WeaponType.BOW);
        final List<Setup> candidates = types.stream().map(BalanceAnalysis::baseline).toList();
        final Score[] scores = new Score[candidates.size()];
        final Score[] vsSamples = new Score[candidates.size()];
        Parallel.forEach(config.threads(), scores.length, i -> {
            final Wielder w = types.get(i) == WeaponType.BOW ? Wielder.BOW : Wielder.SWORD;
            scores[i] = score(candidates.get(i), field(w));
            vsSamples[i] = score(candidates.get(i), sampleField(w));
        });
        final List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < scores.length; i++) {
            final Wielder w = types.get(i) == WeaponType.BOW ? Wielder.BOW : Wielder.SWORD;
            rows.add(List.of(types.get(i).name(), Integer.toString((int) types.get(i).damage()), f4(scores[i].overall),
                    f4(scores[i].se), f4(scores[i].worst), names(w).get(scores[i].worstIndex),
                    perOpponent(names(w), scores[i].perOpponent, false), f4(vsSamples[i].overall),
                    perOpponent(sampleNames(w), vsSamples[i].perOpponent, false)));
        }
        add(new Table("weapons.tsv", "Weapons at the same gear set (none / netherite Protection IV)",
                "Same gear set on both fighters: none, i.e. netherite Protection IV armor on all four pieces, no CE "
                        + "enchants. Sharpness V melee weapons and a Power V bow are compared at that constant set. "
                        + "'overall' is against the category's plain opponents (so melee weapons include a mirror), "
                        + "'overallVsSamples' against the four sample builds. Melee compares only netherite sword and axe, "
                        + "including Armor Impact but ignoring attack speed. Bows are a separate field and cannot face "
                        + "melee weapons; see weapon-matrix-by-set.tsv for the explicit same-set melee comparison across "
                        + "every set.",
                List.of("weapon", "baseDamage", "overall", "se", "worst", "worstOpponent", "vsPlain", "overallVsSamples",
                        "vsSamples"), rows));

        for (int i = 0; i < scores.length; i++) {
            finding("Weapons", types.get(i) + " (same set none / netherite P4, Sharpness/Power V): "
                    + f4(scores[i].overall) + " vs plain opponents (worst " + f4(scores[i].worst) + ")");
        }
        final List<Setup> melee = candidates.subList(0, MELEE_WEAPONS.size());
        final List<String> labels = MELEE_WEAPONS.stream().map(Enum::name).toList();
        final double[][] matrix = squareMatrix("weapons-melee", labels, melee);
        final List<String> header = new ArrayList<>();
        header.add("weapon");
        header.addAll(labels);
        header.add("meanVsOthers"); header.add("worstOpponent");
        header.add("bestAgainst");
        add(new Table("weapon-matrix.tsv", "Melee weapon matrix (same gear set = none / netherite P4; row vs column)",
                "Sword-vs-axe and mirror win rates with both fighters wearing the same gear set (none = netherite "
                        + "Protection IV on every piece), Sharpness V, no CE enchants; only the weapon differs. Bows are a "
                        + "separate category and never face melee weapons.",
                header, matrixRows(labels, matrix)));
        matrixFindings("Weapons", "head-to-head (same set none) ", labels, matrix);

        // Explicit same-set weapon comparison: sword vs axe for every gear set, nothing else differs.
        final List<String> sets = new ArrayList<>();
        sets.add(null);
        sets.addAll(new TreeSet<>(tuning.gearSetIds()));
        final List<List<String>> bySet = new ArrayList<>();
        for (final String set : sets) {
            final Setup sword = withSet(Wielder.SWORD, set);
            final Setup axe = withSet(Wielder.AXE, set);
            final var result = matchup.runDetailed(sword, axe, config.trials(),
                    SetupSearch.matchupSeed(config.seed(), sword, axe));
            final WinRate rate = result.rate();
            timeouts.add(new TimeoutRow("weapon-matrix-by-set", set == null ? "none" : set,
                    "NETHERITE_SWORD vs NETHERITE_AXE", result));
            final double pSword = rate.scoreA();
            final double pAxe = rate.scoreB();
            final double se = Math.sqrt(pSword * (1.0 - pSword) / rate.trials());
            final String label = set == null ? "none" : set;
            bySet.add(List.of(label, "NETHERITE_SWORD", "NETHERITE_AXE", Long.toString(rate.trials()),
                    f4(pSword), f4(pAxe), f4(se), Integer.toString(rate.winsA()), Integer.toString(rate.winsB()),
                    Integer.toString(rate.draws())));
            finding("Weapons", "same-set sword vs axe (" + label + "): sword " + f4(pSword) + ", axe " + f4(pAxe)
                    + " (" + rate.trials() + " trials)");
        }
        add(new Table("weapon-matrix-by-set.tsv", "Same-set sword vs axe across gear sets",
                "Both fighters wear the same gear set: either none (netherite Protection IV on every piece) or the named "
                        + "set with Protection IV. Both use a Sharpness V netherite weapon and no custom enchants; the only "
                        + "difference is NETHERITE_SWORD vs NETHERITE_AXE. Bows are a separate category.",
                List.of("set", "weaponA", "weaponB", "trials", "swordWinRate", "axeWinRate", "se", "swordWins",
                        "axeWins", "draws"), bySet));
    }

    // ---------------------------------------------------------------------------------------------
    // 6: build matrices and counters
    // ---------------------------------------------------------------------------------------------

    private void buildMatrices() {
        for (final boolean bow : new boolean[]{false, true}) {
            final List<Setup> builds = bow ? bowField : meleeField;
            final List<String> labels = bow ? bowNames : meleeNames;
            final double[][] matrix = squareMatrix(bow ? "sample-bow" : "sample-melee", labels, builds);
            final List<String> header = new ArrayList<>();
            header.add("build");
            header.addAll(labels);
            header.add("meanVsOthers"); header.add("worstOpponent");
            header.add("bestAgainst");
            add(new Table("matrix-" + (bow ? "bow" : "melee") + ".tsv",
                    "Sample build matrix (" + (bow ? "bow" : "melee") + ", row vs column)",
                    "Win rate of the row build against the column build; 'worstOpponent' is the counter.",
                    header, matrixRows(labels, matrix)));
            matrixFindings("Counters", bow ? "bow " : "melee ", labels, matrix);
        }
    }

    private void fullCapLoadouts() {
        final List<List<String>> rows = new ArrayList<>();
        for (final boolean bow : new boolean[]{false, true}) {
            final List<Setup> samples = bow ? bowField : meleeField;
            final List<Setup> full = bow ? fullBow : fullMelee;
            final List<String> labels = bow ? bowNames : meleeNames;
            final String category = bow ? "bow" : "melee";
            final double[][] matrix = squareMatrix("full-cap-" + category, labels, full);
            final List<String> header = new ArrayList<>(List.of("build"));
            header.addAll(labels);
            header.addAll(List.of("meanVsOthers", "worstOpponent", "bestAgainst"));
            add(new Table("matrix-full-cap-" + category + ".tsv", "Full-cap " + category + " matrix (row vs column)",
                    "Every weapon and armor piece uses exactly " + tuning.ceSlotCap() + " custom enchant slots.",
                    header, matrixRows(labels, matrix)));
            matrixFindings("Full-cap loadouts", category + " ", labels, matrix);
            final List<Integer> ranked = new ArrayList<>();
            for (int i = 0; i < labels.size(); i++) ranked.add(i);
            ranked.sort(Comparator.comparingDouble((Integer i) -> -meanVsOthers(matrix, i)));
            (bow ? bowRanked : meleeRanked).addAll(ranked);
            final Score[] sampleScores = scoreAll(samples, full);
            final Score[] fullScores = scoreAll(full, full);
            for (int i = 0; i < full.size(); i++) {
                rows.add(List.of(category, labels.get(i), Integer.toString(tuning.ceSlotCap()),
                        f4(sampleScores[i].overall), f4(fullScores[i].overall),
                        signed(fullScores[i].overall - sampleScores[i].overall), describe(full.get(i))));
            }
        }
        add(new Table("full-cap-loadouts.tsv", "Every item filled to the active CE cap",
                "Over-cap sample items are trimmed by a fixed per-template seed, then unused slots are filled with seeded "
                        + "legal roster enchants at max level. Both versions fight the same four full-cap opponents; "
                        + "the comparison measures these fills, not an optimal selection of enchants.",
                List.of("category", "sample", "capPerItem", "sampleVsFull", "filledVsFull", "delta", "fullBuild"), rows));
    }

    // ---------------------------------------------------------------------------------------------
    // 8: max vanilla enchants
    // ---------------------------------------------------------------------------------------------

    private record Experiment(String label, Gear gear) {}

    private static final List<Experiment> EXPERIMENTS = List.of(
            new Experiment("baseline (Protection IV, weapon V)", Gear.BASE),
            new Experiment("Protection VI", new Gear(6, 0, 0, 5, false)),
            new Experiment("Sharpness/Power VII", new Gear(4, 0, 0, 7, false)),
            new Experiment("Fire Aspect IV / Flame III", new Gear(4, 0, 0, 5, true)),
            new Experiment("Unbreaking V", new Gear(4, 0, 5, 5, false)),
            new Experiment("Protection VI + weapon VII", new Gear(6, 0, 0, 7, false)),
            new Experiment("Protection VI + Unbreaking V", new Gear(6, 0, 5, 5, false)),
            new Experiment("Protection VI + weapon VII + fire", new Gear(6, 0, 0, 7, true)),
            new Experiment("all max", Gear.MAX));

    private void maxVanilla() {
        record Row(Wielder wielder, Experiment experiment, Setup setup) {}
        final List<Row> rows = new ArrayList<>();
        final Map<Wielder, Integer> baseIndex = new HashMap<>();
        for (final Wielder w : Wielder.values()) {
            for (final Experiment e : EXPERIMENTS) {
                // An axe has no fire enchant: its fire rows would repeat the rows without fire.
                if (e.gear().fire() && w == Wielder.AXE && !e.gear().equals(Gear.MAX)) continue;
                if (e.gear().equals(Gear.BASE)) baseIndex.put(w, rows.size());
                rows.add(new Row(w, e, build(w.type, e.gear(), ArmorMaterial.NETHERITE, null)));
            }
        }
        final Matchup off = engine(durabilityPolicy(false, DuelPolicy.DEFAULT_ARMOR_IMPACT_RANK));
        final Score[] plain = new Score[rows.size()];
        final Score[] max = new Score[rows.size()];
        final Score[] plainOff = new Score[rows.size()];
        final Score[] maxOff = new Score[rows.size()];
        Parallel.forEach(config.threads(), rows.size(), i -> {
            final Row r = rows.get(i);
            plain[i] = score(r.setup(), field(r.wielder()));
            max[i] = score(r.setup(), maxField(r.wielder()));
            plainOff[i] = score(r.setup(), field(r.wielder()), off, config.trials());
            maxOff[i] = score(r.setup(), maxField(r.wielder()), off, config.trials());
        });

        final List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            final Row r = rows.get(i);
            final int b = baseIndex.get(r.wielder());
            final double dPlain = plain[i].overall - plain[b].overall;
            final double dMax = max[i].overall - max[b].overall;
            final double sePlain = deltaSe(plain[i], plain[b]);
            final double seMax = deltaSe(max[i], max[b]);
            out.add(List.of(r.wielder().name(), r.experiment().label(), describe(r.setup()), f4(plain[i].overall),
                    signed(dPlain), f4(sePlain), verdict(dPlain, Math.abs(dPlain) > 1.96 * sePlain), f4(max[i].overall),
                    signed(dMax), f4(seMax), verdict(dMax, Math.abs(dMax) > 1.96 * seMax), f4(plainOff[i].overall),
                    f4(maxOff[i].overall), signed(max[i].overall - maxOff[i].overall),
                    perOpponent(maxNames(r.wielder()), max[i].perOpponent, false)));
            if (r.experiment().gear().equals(Gear.MAX)) {
                finding("Max vanilla enchants", r.wielder().name().toLowerCase(Locale.ROOT) + " all max: vs plain "
                        + f4(plain[i].overall) + ", vs max field " + f4(max[i].overall) + " ("
                        + f4(maxOff[i].overall) + " with durability off)");
            } else if (i != b && !r.experiment().label().contains("+")) {
                finding("Max vanilla enchants", r.wielder().name().toLowerCase(Locale.ROOT) + " " + r.experiment().label()
                        + ": vs plain " + signed(dPlain) + " (" + f4(plain[b].overall) + " -> " + f4(plain[i].overall) + ", "
                        + verdict(dPlain, Math.abs(dPlain) > 1.96 * sePlain) + "), vs max field " + signed(dMax) + " ("
                        + f4(max[b].overall) + " -> " + f4(max[i].overall) + ", "
                        + verdict(dMax, Math.abs(dMax) > 1.96 * seMax) + ")");
            }
        }
        add(new Table("max-vanilla.tsv", "Maximum vanilla enchants",
                "Netherite armor and the matched weapon with the shipped vanilla maximums (Protection VI on all four pieces, "
                        + "Sharpness/Power VII, Fire Aspect IV on swords, Flame III on bows, Unbreaking V on all four pieces) "
                        + "added alone and together. 'vsPlain' fights the category's plain opponents (field.tsv), "
                        + "'vsMax' max-vanilla opponents (netherite melee weapons; bows with and "
                        + "without Projectile Protection VI, diamond armor). Deltas are versus the wielder's own baseline row; "
                        + "'NoDurability' re-runs the same builds with armor durability switched off, and 'durabilityEffect' "
                        + "is vsMax minus vsMaxNoDurability. Axes have no fire enchant, so their fire rows are omitted.",
                List.of("wielder", "experiment", "build", "vsPlain", "deltaPlain", "sePlain", "verdictPlain", "vsMax",
                        "deltaMax", "seMax", "verdictMax", "vsPlainNoDurability", "vsMaxNoDurability", "durabilityEffect",
                        "vsMaxOpponents"), out));
    }

    // ---------------------------------------------------------------------------------------------
    // 9: durability, Armor Impact and the axe-vs-sword question
    // ---------------------------------------------------------------------------------------------

    private void durabilityStudy() {
        record Setting(String label, boolean on, int rank) {}
        final List<Setting> settings = List.of(new Setting("durability off", false, 0),
                new Setting("wear only (impact rank 0)", true, 0), new Setting("impact rank 1", true, 1),
                new Setting("impact rank 5", true, 5), new Setting("impact rank 10", true, 10),
                new Setting("impact rank 20", true, 20));
        final Matchup[] engines = settings.stream().map(s -> engine(durabilityPolicy(s.on(), s.rank()))).toArray(Matchup[]::new);
        final Gear guarded = new Gear(BASE_PROTECTION, 0, 5, BASE_WEAPON_LEVEL, false);
        final Gear maxNoUnbreaking = new Gear(6, 0, 0, 7, true);
        final List<String> attackerNames = List.of("axe baseline", "axe max", "sword baseline (control)", "sword max (control)");
        final List<Setup> attackers = List.of(build(WeaponType.NETHERITE_AXE, Gear.BASE, ArmorMaterial.NETHERITE, null),
                build(WeaponType.NETHERITE_AXE, Gear.MAX, ArmorMaterial.NETHERITE, null),
                build(WeaponType.NETHERITE_SWORD, Gear.BASE, ArmorMaterial.NETHERITE, null),
                build(WeaponType.NETHERITE_SWORD, Gear.MAX, ArmorMaterial.NETHERITE, null));
        final List<String> defenderNames = List.of("sword baseline, Unbreaking 0", "sword baseline, Unbreaking V",
                "sword max, Unbreaking 0", "sword max, Unbreaking V");
        final List<Setup> defenders = List.of(build(WeaponType.NETHERITE_SWORD, Gear.BASE, ArmorMaterial.NETHERITE, null),
                build(WeaponType.NETHERITE_SWORD, guarded, ArmorMaterial.NETHERITE, null),
                build(WeaponType.NETHERITE_SWORD, maxNoUnbreaking, ArmorMaterial.NETHERITE, null),
                build(WeaponType.NETHERITE_SWORD, Gear.MAX, ArmorMaterial.NETHERITE, null));
        final int a = attackers.size();
        final int d = defenders.size();
        final int s = settings.size();
        final double[] rate = new double[a * d * s];
        Parallel.forEach(config.threads(), rate.length, i -> {
            final int attacker = i / (d * s);
            final int defender = (i / s) % d;
            rate[i] = engines[i % s].run(attackers.get(attacker), defenders.get(defender), config.trials(),
                    SetupSearch.matchupSeed(config.seed(), attackers.get(attacker), defenders.get(defender))).scoreA();
        });

        final List<List<String>> rows = new ArrayList<>();
        for (int x = 0; x < a; x++) {
            for (int y = 0; y < d; y++) {
                final double reference = rate[(x * d + y) * s];
                for (int z = 0; z < s; z++) {
                    final double p = rate[(x * d + y) * s + z];
                    rows.add(List.of(attackerNames.get(x), defenderNames.get(y), settings.get(z).label(), f4(p),
                            f4(Math.sqrt(p * (1.0 - p) / config.trials())), signed(p - reference)));
                }
            }
        }
        add(new Table("durability.tsv", "Durability, Unbreaking and mcMMO Armor Impact",
                "Win rate of the attacker (an axe or, as a control, a sword) against a sword defender, by durability "
                        + "setting. 'durability off' is the old model. 'wear only' keeps vanilla wear and breakage but turns "
                        + "Armor Impact off (rank 0); 'impact rank N' adds mcMMO's axe-only Armor Impact (25% per worn piece "
                        + "per landed axe hit) at that rank. Only the axe can apply Armor Impact, so "
                        + "the sword controls show what vanilla wear alone does. delta is versus 'durability off'.",
                List.of("attacker", "defender", "setting", "attackerWinRate", "se", "deltaVsOff"), rows));

        for (int y = 0; y < d; y++) {
            for (int x = 0; x < 2; x++) {
                final int base = (x * d + y) * s;
                finding("Durability and Armor Impact", attackerNames.get(x) + " vs " + defenderNames.get(y) + ": off "
                        + f4(rate[base]) + ", wear only " + f4(rate[base + 1]) + ", rank 1 " + f4(rate[base + 2])
                        + ", rank 5 " + f4(rate[base + 3]) + ", rank 10 " + f4(rate[base + 4]) + ", rank 20 "
                        + f4(rate[base + 5]));
            }
            final int control = (2 * d + y) * s;
            finding("Durability and Armor Impact", "sword baseline (control) vs " + defenderNames.get(y)
                    + ": off " + f4(rate[control]) + ", wear only " + f4(rate[control + 1]) + ", rank 20 "
                    + f4(rate[control + 5]) + " (Armor Impact needs an axe, so rank barely matters)");
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 10: gear sets with max vanilla enchants, and fire resistance
    // ---------------------------------------------------------------------------------------------

    private void gearSetsAtMax() {
        final List<String> sets = new ArrayList<>();
        sets.add(null);
        sets.addAll(new TreeSet<>(tuning.gearSetIds()));
        record Row(Wielder wielder, String set, Setup setup) {}
        final List<Row> rows = new ArrayList<>();
        for (final Wielder w : Wielder.values()) {
            for (final String set : sets) rows.add(new Row(w, set, build(w.type, Gear.MAX, ArmorMaterial.NETHERITE, set)));
        }
        final Matchup off = engine(durabilityPolicy(false, DuelPolicy.DEFAULT_ARMOR_IMPACT_RANK));
        final Score[] on = new Score[rows.size()];
        final Score[] none = new Score[rows.size()];
        final Score[] plain = new Score[rows.size()];
        Parallel.forEach(config.threads(), rows.size(), i -> {
            final Row r = rows.get(i);
            on[i] = score(r.setup(), maxField(r.wielder()));
            none[i] = score(r.setup(), maxField(r.wielder()), off, config.trials());
            plain[i] = score(r.setup(), field(r.wielder()));
        });
        final List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            final Row r = rows.get(i);
            final int base = i - sets.indexOf(r.set());
            final double delta = on[i].overall - on[base].overall;
            out.add(List.of(r.wielder().name(), r.set() == null ? "none" : r.set(), f4(on[i].overall), signed(delta),
                    f4(deltaSe(on[i], on[base])), f4(none[i].overall), signed(on[i].overall - none[i].overall),
                    f4(plain[i].overall), perOpponent(maxNames(r.wielder()), on[i].perOpponent, false)));
        }
        add(new Table("gearsets-max.tsv", "Gear sets with max vanilla enchants and durability",
                "Each set's four pieces with Protection VI and Unbreaking V, plus the matched weapon at Sharpness/Power VII "
                        + "and the best fire enchant, against the category's max-vanilla opponents. 'delta' is versus the same build "
                        + "in plain netherite; 'noDurability' repeats the duel with armor durability switched off and "
                        + "'durabilityEffect' is the difference. Set pieces have more armor and more durability (480/680/640/560 "
                        + "vs 407/592/555/481) but lose the bonus when any piece breaks.",
                List.of("wielder", "set", "vsMax", "delta", "se", "vsMaxNoDurability", "durabilityEffect", "vsPlain",
                        "vsMaxOpponents"), out));
        for (final Wielder w : Wielder.values()) {
            final List<Integer> mine = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).wielder() == w) mine.add(i);
            mine.sort(Comparator.comparingDouble((Integer i) -> -on[i].overall));
            final int best = mine.get(0);
            final int worst = mine.get(mine.size() - 1);
            finding("Gear sets at max vanilla", w.name().toLowerCase(Locale.ROOT) + ": best "
                    + (rows.get(best).set() == null ? "none" : rows.get(best).set()) + " " + f4(on[best].overall)
                    + ", worst " + (rows.get(worst).set() == null ? "none" : rows.get(worst).set()) + " "
                    + f4(on[worst].overall) + " (vs max field, durability on)");
        }
        fireResistance();
    }

    private void fireResistance() {
        if (!tuning.enchant("Obsidianshield").enabled() || tuning.ceSlotCap() == 0) return;
        final List<List<String>> rows = new ArrayList<>();
        final Setup fireSword = build(WeaponType.NETHERITE_SWORD, Gear.MAX, ArmorMaterial.NETHERITE, null);
        final Setup axeTarget = build(WeaponType.NETHERITE_AXE, new Gear(6, 0, 5, 7, false), ArmorMaterial.NETHERITE, null);
        final Setup flameBow = build(WeaponType.BOW, Gear.MAX, ArmorMaterial.NETHERITE, null);
        final Setup bowTarget = build(WeaponType.BOW, new Gear(6, 0, 5, 7, false), ArmorMaterial.NETHERITE, null);
        final Setup plainSword = build(WeaponType.NETHERITE_SWORD, new Gear(6, 0, 5, 7, false), ArmorMaterial.NETHERITE, null);

        // Molten: the defender's armor sets its attacker on fire when it procs.
        final Placed molten = placeOnto(axeTarget, "Molten", tuning.enchant("Molten").maxLevel(), Integer.MAX_VALUE);
        record Case(String scenario, Setup attacker, Setup withoutShield, Setup attackerWithShield, Setup defenderWithShield) {}
        final List<Case> cases = new ArrayList<>();
        cases.add(new Case("sword Fire Aspect IV burns an axe defender (shield on defender, one piece)", fireSword,
                axeTarget, null, placeOnto(axeTarget, "Obsidianshield", 1, 1).setup()));
        cases.add(new Case("bow Flame III burns a bow defender (shield on defender, one piece)", flameBow, bowTarget,
                null, placeOnto(bowTarget, "Obsidianshield", 1, 1).setup()));
        if (molten != null) {
            cases.add(new Case("axe defender with max Molten burns a sword attacker (shield on attacker, one piece)",
                    plainSword, molten.setup(), placeOnto(plainSword, "Obsidianshield", 1, 1).setup(), null));
        }
        for (final Case c : cases) {
            final Setup shieldedAttacker = c.attackerWithShield() == null ? c.attacker() : c.attackerWithShield();
            final Setup shieldedDefender = c.defenderWithShield() == null ? c.withoutShield() : c.defenderWithShield();
            final WinRate bare = matchup.run(c.attacker(), c.withoutShield(), config.trials(),
                    SetupSearch.matchupSeed(config.seed(), c.attacker(), c.withoutShield()));
            final WinRate shield = matchup.run(shieldedAttacker, shieldedDefender, config.trials(),
                    SetupSearch.matchupSeed(config.seed(), c.attacker(), c.withoutShield()));
            final double pBare = bare.scoreA();
            final double pShield = shield.scoreA();
            final double se = Math.sqrt((pBare * (1 - pBare) + pShield * (1 - pShield)) / config.trials());
            rows.add(List.of(c.scenario(), f4(pBare), f4(pShield), signed(pShield - pBare), f4(se)));
            finding("Max vanilla enchants", "Obsidianshield (Fire Resistance, one piece): " + c.scenario() + ": "
                    + f4(pBare) + " -> " + f4(pShield) + " attacker win rate");
        }
        add(new Table("fire-resistance.tsv", "Obsidianshield against fire sources",
                "Attacker win rate without and with a single Obsidianshield piece on the burning fighter. Worn Obsidianshield "
                        + "grants Fire Resistance, which refuses on_fire damage (Fire Aspect, Flame, Molten, Infernal and "
                        + "Hellfire burns) while the burn timer keeps running; direct hits and explosions are unaffected. "
                        + "Resistance reduces each burn pulse, armor does not.",
                List.of("scenario", "withoutShield", "withShield", "delta", "se"), rows));
    }

    // ---------------------------------------------------------------------------------------------
    // 11: pairwise synergy and per-piece placement
    // ---------------------------------------------------------------------------------------------

    private record Single(String name, int level, Placed placed, Score score) {}

    private record PairRow(String a, String b, String placementA, String placementB, Score single1, Score single2,
                           Score pair, Score base, double raw, double rawSe, double logitSynergy, boolean saturated) {
        String verdict() {
            if (Math.abs(raw) <= 1.96 * rawSe) return "additive";
            return raw > 0 ? "synergy" : "anti-synergy";
        }
    }

    /** Legal armor enchants per wielder, kept for the placement experiment. */
    private final Map<Wielder, List<Single>> armorSingles = new LinkedHashMap<>();

    private static boolean saturatedScore(final double overall) {
        return overall >= SATURATED || overall <= 1.0 - SATURATED;
    }

    private void pairSynergy() {
        for (final Wielder w : Wielder.values()) pairGroup(w, false);
        for (final Wielder w : Wielder.values()) pairGroup(w, true);
    }

    /** Every legal pair of one kind (weapon enchants, or armor enchants on every legal piece) for one wielder. */
    private void pairGroup(final Wielder w, final boolean armor) {
        final int trials = config.pairTrials();
        final String group = w.name().toLowerCase(Locale.ROOT) + (armor ? "-armor" : "-weapon");
        final Setup base = baseline(w);
        final List<Setup> opponents = field(w);
        final Score baseScore = score(base, opponents, matchup, trials);

        final List<String> names = new ArrayList<>();
        final List<Placed> placements = new ArrayList<>();
        for (final String name : SetupSpace.roster()) {
            final Placed placed = placeOnto(base, name, tuning.enchant(name).maxLevel(), Integer.MAX_VALUE);
            if (placed == null || placed.placement().equals("weapon") == armor) continue;
            names.add(name);
            placements.add(placed);
        }
        final Score[] singles = new Score[names.size()];
        Parallel.forEach(config.threads(), singles.length,
                i -> singles[i] = score(placements.get(i).setup(), opponents, matchup, trials));
        if (armor) {
            final List<Single> armorCandidates = new ArrayList<>();
            for (int i = 0; i < singles.length; i++)
                armorCandidates.add(new Single(names.get(i), tuning.enchant(names.get(i)).maxLevel(), placements.get(i), singles[i]));
            armorSingles.put(w, armorCandidates);
        }

        record Task(int i, int j, Placed both) {}
        final List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < singles.length; i++) {
            for (int j = i + 1; j < singles.length; j++) {
                final Placed both = placeOnto(placements.get(i).setup(), names.get(j),
                        tuning.enchant(names.get(j)).maxLevel(), Integer.MAX_VALUE);
                if (both != null && both.placement().equals(placements.get(j).placement())) tasks.add(new Task(i, j, both));
            }
        }
        final Score[] scores = new Score[tasks.size()];
        Parallel.forEach(config.threads(), scores.length,
                k -> scores[k] = score(tasks.get(k).both().setup(), opponents, matchup, trials));

        final List<PairRow> rows = new ArrayList<>();
        for (int k = 0; k < tasks.size(); k++) {
            final Task t = tasks.get(k);
            final Score a = singles[t.i()];
            final Score b = singles[t.j()];
            final Score p = scores[k];
            final double raw = p.overall - a.overall - b.overall + baseScore.overall;
            final double se = Math.sqrt(p.se * p.se + a.se * a.se + b.se * b.se + baseScore.se * baseScore.se);
            final double logitSynergy = logit(p.overall, trials) - logit(a.overall, trials) - logit(b.overall, trials)
                    + logit(baseScore.overall, trials);
            final boolean saturated = saturatedScore(p.overall) || saturatedScore(a.overall) || saturatedScore(b.overall);
            rows.add(new PairRow(names.get(t.i()), names.get(t.j()), placements.get(t.i()).placement(),
                    t.both().placement(), a, b, p, baseScore, raw, se, logitSynergy, saturated));
        }
        rows.sort(Comparator.comparing(PairRow::saturated)
                .thenComparing(Comparator.comparingDouble(PairRow::logitSynergy).reversed()));

        final List<List<String>> out = new ArrayList<>();
        for (final PairRow r : rows) {
            out.add(List.of(r.a(), r.b(), r.placementA(), r.placementB(), f4(r.base().overall), f4(r.single1().overall),
                    f4(r.single2().overall), f4(r.pair().overall), signed(r.raw()), f4(r.rawSe()), r.verdict(),
                    signed(r.logitSynergy()), r.saturated() ? "yes" : "no",
                    LOW_CONFIDENCE.containsKey(r.a()) || LOW_CONFIDENCE.containsKey(r.b()) ? "LOW" : "normal"));
        }
        add(new Table("pair-synergy-" + group + ".tsv", "Pair synergy: " + group,
                "Each row adds two enchants at max level to the " + w.name().toLowerCase(Locale.ROOT) + " baseline ("
                        + (armor ? "armor enchants on every legal piece" : "weapon enchants")
                        + "), against the plain field with " + trials
                        + " trials per opponent. synergy = pair - a - b + baseline (win rates); se combines the four scores; "
                        + "logitSynergy does the same on log-odds, which stays meaningful when single effects are large. "
                        + "Rows with a pair or single score outside (0.02, 0.98) sort last. No multiple-testing correction.",
                List.of("enchantA", "enchantB", "placementA", "placementB", "base", "single1", "single2", "pair", "synergy",
                        "se", "verdict", "logitSynergy", "saturated", "confidence"), out));

        final String section = "Pair synergy";
        final long unsaturated = rows.stream().filter(r -> !r.saturated()).count();
        finding(section, group + ": " + names.size() + " enchants"
                + ", " + rows.size() + " legal pairs, " + unsaturated + " unsaturated, "
                + rows.stream().filter(r -> r.verdict().equals("synergy")).count() + " synergistic, "
                + rows.stream().filter(r -> r.verdict().equals("anti-synergy")).count() + " anti-synergistic");
        rows.stream().filter(r -> !r.saturated()).limit(3).forEach(r -> finding(section, group + " best synergy: " + pairLine(r)));
        final List<PairRow> reverse = new ArrayList<>(rows.stream().filter(r -> !r.saturated()).toList());
        java.util.Collections.reverse(reverse);
        reverse.stream().limit(3).forEach(r -> finding(section, group + " worst synergy: " + pairLine(r)));
        rows.stream().sorted(Comparator.comparingDouble((PairRow r) -> -r.pair().overall)).limit(3)
                .forEach(r -> finding(section, group + " strongest pair: " + pairLine(r)));
        rows.stream().sorted(Comparator.comparingDouble(r -> r.pair().overall)).limit(1)
                .forEach(r -> finding(section, group + " weakest pair: " + pairLine(r)));
    }

    private static String pairLine(final PairRow r) {
        return r.a() + " + " + r.b() + ": synergy " + signed(r.raw()) + " (logit " + signed(r.logitSynergy()) + ", "
                + r.verdict() + "; " + f4(r.single1().overall) + " and " + f4(r.single2().overall) + " alone, "
                + f4(r.pair().overall) + " together, baseline " + f4(r.base().overall) + ")"
                + (LOW_CONFIDENCE.containsKey(r.a()) || LOW_CONFIDENCE.containsKey(r.b()) ? " [LOW CONFIDENCE]" : "");
    }

    private void pieceCounts() {
        final int trials = config.pairTrials();
        final List<List<String>> rows = new ArrayList<>();
        final List<List<String>> slotRows = new ArrayList<>();
        for (final Wielder w : Wielder.values()) {
            final List<Single> singles = armorSingles.getOrDefault(w, List.of());
            if (singles.isEmpty()) continue;
            final Setup base = baseline(w);
            final List<Setup> opponents = field(w);
            final Score baseScore = score(base, opponents, matchup, trials);
            final int[] counts = {1, 2, 4};
            final Score[][] scores = new Score[singles.size()][counts.length];
            Parallel.forEach(config.threads(), singles.size() * counts.length, c -> {
                final Single s = singles.get(c / counts.length);
                final Placed placed = placeOnto(base, s.name(), s.level(), counts[c % counts.length]);
                scores[c / counts.length][c % counts.length] = score(placed.setup(), opponents, matchup, trials);
            });
            record Gain(String line, double delta) {}
            final List<String> onePiece = new ArrayList<>();
            final List<Gain> gains = new ArrayList<>();
            for (int i = 0; i < singles.size(); i++) {
                final Single single = singles.get(i);
                final List<ArmorSlot> slots = single.placed().slots();
                if (slots.size() < ArmorSlot.values().length) {
                    for (final ArmorSlot slot : slots) {
                        final Score only = slot == slots.getFirst() && slots.size() == 1 ? single.score()
                                : score(base.withPiece(slot, single.placed().setup().armor().get(slot)), opponents, matchup, trials);
                        slotRows.add(List.of(w.name(), single.name(), slot.name(), f4(baseScore.overall),
                                f4(only.overall), f4(single.score().overall)));
                    }
                }
                final Score one = scores[i][0];
                final Score two = scores[i][1];
                final Score four = scores[i][2];
                final double delta = four.overall - one.overall;
                final double se = deltaSe(four, one);
                final boolean sameAsOne = Math.abs(delta) <= 1.96 * se;
                if (sameAsOne) onePiece.add(singles.get(i).name());
                else gains.add(new Gain(singles.get(i).name() + " " + signed(delta) + " (" + f4(one.overall) + " -> "
                        + f4(four.overall) + ")", delta));
                rows.add(List.of(w.name(), singles.get(i).name(), Integer.toString(singles.get(i).placed().slots().size()),
                        f4(baseScore.overall), f4(one.overall), f4(two.overall), f4(four.overall), signed(delta), f4(se),
                        sameAsOne ? "one piece is enough" : delta > 0 ? "more pieces help" : "more pieces hurt"));
            }
            gains.sort(Comparator.comparingDouble((Gain g) -> -Math.abs(g.delta())));
            finding("Pair synergy", w.name().toLowerCase(Locale.ROOT) + " armor, no measurable difference between one "
                    + "piece (chest first) and every legal piece for: " + String.join(", ", onePiece));
            gains.stream().limit(5).forEach(g -> finding("Pair synergy", w.name().toLowerCase(Locale.ROOT)
                    + " armor, most from extra pieces (1 -> 4): " + g.line()));
        }
        add(new Table("piece-counts.tsv", "Armor enchants by number of pieces",
                "A max-level armor enchant on 1 piece (chest first, then legs, head, feet), on 2, and on every legal piece, "
                        + "against the plain field with " + trials + " trials per opponent. 'legalPieces' is how many pieces "
                        + "may carry it (boots-only, helmet-only and helmet-and-boots enchants fit fewer than four). Passive "
                        + "potion enchants take the strongest copy and never stack, so extra pieces change nothing for them.",
                List.of("wielder", "enchant", "legalPieces", "base", "onePiece", "twoPieces", "allPieces", "delta4v1", "se",
                        "verdict"), rows));
        add(new Table("restricted-placements.tsv", "Slot-restricted armor enchant placements",
                "Max-level slot-restricted enchants on each legal slot individually, compared with all legal slots.",
                List.of("wielder", "enchant", "slot", "base", "onlyThisSlot", "allLegalSlots"), slotRows));
    }

    // ---------------------------------------------------------------------------------------------
    // 7: setup search
    // ---------------------------------------------------------------------------------------------

    private void search() throws IOException {
        final List<List<String>> rows = new ArrayList<>();
        final int holdoutTrials = Math.multiplyExact(config.searchTrials(), 4);
        final long holdoutSeed = config.seed() + 3;
        final var evaluator = SetupSearch.matchups(tuning, DuelPolicy.DEFAULT, config.threads());
        for (final boolean bow : new boolean[]{false, true}) {
            final List<Setup> field = bow ? fullBow : fullMelee;
            final List<Integer> ranked = bow ? bowRanked : meleeRanked;
            final String label = bow ? "bow" : "melee";
            final Set<WeaponType> allowed = bow ? Set.of(WeaponType.BOW) : Set.copyOf(MELEE_WEAPONS);
            final List<String> names = bow ? bowNames : meleeNames;
            final List<SearchResult> results = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                final var searchConfig = new SearchConfig(Strategy.HILL_CLIMB, config.searchBudget(), config.searchTrials(),
                        config.seed() + i, field, field.get(ranked.get(i)), DuelPolicy.DEFAULT, config.threads());
                results.add(SetupSearch.runFull(space, searchConfig, evaluator, allowed));
            }
            final SearchResult winner = java.util.Collections.max(results, Comparator.comparingDouble(SearchResult::score));
            ScenarioIO.writeSetup(config.out().resolve("search-" + label + "-best.yml"), "best-" + label, winner.best(),
                    DuelPolicy.DEFAULT);
            for (int i = 0; i < results.size(); i++) {
                final SearchResult result = results.get(i);
                final double[] holdout = new double[field.size()];
                for (int j = 0; j < field.size(); j++) {
                    final Setup opponent = field.get(j);
                    final var stats = matchup.runDetailed(result.best(), opponent, holdoutTrials,
                            SetupSearch.matchupSeed(holdoutSeed, result.best(), opponent));
                    holdout[j] = stats.rate().scoreA();
                    timeouts.add(new TimeoutRow("search-holdout-" + label, "restart:" + names.get(ranked.get(i)),
                            names.get(j), stats));
                }
                final double worst = java.util.Arrays.stream(holdout).min().orElseThrow();
                final double mean = java.util.Arrays.stream(holdout).average().orElseThrow();
                final String start = names.get(ranked.get(i));
                final boolean selected = result == winner;
                finding("Setup search", label + " from " + start + (selected ? " (exported)" : "")
                        + ": search worst " + f4(result.score()) + ", holdout worst " + f4(worst) + " (mean " + f4(mean) + ")");
                rows.add(List.of(label, start, Long.toString(config.seed() + i), Integer.toString(config.searchBudget()),
                        Integer.toString(config.searchTrials()), f4(result.history().get(0).score()), f4(result.score()),
                        Integer.toString(result.evaluations()), selected ? "yes" : "no", Long.toString(holdoutSeed), f4(worst),
                        f4(mean), perOpponent(names, holdout, false), describe(result.best()), Integer.toString(tuning.ceSlotCap())));
            }
        }
        add(new Table("search.tsv", "Setup search restarts and holdout",
                "Three hill-climbs per category, from the three highest-ranked full-cap builds and with distinct seeds. "
                        + "Both candidates and opponents use exactly the active cap on all five items. "
                        + "Scores are worst-case over the same four opponents. Export uses the highest search score; the "
                        + "holdout uses an unused seed and 4x the trials and does not select the winner. It tests seed "
                        + "sensitivity, not generalization to different opponents.",
                List.of("category", "start", "seed", "budget", "trials", "startScore", "searchScore", "evaluations",
                        "exported", "holdoutSeed", "holdoutWorst", "holdoutMean", "holdoutVsOpponents", "bestSetup", "capPerItem"), rows));
    }

    // ---------------------------------------------------------------------------------------------
    // Findings and output
    // ---------------------------------------------------------------------------------------------

    private void timeoutTable() {
        timeouts.sort(Comparator.comparingDouble(TimeoutRow::rate).reversed());
        final List<List<String>> rows = new ArrayList<>();
        long trials = 0;
        long expired = 0;
        for (final TimeoutRow row : timeouts) {
            final var result = row.result();
            trials += result.rate().trials();
            expired += result.timeouts();
            rows.add(List.of(row.experiment(), row.a(), row.b(), Long.toString(result.rate().trials()),
                    Integer.toString(result.rate().draws()), Integer.toString(result.timeouts()),
                    Integer.toString(result.rate().draws() - result.timeouts()), f4(row.rate())));
        }
        add(new Table("timeouts.tsv", "Timeouts and draws",
                "One row per simulated matrix cell (mirrors included once) and search holdout matchup. "
                        + "A timeout reaches the tick cap with both fighters alive. A double KO is a draw, not a timeout.",
                List.of("experiment", "a", "b", "trials", "draws", "timeouts", "doubleKOs", "timeoutRate"), rows));
        finding("Timeout frequency", expired + " / " + trials + " recorded trials timed out (" + f4(100.0 * expired / trials)
                + "%); matchup range " + f4(100.0 * timeouts.getLast().rate()) + "% to "
                + f4(100.0 * timeouts.getFirst().rate()) + "%.");
        timeouts.stream().limit(5).forEach(row -> finding("Timeout frequency", row.experiment() + ": " + row.a()
                + " vs " + row.b() + " — " + row.result().timeouts() + "/" + row.result().rate().trials()
                + " (" + f4(100.0 * row.rate()) + "%)"));
    }

    private static boolean isWeaponImpact(final ImpactRow r) {
        return r.candidate().placement().equals("weapon");
    }

    private void summarize(final List<ImpactRow> impact) {
        final List<ImpactRow> modeled = impact.stream()
                .filter(r -> !NATURALLY_INERT.containsKey(r.candidate().enchant())).toList();
        for (final Wielder w : Wielder.values()) {
            for (final boolean weapon : new boolean[]{true, false}) {
                final String section = (weapon ? "Weapon enchants: " : "Armor enchants: ")
                        + w.name().toLowerCase(java.util.Locale.ROOT);
                final List<ImpactRow> own = modeled.stream()
                        .filter(r -> r.candidate().wielder() == w && isWeaponImpact(r) == weapon)
                        .sorted(Comparator.comparingDouble(ImpactRow::logitDelta).reversed()).toList();
                if (own.isEmpty()) continue;
                finding(section, "baseline " + w.name().toLowerCase(java.util.Locale.ROOT) + " wins "
                        + f4(own.get(0).baseline().overall) + " of its plain-field duels; rows below are ranked by log-odds gain "
                        + "(win rate before -> after), best first");
                own.stream().limit(10).forEach(r -> finding(section, "top: " + impactLine(r)));
                final List<ImpactRow> meaningful = own.stream().filter(ImpactRow::significant).toList();
                meaningful.stream().skip(Math.max(0, meaningful.size() - 5))
                        .forEach(r -> finding(section, "weakest measurable: " + impactLine(r)));
                own.stream().filter(r -> r.significant() && r.delta() < 0)
                        .forEach(r -> finding(section, "harmful: " + impactLine(r)));
                finding(section, own.stream().filter(ImpactRow::significant).count() + " of " + own.size()
                        + " enchants measurably change this wielder's win rate; "
                        + own.stream().filter(ImpactRow::saturated).count() + " are saturated (>= 0.98, ties in raw delta)");
                finding(section, "no measurable effect for this wielder: " + String.join(", ",
                        own.stream().filter(r -> !r.significant()).map(r -> r.candidate().enchant()).sorted().toList()));
            }
        }
        final long ops = modeled.stream().filter(r -> r.significant() && r.delta() >= STRONG).count();
        final long harmful = modeled.stream().filter(r -> r.significant() && r.delta() <= -STRONG).count();
        final long idle = modeled.stream().filter(r -> !r.significant()).count();
        finding("Enchant totals", modeled.size() + " enchant/wielder rows: " + ops + " OP (>= +0.10), " + harmful
                + " harmful (<= -0.10), " + idle + " not significant (no measurable effect for that wielder; many "
                + "melee-only armor enchants do nothing against arrows, and bow enchants do nothing for melee).");
        for (final boolean weapon : new boolean[]{true, false}) {
            final List<ImpactRow> subset = modeled.stream().filter(r -> isWeaponImpact(r) == weapon).toList();
            finding("Enchant totals", (weapon ? "weapon" : "armor") + " enchants only: " + subset.size() + " rows, "
                    + subset.stream().filter(r -> r.significant() && r.delta() >= STRONG).count() + " OP, "
                    + subset.stream().filter(r -> r.significant() && r.delta() <= -STRONG).count() + " harmful, "
                    + subset.stream().filter(r -> !r.significant()).count() + " not significant.");
        }
        final List<String> inertMeasured = new ArrayList<>();
        for (final ImpactRow r : impact) {
            if (NATURALLY_INERT.containsKey(r.candidate().enchant())) {
                inertMeasured.add(r.candidate().enchant() + "/" + r.candidate().wielder() + " " + signed(r.delta()));
            }
        }
        finding("Enchant totals", "Naturally inert entries measured (expected ~0, i.e. within noise): "
                + String.join(", ", inertMeasured));
        finding("Enchant totals", "Low confidence: Voodoo (Weakness -4 damage per level is vanilla's rule; the server jar's "
                + "value is unknown). Treat its numbers as provisional.");
    }

    private String impactLine(final ImpactRow r) {
        return r.candidate().enchant() + " " + r.candidate().level() + " (" + r.candidate().placement() + "): "
                + signed(r.delta()) + " (" + f4(r.baseline().overall) + " -> " + f4(r.score().overall) + ", "
                + verdict(r.delta(), r.significant()) + (r.saturated() ? ", saturated" : "") + ")"
                + (LOW_CONFIDENCE.containsKey(r.candidate().enchant()) ? " [LOW CONFIDENCE]" : "");
    }

    private void write() throws IOException {
        final Path dir = config.out();
        final StringBuilder md = new StringBuilder("# Combat simulator balance analysis\n\n");
        md.append("Generated by `balance`; deterministic for the same config (thread count changes only the runtime).\n\n");
        md.append("| setting | value |\n| --- | --- |\n");
        md.append("| trials per matchup | ").append(config.trials()).append(" |\n");
        md.append("| seed | ").append(config.seed()).append(" |\n");
        md.append("| search budget / trials | ").append(config.searchBudget()).append(" / ").append(config.searchTrials()).append(" |\n");
        md.append("| pair trials per matchup | ").append(config.pairTrials()).append(" |\n");
        md.append("| active CE cap per weapon or armor piece | ").append(tuning.ceSlotCap()).append(" |\n");
        md.append("| weapons | netherite sword and axe; bows ranked separately |\n");
        md.append("| configured base / Slot Crystal ceiling | ").append(tuning.ceBaseSlotCap()).append(" / ")
                .append(tuning.ceMaxSlotCap()).append(" |\n");
        md.append("| policy | ").append(ScenarioIO.policySummary(DuelPolicy.DEFAULT)).append(" |\n");
        md.append("| model | ").append(ScenarioIO.MODEL_VERSION).append(" |\n\n");
        md.append("Win rate = (wins + 0.5 * draws) / trials. Standard error of one matchup is at most 0.5 / sqrt(trials) "
                + "(0.011 at 2000 trials); every candidate meets the same seeded trial stream per opponent.\n\n");
        md.append("## Key findings\n\n");
        findings.forEach((section, lines) -> {
            if (lines.isEmpty()) return;
            md.append("**").append(section).append("**\n\n");
            lines.forEach(line -> md.append("- ").append(line).append('\n'));
            md.append('\n');
        });
        md.append("\n## Caveats\n\n");
        md.append("- Voodoo/Weakness: the -4 damage per level is vanilla's rule, assumed; low confidence.\n");
        md.append("- Missed arrows are not modeled for AoE-on-impact enchants (Lightning, Boom, blasts), so Multi Arrow builds "
                + "carrying them are undervalued.\n");
        md.append("- Naturally inert (zero effect, reasons in the roster audit): ")
                .append(String.join(", ", NATURALLY_INERT.keySet())).append(".\n");
        md.append("- Isolated and pair deltas add one or two enchants per item against plain opponents; they do not "
                + "measure full loadouts. Full-cap matrices and search instead fill all four armor pieces and the "
                + "weapon. " + SetupSpace.roster().size() + " roster enchants, slot-specific legality, levels and five "
                + "items make exhaustive enumeration impractical. The search uses bounded restarts and holds out a seed, "
                + "not opponents.\n");
        md.append("- Movement-triggered armor effects (Nursery, Protection, Hell Forged and the Blizzard/Acid Rain/Sand "
                + "Storm/Radiant/Intimidate auras) are modeled as periodic pulses on the fighters' configured cadence "
                + "with the plugin's chance, shared piece cooldown and radius rules; both fighters are assumed to keep moving.\n");
        md.append("- Many scores saturate near 1.0, and pair rankings are exploratory (no multiple-testing correction). "
                + "Sample templates exceeding the active cap are trimmed reproducibly, not optimally.\n");
        md.append("- Durability uses shipped defaults; vanilla wear is approximated and Armor Impact uses the configured "
                + "chance per landed axe hit and per piece. Fire ticks never wear armor. Fire Resistance blocks burning, "
                + "not the direct hit or folded blast damage.\n");
        md.append("- Gear set pieces have better armor stats than netherite; compare sets against the Grinder control "
                + "(`deltaVsGrinder`) and head-to-head, not against the netherite baseline alone.\n");
        md.append("- Melee attack speed is ignored by design (every weapon swings on the same 0.5 s windows).\n");
        md.append("- The sim has no hurt/invulnerability timer, so per-piece retaliation and heal procs (Cactus, Stormcaller, "
                + "Enlightened, Poisoned, Voodoo, Wither, Molten) all land every time; the live server would swallow some, "
                + "so these are probably overstated.\n");
        md.append("- Matrix and search results describe the tested sample builds and their generated variants, "
                + "not all possible builds.\n\n");
        md.append("## Tables\n\n");
        for (final Table table : tables) {
            Files.writeString(dir.resolve(table.file()), table.tsv());
            md.append(table.markdown(table.rows().size()));
        }
        Files.writeString(dir.resolve("report.md"), md.toString());

        // Timings vary run to run, so they live outside the deterministic files.
        final StringBuilder time = new StringBuilder("experiment\tmillis\n");
        timings.forEach((name, millis) -> time.append(name).append('\t').append(millis).append('\n'));
        time.append("threads\t").append(config.threads()).append('\n');
        Files.writeString(dir.resolve("timings.tsv"), time.toString());
    }
}
