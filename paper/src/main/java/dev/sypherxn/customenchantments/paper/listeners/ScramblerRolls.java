package dev.sypherxn.customenchantments.paper.listeners;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * One active Scrambler roll per player. Each entry holds the scheduled task and its
 * payload (the consumed book), so current-check, finish, cancel and refund claim both
 * atomically. A stale task can neither remove a newer roll nor pay out.
 *
 * <p>No Bukkit here, so the replace/finish/quit rules can be unit tested.</p>
 */
final class ScramblerRolls<T, R> {

    /** One player's active roll: the task handle and its payload. */
    record Roll<T, R>(T task, R payload) {}

    private final ConcurrentHashMap<UUID, Roll<T, R>> active = new ConcurrentHashMap<>();
    private final Consumer<T> cancel;

    ScramblerRolls(final Consumer<T> cancel) {
        this.cancel = cancel;
    }

    /** Registers {@code next} with no payload, returning any displaced roll. */
    Roll<T, R> start(final UUID player, final T next) {
        return start(player, next, null);
    }

    /**
     * Registers {@code next} with its payload, cancelling any displaced task and
     * returning the displaced record so its payload can be refunded exactly once.
     */
    Roll<T, R> start(final UUID player, final T next, final R payload) {
        final Roll<T, R> previous = this.active.put(player, new Roll<>(next, payload));

        if (previous != null && previous.task() != next) this.cancel.accept(previous.task());

        return previous;
    }

    /** Whether the player currently has an active roll. */
    boolean isActive(final UUID player) {
        return this.active.containsKey(player);
    }

    /** Cancels and forgets the player's roll, for example when they quit. */
    Roll<T, R> cancel(final UUID player) {
        return cancelIfActive(player);
    }

    /**
     * Cancels the player's roll only when one is active. Returns the removed record
     * (task and payload) so only the caller that cancelled it can refund the book.
     */
    Roll<T, R> cancelIfActive(final UUID player) {
        final Roll<T, R> previous = this.active.remove(player);

        if (previous == null) return null;

        this.cancel.accept(previous.task());

        return previous;
    }

    /** Snapshot of players currently holding a roll, for shutdown refunds. */
    Set<UUID> activePlayers() {
        return Set.copyOf(this.active.keySet());
    }

    /** Whether {@code task} is still the player's current roll. */
    boolean isCurrent(final UUID player, final T task) {
        final Roll<T, R> roll = this.active.get(player);

        return task != null && roll != null && roll.task() == task;
    }

    /**
     * Finishes the player's roll. Returns false when {@code task} is stale (cancelled,
     * replaced, or already finished); the caller must not pay out in that case.
     */
    boolean finish(final UUID player, final T task) {
        if (task == null) return false;

        final boolean[] finished = {false};

        this.active.computeIfPresent(player, (id, current) -> {
            if (current.task() != task) return current;

            finished[0] = true;

            return null;
        });

        return finished[0];
    }
}
