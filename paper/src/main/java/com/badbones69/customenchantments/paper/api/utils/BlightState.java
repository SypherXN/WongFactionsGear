package com.badbones69.customenchantments.paper.api.utils;

import com.badbones69.customenchantments.paper.api.utils.ForkEnchantSettings.Blight;
import org.bukkit.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blight's per-victim healing reduction. The state is a plain timed entry, so a
 * heal can be reduced from the health event and from the plugin's own setHealth
 * paths without either one owning the other. An entry is dropped on quit, death
 * and world change, and lazily once its window has passed.
 */
public final class BlightState {

    private static final ConcurrentHashMap<UUID, Active> active = new ConcurrentHashMap<>();

    private record Active(long expiryMillis, double reduction) {}

    private BlightState() {}

    /**
     * Starts (or restarts) the victim's window. Called on the victim's own
     * region, where the damaging hit is handled.
     */
    public static void apply(@NotNull final LivingEntity victim, final int level) {
        final Blight settings = TuningConfig.fork().blight();
        final double reduction = settings.reduction(level);

        if (reduction <= 0.0) return;

        final long window = Math.max(0L, settings.durationTicks(level) * 50L);

        active.put(victim.getUniqueId(), new Active(System.currentTimeMillis() + window, reduction));
    }

    /**
     * @return the amount after any still-running reduction; the input when none.
     */
    public static double reduced(@NotNull final LivingEntity entity, final double amount) {
        return reduced(entity.getUniqueId(), amount);
    }

    public static double reduced(@NotNull final UUID id, final double amount) {
        if (amount <= 0.0) return amount;

        final long now = System.currentTimeMillis();
        final Active state = active.get(id);

        if (state == null) return amount;

        if (state.expiryMillis() <= now) {
            active.remove(id, state);

            return amount;
        }

        return amount * (1.0 - state.reduction());
    }

    public static void clear(@NotNull final UUID id) {
        active.remove(id);
    }
}
