package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Explosive: a small, reliable blast folded into a landed melee or arrow hit. It has no proc
 * chance; a landed hit that removes health triggers it whenever the shooter's shared
 * {@code cooldownSeconds} has elapsed. Pure data and math, no Bukkit types.
 */
public record ExplosiveSettings(double radius, double baseDamageHp, double damagePerLevelHp, double cooldownSeconds) {

    public static final ExplosiveSettings DEFAULTS = new ExplosiveSettings(2.0, 1.5, 0.25, 3.0);

    public ExplosiveSettings {
        TuningConfig.BowValues.checkedNumber(radius, 0.5, 16.0);
        TuningConfig.BowValues.checkedNumber(baseDamageHp, 0.0, 100.0);
        TuningConfig.BowValues.checkedNumber(damagePerLevelHp, 0.0, 100.0);
        TuningConfig.BowValues.checkedNumber(cooldownSeconds, 0.0, 600.0);
    }

    public double damageHp(final int level) {
        return this.baseDamageHp + this.damagePerLevelHp * (Math.clamp(level, 1, 5) - 1);
    }

    public long cooldownMillis() {
        return Math.max(0L, Math.round(this.cooldownSeconds * 1000.0));
    }

    /** Whether the shooter's last accepted blast is still cooling down. */
    public boolean onCooldown(final ConcurrentHashMap<UUID, Long> cooldowns, final UUID shooter, final long nowMillis) {
        final Long last = cooldowns.get(shooter);

        return last != null && nowMillis < last + cooldownMillis();
    }

    /** Claims the shooter's window; true only when the cooldown had elapsed. */
    public boolean claim(final ConcurrentHashMap<UUID, Long> cooldowns, final UUID shooter, final long nowMillis) {
        final long window = cooldownMillis();
        final boolean[] claimed = {false};

        cooldowns.compute(shooter, (id, last) -> {
            if (last != null && nowMillis < last + window) return last;

            claimed[0] = true;

            return nowMillis;
        });

        return claimed[0];
    }
}
