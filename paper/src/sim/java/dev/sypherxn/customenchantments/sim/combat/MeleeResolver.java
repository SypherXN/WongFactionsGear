package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.paper.api.utils.HitState;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation;
import dev.sypherxn.customenchantments.sim.combat.CombatMath.Rage;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;

/** Straight-on sword/axe hits. Matchup owns the 10-tick melee cadence in same-weapon and mixed duels. */
public final class MeleeResolver implements HitResolver {

    public static final double RANGE_BLOCKS = 2.0;

    public enum Lane {
        SERVER, TENACITY, STRENGTH, BULWARK, PRE_HIGHEST, INCOMING, DEATHBRINGER, DOUBLE_STRIKE_BASE, RAGE,
        FAST_TURN, SWORD_MULTIPLIER, EXECUTE, THUNDERING_BLOW, FEIGN_DEATH, ARMOR, LAST_STAND, REKT,
        AXE_MULTIPLIER, AXE_MATCHUP, DEVOUR, GEAR_SET, FINALIZER, MONITOR
    }

    public static final List<Lane> ORDER = List.of(Lane.values());

    /** Extensions run alongside the built-in melee save checkpoints. */
    public interface Hooks {
        default boolean critical(final Hit hit) { return false; }
        default double bulwark(final Hit hit, final double base) { return base; }
        /** The PRE_HIGHEST and FEIGN_DEATH checkpoints run before later lanes consume RNG. */
        default boolean cancel(final Hit hit, final Lane checkpoint, final HitState state) { return false; }
        default int bleedStacks(final FighterState defender) { return defender.level(FighterState.Status.BLEED); }
        default double monitor(final Hit hit, final double base, final double doubleStrikeBase) { return base; }
        default void trace(final Hit hit, final Lane lane, final double base) {}
        default void inactive(final Hit hit, final String enchant) {}
        /** Synthetic damage observation only; this is not an on-hit lane. */
        default void periodic(final Hit hit, final FighterState.Status status, final VanillaMitigation.Result damage) {}
        /** A non-recursive synthetic damage pulse, attributed through hit.attacker(). */
        default void retaliation(final Hit hit, final String effect, final VanillaMitigation.Result damage) {}
    }

    private static final Hooks NO_HOOKS = new Hooks() {};

    private final Hooks hooks;
    private final ToIntFunction<Hit> roll;
    private final ToDoubleFunction<Hit> combinedRoll;
    private final MeleeSaves saves = new MeleeSaves();
    private final MeleeEffects effects;
    private final MeleeStateEffects stateEffects;
    // FighterState identities are trial-local. Weak keys avoid keeping completed trials alive.
    private final Map<FighterState, Rage> rage = Collections.synchronizedMap(new WeakHashMap<>());
    // Creeper Armor's heal cooldown for Boom blasts landed by melee hits.
    private final Map<FighterState, Long> creeperHeals = Collections.synchronizedMap(new WeakHashMap<>());

    public MeleeResolver() { this(NO_HOOKS); }

    public MeleeResolver(final Hooks hooks) { this(hooks, hit -> hit.random().nextInt(100)); }

    MeleeResolver(final Hooks hooks, final ToIntFunction<Hit> roll) {
        this(hooks, roll, hit -> hit.random().nextDouble());
    }

    MeleeResolver(final Hooks hooks, final ToIntFunction<Hit> roll, final ToDoubleFunction<Hit> combinedRoll) {
        this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.roll = Objects.requireNonNull(roll, "roll");
        this.combinedRoll = Objects.requireNonNull(combinedRoll, "combinedRoll");
        this.effects = new MeleeEffects(this.hooks, this.roll);
        this.stateEffects = new MeleeStateEffects(this.hooks, this.roll);
    }

    /** Feign's visibility state does not change targeting in the static arena. */
    public boolean hidden(final FighterState fighter) { return saves.hidden(fighter); }

    @Override
    public void tick(final Hit hit) {
        if (melee(hit)) effects.tick(hit);
    }

    @Override
    public void resolve(final Hit hit) {
        resolve(hit, false, 0.0);
    }

    /** {@code secondHit} resolves Double Strike's scripted hit from {@code seededBase} (the event's starting damage). */
    private void resolve(final Hit hit, final boolean secondHit, final double seededBase) {
        if (!melee(hit)) return;

        final var attempt = saves.begin(hit, roll, combinedRoll);
        attempt.refreshCurse();
        final int strength = hit.attacker().level(FighterState.Status.STRENGTH);
        final double server = secondHit ? CombatMath.safeBase(seededBase)
                : CombatMath.serverMelee(hit, strength, hooks.critical(hit));
        hooks.trace(hit, Lane.SERVER, server);
        final double afterTenacity = CombatMath.tenacityBase(hit, server);
        hooks.trace(hit, Lane.TENACITY, afterTenacity);
        final double trimmed = strength > 0
                ? StrengthDamage.strengthDamage(afterTenacity, strength, hit.tuning().strengthDamagePerLevel())
                : afterTenacity;
        hooks.trace(hit, Lane.STRENGTH, trimmed);
        final double afterBulwark = CombatMath.safeBase(hooks.bulwark(hit, attempt.bulwark(trimmed)));
        hooks.trace(hit, Lane.BULWARK, afterBulwark);

        final Fold fold = highest(hit, afterBulwark, attempt, secondHit);
        if (fold.cancelled) {
            effects.dropLifesteal(hit);
            attempt.resolveReflection();
            attempt.resolved(0.0);
            return;
        }

        final double base = CombatMath.safeBase(hooks.monitor(hit, fold.preArmor, fold.doubleStrikeBase));
        // Armor's Blood Lust observer is registered before Axe's Bleed observer.
        final int bloodLustStacks = hit.defender().effects().level(FighterState.Status.BLEED, hit.tick());
        // Axe's annotated MONITOR observer precedes the late Feign retry and Undying.
        effects.bleed(hit, () -> attempt.finalHpLoss(base));
        // Explosive (cross-delivered bow enchant) folds its small blast into this hit; Creeper Armor trims it.
        final double blast = explosiveBlast(hit);
        double foldedBase = base;
        if (blast > 0.0) {
            final double removed = blast - BowDefense.reduceFoldedBlast(hit.tuning(), hit.defender().setup(), blast);
            foldedBase = CombatMath.safeBase(base + blast - removed);
            if (removed > 0.0) creeperHeal(hit);
        }
        final var outcome = attempt.monitor(foldedBase);
        hooks.trace(hit, Lane.MONITOR, outcome.base());
        final double secondHitBase = secondHit ? 0.0
                : stateEffects.claimDoubleStrike(hit, fold.pendingStrike, outcome);
        if (outcome.cancelled()) effects.dropLifesteal(hit);
        if (!outcome.cancelled()) {
            final double defenderHealthBefore = hit.defender().health();
            hit.defender().applyMitigated(outcome.damage().absorbed(), outcome.damage().healthLoss());
            // Explosive's cooldown is spent by a landed hit that did damage before absorption (health loss
            // or absorbed HP), matching Paper's effectiveDamage gate.
            if (blast > 0.0 && (outcome.damage().healthLoss() > 0.0 || outcome.damage().absorbed() > 0.0)) {
                hit.attacker().claimExplosive(hit.tick() * 50L, BowEffects.explosiveSettings(hit.tuning()).cooldownMillis());
            }
            effects.lifesteal(hit, outcome.damage().healthLoss(), defenderHealthBefore);
            effects.fireAspect(hit, outcome.damage());
            effects.bloodLustHit(hit, outcome.damage(), bloodLustStacks);
            effects.armorVulnerability(hit, outcome.base(), outcome.damage());
            effects.armorWear(hit, outcome.base(), outcome.damage());
            effects.armorImpact(hit, outcome.damage());
            effects.supportHit(hit, outcome.damage());
            // Blacksmith's commit is registered after Undying, so it resolves last: after ordinary wear and Armor Impact.
            if (hit.policy().durability() && fold.repairLevel > 0 && outcome.damage().healthLoss() > 0.0) {
                final var tuning = hit.tuning().enchant("Blacksmith").tuning();
                final var settings = new dev.sypherxn.customenchantments.paper.api.utils.BlacksmithSettings(
                        tuning.numbers("Repair-Points").stream().map(Double::intValue).toList());
                effects.blacksmith(hit, settings.repairPoints(fold.repairLevel));
            }
        }
        stateEffects.thorns(hit, outcome);
        attempt.resolved(outcome.damage().healthLoss());
        // Boom (a bow enchant; on a melee weapon only when an admin command added it) explodes after the landed hit, before any
        // Double Strike follow-up, which is the next tick's own full hit.
        if (!outcome.cancelled()) boomAfterHit(hit, outcome.damage().healthLoss());
        if (secondHitBase > 0.0 && hit.attacker().alive() && hit.defender().alive()) {
            resolve(hit, true, secondHitBase);
        }
    }

    /** Explosive's blast HP for this melee hit: reliable, gated only by the shooter's shared cooldown. */
    private double explosiveBlast(final Hit hit) {
        final FighterState attacker = hit.attacker();
        final int level = attacker.setup().weapon().enchants().getOrDefault("Explosive", 0);
        if (!attacker.explosiveReady(hit.tick() * 50L) || !MeleeLanes.available(hit, "Explosive", level)) return 0.0;
        return BowEffects.explosiveDamage(hit.tuning(), level);
    }

    /** Boom's post-hit explosion for a landed melee hit; the blast never rolls on-hit enchants again. */
    double boomAfterHit(final Hit hit, final double healthLoss) {
        return BoomBlast.afterHit(hit, healthLoss, roll, () -> creeperHeal(hit), hooks::retaliation);
    }

    private void creeperHeal(final Hit hit) {
        final FighterState defender = hit.defender();
        final int level = BowDefense.creeperArmorHighestLevel(defender.setup());
        if (level < 3) return;
        final long now = hit.tick() * 50_000_000L;
        final Long last = creeperHeals.get(defender);
        final double heal = BowDefense.creeperArmorSettings(hit.tuning()).healAmount(level, last, now,
                defender.health(), defender.maxHealth());
        if (heal <= 0.0) return;
        defender.heal(heal);
        creeperHeals.put(defender, now);
    }

    record Fold(double preArmor, double doubleStrikeBase, boolean cancelled, double pendingStrike, int repairLevel) {}

    /** Takes the already-adjusted NORMAL base so tests and later stages can reuse the HIGHEST fold. */
    Fold highest(final Hit hit, final double raw) {
        return highest(hit, raw, saves.begin(hit, roll, combinedRoll), false);
    }

    private Fold highest(final Hit hit, final double raw, final MeleeSaves.Attempt attempt, final boolean secondHit) {
        if (!melee(hit)) return new Fold(0.0, 0.0, true, 0.0, 0);

        final double original = CombatMath.safeBase(raw);
        final var state = new HitState(original, hit.tuning().damageModifiers().bonusDamageCapHp());
        final var lanes = new MeleeLanes(hit, state, hooks, roll, stateEffects, secondHit);
        lanes.trace(Lane.PRE_HIGHEST);
        if (hooks.cancel(hit, Lane.PRE_HIGHEST, state) || attempt.negate(state.current())) return new Fold(0.0, 0.0, true, 0.0, 0);

        lanes.incoming();
        lanes.deathbringer();
        state.captureDoubleStrikeBase();
        lanes.trace(Lane.DOUBLE_STRIKE_BASE);
        final int level = lanes.rageLevel();
        if (level > 0) {
            final Rage gained = rage.compute(hit.attacker(),
                    (fighter, previous) -> CombatMath.gainRage(previous, hit.tick(), level, hit.tuning().rage()));
            state.multiply(gained.multiplier());
        }
        lanes.trace(Lane.RAGE);
        if (hit.tuning().rage().breakOnDamage()) rage.remove(hit.defender());

        final double pendingStrike = lanes.sword(effects);
        lanes.trace(Lane.FEIGN_DEATH);
        if (hooks.cancel(hit, Lane.FEIGN_DEATH, state) || attempt.feign(state.current(), true)
                || !lanes.armor(attempt, effects)) return new Fold(0.0, state.doubleStrikeBase(), true, 0.0, 0);
        attempt.lastStand(state.current());
        lanes.trace(Lane.LAST_STAND);
        final int repairLevel = lanes.axe();
        lanes.gearSet();
        final double base = CombatMath.safeBase(state.rounded(attempt.roundingBase(original)));
        hooks.trace(hit, Lane.FINALIZER, base);
        return new Fold(base, state.doubleStrikeBase(), false, pendingStrike, repairLevel);
    }

    private static boolean melee(final Hit hit) {
        return !hit.attacker().setup().bow() && hit.attacker().alive() && hit.defender().alive();
    }
}
