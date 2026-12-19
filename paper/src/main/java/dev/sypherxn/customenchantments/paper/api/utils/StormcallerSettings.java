package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.Map;
import java.util.UUID;

/**
 * Stormcaller: a per-wearer cooldown on the retaliation bolt. One window is
 * shared by every worn piece, is spent only when the bolt really strikes, and
 * is checked before the chance roll. Pure data and math, no Bukkit types.
 */
public record StormcallerSettings(double cooldownSeconds) {

    public static final StormcallerSettings DEFAULTS = new StormcallerSettings(5.0);

    public StormcallerSettings {
        cooldownSeconds = TuningConfig.BowValues.checkedNumber(cooldownSeconds, 0.0, 600.0);
    }

    public long cooldownNanos() {
        return Math.round(this.cooldownSeconds * 1_000_000_000.0);
    }

    /** Whether the wearer's last bolt is still cooling down. */
    public boolean onCooldown(final Map<UUID, Long> cooldowns, final UUID wearer, final long nowNanos) {
        final Long last = cooldowns.get(wearer);

        return last != null && nowNanos - last < cooldownNanos();
    }

    /**
     * Claims the wearer's cooldown window. True only when the cooldown has
     * elapsed (inclusive at the boundary); the claim is atomic per wearer.
     */
    public boolean claim(final Map<UUID, Long> cooldowns, final UUID wearer, final long nowNanos) {
        final long window = cooldownNanos();
        final boolean[] claimed = {false};

        cooldowns.compute(wearer, (id, last) -> {
            if (last != null && nowNanos - last < window) return last;

            claimed[0] = true;

            return nowNanos;
        });

        return claimed[0];
    }
}
