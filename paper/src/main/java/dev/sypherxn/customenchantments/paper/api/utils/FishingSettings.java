package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Validated tuning for the four Fishing Rod enchants. Pure data and math, no
 * Bukkit types.
 *
 * <ul>
 *   <li><b>Auto Reel</b>: the rod is reeled in {@code reelDelayTicks} after a bite.</li>
 *   <li><b>Bait</b>: the hook's minimum and maximum wait are cut by
 *       {@code baitWaitReductionPp[level - 1]} percent.</li>
 *   <li><b>Hook</b>: a proc adds {@code hookExtraCopies} extra copies of the catch (1 = doubled).</li>
 *   <li><b>Trophy</b>: a proc swaps the catch for one item drawn from a weighted table.</li>
 * </ul>
 */
public record FishingSettings(int reelDelayTicks, List<Double> baitWaitReductionPp, int hookExtraCopies,
                              List<String> trophyItems, List<Double> trophyWeights) {

    public static final int BAIT_MAX_LEVEL = 5;

    public static final int MAX_TROPHY_ENTRIES = 64;

    public static final FishingSettings DEFAULTS = new FishingSettings(
            4,
            List.of(10.0, 20.0, 30.0, 40.0, 50.0),
            1,
            List.of("NAUTILUS_SHELL", "NAME_TAG", "SADDLE", "PRISMARINE_CRYSTALS", "DIAMOND", "HEART_OF_THE_SEA"),
            List.of(25.0, 25.0, 15.0, 15.0, 15.0, 5.0));

    public FishingSettings {
        if (reelDelayTicks < 1 || reelDelayTicks > 40) {
            throw new IllegalArgumentException("Invalid Auto Reel delay '" + reelDelayTicks + "'");
        }

        if (hookExtraCopies < 0 || hookExtraCopies > 3) {
            throw new IllegalArgumentException("Invalid Hook extra copies '" + hookExtraCopies + "'");
        }

        baitWaitReductionPp = TuningConfig.BowValues.checkedTable(baitWaitReductionPp, BAIT_MAX_LEVEL, 0.0, 95.0);
        trophyItems = checkedItems(trophyItems);
        trophyWeights = checkedWeights(trophyWeights, trophyItems.size());
    }

    /** Percent the hook's waits are cut by at {@code level}; 0 for no level. */
    public double baitReductionPp(final int level) {
        if (level < 1) return 0.0;

        return this.baitWaitReductionPp.get(Math.min(level, BAIT_MAX_LEVEL) - 1);
    }

    /**
     * A wait time scaled by Bait. Never below one tick, and monotonic, so a
     * reduced minimum can never end up above a reduced maximum.
     */
    public int baitWait(final int ticks, final int level) {
        if (ticks <= 0) return ticks;

        final double factor = 1.0 - baitReductionPp(level) / 100.0;

        return Math.max(1, (int) Math.round(ticks * factor));
    }

    /**
     * The stack size after Hook: the catch plus {@code hookExtraCopies} copies,
     * never above {@code maxStack} and never below what the stack already was.
     */
    public int hookAmount(final int amount, final int maxStack) {
        if (amount < 1) return amount;

        final long total = (long) amount * (1L + this.hookExtraCopies);

        return (int) Math.max(amount, Math.min(total, Math.max(maxStack, amount)));
    }

    /**
     * The table index a roll in {@code [0, 1)} lands on, weighted by
     * {@link #trophyWeights()}. Out-of-range rolls clamp to the ends.
     */
    public int trophyIndex(final double roll) {
        double total = 0.0;

        for (final double weight : this.trophyWeights) total += weight;

        final double target = Math.clamp(roll, 0.0, Math.nextDown(1.0)) * total;
        double running = 0.0;

        for (int index = 0; index < this.trophyWeights.size(); index++) {
            running += this.trophyWeights.get(index);

            if (target < running) return index;
        }

        return this.trophyWeights.size() - 1;
    }

    public static List<String> checkedItems(final Object value) {
        if (!(value instanceof List<?> list) || list.isEmpty() || list.size() > MAX_TROPHY_ENTRIES) {
            throw new IllegalArgumentException("Expected 1-" + MAX_TROPHY_ENTRIES + " item names: " + value);
        }

        final List<String> checked = new ArrayList<>(list.size());

        for (final Object item : list) {
            if (!(item instanceof String name) || name.isBlank()) {
                throw new IllegalArgumentException("Expected an item name: " + item);
            }

            checked.add(name.trim().toUpperCase(Locale.ROOT));
        }

        return List.copyOf(checked);
    }

    public static List<Double> checkedWeights(final Object value, final int size) {
        if (!(value instanceof List<?> list) || list.size() != size) {
            throw new IllegalArgumentException("Expected " + size + " weights, one per item: " + value);
        }

        final List<Double> checked = new ArrayList<>(size);

        for (final Object item : list) {
            checked.add(TuningConfig.BowValues.checkedNumber(item, 0.001, 1000.0));
        }

        return List.copyOf(checked);
    }
}
