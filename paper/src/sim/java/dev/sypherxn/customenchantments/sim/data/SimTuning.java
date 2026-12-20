package dev.sypherxn.customenchantments.sim.data;

import dev.strengthmodifier.Settings;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Read-only tuning for one simulator invocation; never touches the plugin's global tuning. */
public final class SimTuning {

    public record Enchant(boolean enabled, int maxLevel, boolean hasChanceSystem, int chanceBase, int chanceIncrease,
                          String itemType, Values tuning) {}
    public record DamageModifiers(double incomingReductionCapPp, double bonusDamageCapHp) {}
    public record Rage(int maxLevel, boolean breakOnDamage, double increase) {}
    public record SetPotion(String type, int level) {}
    public record GearSet(double damageDealtPp, double damageTakenPp, double knockbackPp,
                          double bowDamageDealtPp, List<SetPotion> potions) {
        public GearSet {
            potions = List.copyOf(potions);
        }
    }

    private final Map<String, Enchant> enchants;
    private final Map<String, GearSet> gearSets;
    private final DamageModifiers damageModifiers;
    private final Rage rage;
    private final int ceBaseSlotCap;
    private final int ceMaxSlotCap;
    private final int ceSlotCap;
    private final double strengthDamagePerLevel;

    private SimTuning(final Values enchantments, final Values config, final Values strength, final Values sets) {
        final Values enchantRoot = enchantments.section("Enchantments");
        final Map<String, Enchant> enchantMap = new HashMap<>();
        for (final Object name : enchantRoot.values.keySet()) {
            final String key = enchantRoot.key(name);
            final Values enchant = enchantRoot.section(key);
            final Values chance = enchant.optionalSection("Chance-System");
            enchantMap.put(key, new Enchant(enchant.flag("Enabled"), enchant.integer("MaxPower", 1, Integer.MAX_VALUE), chance != null,
                    chance == null ? 0 : chance.integer("Base", 0, 100),
                    chance == null ? 0 : chance.integer("Increase", 0, 100),
                    enchant.text("Enchantment-Type"), enchant.sectionOrEmpty("Tuning")));
        }
        enchants = Map.copyOf(enchantMap);

        final Values damage = config.section("CosmicEnchants").section("DamageModifiers");
        damageModifiers = new DamageModifiers(damage.number("Incoming-Reduction-Cap-PP", 0.0, 100.0),
                damage.number("Bonus-Damage-Cap-HP", 0.0,
                        dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers.MAX_CONFIGURED_BONUS_HP));
        final Values options = config.section("Settings").section("EnchantmentOptions");
        final Values limits = options.section("Limit");
        ceMaxSlotCap = limits.integer("Default-Limit", 0, Integer.MAX_VALUE);
        ceBaseSlotCap = limits.integer("Default-Base-Limit", 0, ceMaxSlotCap);
        ceSlotCap = ceMaxSlotCap;
        rage = new Rage(options.integer("MaxRageLevel", 1, Integer.MAX_VALUE),
                options.flag("Break-Rage-On-Damage"), options.number("Rage-Increase", 0.0, Double.MAX_VALUE));
        strengthDamagePerLevel = Settings.validated(strength.values.get("strength-damage-per-level"), null)
                .strengthDamagePerLevel();

        final Values setRoot = sets.section("sets");
        final Map<String, GearSet> setMap = new HashMap<>();
        for (final Object id : setRoot.values.keySet()) {
            final String key = setRoot.key(id);
            final Values effects = setRoot.section(key).sectionOrEmpty("effects");
            setMap.put(key, new GearSet(effects.optionalNumber("damage-dealt", Double.MAX_VALUE),
                    effects.optionalNumber("damage-taken", 100.0), effects.optionalNumber("knockback", 100.0),
                    effects.optionalNumber("bow-damage-dealt", Double.MAX_VALUE), effects.potions()));
        }
        gearSets = Map.copyOf(setMap);
    }

    private SimTuning(final SimTuning source, final int cap) {
        enchants = source.enchants;
        gearSets = source.gearSets;
        damageModifiers = source.damageModifiers;
        rage = source.rage;
        strengthDamagePerLevel = source.strengthDamagePerLevel;
        ceBaseSlotCap = source.ceBaseSlotCap;
        ceMaxSlotCap = source.ceMaxSlotCap;
        ceSlotCap = cap;
    }

    public static SimTuning load(final Path resourcesDir) throws IOException {
        return new SimTuning(read(resourcesDir.resolve("Enchantments.yml")), read(resourcesDir.resolve("config.yml")),
                read(resourcesDir.resolve("strength.yml")), read(resourcesDir.resolve("sets.yml")));
    }

    public Enchant enchant(final String name) {
        final Enchant enchant = enchants.get(name);
        if (enchant == null) throw invalid("Enchantments.yml:Enchantments." + name, "missing enchantment");
        return enchant;
    }

    public GearSet gearSet(final String id) {
        final GearSet set = gearSets.get(id);
        if (set == null) throw invalid("sets.yml:sets." + id, "missing gear set");
        return set;
    }

    public DamageModifiers damageModifiers() { return damageModifiers; }
    public Rage rage() { return rage; }
    public int ceBaseSlotCap() { return ceBaseSlotCap; }
    public int ceMaxSlotCap() { return ceMaxSlotCap; }
    public int ceSlotCap() { return ceSlotCap; }
    public Set<String> enchantNames() { return enchants.keySet(); }

    /** Reuses immutable tuning with a different run-wide cap for each weapon and armor piece. */
    public SimTuning withCeSlotCap(final int cap) {
        if (cap < 0 || cap > ceMaxSlotCap) {
            throw invalid("CE slot cap", "expected an integer in [0, " + ceMaxSlotCap + "]");
        }
        return cap == ceSlotCap ? this : new SimTuning(this, cap);
    }
    public Set<String> gearSetIds() { return gearSets.keySet(); }
    public double strengthDamagePerLevel() { return strengthDamagePerLevel; }

    private static Values read(final Path file) throws IOException {
        final LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        try (var reader = Files.newBufferedReader(file)) {
            return mapping(file.getFileName() + ":", new Yaml(new SafeConstructor(options)).load(reader));
        } catch (YAMLException ex) {
            throw new IllegalArgumentException(file + ": " + ex.getMessage(), ex);
        }
    }

    private static Values mapping(final String path, final Object value) {
        if (value instanceof Map<?, ?> map) return new Values(path, map);
        throw invalid(path, "expected a mapping");
    }

    private static IllegalArgumentException invalid(final String path, final String expectation) {
        return new IllegalArgumentException(path + ": " + expectation);
    }

    /** Typed lookup by shipped Tuning key. Missing and malformed values name the YAML path. */
    public static final class Values {

        private final String path;
        // The parser-owned map is never exposed; every accessor returns a scalar or an immutable view.
        private final Map<?, ?> values;

        private Values(final String path, final Map<?, ?> values) {
            this.path = path;
            this.values = values;
        }

        private String path(final String key) {
            return path + (path.endsWith(":") ? "" : ".") + key;
        }

        private String key(final Object value) {
            if (value instanceof String key) return key;
            throw invalid(path, "expected text keys; found " + value);
        }

        public Values section(final String key) {
            return mapping(path(key), values.get(key));
        }

        private Values optionalSection(final String key) {
            return values.containsKey(key) ? section(key) : null;
        }

        private Values sectionOrEmpty(final String key) {
            return values.containsKey(key) ? section(key) : new Values(path(key), Map.of());
        }

        public boolean flag(final String key) {
            if (values.get(key) instanceof Boolean value) return value;
            throw invalid(path(key), "expected a boolean");
        }

        public String text(final String key) {
            if (values.get(key) instanceof String value) return value;
            throw invalid(path(key), "expected text");
        }

        public int integer(final String key, final int min, final int max) {
            final double value = number(key, min, max);
            if (value != Math.rint(value)) throw invalid(path(key), "expected an integer");
            return (int) value;
        }

        public int integerOrDefault(final String key, final int fallback, final int min, final int max) {
            return values.containsKey(key) ? integer(key, min, max) : fallback;
        }

        public double number(final String key) {
            return finite(path(key), values.get(key));
        }

        public double number(final String key, final double min, final double max) {
            final double value = number(key);
            if (value < min || value > max) throw invalid(path(key), "expected a number in [" + min + ", " + max + "]");
            return value;
        }

        public List<Double> numbers(final String key) {
            if (!(values.get(key) instanceof List<?> list)) throw invalid(path(key), "expected a numeric list");
            return list.stream().map(value -> finite(path(key), value)).toList();
        }

        private static double finite(final String path, final Object value) {
            if (value instanceof Number number && Double.isFinite(number.doubleValue())) return number.doubleValue();
            throw invalid(path, "expected a finite number");
        }

        private double optionalNumber(final String key, final double max) {
            return values.containsKey(key) ? number(key, 0.0, max) : 0.0;
        }

        private List<SetPotion> potions() {
            final String key = "potion-effects";
            if (!values.containsKey(key)) return List.of();
            if (!(values.get(key) instanceof List<?> entries)) throw invalid(path(key), "expected a list of TYPE:level");
            return entries.stream().map(raw -> {
                if (raw instanceof String entry && !entry.isBlank()) {
                    final int colon = entry.lastIndexOf(':');
                    if (colon < 0) return new SetPotion(entry.trim(), 1);
                    final String type = entry.substring(0, colon).trim();
                    try {
                        final int level = Integer.parseInt(entry.substring(colon + 1).trim());
                        if (!type.isEmpty() && level >= 1 && level <= 256) return new SetPotion(type, level);
                    } catch (NumberFormatException ignored) {
                        // Report the full config key below.
                    }
                }
                throw invalid(path(key), "expected TYPE:level with level in [1, 256]; found " + raw);
            }).toList();
        }
    }
}
