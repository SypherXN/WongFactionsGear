package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Immutable snapshot of the gameplay tunables of the classic (non-fork) enchants that were
 * hardcoded in their listeners. Every value lives at {@code Enchantments.<Enchant>.Tuning.<Key>};
 * a missing key keeps the shipped default silently, an invalid one keeps it with one warning.
 * Pure data, no Bukkit types.
 */
public record ClassicEnchantSettings(
        XpScale skillSwipe, Nutrition nutrition, Obliterate obliterate, Insomnia insomnia, Inquisitive inquisitive,
        Berserk berserk, Ravenous ravenous, Piercing piercing, Effect snare, Venom venom, PoisonShot poisonShot,
        Healing healing, Rage rage, Allies guardians, Allies undeadRuse, KillAura killAura,
        Push shockwave, Enlightened enlightened, Molten molten, Diminish diminish, Cactus cactus,
        Leadership leadership, SelfDestruct selfDestruct, Effect frozen, Effect poisoned, Effect voodoo,
        Haste haste, Effect oxygenate, XpScale experience, Depth detonate, Depth excavator, Tiller tiller,
        Harvester harvester
) {
    public static final ClassicEnchantSettings DEFAULTS = load(path -> null, warning -> {});

    /** Flat XP plus an amount per level (Skill Swipe, Experience). */
    public record XpScale(int baseXp, int xpPerLevel) {}

    public record Nutrition(int saturationPerLevel, int maxSaturation) {}

    public record Obliterate(double horizontalStrength, double verticalStrength) {}

    public record Insomnia(int durationTicks, int slownessAmplifier, int miningFatigueAmplifier, int nauseaAmplifier) {}

    public record Inquisitive(int baseMultiplier, int multiplierPerLevel) {}

    public record Berserk(int baseDurationSeconds, int durationPerLevelSeconds, int baseAmplifier) {}

    public record Ravenous(int foodPerLevel, int maxFood) {}

    public record Piercing(double damageMultiplier) {}

    /** A potion effect with a fixed duration and amplifier. */
    public record Effect(int durationTicks, int amplifier) {}

    public record Venom(double burstHpPerLevel, int durationTicks, int baseAmplifier) {}

    public record PoisonShot(int durationTicks, int baseAmplifier) {}

    public record Healing(double baseHealHp, double healPerLevelHp) {}

    public record Rage(int decayTicks) {}

    /** Summoned allies (Guardians, Undead Ruse). */
    public record Allies(int countPerLevel, int durationSeconds, int cooldownSeconds) {}

    public record KillAura(int extraKillsPerLevel) {}

    /** Horizontal and vertical knockback strength (Shockwave). */
    public record Push(double horizontalStrength, double verticalStrength) {}

    public record Enlightened(double healPerLevelHp) {}

    public record Molten(int fireSecondsPerLevel) {}

    public record Diminish(double damageMultiplier) {}

    public record Cactus(double reflectDamagePerLevel) {}

    public record Leadership(double baseRadius, double radiusPerLevel, double damagePerAlly) {}

    public record SelfDestruct(double radius, double damageHp, double knockbackStrength, double knockbackUpward) {}

    public record Haste(int durationTicks, int baseAmplifier) {}

    /** Pickaxe area breakers (Detonate, Excavator): a square of {@code areaRadius}, deeper per level. */
    public record Depth(int areaRadius, int extraDepthPerLevel) {}

    public record Tiller(int areaRadius, int hydrationRadius) {}

    public record Harvester(int areaRadius) {}

    static ClassicEnchantSettings load(final Function<String, Object> get, final Consumer<String> warn) {
        final Values read = new Values(get, warn);

        return new ClassicEnchantSettings(
                new XpScale(read.integer("Skill Swipe", "Base-XP", 4, 0, 1000),
                        read.integer("Skill Swipe", "XP-Per-Level", 1, 0, 1000)),
                new Nutrition(read.integer("Nutrition", "Saturation-Per-Level", 2, 0, 20),
                        read.integer("Nutrition", "Max-Saturation", 20, 0, 20)),
                new Obliterate(read.number("Obliterate", "Horizontal-Strength", 8.0, 0, 20),
                        read.number("Obliterate", "Vertical-Strength", 5.0, 0, 20)),
                new Insomnia(read.integer("Insomnia", "Duration-Ticks", 60, 1, 12000),
                        read.amplifier("Insomnia", "Slowness-Amplifier", 1),
                        read.amplifier("Insomnia", "Mining-Fatigue-Amplifier", 1),
                        read.amplifier("Insomnia", "Nausea-Amplifier", 0)),
                new Inquisitive(read.integer("Inquisitive", "Base-Multiplier", 1, 0, 100),
                        read.integer("Inquisitive", "Multiplier-Per-Level", 1, 0, 100)),
                new Berserk(read.integer("Berserk", "Base-Duration-Seconds", 5, 0, 600),
                        read.integer("Berserk", "Duration-Per-Level-Seconds", 1, 0, 600),
                        read.amplifier("Berserk", "Base-Amplifier", 0)),
                new Ravenous(read.integer("Ravenous", "Food-Per-Level", 2, 0, 20),
                        read.integer("Ravenous", "Max-Food", 20, 0, 20)),
                new Piercing(read.number("Piercing", "Damage-Multiplier", 2.0, 0, 20)),
                new Effect(read.integer("Snare", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Snare", "Amplifier", 1)),
                new Venom(read.number("Venom", "Burst-HP-Per-Level", 1.25, 0, 100),
                        read.integer("Venom", "Duration-Ticks", 40, 1, 12000),
                        read.amplifier("Venom", "Base-Amplifier", 0)),
                new PoisonShot(read.integer("Poison Shot", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Poison Shot", "Base-Amplifier", 0)),
                new Healing(read.number("Healing", "Base-Heal-HP", 1.0, 0, 100),
                        read.number("Healing", "Heal-Per-Level-HP", 1.0, 0, 100)),
                new Rage(read.integer("Rage", "Decay-Ticks", 40, 1, 12000)),
                read.allies("Guardians", 1),
                read.allies("Undead Ruse", 2),
                new KillAura(read.integer("Kill Aura", "Extra-Kills-Per-Level", 1, 0, 32)),
                new Push(read.number("Shockwave", "Horizontal-Strength", 2.0, 0, 20),
                        read.number("Shockwave", "Vertical-Strength", 1.25, 0, 20)),
                new Enlightened(read.number("Enlightened", "Heal-Per-Level-HP", 1.0, 0, 100)),
                new Molten(read.integer("Molten", "Fire-Seconds-Per-Level", 2, 0, 600)),
                new Diminish(read.number("Diminish", "Damage-Multiplier", 0.5, 0, 1)),
                new Cactus(read.number("Cactus", "Reflect-Damage-Per-Level", 1.0, 0, 100)),
                new Leadership(read.number("Leadership", "Base-Radius", 4.0, 0, 16),
                        read.number("Leadership", "Radius-Per-Level", 1.0, 0, 16),
                        read.number("Leadership", "Damage-Per-Ally", 0.5, 0, 100)),
                new SelfDestruct(read.number("Self Destruct", "Radius", 3.0, 0.5, 16),
                        read.number("Self Destruct", "Damage-HP", 5.0, 0, 100),
                        read.number("Self Destruct", "Knockback-Strength", 1.0, 0, 10),
                        read.number("Self Destruct", "Knockback-Upward", 0.5, 0, 10)),
                new Effect(read.integer("Frozen", "Duration-Ticks", 60, 1, 12000),
                        read.amplifier("Frozen", "Amplifier", 1)),
                new Effect(read.integer("Poisoned", "Duration-Ticks", 60, 1, 12000),
                        read.amplifier("Poisoned", "Amplifier", 0)),
                new Effect(read.integer("Voodoo", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Voodoo", "Amplifier", 0)),
                new Haste(read.integer("Haste", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Haste", "Base-Amplifier", 0)),
                new Effect(read.integer("Oxygenate", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Oxygenate", "Amplifier", 5)),
                new XpScale(read.integer("Experience", "Base-XP", 2, 0, 1000),
                        read.integer("Experience", "XP-Per-Level", 1, 0, 1000)),
                new Depth(read.integer("Detonate", "Area-Radius", 1, 0, 5),
                        read.integer("Detonate", "Extra-Depth-Per-Level", 1, 0, 8)),
                new Depth(read.integer("Excavator", "Area-Radius", 1, 0, 5),
                        read.integer("Excavator", "Extra-Depth-Per-Level", 1, 0, 8)),
                new Tiller(read.integer("Tiller", "Area-Radius", 1, 0, 5),
                        read.integer("Tiller", "Hydration-Radius", 4, 0, 16)),
                new Harvester(read.integer("Harvester", "Area-Radius", 1, 0, 5)));
    }

    private record Values(Function<String, Object> get, Consumer<String> warn) {

        private Allies allies(final String enchant, final int count) {
            return new Allies(integer(enchant, "Count-Per-Level", count, 1, 8),
                    integer(enchant, "Duration-Seconds", 60, 1, 600),
                    integer(enchant, "Cooldown-Seconds", 120, 0, 3600));
        }

        private int amplifier(final String enchant, final String key, final int fallback) {
            return integer(enchant, key, fallback, 0, 255);
        }

        private double number(final String enchant, final String key, final double fallback,
                              final double min, final double max) {
            return read(enchant, key, fallback, min, max, false);
        }

        private int integer(final String enchant, final String key, final int fallback, final int min, final int max) {
            return (int) read(enchant, key, fallback, min, max, true);
        }

        private double read(final String enchant, final String key, final double fallback,
                            final double min, final double max, final boolean integral) {
            final String path = "Enchantments." + enchant + ".Tuning." + key;
            final Object value = this.get.apply(path);

            if (value == null) return fallback;

            if (value instanceof Number number) {
                final double result = number.doubleValue();

                if (Double.isFinite(result) && result >= min && result <= max
                        && (!integral || result == Math.rint(result))) {
                    return result == 0.0 ? 0.0 : result; // Normalize signed zero.
                }
            }

            this.warn.accept("Invalid " + path + " value '" + value + "'; using " + fallback + ".");

            return fallback;
        }
    }
}
