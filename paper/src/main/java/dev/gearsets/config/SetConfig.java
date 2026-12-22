package dev.gearsets.config;

import dev.gearsets.logic.MobRewards;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Loads and validates sets.yml. Bad entries are logged and skipped; a file-level failure keeps the
 * previously loaded sets so a reload cannot wipe live configuration.
 */
public final class SetConfig {

    private static final List<EquipmentSlot> REQUIRED_SLOTS =
            List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_-]{1,32}");
    /** Weapon ids that would collide with piece/slot tokens in give commands and tab completion. */
    private static final Set<String> RESERVED_WEAPON_IDS = Set.of("all", "full", "head", "chest", "legs",
            "feet", "helmet", "chestplate", "leggings", "boots");

    private final Plugin plugin;
    private final File file;
    private final Predicate<Material> itemCheck;
    private final Function<Material, EquipmentSlot> slotLookup;
    private volatile Map<String, GearSet> sets = Map.of();
    private volatile boolean hasWeapons;

    public SetConfig(Plugin plugin) {
        this(plugin, Material::isItem, Material::getEquipmentSlot);
    }

    SetConfig(Plugin plugin, Predicate<Material> itemCheck) {
        this(plugin, itemCheck, Material::getEquipmentSlot);
    }

    SetConfig(Plugin plugin, Predicate<Material> itemCheck,
            Function<Material, EquipmentSlot> slotLookup) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "sets.yml");
        this.itemCheck = itemCheck;
        this.slotLookup = slotLookup;
    }

    public Map<String, GearSet> sets() {
        return sets;
    }

    /** O(1): true iff any loaded set defines weapons. Lets combat hot paths skip all weapon work. */
    public boolean hasWeapons() {
        return hasWeapons;
    }

    static boolean anyWeapons(Map<String, GearSet> loaded) {
        for (GearSet set : loaded.values()) {
            if (!set.weapons().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public boolean reload() {
        try {
            createDefaultIfMissing();
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(file);
            ConfigurationSection root = yaml.getConfigurationSection("sets");
            if (root == null) {
                plugin.getLogger().severe("sets.yml has no 'sets' section; keeping previous configuration.");
                return false;
            }

            Map<String, GearSet> loaded = new LinkedHashMap<>();
            for (String rawId : root.getKeys(false)) {
                String id = rawId.toLowerCase(Locale.ROOT);
                if (loaded.containsKey(id)) {
                    plugin.getLogger().warning("Skipping duplicate gear set id '" + rawId
                            + "' (normalizes to '" + id + "'); the first valid entry wins.");
                    continue;
                }
                try {
                    GearSet set = parse(id, root.getConfigurationSection(rawId));
                    if (set != null) {
                        loaded.put(set.id(), set);
                    }
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("Skipping gear set '" + rawId + "': " + ex.getMessage());
                }
            }
            if (!root.getKeys(false).isEmpty() && loaded.isEmpty()) {
                plugin.getLogger().severe("sets.yml contains entries but none are valid; keeping previous configuration.");
                return false;
            }
            sets = Collections.unmodifiableMap(new LinkedHashMap<>(loaded));
            hasWeapons = anyWeapons(loaded);
            plugin.getLogger().info("Loaded " + loaded.size() + " gear set(s).");
            return true;
        } catch (Exception ex) {
            plugin.getLogger().severe("Could not read sets.yml: " + ex.getMessage());
            return false;
        }
    }

    private void createDefaultIfMissing() throws IOException {
        if (!file.getParentFile().exists() && !file.getParentFile().mkdirs()) {
            throw new IOException("Could not create data folder " + file.getParentFile());
        }
        if (!file.exists()) {
            plugin.saveResource("sets.yml", false);
        }
    }

    private GearSet parse(String id, ConfigurationSection section) {
        if (section == null) {
            throw new IllegalArgumentException("entry is not a mapping");
        }
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("id must match [a-z0-9_-] and be 1-32 characters");
        }

        String name = text(section.get("name"), "name");
        if (name == null || name.isBlank()) {
            name = id;
        }
        Map<EquipmentSlot, GearSet.Piece> pieces = parsePieces(section, name);
        GearSet.Effects effects = parseEffects(id, section.get("effects"), section.isSet("effects"));
        GearSet.Display display = parseDisplay(id, section.get("display"), section.isSet("display"));
        Map<String, GearSet.Weapon> weapons = parseWeapons(id, name, section);
        return new GearSet(id, name, pieces, effects, display, weapons);
    }

    private Map<String, GearSet.Weapon> parseWeapons(String setId, String setName, ConfigurationSection set) {
        if (!set.isSet("weapons")) {
            return Map.of();
        }
        Object rawWeapons = set.get("weapons");
        if (!(rawWeapons instanceof ConfigurationSection root)) {
            throw new IllegalArgumentException("weapons must be a mapping of weapon id to weapon definition");
        }
        Map<String, GearSet.Weapon> weapons = new LinkedHashMap<>();
        for (String rawId : root.getKeys(false)) {
            String weaponId = rawId.toLowerCase(Locale.ROOT);
            String path = "weapons." + rawId;
            if (!ID_PATTERN.matcher(weaponId).matches()) {
                throw new IllegalArgumentException(path + ": weapon id must match [a-z0-9_-] and be 1-32 characters");
            }
            if (RESERVED_WEAPON_IDS.contains(weaponId)) {
                throw new IllegalArgumentException(path + ": '" + weaponId + "' is a reserved word and cannot be a weapon id");
            }
            if (weapons.containsKey(weaponId)) {
                throw new IllegalArgumentException(path + ": duplicate weapon id (ids are case-insensitive)");
            }
            if (!(root.get(rawId) instanceof ConfigurationSection weaponSection)) {
                throw new IllegalArgumentException(path + " must be a mapping");
            }
            weapons.put(weaponId, parseWeapon(setId, setName, weaponId, path, weaponSection));
        }
        return weapons;
    }

    private GearSet.Weapon parseWeapon(String setId, String setName, String weaponId, String path,
            ConfigurationSection section) {
        String materialText = text(section.get("material"), path + ".material");
        if (materialText == null || materialText.isBlank()) {
            throw new IllegalArgumentException(path + " is missing material");
        }
        Material material = Material.matchMaterial(materialText.trim());
        if (material == null || material == Material.AIR || !itemCheck.test(material)) {
            throw new IllegalArgumentException(path + ": unknown or non-item weapon material '" + materialText + "'");
        }
        String name = text(section.get("name"), path + ".name");
        if (name == null || name.isBlank()) {
            name = setName + " " + weaponId;
        }

        ConfigurationSection effects = null;
        if (section.isSet("effects")) {
            if (!(section.get("effects") instanceof ConfigurationSection configured)) {
                throw new IllegalArgumentException(path + ".effects must be a mapping");
            }
            effects = configured;
        }
        String effectsPath = path + ".effects.";
        double dealt = readFiniteDouble(effects, "damage-dealt", 0.0, effectsPath + "damage-dealt");
        if (dealt < 0.0) {
            throw new IllegalArgumentException(effectsPath + "damage-dealt must be 0 or higher");
        }
        double mobDealt = readFiniteDouble(effects, "mob-damage-dealt", 0.0, effectsPath + "mob-damage-dealt");
        if (mobDealt < 0.0) {
            throw new IllegalArgumentException(effectsPath + "mob-damage-dealt must be 0 or higher");
        }
        double taken = readPercentage(effects, "damage-taken", effectsPath + "damage-taken");
        double ignore = readPercentage(effects, "ignore-reduction", effectsPath + "ignore-reduction");
        List<GearSet.SetPotion> potions = parsePotions(setId, effects);
        Map<String, Integer> enchantments = parseWeaponEnchantments(effects, effectsPath + "enchantments");
        Set<String> suppress = parseSuppressedEnchants(effects, effectsPath + "suppress-victim-enchants");
        return new GearSet.Weapon(weaponId, material, name,
                new GearSet.WeaponEffects(dealt, mobDealt, taken, potions, enchantments, suppress, ignore));
    }

    private static Map<String, Integer> parseWeaponEnchantments(ConfigurationSection section, String path) {
        if (section == null || section.get("enchantments") == null) {
            return Map.of();
        }
        if (!(section.get("enchantments") instanceof List<?> list)) {
            throw new IllegalArgumentException(path + " must be a list of NAME:level entries");
        }
        Map<String, Integer> enchantments = new LinkedHashMap<>();
        for (Object item : list) {
            if (!(item instanceof String entry)) {
                throw new IllegalArgumentException(path + " entries must be text such as NAME:level");
            }
            int separator = entry.lastIndexOf(':');
            if (separator < 0) {
                throw new IllegalArgumentException(path + ": entry '" + entry + "' must be NAME:level");
            }
            String name = entry.substring(0, separator);
            if (name.isBlank()) {
                throw new IllegalArgumentException(path + ": entry '" + entry + "' has a blank enchantment name");
            }
            int level;
            try {
                level = Integer.parseInt(entry.substring(separator + 1).trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(path + ": entry '" + entry + "' level is not a whole number");
            }
            if (level < 1) {
                throw new IllegalArgumentException(path + ": entry '" + entry + "' level must be 1 or higher");
            }
            if (enchantments.putIfAbsent(GearSet.normalizeEnchantKey(name), level) != null) {
                throw new IllegalArgumentException(path + ": duplicate enchantment '" + name.trim() + "'");
            }
        }
        return enchantments;
    }

    private static Set<String> parseSuppressedEnchants(ConfigurationSection section, String path) {
        if (section == null || section.get("suppress-victim-enchants") == null) {
            return Set.of();
        }
        if (!(section.get("suppress-victim-enchants") instanceof List<?> list)) {
            throw new IllegalArgumentException(path + " must be a list of enchantment names");
        }
        Set<String> suppressed = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof String entry) || entry.isBlank()) {
                throw new IllegalArgumentException(path + " entries must be non-blank text");
            }
            suppressed.add(GearSet.normalizeEnchantKey(entry));
        }
        return suppressed;
    }

    private Map<EquipmentSlot, GearSet.Piece> parsePieces(ConfigurationSection section, String setName) {
        Object rawPieces = section.get("pieces");
        if (!(rawPieces instanceof List<?> list)) {
            throw new IllegalArgumentException("pieces must be a list of piece mappings");
        }
        Map<EquipmentSlot, GearSet.Piece> pieces = new EnumMap<>(EquipmentSlot.class);
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("each piece must be a mapping with slot, material and name");
            }
            String slotText = text(map.get("slot"), "piece slot");
            if (slotText == null) {
                throw new IllegalArgumentException("piece is missing slot");
            }
            EquipmentSlot slot = slotOf(slotText);
            String materialText = text(map.get("material"), "piece material");
            if (materialText == null) {
                throw new IllegalArgumentException("piece for slot " + slot + " is missing material");
            }
            Material material = Material.matchMaterial(materialText);
            if (material == null || material == Material.AIR || !itemCheck.test(material)) {
                throw new IllegalArgumentException("unknown or non-item piece material '" + materialText + "'");
            }
            if (slotLookup.apply(material) != slot) {
                throw new IllegalArgumentException("material " + material + " is not valid for slot " + slot);
            }
            String pieceName = text(map.get("name"), "piece name");
            if (pieceName == null || pieceName.isBlank()) {
                pieceName = setName + " " + slotTitle(slot);
            }
            if (pieces.putIfAbsent(slot, new GearSet.Piece(slot, material, pieceName)) != null) {
                throw new IllegalArgumentException("duplicate piece slot " + slot);
            }
        }
        for (EquipmentSlot slot : REQUIRED_SLOTS) {
            if (!pieces.containsKey(slot)) {
                throw new IllegalArgumentException("missing piece for slot " + slot);
            }
        }
        return pieces;
    }

    private GearSet.Effects parseEffects(String id, Object rawSection, boolean present) {
        ConfigurationSection section = null;
        if (present) {
            if (!(rawSection instanceof ConfigurationSection configured)) {
                throw new IllegalArgumentException("effects must be a mapping");
            }
            section = configured;
        }
        double dealt = readFiniteDouble(section, "damage-dealt", 0.0, "effects.damage-dealt");
        if (dealt < 0.0) {
            throw new IllegalArgumentException("effects.damage-dealt must be 0 or higher");
        }
        double taken = readPercentage(section, "damage-taken", "effects.damage-taken");
        double knockback = readPercentage(section, "knockback", "effects.knockback");
        double mobDealt = readFiniteDouble(section, "mob-damage-dealt", 0.0, "effects.mob-damage-dealt");
        if (mobDealt < 0.0) {
            throw new IllegalArgumentException("effects.mob-damage-dealt must be 0 or higher");
        }
        double mobXp = readMultiplier(section, "mob-xp-multiplier", 1.0, 0.0, "effects.mob-xp-multiplier");
        double mobDrops = readMultiplier(section, "mob-drops-multiplier", 1.0, 1.0, "effects.mob-drops-multiplier");
        double bowDealt = readFiniteDouble(section, "bow-damage-dealt", 0.0, "effects.bow-damage-dealt");
        if (bowDealt < 0.0) {
            throw new IllegalArgumentException("effects.bow-damage-dealt must be 0 or higher");
        }
        return new GearSet.Effects(dealt, taken, knockback, mobDealt, mobXp, mobDrops, bowDealt,
                parsePotions(id, section));
    }

    private static double readMultiplier(ConfigurationSection section, String key, double fallback,
            double min, String path) {
        double value = readFiniteDouble(section, key, fallback, path);
        if (value < min || value > MobRewards.MAX_MULTIPLIER) {
            throw new IllegalArgumentException(path + " must be between " + min + " and "
                    + MobRewards.MAX_MULTIPLIER);
        }
        return value;
    }

    private List<GearSet.SetPotion> parsePotions(String id, ConfigurationSection section) {
        if (section == null) {
            return List.of();
        }
        Object raw = section.get("potion-effects");
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("effects.potion-effects must be a list of TYPE:level entries");
        }
        List<GearSet.SetPotion> effects = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String entry)) {
                plugin.getLogger().warning("Set '" + id + "': ignoring non-text potion effect entry '" + item + "'.");
                continue;
            }
            int separator = entry.lastIndexOf(':');
            String typeName = (separator < 0 ? entry : entry.substring(0, separator)).trim();
            int level = 1;
            if (separator >= 0) {
                try {
                    level = Integer.parseInt(entry.substring(separator + 1).trim());
                } catch (NumberFormatException ex) {
                    plugin.getLogger().warning("Set '" + id + "': ignoring potion effect '" + entry
                            + "': level is not a number.");
                    continue;
                }
            }
            PotionEffectType type = potionType(typeName);
            if (type == null) {
                plugin.getLogger().warning("Set '" + id + "': ignoring potion effect '" + entry + "': unknown type.");
                continue;
            }
            if (level < 1 || level > 256) {
                plugin.getLogger().warning("Set '" + id + "': ignoring potion effect '" + entry
                        + "': level must be between 1 and 256.");
                continue;
            }
            effects.add(new GearSet.SetPotion(type, level - 1));
        }
        return effects;
    }

    private PotionEffectType potionType(String typeName) {
        String lower = typeName.toLowerCase(Locale.ROOT);
        try {
            NamespacedKey key = lower.contains(":")
                    ? NamespacedKey.fromString(lower)
                    : NamespacedKey.minecraft(lower);
            return key == null ? null : Registry.POTION_EFFECT_TYPE.get(key);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private GearSet.Display parseDisplay(String id, Object rawSection, boolean present) {
        ConfigurationSection section = null;
        if (present) {
            if (!(rawSection instanceof ConfigurationSection configured)) {
                throw new IllegalArgumentException("display must be a mapping");
            }
            section = configured;
        }
        if (section == null) {
            throw new IllegalArgumentException("missing display section (display.color is required)");
        }

        Object rawColor = section.get("color");
        if (!(rawColor instanceof String colorText)) {
            throw new IllegalArgumentException("display.color must be a hex colour such as #3BA7FF");
        }
        TextColor color = TextColor.fromHexString(colorText);
        if (color == null) {
            throw new IllegalArgumentException("display.color must be a hex colour such as #3BA7FF");
        }

        ConfigurationSection particles;
        if (section.isSet("particles")) {
            particles = section.getConfigurationSection("particles");
            if (particles == null) {
                throw new IllegalArgumentException("display.particles must be a mapping");
            }
        } else {
            particles = null;
        }
        boolean enabled = readBoolean(particles, "enabled", true, "display.particles.enabled");
        Object rawType = particles == null ? null : particles.get("type");
        String typeName = rawType == null ? "DUST" : text(rawType, "display.particles.type");
        Particle particle = particle(id, typeName);
        int count = clamp(readInt(particles, "count", 8, "display.particles.count"), 0, 200);
        int interval = clamp(readInt(particles, "interval-ticks", 10, "display.particles.interval-ticks"), 10, 1200);
        boolean leatherTint = readBoolean(section, "leather-tint", false, "display.leather-tint");
        boolean itemNameColor = readBoolean(section, "item-name-color", true, "display.item-name-color");
        return new GearSet.Display(color, enabled, particle, count, interval, leatherTint, itemNameColor);
    }

    private Particle particle(String id, String configured) {
        try {
            return Particle.valueOf(configured.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Set '" + id + "': unknown particle '" + configured + "'; using DUST.");
            return Particle.DUST;
        }
    }

    private static double readFiniteDouble(ConfigurationSection section, String key, double fallback, String path) {
        if (section == null) {
            return fallback;
        }
        Object value = section.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(path + " must be a number");
        }
        double result = number.doubleValue();
        if (!Double.isFinite(result)) {
            throw new IllegalArgumentException(path + " must be a finite number");
        }
        return result;
    }

    private static double readPercentage(ConfigurationSection section, String key, String path) {
        double value = readFiniteDouble(section, key, 0.0, path);
        if (value < 0.0 || value > 100.0) {
            throw new IllegalArgumentException(path + " must be between 0 and 100");
        }
        return value;
    }

    private static boolean readBoolean(ConfigurationSection section, String key, boolean fallback, String path) {
        if (section == null) {
            return fallback;
        }
        Object value = section.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof Boolean result)) {
            throw new IllegalArgumentException(path + " must be true or false");
        }
        return result;
    }

    private static int readInt(ConfigurationSection section, String key, int fallback, String path) {
        if (section == null) {
            return fallback;
        }
        Object value = section.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(path + " must be a whole number");
        }
        double result = number.doubleValue();
        if (!Double.isFinite(result) || result != Math.rint(result)) {
            throw new IllegalArgumentException(path + " must be a whole number");
        }
        return (int) result;
    }

    private static String text(Object value, String path) {
        if (value == null) {
            return null;
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        throw new IllegalArgumentException(path + " must be text");
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static EquipmentSlot slotOf(String configured) {
        EquipmentSlot slot = lookupSlot(configured);
        if (slot == null) {
            throw new IllegalArgumentException("unknown piece slot '" + configured + "'");
        }
        return slot;
    }

    /** Resolves a slot name or alias (head/helmet/hat, ...); null when unknown. */
    public static EquipmentSlot lookupSlot(String name) {
        return switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "head", "helmet", "hat" -> EquipmentSlot.HEAD;
            case "chest", "chestplate", "body" -> EquipmentSlot.CHEST;
            case "legs", "leggings", "pants" -> EquipmentSlot.LEGS;
            case "feet", "boots", "boot" -> EquipmentSlot.FEET;
            default -> null;
        };
    }

    private static String slotTitle(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> "Helmet";
            case CHEST -> "Chestplate";
            case LEGS -> "Leggings";
            case FEET -> "Boots";
            default -> slot.name();
        };
    }
}
