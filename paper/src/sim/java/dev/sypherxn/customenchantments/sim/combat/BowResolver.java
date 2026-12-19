package dev.sypherxn.customenchantments.sim.combat;

import dev.gearsets.logic.DamageMath;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.HitState;
import dev.sypherxn.customenchantments.paper.api.utils.UnfocusSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;

/** Bow draw/hold/release, deterministic flight, and arrow hit lanes. */
public final class BowResolver implements HitResolver {

    public enum Lane {
        BOOM, VENOM, TENACITY, BULWARK, HEAVY, SHARED_OUTGOING, OVERDRAW, PIERCING, POISON_SHOT, SNIPER, VIRUS,
        UNFOCUS, LONGBOW, GEAR_SET, FINALIZER, FEIGN_DEATH, ARROW_DEFLECT, BLAST_FOLD, CREEPER_ARMOR,
        LAST_STAND, MONITOR, UNFOCUS_APPLY, ARROW_DEFLECT_ARM, FLAME, ARROW_LIFESTEAL
    }

    public static final List<Lane> ORDER = List.of(Lane.values());
    private static final int TICKS_PER_SECOND = 20;
    private static final long NANOS_PER_TICK = 50_000_000L;
    private static final int FLAME_FIRE_TICKS = 5 * TICKS_PER_SECOND;

    public interface Hooks extends MeleeResolver.Hooks {
        default void bowTrace(final Hit hit, final Lane lane, final double value) {}
        default void arrowReleased(final Hit hit, final BowShot shot) {}
        default void arrowImpacted(final Hit hit, final BowShot shot) {}
    }

    private static final Hooks NO_HOOKS = new Hooks() {};

    private record Flight(BowShot shot, FighterState shooter, FighterState victim, int impactTick) {}

    private static final class State {
        long drawStartTick = Long.MIN_VALUE;
        final List<Flight> flights = new ArrayList<>();
        long unfocusUntilMillis = Long.MIN_VALUE;
        double unfocusReductionPp;
        long arrowDeflectUntilMillis = Long.MIN_VALUE;
        Long lastCreeperHealNanos;
        final ArrayDeque<Integer> hellfireClaims = new ArrayDeque<>();
    }

    private final Hooks hooks;
    private final ToIntFunction<Hit> roll;
    private final ToDoubleFunction<Hit> doubleRoll;
    private final MeleeSaves saves = new MeleeSaves();
    private final MeleeEffects effects;
    private final Map<FighterState, State> states = Collections.synchronizedMap(new WeakHashMap<>());

    public BowResolver() {
        this(NO_HOOKS, hit -> hit.random().nextInt(100), hit -> hit.random().nextDouble());
    }

    public BowResolver(final Hooks hooks) {
        this(hooks, hit -> hit.random().nextInt(100), hit -> hit.random().nextDouble());
    }

    BowResolver(final Hooks hooks, final ToIntFunction<Hit> roll, final ToDoubleFunction<Hit> doubleRoll) {
        this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.roll = Objects.requireNonNull(roll, "roll");
        this.doubleRoll = Objects.requireNonNull(doubleRoll, "doubleRoll");
        this.effects = new MeleeEffects(hooks, roll);
    }

    private State state(final FighterState fighter) {
        return states.computeIfAbsent(fighter, ignored -> new State());
    }

    private boolean procs(final Hit hit, final String name, final int level, final double multiplier) {
        return MeleeLanes.procs(hit, name, level, multiplier, roll);
    }

    private void trace(final Hit hit, final Lane lane, final double value) {
        hooks.bowTrace(hit, lane, value);
    }

    /** Resolve ticks are draw starts; release and impacts are owned by tick(). */
    @Override
    public void resolve(final Hit hit) {
        if (!bowAttacker(hit) || !hit.attacker().alive() || !hit.defender().alive()) return;
        final State state = state(hit.attacker());
        if (state.drawStartTick == Long.MIN_VALUE) state.drawStartTick = hit.tick();
    }

    @Override
    public void tick(final Hit hit) {
        if (!bowAttacker(hit)) return;
        effects.tick(hit);
        if (!hit.attacker().alive() || !hit.defender().alive()) return;
        releaseIfDue(hit, hit.attacker(), hit.defender());
        processFlights(hit, hit.attacker(), hit.defender());
    }

    private static boolean bowAttacker(final Hit hit) {
        return hit.attacker().setup().bow();
    }

    private void releaseIfDue(final Hit hit, final FighterState shooter, final FighterState victim) {
        final State state = state(shooter);
        if (state.drawStartTick == Long.MIN_VALUE) return;
        final int cycle = hit.policy().bow().attackIntervalTicks();
        if (hit.tick() < state.drawStartTick + cycle) return;
        state.drawStartTick = Long.MIN_VALUE;
        fireShot(hit, shooter, victim);
    }

    private void fireShot(final Hit hit, final FighterState shooter, final FighterState victim) {
        final BowPolicy policy = hit.policy().bow();
        final Weapon weapon = shooter.setup().weapon();
        final double drawForce = BowBallistics.drawForce(policy);
        final double heldSeconds = BowBallistics.heldSeconds(policy);
        final boolean quickdraw = BowBallistics.quickdrawActive(hit.tuning(), weapon, drawForce);
        final double velocityForce = BowBallistics.velocityForce(drawForce, quickdraw);
        final var overdraw = BowBallistics.overdrawMultipliers(hit.tuning(), weapon, drawForce, heldSeconds);
        final double distance = policy.rangeBlocks();
        final boolean reaches = BowBallistics.canReach(distance, velocityForce, overdraw.speed());
        final boolean mainPolicyHit = policy.mainArrowHit() != MainArrowHit.MISS && reaches;
        final double aimRoll = policy.aim() == AimMode.UNIFORM ? doubleRoll.applyAsDouble(hit) : 0.0;
        final double aimFraction = BowBallistics.aimHeightFraction(policy.aim(), aimRoll);
        final boolean headshot = BowBallistics.headshot(policy.aim(), aimFraction,
                BowBallistics.sniperHeadFraction(hit.tuning()));
        final int flightTicks = BowBallistics.flightTicks(distance, velocityForce, overdraw.speed());
        final boolean fullDraw = drawForce >= 0.999;
        final int releaseTick = hit.tick();
        final int impactTick = releaseTick + flightTicks;

        final State state = state(shooter);
        final BowShot main = new BowShot(drawForce, velocityForce, heldSeconds, fullDraw, quickdraw,
                releaseTick, distance, flightTicks, aimFraction, headshot, mainPolicyHit, false);
        state.flights.add(new Flight(main, shooter, victim, impactTick));
        hooks.arrowReleased(hit, main);

        final int multiLevel = weapon.enchants().getOrDefault("Multi Arrow", 0);
        if (multiLevel > 0 && procs(hit, "Multi Arrow", multiLevel, 1.0)) {
            final int extraCount = multiLevel * BowBallistics.extraArrowsPerLevel(hit.tuning());
            final double probability = BowBallistics.extraArrowHitProbability(BowBallistics.spread(hit.tuning()),
                    distance, velocityForce, overdraw.speed());
            for (int i = 0; i < extraCount; i++) {
                final boolean extraHit = mainPolicyHit && doubleRoll.applyAsDouble(hit) < probability;
                final BowShot extra = new BowShot(drawForce, velocityForce, heldSeconds, fullDraw, quickdraw,
                        releaseTick, distance, flightTicks, aimFraction, headshot, extraHit, true);
                state.flights.add(new Flight(extra, shooter, victim, impactTick));
                hooks.arrowReleased(hit, extra);
            }
        }
    }

    private void processFlights(final Hit hit, final FighterState shooter, final FighterState victim) {
        final State state = state(shooter);
        final Iterator<Flight> iterator = state.flights.iterator();
        while (iterator.hasNext()) {
            final Flight flight = iterator.next();
            if (flight.impactTick() > hit.tick()) continue;
            iterator.remove();
            if (!shooter.alive() || !victim.alive()) continue;
            final Hit arrowHit = new Hit(hit.trialSeed(), hit.tick(), hit.policy(), hit.tuning(), hit.random(),
                    shooter, victim);
            hooks.arrowImpacted(arrowHit, flight.shot());
            if (!flight.shot().hit()) continue;
            resolveArrowHit(arrowHit, flight.shot());
            if (!shooter.alive() || !victim.alive()) return;
        }
    }

    /** Applies one landed arrow hit; package-visible so tests can feed an explicit shot vector. */
    void resolveArrowHit(final Hit hit, final BowShot shot) {
        final FighterState attacker = hit.attacker();
        final FighterState defender = hit.defender();
        if (!attacker.alive() || !defender.alive() || !shot.hit()) return;

        final SimTuning tuning = hit.tuning();
        final Weapon weapon = attacker.setup().weapon();
        final State attackerState = state(attacker);
        final State defenderState = state(defender);
        final long nowMillis = hit.tick() * 50L;
        final var attempt = saves.begin(hit, roll, doubleRoll);
        attempt.refreshCurse();

        final double arrowBase = BowBallistics.arrowBaseDamage(shot.velocityForce(), weapon.vanillaLevel());
        final int venomLevel = weapon.enchants().getOrDefault("Venom", 0);
        final boolean venomProc = procs(hit, "Venom", venomLevel, 1.0);
        final double venomBurst = venomProc ? BowEffects.venomBurst(venomLevel) : 0.0;
        final double cap = tuning.damageModifiers().bonusDamageCapHp();
        final double acceptedBurst = cap > 0.0 ? Math.min(venomBurst, cap) : venomBurst;
        final double raw = arrowBase + acceptedBurst;
        trace(hit, Lane.VENOM, raw);

        final double afterTenacity = CombatMath.tenacityBase(hit, raw);
        trace(hit, Lane.TENACITY, afterTenacity);
        final double afterBulwark = CombatMath.safeBase(attempt.bulwark(afterTenacity));
        trace(hit, Lane.BULWARK, afterBulwark);

        final double original = afterBulwark;
        final HitState state = new HitState(afterBulwark, cap, arrowBase, cap > 0.0 ? acceptedBurst : 0.0);

        // HIGHEST: incoming Heavy reduction (Valor requires a sword and is therefore absent on a bow holder).
        final double incomingPp = BowDefense.incomingReductionPp(tuning, defender.setup());
        if (incomingPp > 0.0) state.multiply(1.0 - Math.min(incomingPp, 100.0) / 100.0);
        trace(hit, Lane.HEAVY, state.current());

        // Shared outgoing lane: Marksman (capped pp) times one fixed Deathbringer multiplier.
        final double marksmanPp = BowDefense.marksmanBonusPp(tuning, attacker.setup());
        int deathbringerProcs = 0;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var piece = attacker.setup().armor().get(slot);
            if (piece != null && procs(hit, "Deathbringer", piece.enchants().getOrDefault("Deathbringer", 0), 1.0)) {
                deathbringerProcs++;
            }
        }
        final double sharedMultiplier = DamageModifiers.multiply(
                DamageModifiers.outgoingMultiplier(marksmanPp),
                DamageModifiers.deathbringerMultiplier(deathbringerProcs));
        if (sharedMultiplier > 1.0) {
            final double current = state.current();
            state.addBonus(current * sharedMultiplier - current);
        }
        trace(hit, Lane.SHARED_OUTGOING, state.current());

        final var overdraw = BowBallistics.overdrawMultipliers(tuning, weapon, shot.drawForce(), shot.heldSeconds());
        if (overdraw.damage() > 1.0) state.multiply(overdraw.damage());
        trace(hit, Lane.OVERDRAW, state.current());

        if (procs(hit, "Piercing", weapon.enchants().getOrDefault("Piercing", 0), 1.0)) state.multiply(2.0);
        trace(hit, Lane.PIERCING, state.current());

        final int poisonShotLevel = weapon.enchants().getOrDefault("Poison Shot", 0);
        if (procs(hit, "Poison Shot", poisonShotLevel, 1.0)) {
            effects.applyPoison(defender, attacker, poisonShotLevel, 5 * TICKS_PER_SECOND, hit.tick());
        }
        trace(hit, Lane.POISON_SHOT, state.current());

        final int sniperLevel = weapon.enchants().getOrDefault("Sniper", 0);
        final double sniperMultiplier = BowEffects.sniperMultiplier(tuning, sniperLevel, shot);
        if (sniperMultiplier > 1.0) {
            final double current = state.current();
            state.addBonus(current * (sniperMultiplier - 1.0));
        }
        trace(hit, Lane.SNIPER, state.current());

        final int virusLevel = weapon.enchants().getOrDefault("Virus", 0);
        boolean virusDeferred = venomProc;
        if (!virusDeferred && procs(hit, "Virus", virusLevel, 1.0)) {
            BowEffects.applyVirus(tuning, effects, defender, virusLevel, hit.tick());
        }
        trace(hit, Lane.VIRUS, state.current());

        if (nowMillis < attackerState.unfocusUntilMillis) {
            state.multiply(1.0 - attackerState.unfocusReductionPp / 100.0);
        }
        trace(hit, Lane.UNFOCUS, state.current());

        final int longbowLevel = weapon.enchants().getOrDefault("Longbow", 0);
        final double longbowMultiplier = BowEffects.longbowMultiplier(tuning, longbowLevel, defender.setup().bow());
        if (longbowMultiplier > 1.0) {
            final double current = state.current();
            state.addBonus(current * (longbowMultiplier - 1.0));
        }
        trace(hit, Lane.LONGBOW, state.current());

        state.multiply(DamageMath.dealtMultiplier(attacker.gearEffects().damageDealtPp()
                + attacker.gearEffects().bowDamageDealtPp()));
        state.multiply(DamageMath.takenMultiplier(defender.gearEffects().damageTakenPp()));
        state.clampNonNegative();
        trace(hit, Lane.GEAR_SET, state.current());

        final double base = CombatMath.safeBase(state.rounded(original));
        trace(hit, Lane.FINALIZER, base);

        // Feign's listener is registered before DefensiveArmor's, so it decides first at HIGHEST.
        if (attempt.feign(base, true)) {
            trace(hit, Lane.FEIGN_DEATH, base);
            attempt.resolved(0.0);
            return;
        }
        trace(hit, Lane.FEIGN_DEATH, base);

        final int deflectLevel = BowDefense.arrowDeflectLevel(defender.setup());
        if (deflectLevel > 0 && BowDefense.arrowDeflectBlocks(defenderState.arrowDeflectUntilMillis, nowMillis, deflectLevel)
                && attempt.finalHpLoss(base) > 0.0) {
            trace(hit, Lane.ARROW_DEFLECT, base);
            attempt.resolved(0.0);
            return;
        }
        trace(hit, Lane.ARROW_DEFLECT, base);

        final Blasts blasts = rollBlasts(hit, weapon);
        double foldedBase = base;
        if (blasts.damage > 0.0) {
            foldedBase += blasts.damage;
            trace(hit, Lane.BLAST_FOLD, foldedBase);
            final double reduced = BowDefense.reduceFoldedBlast(tuning, defender.setup(), blasts.damage);
            final double removed = blasts.damage - reduced;
            if (removed > 0.0) {
                foldedBase = CombatMath.safeBase(foldedBase - removed);
                creeperHeal(hit, defenderState);
            }
            if (blasts.fireTicks > 0 && defender.alive()) {
                effects.applyFire(defender, attacker, blasts.fireTicks, hit.tick(), false);
            }
        }
        trace(hit, Lane.CREEPER_ARMOR, foldedBase);

        attempt.lastStand(foldedBase);
        trace(hit, Lane.LAST_STAND, foldedBase);

        final var outcome = attempt.monitor(foldedBase);
        trace(hit, Lane.MONITOR, outcome.base());
        if (!outcome.cancelled()) {
            final double healthBefore = defender.health();
            defender.applyMitigated(outcome.damage().absorbed(), outcome.damage().healthLoss());
            final double healthLoss = outcome.damage().healthLoss();
            // Explosive spends its cooldown on a landed hit that did damage before absorption (Paper's
            // effectiveDamage gate): health loss or absorbed HP. A cancelled or zero-damage hit spends nothing.
            if (blasts.explosiveLevel > 0 && (healthLoss > 0.0 || outcome.damage().absorbed() > 0.0)) {
                attacker.claimExplosive(nowMillis, BowEffects.explosiveSettings(tuning).cooldownMillis());
            }
            effects.armorVulnerability(hit, outcome.base(), outcome.damage());
            effects.armorWear(hit, outcome.base(), outcome.damage());
            effects.supportHit(hit, outcome.damage());

            final int hellfireLevel = weapon.enchants().getOrDefault("Hellfire", 0);
            if (healthLoss > 0.0 && hellfireLevel > 0 && procs(hit, "Hellfire", hellfireLevel, 1.0)) {
                applyHellfireDirect(hit, tuning, attacker, defender, attackerState, hellfireLevel);
            }

            if (venomProc && defender.alive()) {
                effects.applyPoison(defender, attacker, venomLevel, 2 * TICKS_PER_SECOND, hit.tick());
                if (virusDeferred && procs(hit, "Virus", virusLevel, 1.0)) {
                    BowEffects.applyVirus(tuning, effects, defender, virusLevel, hit.tick());
                }
            }

            final int unfocusLevel = weapon.enchants().getOrDefault("Unfocus", 0);
            if (unfocusLevel > 0 && procs(hit, "Unfocus", unfocusLevel, 1.0)) {
                applyUnfocus(defenderState, tuning, unfocusLevel, nowMillis);
                trace(hit, Lane.UNFOCUS_APPLY, nowMillis);
            }

            if (deflectLevel > 0 && healthLoss > 0.0) {
                defenderState.arrowDeflectUntilMillis = Math.max(defenderState.arrowDeflectUntilMillis,
                        nowMillis + BowDefense.arrowDeflectWindowMillis(tuning, deflectLevel));
                trace(hit, Lane.ARROW_DEFLECT_ARM, defenderState.arrowDeflectUntilMillis);
            }

            if (weapon.flame() > 0 && defender.alive()) {
                effects.applyFire(defender, attacker, FLAME_FIRE_TICKS, hit.tick(), false);
                trace(hit, Lane.FLAME, FLAME_FIRE_TICKS);
            }

            final int lifestealLevel = weapon.enchants().getOrDefault("Arrow Lifesteal", 0);
            if (healthLoss > 0.0 && lifestealLevel > 0 && procs(hit, "Arrow Lifesteal", lifestealLevel, 1.0)) {
                final double health = attacker.health();
                final double healthDamage = Math.min(healthLoss, healthBefore);
                final double healed = BowEffects.arrowLifestealSettings(tuning)
                        .healedHealth(health, attacker.maxHealth(), healthDamage);
                attacker.heal(healed - health);
                trace(hit, Lane.ARROW_LIFESTEAL, healthLoss);
            }

        }
        attempt.resolved(outcome.damage().healthLoss());

        // Boom is a separate explosion after the landed arrow hit, never part of its damage.
        if (!outcome.cancelled()) boomAfterHit(hit, outcome.damage().healthLoss());
    }

    /** Boom's post-hit explosion for a landed hit; package-visible for the melee-parity tests. */
    double boomAfterHit(final Hit hit, final double healthLoss) {
        final State defenderState = state(hit.defender());
        final double blast = BoomBlast.afterHit(hit, healthLoss, roll, () -> creeperHeal(hit, defenderState),
                hooks::retaliation);
        if (blast > 0.0) trace(hit, Lane.BOOM, blast);
        return blast;
    }

    private static final class Blasts {
        double damage;
        int fireTicks;
        int explosiveLevel;
    }

    private Blasts rollBlasts(final Hit hit, final Weapon weapon) {
        final Blasts result = new Blasts();
        final int infernalLevel = weapon.enchants().getOrDefault("Infernal", 0);
        if (procs(hit, "Infernal", infernalLevel, 1.0)) {
            result.damage += BowEffects.infernalDamage(hit.tuning());
            result.fireTicks = Math.max(result.fireTicks, BowEffects.infernalFireTicks(hit.tuning(), infernalLevel));
        }
        final int explosiveLevel = weapon.enchants().getOrDefault("Explosive", 0);
        // Reliable, not chance-based: it fires whenever the shooter's shared cooldown is ready.
        if (hit.attacker().explosiveReady(hit.tick() * 50L) && MeleeLanes.available(hit, "Explosive", explosiveLevel)) {
            result.damage += BowEffects.explosiveDamage(hit.tuning(), explosiveLevel);
            result.explosiveLevel = explosiveLevel;
        }
        return result;
    }

    /** Direct landed target only: ignite and Cauterize, claiming the per-shooter cap once. */
    private void applyHellfireDirect(final Hit hit, final SimTuning tuning, final FighterState attacker,
                                     final FighterState defender, final State attackerState, final int level) {
        final int fireTicks = BowEffects.hellfireFireTicks(tuning);
        final double reduction = BowEffects.hellfireHealReduction(tuning, level);
        final int cauterizeTicks = BowEffects.hellfireCauterizeTicks(tuning);
        final boolean ignites = fireTicks > 0;
        final boolean cauterizes = reduction > 0.0 && cauterizeTicks > 0;
        if (!ignites && !cauterizes) return;
        if (!claimHellfire(attackerState, hit.tick())) return;

        if (ignites) effects.applyFire(defender, attacker, fireTicks, hit.tick(), false);
        if (cauterizes) defender.cauterize(reduction, cauterizeTicks);
    }

    boolean claimHellfire(final FighterState shooter, final int tick) {
        return claimHellfire(state(shooter), tick);
    }

    boolean claimHellfire(final State state, final int tick) {
        while (!state.hellfireClaims.isEmpty() && tick - state.hellfireClaims.peekFirst() >= TICKS_PER_SECOND) {
            state.hellfireClaims.removeFirst();
        }
        if (state.hellfireClaims.size() >= 5) return false;
        state.hellfireClaims.addLast(tick);
        return true;
    }

    private void applyUnfocus(final State state, final SimTuning tuning, final int level, final long nowMillis) {
        final UnfocusSettings settings = BowEffects.unfocusSettings(tuning);
        final UnfocusSettings.Effect previous = nowMillis < state.unfocusUntilMillis
                ? new UnfocusSettings.Effect(state.unfocusReductionPp, state.unfocusUntilMillis) : null;
        final UnfocusSettings.Effect next = settings.refresh(previous, level, nowMillis);
        state.unfocusReductionPp = next.reductionPp();
        state.unfocusUntilMillis = next.expiryMillis();
    }

    private static void creeperHeal(final Hit hit, final State state) {
        final FighterState defender = hit.defender();
        final int level = BowDefense.creeperArmorHighestLevel(defender.setup());
        if (level < 3) return;
        final long now = hit.tick() * NANOS_PER_TICK;
        final double heal = BowDefense.creeperArmorSettings(hit.tuning()).healAmount(level,
                state.lastCreeperHealNanos, now, defender.health(), defender.maxHealth());
        if (heal <= 0.0) return;
        defender.heal(heal);
        state.lastCreeperHealNanos = now;
    }

    /** Package-visible test/diagnostic accessors. */
    boolean unfocusActive(final FighterState fighter, final int tick) {
        return tick * 50L < state(fighter).unfocusUntilMillis;
    }

    double unfocusReductionPp(final FighterState fighter) {
        return state(fighter).unfocusReductionPp;
    }

    /** Test seam: start a wearer's Arrow Deflect window without landing a damaging arrow. */
    void armArrowDeflect(final FighterState fighter, final long untilMillis) {
        state(fighter).arrowDeflectUntilMillis = untilMillis;
    }

    long arrowDeflectUntilMillis(final FighterState fighter) {
        return state(fighter).arrowDeflectUntilMillis;
    }
}
