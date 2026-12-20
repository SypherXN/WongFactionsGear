package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Caches the registry-resolved enchant map of an item's stored PDC string.
 *
 * <p>A cached map is only valid for one registry {@link RegistrySnapshot.Generation} and one
 * value of the resolution epoch (a global counter the activation and name setters advance),
 * so entries live in an immutable {@link Scope} for that pair. A lookup captures the registry
 * generation and then the epoch <em>before</em> it parses or resolves anything, and fills only
 * the scope it captured. Work that started before a publish or a setter therefore can only fill
 * a scope nobody reads any more; it can never put a stale map into the current one.
 *
 * <p>Guarantees: once a publish or setter call has returned, every later lookup (on any thread)
 * resolves against it. A lookup that overlaps the call may observe either side, as with any
 * unsynchronised read of that setter's field. Result maps are unmodifiable and shared, and keep
 * null probes ({@code get(null)}, {@code containsKey(null)}) answering false.
 *
 * @param <E> The enchant type.
 */
public final class ResolvedEnchantCache<E> {

    /** One immutable (registry generation, epoch) cache; only its map is mutated, and only by fills. */
    static final class Scope<E> {
        private final RegistrySnapshot.Generation<E> registry;
        private final long epoch;
        /** True when an entry can answer name or activation from state the epoch does not track. */
        private final boolean live;
        private final ConcurrentHashMap<String, Map<E, Integer>> resolved = new ConcurrentHashMap<>();

        private Scope(final RegistrySnapshot.Generation<E> registry, final long epoch, final boolean live) {
            this.registry = registry;
            this.epoch = epoch;
            this.live = live;
        }
    }

    private final LongSupplier epoch;
    private final Function<String, Map<String, Integer>> parse;
    private final Function<E, String> name;
    private final Predicate<E> active;
    private final Predicate<E> stock;
    private final int maxEntries;

    private final AtomicReference<Scope<E>> current = new AtomicReference<>(new Scope<>(null, Long.MIN_VALUE, false));

    /**
     * @param epoch Reads the global resolution epoch; must advance after every field change that
     *              {@code name} or {@code active} can observe.
     * @param parse Parses a stored string into its raw name-to-level map; never null.
     * @param name  The enchant's live name, which must equal the stored key to resolve.
     * @param active Whether the enchant is currently activated.
     * @param maxEntries Per-scope bound; a full scope is emptied, which is always valid for it.
     */
    public ResolvedEnchantCache(final LongSupplier epoch, final Function<String, Map<String, Integer>> parse,
                                final Function<E, String> name, final Predicate<E> active, final int maxEntries) {
        this(epoch, parse, name, active, entry -> true, maxEntries);
    }

    /**
     * @param stock Whether an entry's name and activation are fully tracked by the epoch (for
     *              example its exact class is the stock one). A generation holding any other entry
     *              is resolved live on every lookup, because a subclass may override those
     *              answers from state no setter advances the epoch for.
     */
    public ResolvedEnchantCache(final LongSupplier epoch, final Function<String, Map<String, Integer>> parse,
                                final Function<E, String> name, final Predicate<E> active,
                                final Predicate<E> stock, final int maxEntries) {
        this.epoch = epoch;
        this.parse = parse;
        this.name = name;
        this.active = active;
        this.stock = stock;
        this.maxEntries = maxEntries;
    }

    /**
     * @param data A non-empty stored enchant string.
     * @return {@link Collections#emptyMap()} (the singleton) when the string holds no enchants,
     *         otherwise a shared unmodifiable map that is empty if none of them resolve.
     */
    public Map<E, Integer> get(final String data, final RegistrySnapshot<E> registry) {
        final RegistrySnapshot.Generation<E> generation = registry.generation();
        final Scope<E> scope = scope(generation);

        // Live generation: resolve every call from the fixed generation; nothing is cached.
        if (scope.live) return resolve(this.parse.apply(data), generation);

        final Map<E, Integer> cached = scope.resolved.get(data);
        if (cached != null) return cached;

        final Map<E, Integer> built = resolve(this.parse.apply(data), generation);

        if (scope.resolved.size() >= this.maxEntries) scope.resolved.clear();

        final Map<E, Integer> raced = scope.resolved.putIfAbsent(data, built);

        return raced != null ? raced : built;
    }

    /** Resolves a raw map against one fixed generation, in the raw map's iteration order. */
    Map<E, Integer> resolve(final Map<String, Integer> parsed, final RegistrySnapshot.Generation<E> generation) {
        if (parsed.isEmpty()) return Collections.emptyMap();

        final Map<E, Integer> resolved = new HashMap<>(parsed.size());

        for (final Map.Entry<String, Integer> entry : parsed.entrySet()) {
            final E enchant = generation.byName(entry.getKey());

            if (enchant != null && this.active.test(enchant) && this.name.apply(enchant).equals(entry.getKey())) {
                resolved.put(enchant, entry.getValue());
            }
        }

        return Collections.unmodifiableMap(resolved);
    }

    private Scope<E> scope(final RegistrySnapshot.Generation<E> generation) {
        // The epoch is read before any parse or resolve, so a setter that completes after this
        // read advances the epoch past it and strands whatever this lookup fills.
        final long now = this.epoch.getAsLong();
        final Scope<E> scope = this.current.get();

        if (scope.registry == generation && scope.epoch == now) return scope;

        final Scope<E> next = new Scope<>(generation, now, anyNonStock(generation));

        // A lookup already behind the installed epoch uses a private scope instead of rolling
        // the shared one back, and the install is one compare-and-set against the scope this
        // lookup saw: if another lookup installed meanwhile, this one keeps its private scope
        // rather than overwrite it. Either way the cost is lost warm entries, never a wrong map.
        if (scope.epoch <= now) this.current.compareAndSet(scope, next);

        return next;
    }

    private boolean anyNonStock(final RegistrySnapshot.Generation<E> generation) {
        for (final E entry : generation.entries()) {
            if (!this.stock.test(entry)) return true;
        }

        return false;
    }
}
