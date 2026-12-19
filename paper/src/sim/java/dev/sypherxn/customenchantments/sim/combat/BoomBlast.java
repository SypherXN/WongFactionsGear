package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;

import java.util.function.ToIntFunction;

/**
 * Boom: a separate explosion after a landed melee or arrow hit. It rolls only once the normal hit
 * has resolved, removed health and left the defender alive, and it is a synthetic blast: it never
 * rolls Boom or any other on-hit enchant again. The 1v1 arena has no bystanders, knockback or
 * drops, so the blast is the direct target's vanilla-mitigated explosion damage (Creeper Armor's
 * folded-blast reduction and heal included).
 */
final class BoomBlast {

    /** Reports the blast to the owning resolver's hooks as a non-recursive retaliation pulse. */
    @FunctionalInterface
    interface Report {
        void retaliation(Hit hit, String effect, Result damage);
    }

    private BoomBlast() {}

    /**
     * @param healthLoss health the landed hit removed; a hit that removed none cannot follow up
     * @param creeperHeal the owning resolver's Creeper Armor heal, run when the blast is rolled
     * @return the blast's pre-mitigation damage, or 0 when it did not fire
     */
    static double afterHit(final Hit hit, final double healthLoss, final ToIntFunction<Hit> roll,
                           final Runnable creeperHeal, final Report report) {
        final FighterState attacker = hit.attacker();
        final FighterState defender = hit.defender();
        if (!(healthLoss > 0.0) || !attacker.alive() || !defender.alive()) return 0.0;

        final int level = attacker.setup().weapon().enchants().getOrDefault("Boom", 0);
        if (!MeleeLanes.procs(hit, "Boom", level, 1.0, roll)) return 0.0;

        final double blast = BowEffects.boomDamage(hit.tuning());
        creeperHeal.run();
        final double reduced = BowDefense.reduceFoldedBlast(hit.tuning(), defender.setup(), blast);
        if (!(reduced > 0.0) || !defender.alive()) return blast;

        final double beforeHp = defender.health();
        final double beforeAbsorption = defender.absorption();
        final Result result = VanillaDamage.mitigate(reduced, 0.0, 0.0, defender.setup().protection(), 0,
                false, defender.level(Status.RESISTANCE), beforeAbsorption);
        defender.applyMitigated(result.absorbed(), result.healthLoss());
        report.retaliation(hit, "Boom",
                new Result(beforeAbsorption - defender.absorption(), beforeHp - defender.health()));
        return blast;
    }
}
