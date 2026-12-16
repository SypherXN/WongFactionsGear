package dev.sypherxn.customenchantments.sim.combat;

import dev.durabilitymodifier.DurabilityMath;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;

import java.util.SplittableRandom;

/**
 * Vanilla hit wear, the simulator's per-point Unbreaking approximation, and mcMMO Axes Armor Impact.
 * Per-fighter wear lives in {@link FighterState}.
 *
 * <p>Sources: {@code durability.yml} (multiplier 0.15, floor 1.0, no cap, no skip; the sim does not read the
 * file at run time), {@code dev.durabilitymodifier.DurabilityMath}, vanilla {@code Player.hurtArmor}
 * ({@code max(1, floor(damage / 4))} points per piece) and mcMMO's {@code SkillUtils.handleArmorDurabilityChange}.</p>
 */
final class ArmorWear {

    static final double DURABILITY_MULTIPLIER = 0.15;
    static final double DURABILITY_FLOOR = 1.0;
    /** mcMMO's {@code Durability_Damage_Multiplier}: durability damage per Armor Impact rank. */
    static final double IMPACT_DAMAGE_PER_RANK = 6.5;

    private ArmorWear() {}

    /** Vanilla max durability: base 11/16/15/13 per slot times 37 (netherite), 33 (diamond), or the set's own table. */
    static int maxDurability(final ArmorMaterial material, final ArmorSlot slot) {
        return switch (material) {
            case NETHERITE -> switch (slot) { case HEAD -> 407; case CHEST -> 592; case LEGS -> 555; case FEET -> 481; };
            case DIAMOND -> switch (slot) { case HEAD -> 363; case CHEST -> 528; case LEGS -> 495; case FEET -> 429; };
            case GEAR_SET -> switch (slot) { case HEAD -> 480; case CHEST -> 680; case LEGS -> 640; case FEET -> 560; };
        };
    }

    /** Wear points one landed hit asks of every worn piece, before the DurabilityModifier scaling. */
    static int vanillaPoints(final double base) {
        return Math.max(1, (int) Math.floor(base / 4.0));
    }

    /** DurabilityMath: scale, floor, then stochastic rounding; whole numbers never draw a random value. */
    static int scaled(final int points, final SplittableRandom random) {
        return scaled(points, 1.0, random);
    }

    static int scaled(final int points, final double vulnerability, final SplittableRandom random) {
        final double scaled = DurabilityMath.scale(points, -1, DURABILITY_MULTIPLIER * vulnerability, 1.0, DURABILITY_FLOOR);
        return DurabilityMath.probabilisticRound(scaled, scaled == Math.floor(scaled) ? 0.0 : random.nextDouble());
    }

    /** Each scaled point lands with probability 1 / (level + 1); Unbreaking 0 never draws. */
    static int afterUnbreaking(final int points, final int unbreaking, final SplittableRandom random) {
        if (unbreaking <= 0) return points;
        int landed = 0;
        for (int i = 0; i < points; i++) if (random.nextInt(unbreaking + 1) == 0) landed++;
        return landed;
    }

    /** mcMMO Armor Impact: {@code (int) min(6.5 * rank * (0.6 + 0.4 / (unbreaking + 1)), maxDurability)}. */
    static int impactDamage(final int rank, final int unbreaking, final int maxDurability) {
        return (int) Math.min(IMPACT_DAMAGE_PER_RANK * rank * (0.6 + 0.4 / (unbreaking + 1)), maxDurability);
    }
}
