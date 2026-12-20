package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Publishes the ordered registry and its name index in one volatile swap. */
public final class RegistrySnapshot<T> {

    /**
     * One immutable published registry. Its identity is the generation token: every
     * {@link #publish}, {@link #add} and effective {@link #remove} installs a new one,
     * and an old one never changes, so a caller can resolve many names against one fixed view.
     */
    public record Generation<T>(List<T> entries, Map<String, T> byExactName, Map<String, T> foldedByName) {

        /** Same lookup as {@link RegistrySnapshot#byName}, against this fixed generation. */
        public T byName(final String name) {
            final T exact = this.byExactName.get(name);

            if (exact != null) return exact;

            return this.foldedByName.get(name.toLowerCase(Locale.ROOT));
        }
    }

    private final Function<T, String> name;
    private volatile Generation<T> generation = new Generation<>(List.of(), Map.of(), Map.of());

    public RegistrySnapshot(final Function<T, String> name) {
        this.name = name;
    }

    /** The current published generation; capture it once to resolve several names consistently. */
    public Generation<T> generation() {
        return this.generation;
    }

    public List<T> entries() {
        return this.generation.entries();
    }

    /** Winner-only exact-name lookup; never lowercases or allocates. */
    public T byExactName(final String name) {
        return this.generation.byExactName().get(name);
    }

    public T byName(final String name) {
        return this.generation.byName(name);
    }

    public synchronized void publish(final List<T> entries) {
        final List<T> copy = List.copyOf(entries);
        final Map<String, T> byExactName = new HashMap<>();
        final Map<String, T> byName = new HashMap<>();

        for (final T entry : copy) {
            final String entryName = this.name.apply(entry);

            // Only the folded-map winner owns an exact entry; a shadowed case variant
            // must fall through to the same first-wins result as the original lookup.
            if (byName.putIfAbsent(entryName.toLowerCase(Locale.ROOT), entry) == null) {
                byExactName.putIfAbsent(entryName, entry);
            }
        }

        this.generation = new Generation<>(copy, Map.copyOf(byExactName), Map.copyOf(byName));
    }

    public synchronized void add(final T entry) {
        final List<T> next = new ArrayList<>(entries());
        next.add(entry);
        publish(next);
    }

    public synchronized void remove(final T entry) {
        final List<T> next = new ArrayList<>(entries());
        if (next.remove(entry)) publish(next);
    }
}
