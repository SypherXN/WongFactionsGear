package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.HitState;
import dev.sypherxn.customenchantments.paper.api.utils.ProcMath;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.util.SplittableRandom;

/** Resolves one attack; may damage/heal either fighter or apply statuses. */
@FunctionalInterface
public interface HitResolver {

    void resolve(Hit hit);

    /** Process scheduled effects targeting the defender before either fighter swings this tick. */
    default void tick(final Hit hit) {}

    record Hit(long trialSeed, int tick, DuelPolicy policy, SimTuning tuning, SplittableRandom random,
               FighterState attacker, FighterState defender) {

        /** Match the live proc range and legacy rules, after the shared geometry gate. */
        public boolean procs(final String name, final int level, final double multiplier) {
            if (level <= 0 || !policy.enchantEligible(name)) return false;
            final var enchant = tuning.enchant(name);
            if (!enchant.enabled()) return false;
            if (!enchant.hasChanceSystem()) return true;
            final var rule = switch (name) {
                case "Deathbringer" -> ProcMath.Rule.DEATHBRINGER;
                case "Blood Lust" -> ProcMath.Rule.BLOODLUST;
                default -> ProcMath.Rule.LEGACY;
            };
            return ProcMath.succeeds(rule, enchant.chanceBase(), enchant.chanceIncrease(), level, multiplier,
                    random.nextInt(100));
        }
    }

    /** Unenchanted CE baseline; custom damage lanes can replace this resolver. */
    static void basic(final Hit hit) {
        final var attacker = hit.attacker();
        final var defender = hit.defender();
        final var weapon = attacker.setup().weapon();
        final boolean bow = attacker.setup().bow();
        final double base = bow ? VanillaDamage.arrow(weapon.type().damage(), weapon.vanillaLevel())
                : VanillaDamage.melee(weapon.type().damage(), weapon.vanillaLevel(), false,
                        attacker.level(FighterState.Status.STRENGTH), hit.tuning().strengthDamagePerLevel());

        final var damage = new HitState(base, hit.tuning().damageModifiers().bonusDamageCapHp());
        final double dealt = attacker.gearEffects().damageDealtPp() + (bow ? attacker.gearEffects().bowDamageDealtPp() : 0.0);
        damage.multiply(1.0 + dealt / 100.0);
        damage.multiply(1.0 - defender.gearEffects().damageTakenPp() / 100.0);

        final var target = defender.setup();
        // FighterState debits absorption exactly once, after the mitigation stages.
        final var result = VanillaDamage.mitigate(damage.rounded(base), target.armorPoints(), target.toughness(),
                target.protection(), target.projectileProtection(), bow, defender.level(FighterState.Status.RESISTANCE), 0.0);
        defender.damage(result.healthLoss());
    }
}
