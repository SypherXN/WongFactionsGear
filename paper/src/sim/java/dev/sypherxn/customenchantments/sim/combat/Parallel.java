package dev.sypherxn.customenchantments.sim.combat;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Index-parallel loops on a small cache of fixed-size pools (daemon workers, so nothing needs shutting down).
 * Every body writes only to its own slot, and callers reduce in index order, so the thread count never
 * changes a result.
 */
public final class Parallel {

    public static final int MAX_THREADS = 256;

    private static final ConcurrentHashMap<Integer, ForkJoinPool> POOLS = new ConcurrentHashMap<>();

    private Parallel() {}

    /** The CLI default: one worker per available processor. */
    public static int defaultThreads() {
        return Math.clamp(Runtime.getRuntime().availableProcessors(), 1, MAX_THREADS);
    }

    public static int checkedThreads(final int threads) {
        if (threads < 1 || threads > MAX_THREADS) {
            throw new IllegalArgumentException("threads must be in [1, " + MAX_THREADS + "]");
        }
        return threads;
    }

    /**
     * Runs {@code body(0..count-1)}, on the calling thread when {@code threads == 1}. Re-entrant: a body that
     * calls this again while running inside a pool worker simply joins that pool's work instead of nesting pools.
     */
    public static void forEach(final int threads, final int count, final IntConsumer body) {
        checkedThreads(threads);
        if (threads == 1 || count <= 1) {
            for (int i = 0; i < count; i++) body.accept(i);
            return;
        }
        final Runnable loop = () -> IntStream.range(0, count).parallel().forEach(body);
        if (ForkJoinTask.inForkJoinPool()) {
            loop.run();
        } else {
            POOLS.computeIfAbsent(threads, ForkJoinPool::new).submit(loop).join();
        }
    }
}
