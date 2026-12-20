package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Validated Double Strike tuning. An accepted proc resolves a separate second
 * hit for {@link #SECOND_HIT_FRACTION} of the first hit's pre-Rage and
 * pre-sword-bonus damage, at most once per {@code cooldownSeconds} per
 * attacker. Pure data and math, no Bukkit types.
 */
public record DoubleStrikeSettings(double cooldownSeconds, double secondHitFraction) {

    /** Share of the first hit's captured base damage dealt by the separate second hit. */
    public static final double SECOND_HIT_FRACTION = 0.5;

    public static final DoubleStrikeSettings DEFAULTS = new DoubleStrikeSettings(1.0);

    public DoubleStrikeSettings {
        if (!(cooldownSeconds >= 0.0 && cooldownSeconds <= 600.0)) {
            throw new IllegalArgumentException("Invalid CosmicEnchants.DoubleStrike.Cooldown-Seconds value '" + cooldownSeconds + "'");
        }
        if (!(secondHitFraction >= 0.0 && secondHitFraction <= 1.0)) {
            throw new IllegalArgumentException("Invalid CosmicEnchants.DoubleStrike.Second-Hit-Fraction value '" + secondHitFraction + "'");
        }
    }

    /** Keeps the cooldown-only signature; the second hit uses {@link #SECOND_HIT_FRACTION}. */
    public DoubleStrikeSettings(final double cooldownSeconds) {
        this(cooldownSeconds, SECOND_HIT_FRACTION);
    }

    public long cooldownMillis() {
        return Math.max(0L, Math.round(this.cooldownSeconds * 1000.0));
    }

    /**
     * Whether the attacker's last proc is still cooling down.
     */
    public boolean onCooldown(final ConcurrentHashMap<UUID, Long> cooldowns, final UUID attacker, final long nowMillis) {
        final Long last = cooldowns.get(attacker);

        return last != null && nowMillis < last + cooldownMillis();
    }

    /**
     * Claims the attacker's cooldown window. Returns true only when the
     * cooldown had elapsed; concurrent claims are serialized by the map.
     */
    public boolean claim(final ConcurrentHashMap<UUID, Long> cooldowns, final UUID attacker, final long nowMillis) {
        final long window = cooldownMillis();
        final boolean[] claimed = {false};

        cooldowns.compute(attacker, (id, last) -> {
            if (last != null && nowMillis < last + window) return last;

            claimed[0] = true;

            return nowMillis;
        });

        return claimed[0];
    }

    public static DoubleStrikeSettings validated(final double cooldownSeconds, final Consumer<String> warn) {
        return validated(cooldownSeconds, SECOND_HIT_FRACTION, warn);
    }

    public static DoubleStrikeSettings validated(
            final double cooldownSeconds, final double secondHitFraction, final Consumer<String> warn
    ) {
        double cooldown = cooldownSeconds;
        double fraction = secondHitFraction;

        try {
            new DoubleStrikeSettings(cooldown, SECOND_HIT_FRACTION);
        } catch (final IllegalArgumentException exception) {
            if (warn != null) warn.accept(exception.getMessage() + "; using " + DEFAULTS.cooldownSeconds() + ".");

            cooldown = DEFAULTS.cooldownSeconds();
        }

        try {
            new DoubleStrikeSettings(DEFAULTS.cooldownSeconds(), fraction);
        } catch (final IllegalArgumentException exception) {
            if (warn != null) warn.accept(exception.getMessage() + "; using " + SECOND_HIT_FRACTION + ".");

            fraction = SECOND_HIT_FRACTION;
        }

        return new DoubleStrikeSettings(cooldown, fraction);
    }
}
