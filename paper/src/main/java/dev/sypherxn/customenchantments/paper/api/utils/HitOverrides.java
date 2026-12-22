package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.event.entity.EntityDamageEvent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Optional overrides scoped to one damage event on its dispatching region thread. */
public final class HitOverrides {

    private static final ThreadLocal<Deque<Frame>> FRAMES = new ThreadLocal<>();
    private static final Pattern NAME_SEPARATOR = Pattern.compile("[_\\s]+");

    private record Frame(EntityDamageEvent event, UUID victimId, Set<String> suppressed, double ignoreReduction) {}

    private HitOverrides() {}

    /** Installs overrides for the current hit before any handlers that consume them. */
    public static void begin(final EntityDamageEvent event, final UUID victimId,
                             final Set<String> suppressedEnchants, final double ignoreReductionPct) {
        Objects.requireNonNull(event);
        Objects.requireNonNull(victimId);

        final double ignore = Double.isNaN(ignoreReductionPct) ? 0.0 : Math.clamp(ignoreReductionPct, 0.0, 100.0);
        Deque<Frame> frames = FRAMES.get();
        if (frames == null && suppressedEnchants.isEmpty() && ignore == 0.0) return;

        final Set<String> suppressed = suppressedEnchants.stream()
                .map(HitOverrides::normalize)
                .collect(Collectors.toUnmodifiableSet());

        if (frames == null) {
            frames = new ArrayDeque<>();
            FRAMES.set(frames);
        } else if (frames.peek().event() == event) {
            frames.pop();
        }

        frames.push(new Frame(event, victimId, suppressed, ignore));
    }

    /**
     * CE's LOWEST dispatch guard. Even a nested hit without its own overrides
     * must hide the parent's suppression until its MONITOR cleanup runs.
     */
    public static void isolateNested(final EntityDamageEvent event) {
        final Deque<Frame> frames = FRAMES.get();
        if (frames != null && frames.peek().event() != event) {
            frames.push(new Frame(event, null, Set.of(), 0.0));
        }
    }

    /** Clears only this event's frame, including on cancellation. */
    public static void finish(final EntityDamageEvent event) {
        final Deque<Frame> frames = FRAMES.get();
        if (frames == null) return;

        frames.removeIf(frame -> frame.event() == event);
        if (frames.isEmpty()) FRAMES.remove();
    }

    /** Percentage of CE's shared incoming reduction to ignore on this event. */
    public static double ignoreReduction(final EntityDamageEvent event) {
        final Deque<Frame> frames = FRAMES.get();
        if (frames != null) {
            for (final Frame frame : frames) {
                if (frame.event() == event) return frame.ignoreReduction();
            }
        }
        return 0.0;
    }

    /** Only the current event's victim can have an enchantment suppressed. */
    public static boolean isSuppressed(final UUID playerId, final String enchantName) {
        final Deque<Frame> frames = FRAMES.get();
        if (frames == null) return false;

        final Frame frame = frames.peek();
        return playerId.equals(frame.victimId()) && !frame.suppressed().isEmpty()
                && frame.suppressed().contains(normalize(enchantName));
    }

    private static String normalize(final String name) {
        return NAME_SEPARATOR.matcher(name.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
    }
}
