package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The resolved-map cache is generic, so it is driven here with a stub that mutates the way
 * CEnchantment's setters do (write the field, then advance the epoch). CEnchantment itself needs a
 * live plugin, so its setter ordering and the settings wiring are pinned as source text.
 */
class ResolvedEnchantCacheTest {

    private static class Stub {
        volatile String name;
        volatile boolean active = true;

        Stub(final String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return this.name;
        }
    }

    private final AtomicLong epoch = new AtomicLong();
    private final AtomicInteger parses = new AtomicInteger();
    private final Map<String, Map<String, Integer>> stored = new LinkedHashMap<>();
    private final RegistrySnapshot<Stub> registry = new RegistrySnapshot<>(stub -> stub.name);

    private ResolvedEnchantCache<Stub> cache() {
        return cache(stub -> stub.active, 64);
    }

    private ResolvedEnchantCache<Stub> cache(final Predicate<Stub> active, final int max) {
        final Function<String, Map<String, Integer>> parse = data -> {
            this.parses.incrementAndGet();
            return this.stored.getOrDefault(data, Map.of());
        };

        return new ResolvedEnchantCache<>(this.epoch::get, parse, stub -> stub.name, active, max);
    }

    private void setActive(final Stub stub, final boolean active) {
        stub.active = active;
        this.epoch.incrementAndGet();
    }

    private void rename(final Stub stub, final String name) {
        stub.name = name;
        this.epoch.incrementAndGet();
    }

    private void store(final String data, final Object... nameLevelPairs) {
        final Map<String, Integer> raw = new LinkedHashMap<>();
        for (int i = 0; i < nameLevelPairs.length; i += 2) raw.put((String) nameLevelPairs[i], (Integer) nameLevelPairs[i + 1]);
        this.stored.put(data, raw);
    }

    @Test
    void repeatedLookupsShareOneImmutableMapAndParseOnce() {
        final Stub rage = new Stub("Rage");
        final Stub ninja = new Stub("Ninja");
        this.registry.publish(List.of(rage, ninja));
        store("d", "Rage", 3, "Ninja", 2, "Gone", 1);
        final ResolvedEnchantCache<Stub> cache = cache();

        final Map<Stub, Integer> first = cache.get("d", this.registry);

        assertEquals(Map.of(rage, 3, ninja, 2), first, "an unregistered stored name is dropped");
        assertSame(first, cache.get("d", this.registry), "a hot hit hands out the shared map, not a copy");
        assertEquals(1, this.parses.get());

        assertThrows(UnsupportedOperationException.class, () -> first.put(rage, 9));
        assertThrows(UnsupportedOperationException.class, () -> first.remove(rage));
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertThrows(UnsupportedOperationException.class, () -> first.keySet().clear());
        assertEquals(3, cache.get("d", this.registry).get(rage), "mutation attempts changed nothing");
    }

    @Test
    void nullProbesStayAbsent() {
        final Stub a = new Stub("A");
        final Stub b = new Stub("B");
        this.registry.publish(List.of(b, a));
        store("d", "B", 2, "A", 1);

        final Map<Stub, Integer> resolved = cache().get("d", this.registry);

        assertNull(resolved.get(null), "Map.copyOf would throw here");
        assertFalse(resolved.containsKey(null));
        assertNull(resolved.getOrDefault(null, null));
        assertEquals(Map.of(a, 1, b, 2), resolved);
    }

    @Test
    void emptyAndUnresolvedResultsKeepTheLegacyShapes() {
        final Stub rage = new Stub("Rage");
        this.registry.publish(List.of(rage));
        store("empty");
        store("unresolved", "Gone", 1);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertSame(Collections.emptyMap(), cache.get("empty", this.registry),
                "nothing stored is the emptyMap singleton, which the legacy getter returns as is");
        final Map<Stub, Integer> none = cache.get("unresolved", this.registry);
        assertTrue(none.isEmpty());
        assertNotSame(Collections.emptyMap(), none, "stored but unresolved stays distinguishable so the legacy getter copies it");
        assertThrows(UnsupportedOperationException.class, () -> none.put(rage, 1));
        assertNull(none.get(null));
    }

    @Test
    void aChangedStoredStringResolvesAgain() {
        final Stub rage = new Stub("Rage");
        this.registry.publish(List.of(rage));
        store("lvl1", "Rage", 1);
        store("lvl2", "Rage", 2);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertEquals(1, cache.get("lvl1", this.registry).get(rage));
        assertEquals(2, cache.get("lvl2", this.registry).get(rage));
        assertEquals(1, cache.get("lvl1", this.registry).get(rage));
        assertEquals(2, this.parses.get(), "each distinct string parses once");
    }

    @Test
    void activationInvalidatesInBothDirections() {
        final Stub rage = new Stub("Rage");
        this.registry.publish(List.of(rage));
        store("d", "Rage", 3);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertEquals(Map.of(rage, 3), cache.get("d", this.registry));

        setActive(rage, false);
        assertTrue(cache.get("d", this.registry).isEmpty(), "a cached hit must not outlive deactivation");

        setActive(rage, true);
        assertEquals(Map.of(rage, 3), cache.get("d", this.registry), "an inactive result must not outlive reactivation");
    }

    @Test
    void anEnchantInactiveWhenFirstSeenResolvesOnceActivated() {
        final Stub rage = new Stub("Rage");
        rage.active = false;
        this.registry.publish(List.of(rage));
        store("d", "Rage", 3);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertTrue(cache.get("d", this.registry).isEmpty());
        setActive(rage, true);
        assertEquals(Map.of(rage, 3), cache.get("d", this.registry));
    }

    @Test
    void renamingARegisteredEnchantInvalidatesBothWays() {
        final Stub rage = new Stub("Rage");
        this.registry.publish(List.of(rage));
        store("d", "Rage", 3);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertEquals(Map.of(rage, 3), cache.get("d", this.registry));

        rename(rage, "Fury");
        assertTrue(cache.get("d", this.registry).isEmpty(),
                "the registry index still maps Rage, but the live name no longer equals it");

        rename(rage, "Rage");
        assertEquals(Map.of(rage, 3), cache.get("d", this.registry));
    }

    @Test
    void registryChangesInvalidateMissingAndPresentResults() {
        final Stub rage = new Stub("Rage");
        final Stub ninja = new Stub("Ninja");
        this.registry.publish(List.of(rage));
        store("d", "Rage", 3, "Ninja", 2);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertEquals(Map.of(rage, 3), cache.get("d", this.registry));

        this.registry.add(ninja);
        assertEquals(Map.of(rage, 3, ninja, 2), cache.get("d", this.registry), "an incremental add keeps the same snapshot object");

        this.registry.remove(rage);
        assertEquals(Map.of(ninja, 2), cache.get("d", this.registry));

        final Stub replacement = new Stub("Rage");
        this.registry.publish(List.of(replacement));
        assertEquals(Map.of(replacement, 3), cache.get("d", this.registry), "a full publish resolves the new object");
    }

    @Test
    void aWholeNewSnapshotObjectIsAlsoANewGeneration() {
        final Stub first = new Stub("Rage");
        this.registry.publish(List.of(first));
        store("d", "Rage", 3);
        final ResolvedEnchantCache<Stub> cache = cache();
        assertEquals(Map.of(first, 3), cache.get("d", this.registry));

        final RegistrySnapshot<Stub> other = new RegistrySnapshot<>(stub -> stub.name);
        final Stub second = new Stub("Rage");
        other.publish(List.of(second));

        assertEquals(Map.of(second, 3), cache.get("d", other));
        assertEquals(Map.of(first, 3), cache.get("d", this.registry), "switching back never serves the other registry's map");
    }

    @Test
    void foldedFirstWinnerAndCanonicalNameGuardSurviveCaching() {
        final Stub upper = new Stub("Rage");
        final Stub lower = new Stub("rage");
        this.registry.publish(List.of(upper, lower));
        store("canonical", "Rage", 1);
        store("shadowed", "rage", 2);
        final ResolvedEnchantCache<Stub> cache = cache();

        assertEquals(Map.of(upper, 1), cache.get("canonical", this.registry));
        assertTrue(cache.get("shadowed", this.registry).isEmpty(),
                "the folded winner owns the name, and its canonical name is not the stored spelling");

        this.registry.remove(upper);
        assertEquals(Map.of(lower, 2), cache.get("shadowed", this.registry), "removing the winner promotes the shadowed entry");
        assertTrue(cache.get("canonical", this.registry).isEmpty());
    }

    @Test
    void aLookupBuiltFromBeforeAnActivationChangeCannotFillTheNewScope() {
        final Stub rage = new Stub("Rage");
        this.registry.publish(List.of(rage));
        store("d", "Rage", 3);
        final AtomicBoolean fired = new AtomicBoolean();
        // The lookup reads the old activation, then a setter completes before the lookup stores its result.
        final ResolvedEnchantCache<Stub> cache = cache(stub -> {
            final boolean seen = stub.active;
            if (fired.compareAndSet(false, true)) setActive(stub, false);
            return seen;
        }, 64);

        assertEquals(Map.of(rage, 3), cache.get("d", this.registry), "the in-flight lookup may return what it read");
        assertTrue(cache.get("d", this.registry).isEmpty(), "but the stale result is never served after the setter returned");
    }

    @Test
    void aLookupBuiltFromBeforeARegistryPublishCannotFillTheNewScope() {
        final Stub old = new Stub("Rage");
        final Stub next = new Stub("Rage");
        this.registry.publish(List.of(old));
        final AtomicBoolean fired = new AtomicBoolean();
        // The parse runs after the generation was captured; the publish lands mid-lookup.
        final ResolvedEnchantCache<Stub> cache = new ResolvedEnchantCache<>(this.epoch::get, data -> {
            if (fired.compareAndSet(false, true)) this.registry.publish(List.of(next));
            return Map.of("Rage", 3);
        }, stub -> stub.name, stub -> stub.active, 64);

        assertEquals(Map.of(old, 3), cache.get("d", this.registry), "resolved against the one generation it captured");
        assertEquals(Map.of(next, 3), cache.get("d", this.registry), "the late fill did not leak into the new generation");
    }

    /** Answers activation from external state that no setter (and so no epoch advance) reports. */
    private static final class Dynamic extends Stub {
        volatile boolean external = true;

        Dynamic(final String name) {
            super(name);
        }
    }

    @Test
    void aSubclassWhoseAnswersChangeWithoutAnEpochAdvanceIsResolvedLive() {
        final Stub rage = new Stub("Rage");
        final Dynamic dynamic = new Dynamic("Ninja");
        store("d", "Rage", 3, "Ninja", 2);
        final Predicate<Stub> active = stub -> stub instanceof Dynamic d ? d.external : stub.active;
        final Function<String, Map<String, Integer>> parse = data -> {
            this.parses.incrementAndGet();
            return this.stored.get(data);
        };
        final ResolvedEnchantCache<Stub> cache = new ResolvedEnchantCache<>(this.epoch::get, parse,
                stub -> stub.name, active, stub -> stub.getClass() == Stub.class, 64);

        this.registry.publish(List.of(rage));
        final Map<Stub, Integer> stock = cache.get("d", this.registry);
        assertSame(stock, cache.get("d", this.registry), "an all-stock registry still serves the warm shared map");
        assertEquals(1, this.parses.get());

        this.registry.add(dynamic);
        assertEquals(Map.of(rage, 3, dynamic, 2), cache.get("d", this.registry));

        dynamic.external = false;
        assertEquals(Map.of(rage, 3), cache.get("d", this.registry), "no epoch advanced, yet the live answer is used");
        dynamic.external = true;
        assertEquals(Map.of(rage, 3, dynamic, 2), cache.get("d", this.registry));

        this.registry.remove(dynamic);
        final Map<Stub, Integer> again = cache.get("d", this.registry);
        assertEquals(Map.of(rage, 3), again);
        assertSame(again, cache.get("d", this.registry), "once the subclass is gone the generation caches again");
    }

    @Test
    void aFullScopeKeepsResolvingCorrectly() {
        final Stub rage = new Stub("Rage");
        this.registry.publish(List.of(rage));
        for (int i = 0; i < 10; i++) store("d" + i, "Rage", i + 1);
        final ResolvedEnchantCache<Stub> cache = cache(stub -> stub.active, 3);

        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 10; i++) assertEquals(i + 1, cache.get("d" + i, this.registry).get(rage));
        }
    }

    @Test
    void concurrentReadersNeverMakeASetterThatReturnedInvisible() throws Exception {
        final Stub rage = new Stub("Rage");
        final Stub ninja = new Stub("Ninja");
        final Stub extra = new Stub("Extra");
        this.registry.publish(List.of(rage, ninja, extra));
        store("d", "Rage", 3, "Ninja", 2, "Extra", 1);
        final ResolvedEnchantCache<Stub> cache = cache();
        final AtomicBoolean stop = new AtomicBoolean();
        final AtomicInteger bad = new AtomicInteger();
        final ExecutorService readers = Executors.newFixedThreadPool(4);
        final List<Future<?>> running = new ArrayList<>();

        try {
            for (int i = 0; i < 4; i++) {
                running.add(readers.submit(() -> {
                    while (!stop.get()) {
                        final Map<Stub, Integer> seen = cache.get("d", this.registry);
                        // Whatever it overlaps, a result is only ever a subset of the stored enchants.
                        if (seen.size() > 3 || (seen.containsKey(rage) && seen.get(rage) != 3)) bad.incrementAndGet();
                    }
                }));
            }

            for (int i = 0; i < 3000; i++) {
                final boolean on = i % 2 == 0;
                setActive(rage, on);
                assertEquals(on, cache.get("d", this.registry).containsKey(rage), "after setActive returned, iteration " + i);
                if (i % 7 == 0) {
                    rename(ninja, on ? "Ninja" : "Shinobi");
                    assertEquals(on, cache.get("d", this.registry).containsKey(ninja), "after rename returned, iteration " + i);
                }
                if (i % 11 == 0) {
                    // A publish indexes names as they are now, so restore Ninja's before republishing.
                    rename(ninja, "Ninja");
                    this.registry.remove(extra);
                    assertFalse(cache.get("d", this.registry).containsKey(extra), "after remove returned, iteration " + i);
                    this.registry.add(extra);
                    assertTrue(cache.get("d", this.registry).containsKey(extra), "after add returned, iteration " + i);
                }
            }
        } finally {
            stop.set(true);
            for (final Future<?> reader : running) reader.get(10, TimeUnit.SECONDS);
            readers.shutdownNow();
        }

        assertEquals(0, bad.get());
    }

    @Test
    void generationsAreImmutableAndOnlyRealChangesInstallANewOne() {
        final RegistrySnapshot<String> snapshot = new RegistrySnapshot<>(name -> name);
        snapshot.publish(List.of("Alpha"));
        final RegistrySnapshot.Generation<String> first = snapshot.generation();

        assertSame(first, snapshot.generation(), "reading does not change the generation");
        snapshot.remove("Absent");
        assertSame(first, snapshot.generation(), "a remove that removes nothing is not a change");

        snapshot.add("Beta");
        final RegistrySnapshot.Generation<String> second = snapshot.generation();

        assertNotSame(first, second);
        assertEquals(List.of("Alpha"), first.entries(), "the old generation never changes");
        assertNull(first.byName("beta"));
        assertEquals("Beta", second.byName("BETA"));
        assertEquals("Alpha", first.byName("ALPHA"), "a captured generation keeps resolving after the registry moved on");
    }

    @Test
    void setterOrderAndSettingsWiringStayPinned() throws IOException {
        final String enchantment = read("src/main/java/dev/sypherxn/customenchantments/paper/api/objects/CEnchantment.java");

        assertTrue(enchantment.contains("this.name = name;\n        RESOLUTION_EPOCH.incrementAndGet();"),
                "setName writes the field, then advances the epoch");
        assertTrue(enchantment.contains("this.activated = activated;\n        RESOLUTION_EPOCH.incrementAndGet();"),
                "setActivated writes the field, then advances the epoch");

        final String settings = read("src/main/java/dev/sypherxn/customenchantments/paper/controllers/settings/EnchantmentBookSettings.java");
        assertTrue(settings.contains("CEnchantment::resolutionEpoch, this::parseStored, CEnchantment::getName, CEnchantment::isActivated"));
        assertTrue(settings.contains("return resolved == Collections.<CEnchantment, Integer>emptyMap() ? resolved : new HashMap<>(resolved);"),
                "the legacy getter still returns a mutable copy, or the empty singleton it always did");
        assertTrue(settings.contains("return this.resolvedEnchantCache.get(data, this.registry.enchantments());"));

        final String hit = read("src/main/java/dev/sypherxn/customenchantments/paper/api/utils/WeaponHit.java");
        assertFalse(hit.contains("books::getEnchantments"), "hits resolve through the shared immutable accessor");
        assertEquals(3, hit.split("books::getImmutableEnchantments", -1).length - 1);
        assertFalse(hit.contains("copyOf") || hit.contains("new HashMap") || hit.contains("new LinkedHashMap"),
                "the hit never copies the shared map");
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
