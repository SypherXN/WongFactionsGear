package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Validated Blacksmith tuning. Chance-based (Enchantments.yml, Base 6, +3 per
 * level), and only against a player victim. A proc leaves the hit's damage alone.
 * It asks {@code repairPoints[level - 1]} extra durability points of wear on each
 * of the victim's worn armor pieces, then moves the wear that really landed onto
 * the attacker's damaged worn armor as repair. Pure data and math, no Bukkit types.
 *
 * <p>The constructor throws {@link IllegalArgumentException} on a bad value;
 * {@link #validated} turns that into one warning per bad key plus the default.</p>
 */
public record BlacksmithSettings(List<Integer> repairPoints) {

    public static final int MAX_LEVEL = 5;

    public static final BlacksmithSettings DEFAULTS = new BlacksmithSettings(List.of(1, 1, 1, 2, 2));

    public BlacksmithSettings {
        repairPoints = checkPoints(repairPoints);
    }

    /**
     * Durability points requested as extra wear on each enemy armor piece at
     * {@code level}, and the most the attacker repairs on any one of their own
     * pieces. A level past the list uses the last entry; a level below I is 0.
     */
    public int repairPoints(final int level) {
        if (level < 1) return 0;

        return this.repairPoints.get(Math.min(level, this.repairPoints.size()) - 1);
    }

    /**
     * The damage a piece has left after repairing {@code points}; never below zero.
     */
    public static int repairedDamage(final int damageTaken, final int points) {
        if (points <= 0) return Math.max(0, damageTaken);

        return Math.max(0, damageTaken - points);
    }

    /**
     * Wear one piece really took from a requested bonus wear, measured from the stack
     * before and after the wear call. A piece that broke consumed its whole remaining
     * durability (the point that broke it counts, nothing past it); a piece whose wear
     * was scaled away, skipped (Unbreaking, Hardened) or never changed counts 0. The
     * result never exceeds what was requested or what the piece had left.
     *
     * @param damageBefore damage the piece had before the call
     * @param maxDurability the piece's maximum durability, 0 when it cannot wear
     * @param broken       whether the call destroyed the piece
     * @param damageAfter  damage of the returned stack (ignored when it broke)
     * @param requested    wear points asked for
     */
    public static int appliedWear(final int damageBefore, final int maxDurability, final boolean broken,
                                  final int damageAfter, final int requested) {
        if (requested <= 0 || maxDurability <= 0) return 0;

        final int before = Math.max(0, Math.min(damageBefore, maxDurability));
        final int remaining = maxDurability - before;
        final int applied = broken ? remaining : Math.min(remaining, damageAfter - before);

        return Math.max(0, Math.min(applied, requested));
    }

    /**
     * Splits a stolen wear pool over the attacker's damaged pieces, one point at a time in slot
     * order, so the pool ends up as even as the pieces allow and the earliest slots take any odd
     * remainder. A piece takes at most {@code perPieceCap} and never more than its own damage;
     * pool left once every piece is full is dropped. Nothing is generated: the total handed out
     * never exceeds {@code pool}.
     *
     * @param pool          wear points really applied to the enemy gear
     * @param perPieceCap   most one attacker piece may repair (the requested points per enemy piece)
     * @param maxDurability per-slot maximum durability, 0 for an empty or non-damageable slot
     * @param damageTaken   per-slot damage already taken
     * @return repair points per slot, same length as {@code maxDurability}
     */
    public static int[] distributeRepair(final int pool, final int perPieceCap, final int[] maxDurability,
                                         final int[] damageTaken) {
        final int length = Math.min(maxDurability.length, damageTaken.length);
        final int[] repair = new int[maxDurability.length];
        final int[] room = new int[length];

        for (int i = 0; i < length; i++) {
            if (maxDurability[i] <= 0) continue;

            room[i] = Math.max(0, Math.min(perPieceCap, Math.min(damageTaken[i], maxDurability[i])));
        }

        int left = Math.max(0, pool);
        boolean progress = true;

        while (left > 0 && progress) {
            progress = false;

            for (int i = 0; i < length && left > 0; i++) {
                if (repair[i] >= room[i]) continue;

                repair[i]++;
                left--;
                progress = true;
            }
        }

        return repair;
    }

    public static BlacksmithSettings validated(final List<Integer> repairPoints, final Consumer<String> warn) {
        return new BlacksmithSettings(orDefault(() -> checkPoints(repairPoints), DEFAULTS.repairPoints(), warn));
    }

    private static List<Integer> checkPoints(final List<Integer> values) {
        if (values == null || values.isEmpty() || values.size() > 16) throw bad("Repair-Points", values);

        for (final Integer value : values) {
            if (value == null || value < 0 || value > 1000) throw bad("Repair-Points", values);
        }

        return List.copyOf(values);
    }

    private static IllegalArgumentException bad(final String key, final Object value) {
        return new IllegalArgumentException("Invalid CosmicEnchants.Blacksmith." + key + " value '" + value + "'");
    }

    private static <T> T orDefault(final Supplier<T> check, final T fallback, final Consumer<String> warn) {
        try {
            return check.get();
        } catch (final IllegalArgumentException exception) {
            if (warn != null) warn.accept(exception.getMessage() + "; using " + fallback + ".");

            return fallback;
        }
    }
}
