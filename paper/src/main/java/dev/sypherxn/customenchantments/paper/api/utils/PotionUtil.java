package dev.sypherxn.customenchantments.paper.api.utils;

/** Pure decision helpers for potion effects. */
public final class PotionUtil {

    /** What a worn Health Boost does to the effect the wearer already has. */
    public enum WornBoost { ADD, KEEP, REPLACE }

    private PotionUtil() {}

    /**
     * The worn level wins over an infinite effect of the type: CE always applies its worn levels
     * infinite, so an infinite one is ours - including the level another piece granted a moment
     * ago, which a downgrade therefore really replaces. An infinite effect from another plugin is
     * indistinguishable and treated the same, which matches the milk/world-switch refresh. A
     * finite effect is a potion or another plugin's: it is never replaced by an equal or weaker
     * worn level, so no infinite effect hides under it and outlives the armor, and the expiry
     * hand-over applies the worn level once it is gone. A stronger finite effect is left alone
     * for the same reason.
     *
     * @param present           whether the wearer already has a Health Boost
     * @param presentAmplifier  its amplifier, ignored when absent
     * @param presentInfinite   whether it is an infinite (worn) level rather than a finite buff
     * @param wornAmplifier     the amplifier the worn armor grants
     */
    public static WornBoost wornBoostAction(final boolean present, final int presentAmplifier,
                                            final boolean presentInfinite, final int wornAmplifier) {
        if (!present) return WornBoost.ADD;
        if (presentInfinite) return presentAmplifier == wornAmplifier ? WornBoost.KEEP : WornBoost.REPLACE;

        return presentAmplifier < wornAmplifier ? WornBoost.REPLACE : WornBoost.KEEP;
    }
}
