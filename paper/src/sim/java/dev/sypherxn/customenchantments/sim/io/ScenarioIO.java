package dev.sypherxn.customenchantments.sim.io;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Compact YAML scenarios/fields for the simulator, using only safe SnakeYAML parsing. */
public final class ScenarioIO {

    public static final String MODEL_VERSION = "combat-sim-v1 (melee, bow)";
    private static final String DEFAULT_NAME = "unnamed";

    private ScenarioIO() {}

    /** Only explicitly written scenario overrides; absent fields inherit the supplied policy. */
    public record PolicyPatch(Stance stance, Integer timeLimitTicks, Double bowRangeBlocks, Integer bowIntervalTicks,
                              Integer bowFullDrawTicks, Integer bowHoldTicks,
                              DuelPolicy.AimMode bowAim, DuelPolicy.MainArrowHit bowMainHit, Integer maxCombo,
                              Boolean durability, Integer armorImpactRank, Integer armorImpactChance) {
        public static final PolicyPatch EMPTY = new PolicyPatch(null, null, null, null, null, null, null, null, null,
                null, null, null);

        public PolicyPatch(final Stance stance, final Integer timeLimitTicks, final Double bowRangeBlocks,
                           final Integer bowIntervalTicks) {
            this(stance, timeLimitTicks, bowRangeBlocks, bowIntervalTicks, null, null, null, null, null);
        }

        public PolicyPatch(final Stance stance, final Integer timeLimitTicks, final Double bowRangeBlocks,
                           final Integer bowIntervalTicks, final Integer bowFullDrawTicks, final Integer bowHoldTicks,
                           final DuelPolicy.AimMode bowAim, final DuelPolicy.MainArrowHit bowMainHit) {
            this(stance, timeLimitTicks, bowRangeBlocks, bowIntervalTicks, bowFullDrawTicks, bowHoldTicks,
                    bowAim, bowMainHit, null);
        }

        public PolicyPatch(final Stance stance, final Integer timeLimitTicks, final Double bowRangeBlocks,
                           final Integer bowIntervalTicks, final Integer bowFullDrawTicks, final Integer bowHoldTicks,
                           final DuelPolicy.AimMode bowAim, final DuelPolicy.MainArrowHit bowMainHit, final Integer maxCombo) {
            this(stance, timeLimitTicks, bowRangeBlocks, bowIntervalTicks, bowFullDrawTicks, bowHoldTicks,
                    bowAim, bowMainHit, maxCombo, null, null, null);
        }

        /** Merge two scenario files; conflicting explicit values are an error. */
        public PolicyPatch merge(final PolicyPatch other) {
            if (other == null) return this;
            return new PolicyPatch(
                    mergeValue("stance", stance, other.stance),
                    mergeValue("time-limit", timeLimitTicks, other.timeLimitTicks),
                    mergeValue("bow-range", bowRangeBlocks, other.bowRangeBlocks),
                    mergeValue("bow-interval-ticks", bowIntervalTicks, other.bowIntervalTicks),
                    mergeValue("bow-full-draw-ticks", bowFullDrawTicks, other.bowFullDrawTicks),
                    mergeValue("bow-hold-ticks", bowHoldTicks, other.bowHoldTicks),
                    mergeValue("bow-aim", bowAim, other.bowAim),
                    mergeValue("bow-main-hit", bowMainHit, other.bowMainHit),
                    mergeValue("max-combo", maxCombo, other.maxCombo),
                    mergeValue("durability", durability, other.durability),
                    mergeValue("armor-impact-rank", armorImpactRank, other.armorImpactRank),
                    mergeValue("armor-impact-chance", armorImpactChance, other.armorImpactChance));
        }

        public DuelPolicy apply(final DuelPolicy base) {
            final BowPolicy bow = base.bow();
            final int fullDraw = bowFullDrawTicks == null ? bow.fullDrawTicks() : bowFullDrawTicks;
            final int hold = bowHoldTicks == null ? bow.holdTicks() : bowHoldTicks;
            // The release cycle is draw + hold unless the interval is written explicitly.
            final int interval = bowIntervalTicks != null ? bowIntervalTicks
                    : bowFullDrawTicks != null || bowHoldTicks != null ? fullDraw + hold : bow.attackIntervalTicks();
            return new DuelPolicy(
                    stance == null ? base.stance() : stance,
                    new BowPolicy(
                            bowRangeBlocks == null ? bow.rangeBlocks() : bowRangeBlocks,
                            interval,
                            fullDraw,
                            hold,
                            bowAim == null ? bow.aim() : bowAim,
                            bowMainHit == null ? bow.mainArrowHit() : bowMainHit),
                    timeLimitTicks == null ? base.timeLimitTicks() : timeLimitTicks,
                    maxCombo == null ? base.maxCombo() : maxCombo,
                    durability == null ? base.durability() : durability,
                    armorImpactRank == null ? base.armorImpactRank() : armorImpactRank,
                    armorImpactChance == null ? base.armorImpactChance() : armorImpactChance);
        }

        private static <T> T mergeValue(final String key, final T left, final T right) {
            if (left != null && right != null && !left.equals(right)) {
                throw new IllegalArgumentException("policy." + key + ": conflicting scenario values " + left + " and " + right);
            }
            return left != null ? left : right;
        }
    }

    public record Scenario(String name, Setup setup, DuelPolicy policy, PolicyPatch patch) {
        public Scenario(final String name, final Setup setup, final DuelPolicy policy) {
            this(name, setup, policy, PolicyPatch.EMPTY);
        }
    }

    public record FieldEntry(String name, Setup setup) {}

    public record Field(String name, List<FieldEntry> entries, DuelPolicy policy, PolicyPatch patch) {
        public Field {
            entries = List.copyOf(entries);
        }

        public Field(final String name, final List<FieldEntry> entries, final DuelPolicy policy) {
            this(name, entries, policy, PolicyPatch.EMPTY);
        }
    }

    public static Setup readSetup(final Path path, final SimTuning tuning) throws IOException {
        return readScenario(path, tuning).setup();
    }

    /** YAML mapping root for callers outside this class (duplicate keys are rejected). */
    public static Map<?, ?> readMapping(final Path path) throws IOException {
        return readYaml(path);
    }

    /** Parses a setup mapping using the setup file schema (weapon and optional armor), with validation. */
    public static Setup parseSetupMapping(final Map<?, ?> map, final String path, final SimTuning tuning) {
        return parseSetupMap(map, path, tuning, false);
    }

    /** Parses a policy mapping with the same keys as a setup or field {@code policy:}. */
    public static PolicyPatch parsePolicyMapping(final Map<?, ?> map, final String path) {
        return parsePolicy(map, path);
    }

    /** Parses an {@code enchant: level} mapping with the setup schema rules (levels start at 1). */
    public static Map<String, Integer> parseEnchantMapping(final Object raw, final String path) {
        return parseEnchants(raw, path);
    }

    /** Rejects any key outside {@code allowed} with the same message style as setup files. */
    public static void checkMappingKeys(final Map<?, ?> map, final Set<String> allowed, final String path) {
        checkKeys(map, allowed, path);
    }

    public static Scenario readScenario(final Path path, final SimTuning tuning) throws IOException {
        final Map<?, ?> root = readYaml(path);
        final String textPath = path.toString();
        final String name = optionalText(root, "name", textPath, path.getFileName().toString());
        final PolicyPatch patch = root.containsKey("policy")
                ? parsePolicy(requireMapping(root.get("policy"), textPath + ".policy"), textPath + ".policy")
                : PolicyPatch.EMPTY;
        final boolean nested = root.containsKey("setup");
        final Map<?, ?> setupMap;
        if (nested) {
            checkKeys(root, Set.of("name", "setup", "policy"), textPath);
            setupMap = requireMapping(root.get("setup"), textPath + ".setup");
        } else {
            checkKeys(root, Set.of("name", "weapon", "armor", "policy"), textPath);
            setupMap = root;
        }
        final Setup setup = parseSetupMap(setupMap, nested ? textPath + ".setup" : textPath, tuning, !nested);
        return new Scenario(name, setup, patch.apply(DuelPolicy.DEFAULT), patch);
    }

    public static Field readField(final Path path, final SimTuning tuning) throws IOException {
        final Map<?, ?> root = readYaml(path);
        final String textPath = path.toString();
        checkKeys(root, Set.of("name", "policy", "setups"), textPath);
        final String name = optionalText(root, "name", textPath, path.getFileName().toString());
        final PolicyPatch patch = root.containsKey("policy")
                ? parsePolicy(requireMapping(root.get("policy"), textPath + ".policy"), textPath + ".policy")
                : PolicyPatch.EMPTY;
        final Object rawSetups = root.get("setups");
        if (!(rawSetups instanceof List<?> list) || list.isEmpty()) {
            throw invalid(textPath + ".setups", "expected a non-empty list of setup mappings");
        }
        final var entries = new ArrayList<FieldEntry>();
        boolean bow = false;
        for (int i = 0; i < list.size(); i++) {
            final String entryPath = textPath + ".setups[" + i + "]";
            final Map<?, ?> entry = requireMapping(list.get(i), entryPath);
            checkKeys(entry, Set.of("name", "setup", "weapon", "armor"), entryPath);
            final String entryName = optionalText(entry, "name", entryPath, "opponent-" + (i + 1));
            final Map<?, ?> setupMap;
            if (entry.containsKey("setup")) {
                setupMap = requireMapping(entry.get("setup"), entryPath + ".setup");
            } else {
                setupMap = entry;
            }
            final Setup setup = parseSetupMap(setupMap, entry.containsKey("setup") ? entryPath + ".setup" : entryPath,
                    tuning, !entry.containsKey("setup"));
            if (i == 0) bow = setup.bow();
            else if (bow != setup.bow()) {
                throw invalid(textPath + ".setups[" + i + "]", "field mixes melee and bow categories");
            }
            entries.add(new FieldEntry(entryName, setup));
        }
        final DuelPolicy policy = patch.apply(DuelPolicy.DEFAULT);
        return new Field(name, entries, policy, patch);
    }

    /** Writes a setup with a full effective policy, so reading it back reproduces a search result. */
    public static void writeSetup(final Path path, final String name, final Setup setup, final DuelPolicy policy) throws IOException {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("name", name == null || name.isBlank() ? DEFAULT_NAME : name);
        root.put("policy", policyMap(policy));
        final Map<String, Object> setupMap = setupMap(setup);
        root.putAll(setupMap);
        writeYaml(path, root);
    }

    public static void writeSetup(final Path path, final Setup setup) throws IOException {
        writeSetup(path, "setup", setup, DuelPolicy.DEFAULT);
    }

    public static void writeField(final Path path, final String name, final List<FieldEntry> entries, final DuelPolicy policy) throws IOException {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("name", name == null || name.isBlank() ? DEFAULT_NAME : name);
        root.put("policy", policyMap(policy));
        final List<Map<String, Object>> setups = new ArrayList<>();
        for (final FieldEntry entry : entries) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", entry.name());
            item.putAll(setupMap(entry.setup()));
            setups.add(item);
        }
        root.put("setups", setups);
        writeYaml(path, root);
    }

    /** Shared human-readable policy line for both CLI commands. */
    public static String policySummary(final DuelPolicy policy) {
        return "stance=" + policy.stance().name()
                + ", melee-cadence=" + DuelPolicy.MELEE_INTERVAL_TICKS + " ticks (0.5s)"
                + ", max-combo=" + policy.maxCombo()
                + ", durability=" + (policy.durability() ? "on" : "off")
                + ", armor-impact=rank " + policy.armorImpactRank() + " @" + policy.armorImpactChance() + "%"
                + ", time-limit=" + policy.timeLimitTicks() + " ticks"
                + ", bow-range=" + policy.bow().rangeBlocks() + " blocks"
                + ", bow-interval-ticks=" + policy.bow().attackIntervalTicks()
                + ", bow-full-draw-ticks=" + policy.bow().fullDrawTicks()
                + ", bow-hold-ticks=" + policy.bow().holdTicks()
                + ", bow-aim=" + policy.bow().aim().name()
                + ", bow-main-hit=" + policy.bow().mainArrowHit().name();
    }

    public static String conditionalSummary(final DuelPolicy policy) {
        return "Rogue=inactive (straight-on 1v1); Crouch="
                + (policy.stance() == Stance.CROUCHING
                ? "eligible (stance CROUCHING; both fighters)"
                : "inactive (stance STANDING; both fighters)");
    }

    public static PolicyPatch policyPatchFromOptions(final String stance, final String timeLimit,
                                                     final String bowRange, final String bowInterval) {
        return policyPatchFromOptions(stance, timeLimit, bowRange, bowInterval, null, null, null, null);
    }

    public static PolicyPatch policyPatchFromOptions(final String stance, final String timeLimit,
                                                     final String bowRange, final String bowInterval,
                                                     final String bowFullDraw, final String bowHold,
                                                     final String bowAim, final String bowMainHit) {
        return policyPatchFromOptions(stance, timeLimit, bowRange, bowInterval, bowFullDraw, bowHold, bowAim,
                bowMainHit, null);
    }

    public static PolicyPatch policyPatchFromOptions(final String stance, final String timeLimit,
                                                     final String bowRange, final String bowInterval,
                                                     final String bowFullDraw, final String bowHold,
                                                     final String bowAim, final String bowMainHit,
                                                     final String maxCombo) {
        return policyPatchFromOptions(stance, timeLimit, bowRange, bowInterval, bowFullDraw, bowHold, bowAim,
                bowMainHit, maxCombo, null, null, null);
    }

    public static PolicyPatch policyPatchFromOptions(final String stance, final String timeLimit,
                                                     final String bowRange, final String bowInterval,
                                                     final String bowFullDraw, final String bowHold,
                                                     final String bowAim, final String bowMainHit,
                                                     final String maxCombo, final String durability,
                                                     final String armorImpactRank, final String armorImpactChance) {
        return new PolicyPatch(
                stance == null ? null : parseStance(stance, "policy.stance"),
                timeLimit == null ? null : parseIntegerText(timeLimit, "policy.time-limit", 1, Integer.MAX_VALUE),
                bowRange == null ? null : parseDoubleText(bowRange, "policy.bow-range", false),
                bowInterval == null ? null : parseIntegerText(bowInterval, "policy.bow-interval-ticks", 1, Integer.MAX_VALUE),
                bowFullDraw == null ? null : parseIntegerText(bowFullDraw, "policy.bow-full-draw-ticks", 1, Integer.MAX_VALUE),
                bowHold == null ? null : parseIntegerText(bowHold, "policy.bow-hold-ticks", 0, Integer.MAX_VALUE),
                bowAim == null ? null : parseAim(bowAim, "policy.bow-aim"),
                bowMainHit == null ? null : parseMainArrowHit(bowMainHit, "policy.bow-main-hit"),
                maxCombo == null ? null
                        : parseIntegerText(maxCombo, "policy.max-combo", 1, DuelPolicy.MAX_COMBO_LIMIT),
                durability == null ? null : parseSwitch(durability, "policy.durability"),
                armorImpactRank == null ? null : parseIntegerText(armorImpactRank, "policy.armor-impact-rank", 0,
                        DuelPolicy.MAX_ARMOR_IMPACT_RANK),
                armorImpactChance == null ? null : parseIntegerText(armorImpactChance, "policy.armor-impact-chance", 0, 100));
    }

    private static Boolean parseSwitch(final String raw, final String path) {
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "on", "true", "yes" -> Boolean.TRUE;
            case "off", "false", "no" -> Boolean.FALSE;
            default -> throw invalid(path, "expected on or off but found '" + raw + "'");
        };
    }

    private static Map<?, ?> readYaml(final Path path) throws IOException {
        if (!Files.isRegularFile(path)) throw new IOException("file not found: " + path);
        final LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            final Object loaded = new Yaml(new SafeConstructor(options)).load(reader);
            return requireMapping(loaded, path.toString());
        } catch (YAMLException ex) {
            throw new IllegalArgumentException(path + ": malformed YAML: " + ex.getMessage(), ex);
        }
    }

    private static void writeYaml(final Path path, final Map<String, Object> root) throws IOException {
        final DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(false);
        options.setIndent(2);
        options.setWidth(140);
        options.setSplitLines(false);
        final Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(path, new Yaml(options).dump(root), StandardCharsets.UTF_8);
    }

    private static Map<String, Object> policyMap(final DuelPolicy policy) {
        final DuelPolicy effective = policy == null ? DuelPolicy.DEFAULT : policy;
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("stance", effective.stance().name());
        map.put("time-limit", effective.timeLimitTicks());
        map.put("max-combo", effective.maxCombo());
        map.put("durability", effective.durability());
        map.put("armor-impact-rank", effective.armorImpactRank());
        map.put("armor-impact-chance", effective.armorImpactChance());
        map.put("bow-range", effective.bow().rangeBlocks());
        map.put("bow-interval-ticks", effective.bow().attackIntervalTicks());
        map.put("bow-full-draw-ticks", effective.bow().fullDrawTicks());
        map.put("bow-hold-ticks", effective.bow().holdTicks());
        map.put("bow-aim", effective.bow().aim().name());
        map.put("bow-main-hit", effective.bow().mainArrowHit().name());
        return map;
    }

    private static Map<String, Object> setupMap(final Setup setup) {
        final Map<String, Object> root = new LinkedHashMap<>();
        final Weapon weapon = setup.weapon();
        final Map<String, Object> weaponMap = new LinkedHashMap<>();
        weaponMap.put("type", weapon.type().name());
        if (setup.bow()) {
            if (weapon.vanillaLevel() != 0) weaponMap.put("power", weapon.vanillaLevel());
        } else if (weapon.vanillaLevel() != 0) {
            weaponMap.put("sharpness", weapon.vanillaLevel());
        }
        if (weapon.fireAspect() != 0) weaponMap.put("fire-aspect", weapon.fireAspect());
        if (weapon.flame() != 0) weaponMap.put("flame", weapon.flame());
        if (!weapon.enchants().isEmpty()) weaponMap.put("enchants", new LinkedHashMap<>(weapon.enchants()));
        root.put("weapon", weaponMap);

        if (setup.gearSet() != null || !setup.armor().isEmpty()) {
            final Map<String, Object> armorMap = new LinkedHashMap<>();
            if (setup.gearSet() != null) armorMap.put("set", setup.gearSet());
            for (final ArmorSlot slot : ArmorSlot.values()) {
                final ArmorPiece piece = setup.armor().get(slot);
                if (piece == null) continue;
                final Map<String, Object> pieceMap = new LinkedHashMap<>();
                if (setup.gearSet() == null || piece.material() != ArmorMaterial.GEAR_SET) {
                    pieceMap.put("material", piece.material().name());
                }
                if (piece.protection() != 0) pieceMap.put("protection", piece.protection());
                if (piece.projectileProtection() != 0) pieceMap.put("projectile-protection", piece.projectileProtection());
                if (piece.thorns() != 0) pieceMap.put("thorns", piece.thorns());
                if (piece.unbreaking() != 0) pieceMap.put("unbreaking", piece.unbreaking());
                if (!piece.enchants().isEmpty()) pieceMap.put("enchants", new LinkedHashMap<>(piece.enchants()));
                armorMap.put(slot.name().toLowerCase(Locale.ROOT), pieceMap);
            }
            root.put("armor", armorMap);
        }
        return root;
    }

    private static Setup parseSetupMap(final Map<?, ?> map, final String path, final SimTuning tuning,
                                       final boolean allowMetadata) {
        checkKeys(map, allowMetadata ? Set.of("weapon", "armor", "name", "policy") : Set.of("weapon", "armor"), path);
        final Object rawWeapon = map.get("weapon");
        if (rawWeapon == null) throw invalid(path + ".weapon", "missing weapon");
        final Map<?, ?> weaponMap = requireMapping(rawWeapon, path + ".weapon");
        checkKeys(weaponMap, Set.of("type", "sharpness", "power", "fire-aspect", "flame", "enchants"), path + ".weapon");

        final String typeText = requiredText(weaponMap, "type", path + ".weapon");
        final WeaponType type;
        try {
            type = WeaponType.valueOf(typeText.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw invalid(path + ".weapon.type", "unknown weapon type '" + typeText + "'");
        }
        if (weaponMap.containsKey("sharpness") && weaponMap.containsKey("power")) {
            throw invalid(path + ".weapon", "specify sharpness or power, not both");
        }
        if (type.kind() == WeaponType.Kind.BOW && weaponMap.containsKey("sharpness")) {
            throw invalid(path + ".weapon.sharpness", "bows use power");
        }
        if (type.kind() != WeaponType.Kind.BOW && weaponMap.containsKey("power")) {
            throw invalid(path + ".weapon.power", "only bows use power");
        }
        final String levelKey = type.kind() == WeaponType.Kind.BOW ? "power" : "sharpness";
        final int vanillaLevel = weaponMap.containsKey(levelKey)
                ? parseInteger(weaponMap.get(levelKey), path + ".weapon." + levelKey, 0, 100) : 0;
        final int fireAspect = weaponMap.containsKey("fire-aspect")
                ? parseInteger(weaponMap.get("fire-aspect"), path + ".weapon.fire-aspect", 0, 100) : 0;
        final int flame = weaponMap.containsKey("flame")
                ? parseInteger(weaponMap.get("flame"), path + ".weapon.flame", 0, 100) : 0;
        final Map<String, Integer> weaponEnchants = parseEnchants(weaponMap.get("enchants"), path + ".weapon.enchants");
        final Weapon weapon = new Weapon(type, vanillaLevel, fireAspect, flame, weaponEnchants);

        Setup setup = new Setup(weapon);
        if (!map.containsKey("armor")) return validate(setup, path, tuning);
        final Map<?, ?> armorMap = requireMapping(map.get("armor"), path + ".armor");
        final Set<String> armorKeys = new java.util.HashSet<>();
        armorKeys.add("set");
        for (final ArmorSlot slot : ArmorSlot.values()) armorKeys.add(slot.name().toLowerCase(Locale.ROOT));
        checkKeys(armorMap, armorKeys, path + ".armor");
        final String setId = armorMap.containsKey("set") ? parseString(armorMap.get("set"), path + ".armor.set") : null;
        if (setId != null) setup = setup.withGearSet(setId);
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final String slotKey = slot.name().toLowerCase(Locale.ROOT);
            if (!armorMap.containsKey(slotKey)) continue;
            final String piecePath = path + ".armor." + slotKey;
            final Map<?, ?> pieceMap = requireMapping(armorMap.get(slotKey), piecePath);
            checkKeys(pieceMap, Set.of("material", "protection", "projectile-protection", "thorns", "unbreaking", "enchants"),
                    piecePath);
            final ArmorMaterial material;
            if (pieceMap.containsKey("material")) {
                final String materialText = requiredText(pieceMap, "material", piecePath);
                try {
                    material = ArmorMaterial.valueOf(materialText.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    throw invalid(piecePath + ".material", "unknown armor material '" + materialText + "'");
                }
            } else {
                material = setId == null ? ArmorMaterial.NETHERITE : ArmorMaterial.GEAR_SET;
            }
            final int protection = pieceMap.containsKey("protection")
                    ? parseInteger(pieceMap.get("protection"), piecePath + ".protection", 0, 100) : 0;
            final int projectile = pieceMap.containsKey("projectile-protection")
                    ? parseInteger(pieceMap.get("projectile-protection"), piecePath + ".projectile-protection", 0, 100) : 0;
            final int thorns = pieceMap.containsKey("thorns")
                    ? parseInteger(pieceMap.get("thorns"), piecePath + ".thorns", 0, 100) : 0;
            final Map<String, Integer> enchants = parseEnchants(pieceMap.get("enchants"), piecePath + ".enchants");
            final int unbreaking = pieceMap.containsKey("unbreaking")
                    ? parseInteger(pieceMap.get("unbreaking"), piecePath + ".unbreaking", 0, 100) : 0;
            setup = setup.withPiece(slot, new ArmorPiece(material, protection, projectile, thorns, unbreaking, enchants));
        }
        return validate(setup, path, tuning);
    }

    private static Setup validate(final Setup setup, final String path, final SimTuning tuning) {
        try {
            return new SetupSpace(tuning).validate(setup);
        } catch (IllegalArgumentException ex) {
            throw invalid(path, ex.getMessage());
        }
    }

    private static Map<String, Integer> parseEnchants(final Object raw, final String path) {
        if (raw == null) return Map.of();
        final Map<?, ?> map = requireMapping(raw, path);
        final Map<String, Integer> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String name) || name.isBlank()) {
                throw invalid(path, "enchantment names must be non-empty text");
            }
            result.put(name, parseInteger(entry.getValue(), path + "." + name, 1, Integer.MAX_VALUE));
        }
        return result;
    }

    private static PolicyPatch parsePolicy(final Map<?, ?> map, final String path) {
        checkKeys(map, Set.of("stance", "time-limit", "time-limit-ticks", "bow-range", "bow-interval-ticks",
                "bow-full-draw-ticks", "bow-hold-ticks", "bow-aim", "bow-main-hit", "max-combo", "durability",
                "armor-impact-rank", "armor-impact-chance"), path);
        if (map.containsKey("time-limit") && map.containsKey("time-limit-ticks")) {
            throw invalid(path, "specify time-limit once");
        }
        final Stance stance = map.containsKey("stance")
                ? parseStance(parseString(map.get("stance"), path + ".stance"), path + ".stance") : null;
        // Explicit branches: a nested ?: of int and null would unbox null when neither key is present.
        Integer timeLimit = null;
        if (map.containsKey("time-limit")) {
            timeLimit = parseInteger(map.get("time-limit"), path + ".time-limit", 1, Integer.MAX_VALUE);
        } else if (map.containsKey("time-limit-ticks")) {
            timeLimit = parseInteger(map.get("time-limit-ticks"), path + ".time-limit-ticks", 1, Integer.MAX_VALUE);
        }
        final Double bowRange = map.containsKey("bow-range")
                ? parseDouble(map.get("bow-range"), path + ".bow-range", false) : null;
        final Integer bowInterval = map.containsKey("bow-interval-ticks")
                ? parseInteger(map.get("bow-interval-ticks"), path + ".bow-interval-ticks", 1, Integer.MAX_VALUE) : null;
        final Integer bowFullDraw = map.containsKey("bow-full-draw-ticks")
                ? parseInteger(map.get("bow-full-draw-ticks"), path + ".bow-full-draw-ticks", 1, Integer.MAX_VALUE) : null;
        final Integer bowHold = map.containsKey("bow-hold-ticks")
                ? parseInteger(map.get("bow-hold-ticks"), path + ".bow-hold-ticks", 0, Integer.MAX_VALUE) : null;
        final DuelPolicy.AimMode bowAim = map.containsKey("bow-aim")
                ? parseAim(parseString(map.get("bow-aim"), path + ".bow-aim"), path + ".bow-aim") : null;
        final DuelPolicy.MainArrowHit bowMainHit = map.containsKey("bow-main-hit")
                ? parseMainArrowHit(parseString(map.get("bow-main-hit"), path + ".bow-main-hit"), path + ".bow-main-hit") : null;
        final Integer maxCombo = map.containsKey("max-combo")
                ? parseInteger(map.get("max-combo"), path + ".max-combo", 1, DuelPolicy.MAX_COMBO_LIMIT) : null;
        Boolean durability = null;
        if (map.containsKey("durability")) {
            final Object raw = map.get("durability");
            if (!(raw instanceof Boolean flag)) throw invalid(path + ".durability", "expected true or false");
            durability = flag;
        }
        final Integer rank = map.containsKey("armor-impact-rank")
                ? parseInteger(map.get("armor-impact-rank"), path + ".armor-impact-rank", 0, DuelPolicy.MAX_ARMOR_IMPACT_RANK)
                : null;
        final Integer chance = map.containsKey("armor-impact-chance")
                ? parseInteger(map.get("armor-impact-chance"), path + ".armor-impact-chance", 0, 100) : null;
        return new PolicyPatch(stance, timeLimit, bowRange, bowInterval, bowFullDraw, bowHold, bowAim, bowMainHit,
                maxCombo, durability, rank, chance);
    }

    private static Stance parseStance(final String raw, final String path) {
        try {
            return Stance.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw invalid(path, "unknown stance '" + raw + "' (expected STANDING or CROUCHING)");
        }
    }

    private static DuelPolicy.AimMode parseAim(final String raw, final String path) {
        try {
            return DuelPolicy.AimMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw invalid(path, "unknown bow aim '" + raw + "' (expected UNIFORM, HEAD or BODY)");
        }
    }

    private static DuelPolicy.MainArrowHit parseMainArrowHit(final String raw, final String path) {
        try {
            return DuelPolicy.MainArrowHit.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw invalid(path, "unknown main-arrow hit policy '" + raw + "' (expected ALWAYS_HIT or MISS)");
        }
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

    private static int parseIntegerText(final String raw, final String path, final int min, final int max) {
        try {
            return parseInteger(Integer.valueOf(raw.trim()), path, min, max);
        } catch (NumberFormatException ex) {
            throw invalid(path, "expected an integer but found '" + raw + "'");
        }
    }

    private static double parseDouble(final Object raw, final String path, final boolean allowZero) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw invalid(path, "expected a finite number" + (raw == null ? "" : " but found '" + raw + "'"));
        }
        final double value = number.doubleValue();
        if (value < 0.0 || (!allowZero && value == 0.0)) throw invalid(path, "expected a positive number");
        return value;
    }

    private static double parseDoubleText(final String raw, final String path, final boolean allowZero) {
        try {
            return parseDouble(Double.valueOf(raw.trim()), path, allowZero);
        } catch (NumberFormatException ex) {
            throw invalid(path, "expected a finite number but found '" + raw + "'");
        }
    }

    private static Map<?, ?> requireMapping(final Object raw, final String path) {
        if (raw instanceof Map<?, ?> map) return map;
        throw invalid(path, "expected a mapping");
    }

    private static void checkKeys(final Map<?, ?> map, final Set<String> allowed, final String path) {
        for (final Object key : map.keySet()) {
            if (!(key instanceof String text) || !allowed.contains(text)) {
                throw invalid(path, "unknown key '" + key + "'");
            }
        }
    }

    private static String requiredText(final Map<?, ?> map, final String key, final String path) {
        final Object raw = map.get(key);
        if (raw == null) throw invalid(path + "." + key, "missing value");
        return parseString(raw, path + "." + key);
    }

    private static String parseString(final Object raw, final String path) {
        if (raw instanceof String text && !text.isBlank()) return text;
        throw invalid(path, "expected non-empty text" + (raw == null ? "" : " but found '" + raw + "'"));
    }

    private static String optionalText(final Map<?, ?> map, final String key, final String path, final String fallback) {
        if (!map.containsKey(key)) return fallback;
        return parseString(map.get(key), path + "." + key);
    }

    private static IllegalArgumentException invalid(final String path, final String message) {
        return new IllegalArgumentException(path + ": " + message);
    }
}
