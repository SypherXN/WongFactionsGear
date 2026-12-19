package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.List;

/**
 * Curse: chestplate enchant that curses whoever hits the wearer. Pure data and
 * math, no Bukkit types.
 *
 * <p>A direct hit that accepts the chance roll gives the attacker Mining
 * Fatigue for {@code durationSeconds[level - 1]} seconds at amplifier
 * {@code amplifier[level - 1]}. Mining Fatigue slows the attacker's digging
 * and, in vanilla, their attack speed (-10% per level). The wearer is never
 * touched: Curse no longer grants or removes any effect on its own wearer, so
 * it has no interaction with Hulk, Drunk or any other worn effect.</p>
 *
 * <p>Like Frozen, one cooldown per wearer ({@code cooldownSeconds}, default 6) is shared by every worn
 * piece, checked before the chance roll and started only by an accepted roll.</p>
 *
 * <p>Potion effects carry no source tag, so Curse never replaces a stronger or
 * longer Mining Fatigue the attacker already has ({@link #shouldApply}).</p>
 */
public record CurseSettings(List<Double> durationSeconds, List<Double> amplifier, double cooldownSeconds) {

    public static final int MAX_LEVEL = 5;

    public static final CurseSettings DEFAULTS = new CurseSettings(
            List.of(3.0, 4.0, 5.0, 6.0, 7.0),
            List.of(0.0, 0.0, 0.0, 1.0, 1.0),
            6.0);

    public CurseSettings {
        durationSeconds = TuningConfig.BowValues.checkedTable(durationSeconds, MAX_LEVEL, 0.05, 600.0);
        amplifier = TuningConfig.BowValues.checkedTable(amplifier, MAX_LEVEL, 0.0, 10.0);
        cooldownSeconds = TuningConfig.BowValues.checkedNumber(cooldownSeconds, 0.0, 600.0);
    }

    /**
     * The "effect ticks" argument {@link DebuffCooldown#tryProc} turns into this cooldown: it multiplies by
     * 100 ms, so ten per second. This is how Frozen shares one per-wearer window across worn pieces.
     */
    public int debuffWindowTicks() {
        return (int) Math.round(this.cooldownSeconds * 10.0);
    }

    /** Mining Fatigue duration in ticks for {@code level}; 0 for no level. */
    public int durationTicks(final int level) {
        if (level < 1) return 0;

        return (int) Math.round(this.durationSeconds.get(Math.min(level, MAX_LEVEL) - 1) * 20.0);
    }

    /** Potion amplifier index (0 = Mining Fatigue I) for {@code level}. */
    public int amplifier(final int level) {
        if (level < 1) return 0;

        return (int) Math.round(this.amplifier.get(Math.min(level, MAX_LEVEL) - 1));
    }

    /**
     * Whether a Curse effect should be written over the attacker's current
     * Mining Fatigue. A missing effect (negative current amplifier) is always
     * filled; otherwise the new one must be stronger, or equally strong and
     * longer, so a better effect from any other source is never downgraded.
     */
    public static boolean shouldApply(final int currentAmplifier, final int currentTicks,
                                      final int newAmplifier, final int newTicks) {
        if (newTicks <= 0) return false;
        if (currentAmplifier < 0) return true;
        if (newAmplifier != currentAmplifier) return newAmplifier > currentAmplifier;

        return newTicks > currentTicks;
    }
}
