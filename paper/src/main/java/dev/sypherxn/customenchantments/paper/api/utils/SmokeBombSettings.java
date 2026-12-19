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
public record SmokeBombSettings(double triggerPp, double radius) {

    /** Upper bound shared by the record and by the config validator in {@link TuningConfig}. */
    public static final double MAX_RADIUS = 10.0;

    public static final SmokeBombSettings DEFAULTS = new SmokeBombSettings(40.0, 4.0);

    public SmokeBombSettings {
        triggerPp = TuningConfig.BowValues.checkedNumber(triggerPp, 0.0, 100.0);
        radius = TuningConfig.BowValues.checkedNumber(radius, 0.5, MAX_RADIUS);
    }

    /** Health at or below the trigger cut; a dead or max-less wearer never triggers. */
    public boolean triggers(final double health, final double maxHealth) {
        if (!(maxHealth > 0.0) || !(health > 0.0)) return false;

        return health <= maxHealth * this.triggerPp / 100.0;
    }
}
