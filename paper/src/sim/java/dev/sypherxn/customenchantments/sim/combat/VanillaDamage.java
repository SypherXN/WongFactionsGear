package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation;

/** Attack-side vanilla/Sakura math and the ordinary-hit mitigation used by the simulator. */
public final class VanillaDamage {

    private static final double SAKURA_STRENGTH_PER_LEVEL = 0.65;
    private static final double CRIT_MULTIPLIER = 1.5;

    private VanillaDamage() {}

    public static double melee(final double weaponDamage, final int sharpness, final boolean critical,
                               final int strengthLevel, final double strengthDamagePerLevel) {
        if (!(weaponDamage > 0.0) || !Double.isFinite(weaponDamage)) return 0.0;

        double damage = weaponDamage;
        if (strengthLevel > 0) damage *= 1.0 + SAKURA_STRENGTH_PER_LEVEL * strengthLevel;
        if (critical) damage *= CRIT_MULTIPLIER;
        // Approximation: add Sharpness flat after Strength and crit, before the plugin trim.
        if (sharpness > 0) damage += 0.5 * sharpness + 0.5;
        if (!Double.isFinite(damage)) return 0.0;

        return strengthLevel <= 0 ? damage : StrengthDamage.strengthDamage(damage, strengthLevel, strengthDamagePerLevel);
    }

    /** Scales the unenchanted arrow damage; its launch/impact model supplies the underlying HP. */
    public static double arrow(final double baseDamage, final int power) {
        if (!(baseDamage > 0.0) || !Double.isFinite(baseDamage)) return 0.0;

        final double damage = power <= 0 ? baseDamage : baseDamage * (1.0 + 0.25 * (power + 1.0));
        return Double.isFinite(damage) ? damage : 0.0;
    }

    /** Protection levels are totals over all pieces; Projectile Protection only counts on arrows. */
    public static VanillaMitigation.Result mitigate(final double baseDamage, final double armor, final double toughness,
                                                     final int protection, final int projectileProtection,
                                                     final boolean arrow, final int resistanceLevel, final double absorption) {
        final double epf = Math.max(0, protection) + (arrow ? 2.0 * Math.max(0, projectileProtection) : 0.0);
        return VanillaMitigation.apply(baseDamage, armor, toughness, epf, resistanceLevel, absorption);
    }
}
