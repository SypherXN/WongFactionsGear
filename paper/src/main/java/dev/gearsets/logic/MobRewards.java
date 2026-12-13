package dev.gearsets.logic;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;

import java.util.Map;
import java.util.Set;

/**
 * Mob reward rules for the Grinder set: XP maths, extra-drop maths and the conservative vanilla
 * drop allowlist. Kept free of live-entity access so the policy is testable without a server.
 *
 * <p>Only common vanilla materials are listed per mob type. Rare loot (ender pearls, shulker
 * shells, wither skulls, saddles, trial keys and similar) is deliberately absent, as are custom
 * plugin rewards, which the listener rejects through an ItemStack similarity check.</p>
 */
public final class MobRewards {

    /** Upper bound accepted for configured multipliers; also the runtime clamp. */
    public static final double MAX_MULTIPLIER = 10.0;
    /** Never add more than one extra stack worth per original drop entry. */
    public static final int MAX_EXTRA_PER_DROP = 64;

    private static final Map<EntityType, Set<Material>> COMMON_DROPS = Map.ofEntries(
            entry(EntityType.ZOMBIE, Material.ROTTEN_FLESH),
            entry(EntityType.ZOMBIE_VILLAGER, Material.ROTTEN_FLESH),
            entry(EntityType.HUSK, Material.ROTTEN_FLESH),
            entry(EntityType.DROWNED, Material.ROTTEN_FLESH),
            entry(EntityType.SKELETON, Material.BONE, Material.ARROW),
            entry(EntityType.STRAY, Material.BONE, Material.ARROW),
            entry(EntityType.BOGGED, Material.BONE, Material.ARROW),
            entry(EntityType.CREEPER, Material.GUNPOWDER),
            entry(EntityType.SPIDER, Material.STRING, Material.SPIDER_EYE),
            entry(EntityType.CAVE_SPIDER, Material.STRING, Material.SPIDER_EYE),
            entry(EntityType.WITCH, Material.GLASS_BOTTLE, Material.GUNPOWDER,
                    Material.REDSTONE, Material.SPIDER_EYE, Material.SUGAR, Material.STICK,
                    Material.GLOWSTONE_DUST),
            entry(EntityType.SLIME, Material.SLIME_BALL),
            entry(EntityType.MAGMA_CUBE, Material.MAGMA_CREAM),
            entry(EntityType.BLAZE, Material.BLAZE_ROD),
            entry(EntityType.ZOMBIFIED_PIGLIN, Material.ROTTEN_FLESH, Material.GOLD_NUGGET),
            entry(EntityType.WITHER_SKELETON, Material.BONE, Material.COAL),
            entry(EntityType.COW, Material.BEEF, Material.COOKED_BEEF, Material.LEATHER),
            entry(EntityType.MOOSHROOM, Material.BEEF, Material.COOKED_BEEF, Material.LEATHER),
            entry(EntityType.PIG, Material.PORKCHOP, Material.COOKED_PORKCHOP),
            entry(EntityType.HOGLIN, Material.PORKCHOP, Material.COOKED_PORKCHOP, Material.LEATHER),
            entry(EntityType.SHEEP, Material.MUTTON, Material.COOKED_MUTTON),
            entry(EntityType.CHICKEN, Material.CHICKEN, Material.COOKED_CHICKEN, Material.FEATHER),
            entry(EntityType.RABBIT, Material.RABBIT, Material.COOKED_RABBIT, Material.RABBIT_HIDE),
            entry(EntityType.COD, Material.COD),
            entry(EntityType.SALMON, Material.SALMON),
            entry(EntityType.TROPICAL_FISH, Material.TROPICAL_FISH),
            entry(EntityType.PUFFERFISH, Material.PUFFERFISH),
            entry(EntityType.GUARDIAN, Material.PRISMARINE_SHARD, Material.PRISMARINE_CRYSTALS),
            entry(EntityType.ELDER_GUARDIAN, Material.PRISMARINE_SHARD, Material.PRISMARINE_CRYSTALS),
            entry(EntityType.PHANTOM, Material.PHANTOM_MEMBRANE),
            entry(EntityType.SQUID, Material.INK_SAC),
            entry(EntityType.GLOW_SQUID, Material.GLOW_INK_SAC),
            entry(EntityType.GHAST, Material.GUNPOWDER),
            entry(EntityType.IRON_GOLEM, Material.IRON_INGOT, Material.POPPY),
            entry(EntityType.SNOW_GOLEM, Material.SNOWBALL));

    private MobRewards() {
    }

    private static Map.Entry<EntityType, Set<Material>> entry(EntityType type, Material... materials) {
        return Map.entry(type, Set.of(materials));
    }

    /** True when the material is a common vanilla drop for that mob type. */
    public static boolean isEligibleDrop(EntityType mobType, Material material) {
        if (mobType == EntityType.SHEEP && material.name().endsWith("_WOOL")) {
            return true;
        }
        Set<Material> allowed = COMMON_DROPS.get(mobType);
        return allowed != null && allowed.contains(material);
    }

    /** Scales the XP already computed for the death, clamped and rounded to whole points. */
    public static int multipliedXp(int baseXp, double multiplier) {
        if (baseXp <= 0 || multiplier == 1.0) {
            return baseXp;
        }
        double clamped = Math.max(0.0, Math.min(multiplier, MAX_MULTIPLIER));
        return (int) Math.min(Integer.MAX_VALUE, Math.round(baseXp * clamped));
    }

    /** Extra copies to add on top of one vanilla drop entry; never removes the original. */
    public static int extraDropCount(int amount, double multiplier) {
        if (amount <= 0 || multiplier <= 1.0) {
            return 0;
        }
        double extra = amount * (Math.min(multiplier, MAX_MULTIPLIER) - 1.0);
        return Math.min(MAX_EXTRA_PER_DROP, (int) Math.round(extra));
    }
}
