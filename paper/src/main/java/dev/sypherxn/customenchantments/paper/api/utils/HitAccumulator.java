package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.event.entity.EntityDamageEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * One ordered damage calculation per hit.
 *
 * <p>Every base-space CustomEnchantments bonus in the HIGHEST cluster appends a
 * lane here instead of writing the event. The lanes fold in the order they run,
 * {@code ((raw * m1 + a1) * m2 + a2) ...}, so a flat bonus is still scaled by the
 * multipliers that come after it. A finalizer writes the running total to the
 * event exactly once and rounds it once.
 *
 * <p>Paper's {@link EntityDamageEvent#setDamage(double)} does not simply swap the
 * base: it walks the event's modifier functions and rewrites the armor,
 * resistance, blocking and absorption deltas for the new base. A read that needs
 * the final value partway through therefore cannot reuse the old deltas;
 * {@link #finalDamage} probes with the current total and restores the event, and
 * {@link #flush} commits a value before a handler applies an effect that changes
 * those functions.
 *
 * <p>Stages that run before the HIGHEST cluster (Strength at NORMAL, Venom at
 * LOWEST, Aegis at HIGH) and the final-damage-space handlers (Tenacity,
 * Bulwark, Creeper Armor, Undying, ...) keep writing the event themselves: they
 * must be visible to {@code getFinalDamage()} before the accumulator starts.
 * Their result is the {@code raw} this accumulator starts from.
 *
 * <p>Keys are weak and the map is per-thread, so a cancelled hit that never
 * reaches the finalizer cannot leak, and no cross-region lock is needed.
 */
public final class HitAccumulator {

    private static final ThreadLocal<Map<EntityDamageEvent, Hit>> HITS =
            ThreadLocal.withInitial(WeakHashMap::new);

    private static final class Hit {
        private final double limit;
        private final double budgetBase;
        private double total;
        private double accepted;
        private double doubleStrikeBase = Double.NaN;

        private Hit(final double raw, final double limit, final double budgetBase, final double accepted) {
            this.limit = limit;
            this.budgetBase = budgetBase;
            this.total = raw;
            this.accepted = accepted;
        }
    }

    private HitAccumulator() {}

    private static Hit peek(final EntityDamageEvent event) {
        return HITS.get().get(event);
    }

    private static Hit hit(final EntityDamageEvent event) {
        return HITS.get().computeIfAbsent(event, ignored -> {
            // A LOWEST burst (Venom) may already have spent part of the shared
            // budget; adopt its baseline and spend so the cap is still one cap.
            final DamageModifiers.OutgoingBonus spent = DamageModifiers.outgoingBudget(event);

            if (spent == null) {
                final double raw = event.getDamage();

                return new Hit(raw, TuningConfig.damageModifiers().bonusDamageCapHp(), raw, 0.0);
            }

            return new Hit(event.getDamage(), spent.limit(), spent.baseDamage(), spent.accepted());
        });
    }

    /** The running base damage after every lane appended so far. Never creates an entry. */
    public static double current(final EntityDamageEvent event) {
        final Hit hit = peek(event);

        return hit == null ? event.getDamage() : hit.total;
    }

    /** Capture the first pre-Rage value for Double Strike. */
    public static void captureDoubleStrikeBase(final EntityDamageEvent event) {
        final Hit hit = hit(event);
        if (Double.isNaN(hit.doubleStrikeBase)) hit.doubleStrikeBase = hit.total;
    }

    /** Use the captured value, or the current lane when Rage did not multiply. */
    public static double doubleStrikeBase(final EntityDamageEvent event) {
        final Hit hit = peek(event);
        return hit == null ? event.getDamage()
                : Double.isNaN(hit.doubleStrikeBase) ? hit.total : hit.doubleStrikeBase;
    }

    /**
     * The final damage the running value would produce, keeping armor,
     * resistance, blocking and absorption exact.
     *
     * <p>Paper recomputes those deltas inside {@link EntityDamageEvent#setDamage},
     * so reusing the deltas captured for the original base would be wrong. Instead
     * this probes with the running total and restores the event in a
     * {@code finally}; the probe is reversible and leaves the modifier map as it
     * found it. When no lane has run yet there is nothing to probe and the event's
     * own value is returned without creating an entry.
     */
    public static double finalDamage(final EntityDamageEvent event) {
        final Hit hit = peek(event);

        if (hit == null || !Double.isFinite(hit.total)) return event.getFinalDamage();

        final double saved = event.getDamage();
        final double target = Math.max(0.0, hit.total);

        event.setDamage(target);

        try {
            return event.getFinalDamage();
        } finally {
            if (Double.compare(event.getDamage(), saved) != 0) event.setDamage(saved);
        }
    }

    /**
     * Commits the running total immediately, before a handler applies an effect
     * that changes the event's modifier functions. No round. The accumulator keeps
     * its budget state, so later lanes continue from the committed value and the
     * finalizer still rounds and writes once more only if a lane follows.
     */
    public static void flush(final EntityDamageEvent event) {
        final Hit hit = peek(event);

        if (hit == null || event.isCancelled()) return;
        if (Double.compare(hit.total, event.getDamage()) == 0) return;

        event.setDamage(hit.total);
    }

    /** Multiplies the running value, e.g. a percentage bonus or a fractional cut. */
    public static void multiply(final EntityDamageEvent event, final double multiplier) {
        if (!Double.isFinite(multiplier)) return;

        hit(event).total *= multiplier;
    }

    /** Adds flat HP that is not part of the budgeted bonus (it composes like the raw hit). */
    public static void addFlat(final EntityDamageEvent event, final double flat) {
        if (!(flat > 0.0) || !Double.isFinite(flat)) return;

        hit(event).total += flat;
    }

    /**
     * Adds a bonus that draws on the one shared outgoing-bonus budget, exactly as
     * {@link DamageModifiers#applyOutgoingBonus} did: a cap of zero means
     * uncapped, otherwise the running hit may not rise past the budget baseline
     * plus the cap. Returns the amount accepted.
     */
    public static double addBonus(final EntityDamageEvent event, final double requestedBonus) {
        if (!(requestedBonus > 0.0) || !Double.isFinite(requestedBonus)) return 0.0;

        final Hit hit = hit(event);

        if (!(hit.limit > 0.0)) {
            hit.total += requestedBonus;

            return requestedBonus;
        }

        final double ceiling = hit.budgetBase + hit.limit;
        final double available = Math.min(hit.limit - hit.accepted, ceiling - hit.total);
        final double bonus = Math.min(requestedBonus, available);

        if (!(bonus > 0.0)) return 0.0;

        hit.total += bonus;
        hit.accepted += bonus;

        return bonus;
    }

    /**
     * Preserves {@code DamageMath.adjust}'s final non-negative clamp: a hit that
     * another listener drove below zero lands at zero, as it did when GearSets
     * owned the last write.
     */
    public static void clampNonNegative(final EntityDamageEvent event) {
        final Hit hit = peek(event);

        if (hit == null) {
            if (event.getDamage() < 0.0) event.setDamage(0.0);

            return;
        }

        if (hit.total < 0.0) hit.total = 0.0;
    }

    /**
     * Writes the running total once, rounded once, and clears the entry. An
     * untouched or cancelled hit is left exactly as the event already has it.
     * After a {@link #flush}, the event already holds the committed value, so the
     * ulp guard skips a rewrite when no later lane changed the total.
     */
    public static void finish(final EntityDamageEvent event) {
        final Hit hit = HITS.get().remove(event);

        if (hit == null || event.isCancelled()) return;

        final double original = event.getDamage();
        final double rounded = DamageModifiers.roundDamage(original, hit.total);

        if (Double.compare(rounded, original) != 0) event.setDamage(rounded);
    }
}
