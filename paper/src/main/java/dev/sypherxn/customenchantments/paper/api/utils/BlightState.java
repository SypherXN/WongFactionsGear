package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings.Blight;
import org.bukkit.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-victim healing reduction from Blight and Hellfire's Cauterize. Each source keeps
 * its own timed entry, so the two coexist and the strongest still-running reduction
 * applies. A heal can be reduced from the health event and from the plugin's own
 * setHealth paths without either one owning the other. Entries are dropped on quit,
 * death and world change, lazily once their windows have passed, and by the plugin's
 * periodic {@link #pruneExpired(long)} sweep so mobs that despawn, unload or are
 * removed without a death event do not leave expired entries behind.
 */
public final class BlightState {

    private enum Source { BLIGHT, CAUTERIZE }

    private static final ConcurrentHashMap<UUID, Active> active = new ConcurrentHashMap<>();

    private record Timed(long expiryMillis, double reduction) {
        boolean running(final long nowMillis) {
            return this.expiryMillis > nowMillis && this.reduction > 0.0;
        }
    }

    private record Active(Timed blight, Timed cauterize) {

        Active with(final Source source, final Timed timed) {
            return source == Source.BLIGHT ? new Active(timed, this.cauterize)
                    : new Active(this.blight, timed);
        }

        double reduction(final long nowMillis) {
            double strongest = 0.0;
            if (this.blight != null && this.blight.running(nowMillis)) {
                strongest = Math.max(strongest, this.blight.reduction());
            }
            if (this.cauterize != null && this.cauterize.running(nowMillis)) {
                strongest = Math.max(strongest, this.cauterize.reduction());
            }
            return strongest;
        }

        boolean expired(final long nowMillis) {
            return (this.blight == null || !this.blight.running(nowMillis))
                    && (this.cauterize == null || !this.cauterize.running(nowMillis));
        }
    }

    private BlightState() {}

    /**
     * Starts (or restarts) the victim's Blight window. Called on the victim's own
     * region, where the damaging hit is handled.
     */
    public static void apply(@NotNull final LivingEntity victim, final int level) {
        final Blight settings = TuningConfig.fork().blight();
        final double reduction = settings.reduction(level);
        final long window = Math.max(0L, settings.durationTicks(level) * 50L);

        apply(Source.BLIGHT, victim.getUniqueId(), reduction, window, System.currentTimeMillis());
    }

    /**
     * Starts (or restarts) the victim's Cauterize window from Hellfire at {@code level}.
     */
    public static void applyCauterize(@NotNull final LivingEntity victim, final int level) {
        final HellfireSettings settings = TuningConfig.hellfire();

        apply(Source.CAUTERIZE, victim.getUniqueId(), settings.healReduction(level),
                settings.cauterizeMillis(), System.currentTimeMillis());
    }

    private static void apply(final Source source, final UUID id, final double reduction,
                              final long windowMillis, final long nowMillis) {
        if (reduction <= 0.0 || windowMillis <= 0L) return;

        final Timed entry = new Timed(nowMillis + windowMillis, Math.min(1.0, reduction));
        active.compute(id, (key, previous) ->
                (previous == null ? new Active(null, null) : previous).with(source, entry));
    }

    /**
     * @return the amount after any still-running reduction; the input when none.
     */
    public static double reduced(@NotNull final LivingEntity entity, final double amount) {
        return reduced(entity.getUniqueId(), amount, System.currentTimeMillis());
    }

    public static double reduced(@NotNull final UUID id, final double amount) {
        return reduced(id, amount, System.currentTimeMillis());
    }

    static double reduced(@NotNull final UUID id, final double amount, final long nowMillis) {
        if (amount <= 0.0) return amount;

        final Active state = active.get(id);

        if (state == null) return amount;

        if (state.expired(nowMillis)) {
            active.remove(id, state);

            return amount;
        }

        return amount * (1.0 - state.reduction(nowMillis));
    }

    public static void clear(@NotNull final UUID id) {
        active.remove(id);
    }

    /**
     * Drops every victim whose Blight and Cauterize windows have both passed. Called by
     * the plugin's periodic global sweep; entries with any still-running source are kept.
     *
     * @param nowMillis Current time in milliseconds.
     * @return The number of entries removed.
     */
    public static int pruneExpired(final long nowMillis) {
        int removed = 0;

        for (final Map.Entry<UUID, Active> entry : active.entrySet()) {
            if (entry.getValue().expired(nowMillis) && active.remove(entry.getKey(), entry.getValue())) removed++;
        }

        return removed;
    }

    /** Package-private test seams with an explicit clock. */
    static void applyBlight(final UUID id, final double reduction, final long windowMillis, final long nowMillis) {
        apply(Source.BLIGHT, id, reduction, windowMillis, nowMillis);
    }

    static void applyCauterize(final UUID id, final double reduction, final long windowMillis, final long nowMillis) {
        apply(Source.CAUTERIZE, id, reduction, windowMillis, nowMillis);
    }
}
