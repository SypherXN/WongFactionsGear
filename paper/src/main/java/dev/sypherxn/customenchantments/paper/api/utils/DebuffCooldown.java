package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** A cooldown for each source player and enchantment, independent of the target or item. */
public final class DebuffCooldown<E> {
    private final LongSupplier reloadEpoch;
    private final LongSupplier nowMillis;
    private volatile State<E> state;

    public DebuffCooldown() {
        this(() -> 0L);
    }

    /** Use the combat registry's epoch, with a negative value while it is unpublished. */
    public DebuffCooldown(final LongSupplier reloadEpoch) {
        this(reloadEpoch, () -> System.nanoTime() / 1_000_000L);
    }

    DebuffCooldown(final LongSupplier reloadEpoch, final LongSupplier nowMillis) {
        this.reloadEpoch = reloadEpoch;
        this.nowMillis = nowMillis;
        this.state = new State<>(reloadEpoch.getAsLong());
    }

    private static final class State<E> {
        private final long epoch;
        private final ConcurrentHashMap<UUID, ConcurrentHashMap<E, Window>> sources = new ConcurrentHashMap<>();

        private State(final long epoch) {
            this.epoch = epoch;
        }
    }

    private static final class Window {
        private volatile long readyAt = Long.MAX_VALUE;
    }

    static long cooldownMillis(final int effectTicks) {
        return effectTicks * 100L; // 2 × 50 ms per tick
    }

    /**
     * A temporary reservation skips concurrent/reentrant rolls without holding a lock across
     * the use event. Only an accepted roll starts a cooldown; rejected rolls release the slot.
     */
    public boolean tryProc(final UUID source, final E enchant, final int effectTicks, final BooleanSupplier roll) {
        final State<E> current = currentState();
        if (current.epoch < 0) return false;
        final var enchants = current.sources.computeIfAbsent(source, ignored -> new ConcurrentHashMap<>());
        final Window attempt = new Window();
        if (enchants.compute(enchant, (ignored, previous) ->
                previous == null || this.nowMillis.getAsLong() >= previous.readyAt ? attempt : previous) != attempt) return false;

        boolean accepted = false;
        try {
            if (!roll.getAsBoolean() || current != currentState() || enchants != current.sources.get(source)) return false;
            attempt.readyAt = this.nowMillis.getAsLong() + cooldownMillis(effectTicks);
            accepted = true;
            return true;
        } finally {
            if (!accepted) enchants.remove(enchant, attempt);
        }
    }

    public void clear(final UUID source) {
        currentState().sources.remove(source);
    }

    public synchronized void clear() {
        this.state = new State<>(this.reloadEpoch.getAsLong());
    }

    private State<E> currentState() {
        final State<E> current = this.state;
        if (current.epoch == this.reloadEpoch.getAsLong()) return current;

        synchronized (this) {
            final long epoch = this.reloadEpoch.getAsLong();
            if (this.state.epoch != epoch) this.state = new State<>(epoch);
            return this.state;
        }
    }
}
