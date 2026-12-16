package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

/** Base-space and final-HP math shared by the melee lanes and their stage hooks. */
public final class CombatMath {

    private static final double SAKURA_STRENGTH_PER_LEVEL = 0.65;
    /**
     * Vanilla's Weakness: -4 attack damage per effect level. The server jar's own value is not in this repository
     * (it replaces Strength with a multiplier), so this is an assumption; see docs/combat-sim.md.
     */
    static final double WEAKNESS_DAMAGE_PER_LEVEL = 4.0;
    private static final int RAGE_RESET_TICKS = 40;

    private CombatMath() {}

    static double serverMelee(final Hit hit, final int strengthLevel, final boolean critical) {
        final var weapon = hit.attacker().setup().weapon();
        // Weakness lowers the attack-damage attribute additively, before Strength's multiplier, and cannot go below zero.
        final double weakened = Math.max(0.0, weapon.type().damage()
                - WEAKNESS_DAMAGE_PER_LEVEL * hit.attacker().level(FighterState.Status.WEAKNESS));
        final double boosted = weakened * (1.0 + SAKURA_STRENGTH_PER_LEVEL * Math.max(0, strengthLevel));
        // Reuse the vanilla crit/Sharpness order without applying the plugin trim in the server stage.
        return VanillaDamage.melee(boosted, weapon.vanillaLevel(), critical, 0, 0.0);
    }

    public static VanillaMitigation.Result mitigate(final Hit hit, final double base) {
        final var defender = hit.defender();
        final var target = defender.setup();
        final boolean arrow = hit.attacker().setup().bow();
        return VanillaDamage.mitigate(base, target.armorPoints(), target.toughness(),
                target.protection(), target.projectileProtection(), arrow,
                defender.level(FighterState.Status.RESISTANCE), defender.absorption());
    }

    /** Historical melee name; arrow mitigation also follows the attacker's bow category. */
    public static VanillaMitigation.Result mitigateMelee(final Hit hit, final double base) {
        return mitigate(hit, base);
    }

    /** Retargets final HP loss, rather than scaling the pre-armor base. */
    public static double baseForFinal(final Hit hit, final double base, final double targetHpLoss) {
        return DamageModifiers.baseForFinal(base, targetHpLoss, value -> mitigate(hit, value).healthLoss());
    }

    static double tenacityBase(final Hit hit, final double base) {
        final var chest = hit.defender().setup().armor().get(ArmorSlot.CHEST);
        if (chest == null) return base;
        final int level = chest.enchants().getOrDefault("Tenacity", 0);
        if (level < 1 || !hit.tuning().enchant("Tenacity").enabled()) return base;

        final var tuning = hit.tuning().enchant("Tenacity").tuning();
        final var settings = new ForkEnchantSettings.Tenacity(tuning.number("Threshold-Percent"),
                tuning.number("Reduction-Per-Level-PP"), tuning.number("Max-Reduction-PP"));
        final double cut = settings.reduction(level, hit.defender().health(), hit.defender().maxHealth());
        if (cut <= 0.0) return base;
        final double finalHp = mitigate(hit, base).healthLoss();
        return finalHp > 0.0 ? baseForFinal(hit, base, finalHp * (1.0 - cut)) : base;
    }

    record Rage(int lastHitTick, double multiplier) {}

    static Rage gainRage(final Rage previous, final int tick, final int level, final SimTuning.Rage tuning) {
        final double multiplier = previous == null || (long) tick - previous.lastHitTick >= RAGE_RESET_TICKS
                ? 1.0 : Math.min(previous.multiplier + level * tuning.increase(), tuning.maxLevel());
        return new Rage(tick, multiplier);
    }

    static double safeBase(final double damage) {
        return damage > 0.0 && Double.isFinite(damage) ? damage : 0.0;
    }
}
