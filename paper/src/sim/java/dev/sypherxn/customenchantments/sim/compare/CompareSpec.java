package dev.sypherxn.customenchantments.sim.compare;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO.PolicyPatch;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A reusable comparison spec: named builds (full setup or template + enchant adds), a candidate/opponent grid
 * (or {@code matrix: all}), and the study-standard policy/trial/seed defaults. Parsed and validated before any duel.
 */
public record CompareSpec(String name, DuelPolicy policy, int trials, int baselineTrials, int mirrorTrials,
                          long seed, int ceSlotCap, String baseline, Map<String, Setup> builds,
                          List<String> candidates, List<String> opponents) {

    /** Same seed as the single-enchant/pairs 720 s probes. */
    public static final long DEFAULT_SEED = 20261217L;
    /** Ordinary per-cell trials default (probe EA_N default). */
    public static final int DEFAULT_TRIALS = 64;
    /** Baseline row/col trials default (probe EA_NBASE default = 4 x ordinary). */
    public static final int BASELINE_TRIAL_MULTIPLIER = 4;
    /** Baseline-vs-baseline mirror trials default (probe EA_NMIRROR default = 16 x ordinary). */
    public static final int MIRROR_TRIAL_MULTIPLIER = 16;
    /** Study standard: 720 s (14,400 ticks), crouching, durability on, max combo 4, default bow policy. */
    public static final int STUDY_TIME_LIMIT_TICKS = 14400;
    public static final DuelPolicy STUDY_DEFAULT = new DuelPolicy(DuelPolicy.DEFAULT.stance(),
            DuelPolicy.DEFAULT.bow(), STUDY_TIME_LIMIT_TICKS);

    private static final Set<String> TOP_KEYS = Set.of("name", "policy", "trials", "baseline-trials", "mirror-trials",
            "seed", "ce-slot-cap", "templates", "builds", "candidates", "opponents", "matrix", "baseline");

    public CompareSpec {
        builds = Collections.unmodifiableMap(new LinkedHashMap<>(builds));
        candidates = List.copyOf(candidates);
        opponents = List.copyOf(opponents);
    }

    public Setup baselineSetup() {
        return baseline == null ? null : builds.get(baseline);
    }

    /** Trials for one cell, following the probe convention: baseline mirror, baseline row/col, then ordinary. */
    public int trialsFor(final Setup candidate, final Setup opponent) {
        final Setup base = baselineSetup();
        if (base == null) return trials;
        final boolean candidateBase = candidate.equals(base);
        final boolean opponentBase = opponent.equals(base);
        if (candidateBase && opponentBase) return mirrorTrials;
        if (candidateBase || opponentBase) return baselineTrials;
        return trials;
    }

    public static CompareSpec read(final Path path, final SimTuning baseTuning, final Integer ceSlotCapOverride)
            throws IOException {
        final Map<?, ?> root = ScenarioIO.readMapping(path);
        final String where = path.toString().replace('\\', '/');
        ScenarioIO.checkMappingKeys(root, TOP_KEYS, where);
        final String name = root.containsKey("name") ? requireText(root.get("name"), where + ".name") : defaultName(path);

        final Integer specCap = root.containsKey("ce-slot-cap")
                ? parseInteger(root.get("ce-slot-cap"), where + ".ce-slot-cap", 0, baseTuning.ceMaxSlotCap())
                : null;
        final int cap = ceSlotCapOverride != null ? ceSlotCapOverride
                : specCap != null ? specCap : baseTuning.ceBaseSlotCap();
        final SimTuning tuning = baseTuning.withCeSlotCap(cap);

        final PolicyPatch patch = root.containsKey("policy")
                ? ScenarioIO.parsePolicyMapping(requireMapping(root.get("policy"), where + ".policy"), where + ".policy")
                : PolicyPatch.EMPTY;
        final DuelPolicy policy = patch.apply(STUDY_DEFAULT);

        final int trials = root.containsKey("trials")
                ? parseInteger(root.get("trials"), where + ".trials", 1, Integer.MAX_VALUE) : DEFAULT_TRIALS;
        final int baselineTrials = root.containsKey("baseline-trials")
                ? parseInteger(root.get("baseline-trials"), where + ".baseline-trials", 1, Integer.MAX_VALUE)
                : scaledTrials(trials, BASELINE_TRIAL_MULTIPLIER, where + ".baseline-trials");
        final int mirrorTrials = root.containsKey("mirror-trials")
                ? parseInteger(root.get("mirror-trials"), where + ".mirror-trials", 1, Integer.MAX_VALUE)
                : scaledTrials(trials, MIRROR_TRIAL_MULTIPLIER, where + ".mirror-trials");
        final long seed = root.containsKey("seed")
                ? parseLong(root.get("seed"), where + ".seed") : DEFAULT_SEED;

        final Map<String, Setup> templates = new LinkedHashMap<>();
        if (root.containsKey("templates")) {
            final String templatesPath = where + ".templates";
            final Map<?, ?> templateMap = requireMapping(root.get("templates"), templatesPath);
            for (final Map.Entry<?, ?> entry : templateMap.entrySet()) {
                final String templateName = keyName(entry.getKey(), templatesPath);
                final String templatePath = templatesPath + "." + templateName;
                templates.put(templateName, ScenarioIO.parseSetupMapping(
                        requireMapping(entry.getValue(), templatePath), templatePath, tuning));
            }
        }

        final Object rawBuilds = root.get("builds");
        if (!(rawBuilds instanceof Map<?, ?> buildMap) || buildMap.isEmpty()) {
            throw invalid(where + ".builds", "expected a non-empty mapping of build names to setups");
        }
        final SetupSpace space = new SetupSpace(tuning);
        final Map<String, Setup> builds = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : buildMap.entrySet()) {
            final String buildName = keyName(entry.getKey(), where + ".builds");
            final String buildPath = where + ".builds." + buildName;
            builds.put(buildName, parseBuild(requireMapping(entry.getValue(), buildPath), buildPath, templates,
                    tuning, space));
        }

        final List<String> candidates;
        final List<String> opponents;
        if (root.containsKey("matrix")) {
            final String mode = requireText(root.get("matrix"), where + ".matrix");
            if (!mode.equalsIgnoreCase("all")) {
                throw invalid(where + ".matrix", "expected 'all' but found '" + mode + "'");
            }
            if (root.containsKey("candidates") || root.containsKey("opponents")) {
                throw invalid(where, "specify candidates/opponents or matrix: all, not both");
            }
            candidates = List.copyOf(builds.keySet());
            opponents = candidates;
        } else {
            candidates = parseNameList(root.get("candidates"), where + ".candidates", builds);
            opponents = parseNameList(root.get("opponents"), where + ".opponents", builds);
        }

        final String baseline = root.containsKey("baseline")
                ? requireText(root.get("baseline"), where + ".baseline") : null;
        if (baseline != null && !builds.containsKey(baseline)) {
            throw invalid(where + ".baseline", "unknown build '" + baseline + "'");
        }

        // Fail before any trials if a candidate/opponent (or baseline/opponent) pair contains an invalid setup.
        for (final String candidate : candidates) {
            for (final String opponent : opponents) {
                validatePair(where, space, candidate, builds.get(candidate), opponent, builds.get(opponent));
            }
        }
        if (baseline != null) {
            for (final String opponent : opponents) {
                validatePair(where, space, baseline, builds.get(baseline), opponent, builds.get(opponent));
            }
        }

        return new CompareSpec(name, policy, trials, baselineTrials, mirrorTrials, seed, cap, baseline, builds,
                candidates, opponents);
    }

    private static void validatePair(final String where, final SetupSpace space, final String candidateName,
                                     final Setup candidate, final String opponentName, final Setup opponent) {
        try {
            space.validateMatchup(candidate, opponent);
        } catch (IllegalArgumentException ex) {
            throw invalid(where, "candidate '" + candidateName + "' vs opponent '" + opponentName + "': "
                    + ex.getMessage());
        }
    }

    private static Setup parseBuild(final Map<?, ?> map, final String path, final Map<String, Setup> templates,
                                    final SimTuning tuning, final SetupSpace space) {
        final boolean setupForm = map.containsKey("weapon") || map.containsKey("armor");
        final boolean compactForm = map.containsKey("template") || map.containsKey("add");
        if (setupForm && compactForm) {
            throw invalid(path, "use a full setup (weapon/armor) or template/add, not both");
        }
        if (setupForm) return ScenarioIO.parseSetupMapping(map, path, tuning);
        if (!compactForm) throw invalid(path, "expected a full setup (weapon/armor) or template/add");
        ScenarioIO.checkMappingKeys(map, Set.of("template", "add"), path);
        if (!map.containsKey("template")) {
            throw invalid(path + ".template", "add requires a template");
        }
        final String templateName = requireText(map.get("template"), path + ".template");
        Setup setup = templates.get(templateName);
        if (setup == null) throw invalid(path + ".template", "unknown template '" + templateName + "'");
        if (!map.containsKey("add")) return setup;
        final String addPath = path + ".add";
        final Map<?, ?> addMap = requireMapping(map.get("add"), addPath);
        if (addMap.isEmpty()) return setup;
        for (final Map.Entry<?, ?> entry : addMap.entrySet()) {
            final String slot = keyName(entry.getKey(), addPath).toLowerCase(Locale.ROOT);
            final String slotPath = addPath + "." + slot;
            final Map<String, Integer> levels = ScenarioIO.parseEnchantMapping(
                    requireMapping(entry.getValue(), slotPath), slotPath);
            if (slot.equals("weapon")) {
                final Weapon weapon = setup.weapon();
                final Map<String, Integer> merged = new LinkedHashMap<>(weapon.enchants());
                merged.putAll(levels);
                setup = setup.withWeapon(new Weapon(weapon.type(), weapon.vanillaLevel(), weapon.fireAspect(),
                        weapon.flame(), merged));
            } else {
                final ArmorSlot armorSlot = armorSlot(slot, slotPath);
                final ArmorPiece piece = setup.armor().get(armorSlot);
                if (piece == null) {
                    throw invalid(slotPath, "template '" + templateName + "' has no armor." + slot
                            + " piece to add enchants to");
                }
                final Map<String, Integer> merged = new LinkedHashMap<>(piece.enchants());
                merged.putAll(levels);
                setup = setup.withPiece(armorSlot, piece.withEnchants(merged));
            }
        }
        try {
            return space.validate(setup);
        } catch (IllegalArgumentException ex) {
            throw invalid(addPath, ex.getMessage());
        }
    }

    private static ArmorSlot armorSlot(final String slot, final String path) {
        return switch (slot) {
            case "head" -> ArmorSlot.HEAD;
            case "chest" -> ArmorSlot.CHEST;
            case "legs" -> ArmorSlot.LEGS;
            case "feet" -> ArmorSlot.FEET;
            default -> throw invalid(path, "unknown slot '" + slot + "' (expected weapon, head, chest, legs or feet)");
        };
    }

    private static List<String> parseNameList(final Object raw, final String path, final Map<String, Setup> builds) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw invalid(path, "expected a non-empty list of build names");
        }
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            final String entryPath = path + "[" + i + "]";
            final String name = requireText(list.get(i), entryPath);
            if (!builds.containsKey(name)) throw invalid(entryPath, "unknown build '" + name + "'");
            if (names.contains(name)) throw invalid(entryPath, "duplicate build '" + name + "'");
            names.add(name);
        }
        return names;
    }

    private static String defaultName(final Path path) {
        final String file = path.getFileName().toString();
        final int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : file;
    }

    private static int scaledTrials(final int trials, final int multiplier, final String path) {
        final long value = (long) trials * multiplier;
        if (value > Integer.MAX_VALUE) {
            throw invalid(path, "default " + trials + " x " + multiplier + " overflows; set it explicitly");
        }
        return (int) value;
    }

    private static Map<?, ?> requireMapping(final Object raw, final String path) {
        if (raw instanceof Map<?, ?> map) return map;
        throw invalid(path, "expected a mapping");
    }

    private static String keyName(final Object key, final String path) {
        if (key instanceof String text && !text.isBlank()) return text;
        throw invalid(path, "names must be non-empty text");
    }

    private static String requireText(final Object raw, final String path) {
        if (raw instanceof String text && !text.isBlank()) return text;
        throw invalid(path, "expected non-empty text" + (raw == null ? "" : " but found '" + raw + "'"));
    }

    private static int parseInteger(final Object raw, final String path, final int min, final int max) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.rint(number.doubleValue())) {
            throw invalid(path, "expected an integer" + (raw == null ? "" : " but found '" + raw + "'"));
        }
        final double value = number.doubleValue();
        if (value < min || value > max) throw invalid(path, "expected an integer in [" + min + ", " + max + "]");
        return (int) value;
    }

    private static long parseLong(final Object raw, final String path) {
        if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long) {
            return ((Number) raw).longValue();
        }
        if (raw instanceof java.math.BigInteger integer) {
            try {
                return integer.longValueExact();
            } catch (ArithmeticException ex) {
                throw invalid(path, "expected a 64-bit integer");
            }
        }
        if (raw instanceof Number number && Double.isFinite(number.doubleValue())
                && number.doubleValue() == Math.rint(number.doubleValue())
                && number.doubleValue() >= Long.MIN_VALUE && number.doubleValue() <= Long.MAX_VALUE) {
            return number.longValue();
        }
        throw invalid(path, "expected an integer" + (raw == null ? "" : " but found '" + raw + "'"));
    }

    private static IllegalArgumentException invalid(final String path, final String message) {
        return new IllegalArgumentException(path + ": " + message);
    }
}
