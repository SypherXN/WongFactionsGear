package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VirtualWeaponEnchantTest {

    private static final Predicate<String> ACTIVE = name -> !name.equals("Disabled");

    private static RegistrySnapshot.Generation<String> registry() {
        final RegistrySnapshot<String> snapshot = new RegistrySnapshot<>(name -> name);
        snapshot.publish(List.of("Ice Aspect", "Lifesteal", "Disabled"));
        return snapshot.generation();
    }

    @Test
    void nothingToAddReturnsTheSharedMapItself() {
        final Map<String, Integer> real = Map.of("Lifesteal", 2);

        assertSame(real, WeaponEnchantProvider.merge(real, null, registry(), ACTIVE));
        assertSame(real, WeaponEnchantProvider.merge(real, Map.of(), registry(), ACTIVE));
    }

    @Test
    void virtualEnchantsMergeWithTheHigherLevelWinningAndLeaveTheRealMapUntouched() {
        final Map<String, Integer> real = Map.of("Lifesteal", 2, "Ice Aspect", 1);

        final Map<String, Integer> merged = WeaponEnchantProvider.merge(real,
                Map.of("ICE_ASPECT", 3, "lifesteal", 1), registry(), ACTIVE);

        assertEquals(3, merged.get("Ice Aspect"), "virtual level above the stored one wins");
        assertEquals(2, merged.get("Lifesteal"), "stored level above the virtual one wins");
        assertEquals(Map.of("Lifesteal", 2, "Ice Aspect", 1), real, "the shared map is never written");
        assertThrows(UnsupportedOperationException.class, () -> merged.put("Lifesteal", 9));
    }

    @Test
    void aVirtualEnchantTheItemLacksIsAddedWithoutTouchingTheItemMap() {
        final Map<String, Integer> real = Collections.emptyMap();

        final Map<String, Integer> merged = WeaponEnchantProvider.merge(real, Map.of("ice aspect", 2), registry(), ACTIVE);

        assertEquals(Map.of("Ice Aspect", 2), merged);
        assertTrue(real.isEmpty());
    }

    @Test
    void sameItemQueriedForTwoHoldersNeverLeaksBetweenThem() {
        final Map<String, Integer> real = Map.of("Lifesteal", 1);

        final Map<String, Integer> first = WeaponEnchantProvider.merge(real, Map.of("Ice Aspect", 2), registry(), ACTIVE);
        final Map<String, Integer> second = WeaponEnchantProvider.merge(real, Map.of(), registry(), ACTIVE);

        assertTrue(first.containsKey("Ice Aspect"));
        assertFalse(second.containsKey("Ice Aspect"));
        assertSame(real, second, "a holder with no bonus sees the untouched shared map");
        assertFalse(real.containsKey("Ice Aspect"));
    }

    @Test
    void unknownInactiveAndMalformedEntriesAreSilentlyIgnored() {
        final Map<String, Integer> real = Map.of("Lifesteal", 1);
        final Map<String, Integer> bonus = new HashMap<>();
        bonus.put("Nope", 3);
        bonus.put("Disabled", 3);
        bonus.put("Ice Aspect", 0);
        bonus.put("Lifesteal", null);
        bonus.put("  ", 2);
        bonus.put(null, 2);

        assertSame(real, WeaponEnchantProvider.merge(real, bonus, registry(), ACTIVE));
    }

    @Test
    void mergedMapAnswersNullProbesAsAbsent() {
        final Map<String, Integer> merged = WeaponEnchantProvider.merge(Map.of(), Map.of("Ice Aspect", 1), registry(), ACTIVE);

        assertFalse(merged.containsKey(null));
        assertEquals(null, merged.get(null));
    }

    @Test
    void customEnchantmentsNeverImportGearSets() throws IOException {
        final Path root = sourceRoot().resolve("dev/sypherxn");

        try (Stream<Path> files = Files.walk(root)) {
            // CustomEnchantments is the one host class that boots the GearSets module; every hook stays decoupled.
            for (final Path file : files.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.getFileName().toString().equals("CustomEnchantments.java")).toList()) {
                assertFalse(Files.readString(file).contains("dev.gearsets"), file + " must stay decoupled from GearSets");
            }
        }
    }

    @Test
    void holderAwareReadsNeverTouchTheItemKeyedCaches() throws IOException {
        final String settings = Files.readString(sourceRoot().resolve(
                "dev/sypherxn/customenchantments/paper/controllers/settings/EnchantmentBookSettings.java")).replace("\r\n", "\n");

        final int start = settings.indexOf("public Map<CEnchantment, Integer> getImmutableEnchantments(@Nullable final Player holder");
        assertTrue(start >= 0, "holder-aware overload exists");
        final int end = settings.indexOf("public List<CEnchantment> getEnchantmentsOnItem", start);
        final String body = settings.substring(start, end);

        assertTrue(body.contains("getImmutableEnchantments(item)"), "item-only map is the fast path");
        assertTrue(body.contains("provider == null"), "no provider means no extra work");
        assertFalse(body.contains("resolvedEnchantCache") || body.contains("parsedEnchantCache"),
                "virtual enchants are never written to the item-keyed caches");
    }

    private static Path sourceRoot() {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve("src/main/java"))) root = root.resolve("paper");

        return root.resolve("src/main/java");
    }
}
