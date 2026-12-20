package dev.sypherxn.customenchantments.paper.api.utils;

/**
 * Smoke Bomb: worn ARMOR enchant (Unique, max III) with a chance roll on
 * damaged. Pure data and math, no Bukkit types.
 *
 * <p>The enchant only rolls while the wearer's current health is at or below
 * {@code triggerPp} percent of max health. When a roll procs, every living
 * enemy within {@code radius} blocks of the wearer gets the enchant's
 * Slowness II and Blindness I for three seconds. A dead or max-less wearer
 * never triggers.</p>
 */
public record SmokeBombSettings(double triggerPp, double radius, int slownessDurationTicks, int slownessAmplifier,
                                int blindnessDurationTicks, int blindnessAmplifier) {

    /** Upper bound shared by the record and by the config validator in {@link TuningConfig}. */
    public static final double MAX_RADIUS = 10.0;

    public static final SmokeBombSettings DEFAULTS = new SmokeBombSettings(40.0, 4.0);

    public SmokeBombSettings {
        triggerPp = TuningConfig.BowValues.checkedNumber(triggerPp, 0.0, 100.0);
        radius = TuningConfig.BowValues.checkedNumber(radius, 0.5, MAX_RADIUS);
        slownessDurationTicks = (int) TuningConfig.BowValues.checkedNumber(slownessDurationTicks, 1.0, 12000.0);
        slownessAmplifier = (int) TuningConfig.BowValues.checkedNumber(slownessAmplifier, 0.0, 255.0);
        blindnessDurationTicks = (int) TuningConfig.BowValues.checkedNumber(blindnessDurationTicks, 1.0, 12000.0);
        blindnessAmplifier = (int) TuningConfig.BowValues.checkedNumber(blindnessAmplifier, 0.0, 255.0);
    }

    /** Keeps the two-value signature: Slowness II and Blindness I for three seconds. */
    public SmokeBombSettings(final double triggerPp, final double radius) {
        this(triggerPp, radius, 60, 1, 60, 0);
    }

    /** Health at or below the trigger cut; a dead or max-less wearer never triggers. */
    public boolean triggers(final double health, final double maxHealth) {
        if (!(maxHealth > 0.0) || !(health > 0.0)) return false;

        return health <= maxHealth * this.triggerPp / 100.0;
    }
}
