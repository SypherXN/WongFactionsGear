package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.ArrayList;
import java.util.List;

public record HellfireSettings(double igniteSeconds, double healReductionPpPerLevel, double cauterizeSeconds) {

    public static final HellfireSettings DEFAULTS = new HellfireSettings(3.0, 10.0, 5.0);

    public HellfireSettings {
        TuningConfig.BowValues.checkedNumber(igniteSeconds, 0.0, 600.0);
        TuningConfig.BowValues.checkedNumber(healReductionPpPerLevel, 0.0, 100.0);
        TuningConfig.BowValues.checkedNumber(cauterizeSeconds, 0.0, 600.0);
    }

    public int fireTicks() {
        return (int) Math.round(this.igniteSeconds * 20.0);
    }

    /** Healing-received reduction in percentage points at levels I-V (10/20/30/40/50%). */
    public double healReductionPp(final int level) {
        return Math.min(100.0, this.healReductionPpPerLevel * Math.clamp(level, 1, 5));
    }

    public double healReduction(final int level) {
        return healReductionPp(level) / 100.0;
    }

    public long cauterizeMillis() {
        return this.cauterizeTicks() * 50L;
    }

    public int cauterizeTicks() {
        return (int) Math.round(this.cauterizeSeconds * 20.0);
    }

    public boolean hasCauterize(final int level) {
        return healReduction(level) > 0.0 && cauterizeMillis() > 0L;
    }

    public static final class Window {

        public static final Window EMPTY = new Window(List.of());

        private final List<Long> recent;

        private Window(final List<Long> recent) {
            this.recent = List.copyOf(recent);
        }

        /** Returns this window on denial, or a new window with the accepted claim. */
        public Window claim(final long nowMillis) {
            int first = 0;
            while (first < this.recent.size() && nowMillis - this.recent.get(first) >= 1_000L) first++;
            if (this.recent.size() - first >= 5) return this;

            final List<Long> updated = new ArrayList<>(this.recent.subList(first, this.recent.size()));
            updated.add(nowMillis);
            return new Window(updated);
        }

        public boolean expired(final long nowMillis) {
            return this.recent.isEmpty() || nowMillis - this.recent.getLast() >= 1_000L;
        }
    }
}
