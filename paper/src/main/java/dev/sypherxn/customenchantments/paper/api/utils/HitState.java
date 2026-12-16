package dev.sypherxn.customenchantments.paper.api.utils;

/** One hit's ordered base-damage fold, independent of event I/O. */
public final class HitState {

    private final double limit;
    private final double budgetBase;
    private double total;
    private double accepted;
    private double doubleStrikeBase = Double.NaN;

    public HitState(final double raw, final double limit) {
        this(raw, limit, raw, 0.0);
    }

    /** Continues a hit whose earlier stages may already have spent part of the budget. */
    public HitState(final double raw, final double limit, final double budgetBase, final double accepted) {
        this.limit = limit;
        this.budgetBase = budgetBase;
        this.total = raw;
        this.accepted = accepted;
    }

    public double current() {
        return total;
    }

    public void captureDoubleStrikeBase() {
        if (Double.isNaN(doubleStrikeBase)) doubleStrikeBase = total;
    }

    public double doubleStrikeBase() {
        return Double.isNaN(doubleStrikeBase) ? total : doubleStrikeBase;
    }

    public void multiply(final double multiplier) {
        if (Double.isFinite(multiplier)) total *= multiplier;
    }

    static boolean isPositiveFinite(final double damage) {
        return damage > 0.0 && Double.isFinite(damage);
    }

    public void addFlat(final double flat) {
        if (isPositiveFinite(flat)) total += flat;
    }

    public double addBonus(final double requestedBonus) {
        if (!isPositiveFinite(requestedBonus)) return 0.0;

        if (!(limit > 0.0)) {
            total += requestedBonus;
            return requestedBonus;
        }

        final double ceiling = budgetBase + limit;
        final double available = Math.min(limit - accepted, ceiling - total);
        final double bonus = Math.min(requestedBonus, available);

        if (!(bonus > 0.0)) return 0.0;

        total += bonus;
        accepted += bonus;
        return bonus;
    }

    public void clampNonNegative() {
        if (total < 0.0) total = 0.0;
    }

    public double rounded(final double original) {
        return roundDamage(original, total);
    }

    static double roundDamage(final double original, final double damage) {
        if (original == damage || !Double.isFinite(damage) || Math.ulp(damage) >= 0.01) return damage;

        return Math.round(damage * 100.0) / 100.0;
    }
}
