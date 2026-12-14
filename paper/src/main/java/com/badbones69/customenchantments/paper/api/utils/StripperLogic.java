package com.badbones69.customenchantments.paper.api.utils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Pure connected-log search for Stripper. The listener supplies the same-type
 * predicate over live blocks; this keeps the cap and the six-face walk testable
 * without a server.
 */
public final class StripperLogic {

    private StripperLogic() {}

    public record Pos(int x, int y, int z) {}

    /**
     * Base count at level I, plus the per-level amount for every later level,
     * never above the hard cap. Level 0 means "not on the axe".
     */
    public static int limit(final int base, final int perLevel, final int max, final int level) {
        if (level <= 0 || max <= 0) return 0;

        final long raw = (long) base + (long) perLevel * Math.max(0, level - 1);

        return (int) Math.min(max, Math.max(0L, raw));
    }

    /**
     * Depth-first/breadth-first walk over the six face neighbours that satisfy
     * {@code sameType}. The start is always included; the list never exceeds
     * {@code max}.
     */
    public static List<Pos> connected(final Pos start, final int max, final Predicate<Pos> sameType) {
        if (max <= 0) return List.of();

        final Set<Pos> seen = new HashSet<>();
        final Deque<Pos> queue = new ArrayDeque<>();
        final List<Pos> found = new ArrayList<>(Math.min(max, 64));

        seen.add(start);
        queue.add(start);

        while (!queue.isEmpty() && found.size() < max) {
            final Pos current = queue.removeFirst();
            found.add(current);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) continue;

                        final Pos next = new Pos(current.x() + dx, current.y() + dy, current.z() + dz);

                        if (seen.add(next) && sameType.test(next)) queue.addLast(next);
                    }
                }
            }
        }

        return found;
    }
}
