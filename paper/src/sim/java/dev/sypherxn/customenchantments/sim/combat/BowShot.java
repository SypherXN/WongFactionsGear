package dev.sypherxn.customenchantments.sim.combat;

/** One arrow's captured shot data; extra arrows carry the same draw/hold/aim data. */
public record BowShot(
        double drawForce,
        double velocityForce,
        double heldSeconds,
        boolean fullDraw,
        boolean quickdraw,
        int releaseTick,
        double distance,
        int flightTicks,
        double aimHeightFraction,
        boolean headshot,
        boolean hit,
        boolean extraArrow
) {
    public BowShot withHit(final boolean hit, final boolean extraArrow) {
        return new BowShot(drawForce, velocityForce, heldSeconds, fullDraw, quickdraw, releaseTick,
                distance, flightTicks, aimHeightFraction, headshot, hit, extraArrow);
    }
}
