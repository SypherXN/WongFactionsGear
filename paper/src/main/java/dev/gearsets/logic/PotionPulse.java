package dev.gearsets.logic;

/**
 * Decides whether a set's short potion pulse may be (re)applied. Paper does not expose the source
 * of a potion effect, so ownership is tracked locally and an equal-amplifier effect is only
 * refreshed when it is one of ours and inside the pulse window.
 */
public final class PotionPulse {

    private PotionPulse() {
    }

    /**
     * @param owned          this service previously applied the same type at this amplifier
     * @param amplifier      configured set amplifier (0 = level I)
     * @param currentAmp     current amplifier, or null when the player has no effect of this type
     * @param remainingTicks current remaining duration, or null when absent
     * @param pulseTicks     duration of the pulse this service applies
     */
    public static boolean shouldRefresh(
            boolean owned, int amplifier, Integer currentAmp, Integer remainingTicks, int pulseTicks) {
        if (currentAmp == null) {
            return true;
        }
        if (currentAmp < amplifier) {
            return true;
        }
        if (currentAmp > amplifier) {
            return false;
        }
        return owned && remainingTicks != null && remainingTicks >= 0
                && remainingTicks <= pulseTicks;
    }
}
