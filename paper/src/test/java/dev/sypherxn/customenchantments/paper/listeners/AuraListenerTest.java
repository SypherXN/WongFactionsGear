package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuraListenerTest {

    private record Dispatched(UUID sender, UUID target, String enchantment, int level) {}

    private static final String[] AURA_ENUM_CONSTANTS = {
            "BLIZZARD", "ACIDRAIN", "SANDSTORM", "RADIANT", "INTIMIDATE"
    };

    private static List<String> canonicalAuraNamesFromEnum() throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        Path file = root.resolve("src/main/java/dev/sypherxn/customenchantments/paper/api/enums/CEnchantments.java");
        if (!Files.exists(file)) {
            file = root.resolve("paper/src/main/java/dev/sypherxn/customenchantments/paper/api/enums/CEnchantments.java");
        }
        final String source = Files.readString(file);
        final List<String> names = new ArrayList<>(AURA_ENUM_CONSTANTS.length);
        for (final String constant : AURA_ENUM_CONSTANTS) {
            final Matcher matcher = Pattern.compile("\\b" + constant + "\\(\"([^\"]+)\"").matcher(source);
            assertTrue(matcher.find(), "Missing enum constant " + constant + " in CEnchantments.java");
            names.add(matcher.group(1));
        }
        return names;
    }

    @Test
    void emptyCacheSkipsNearbyScanSettingsAndEquipment() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final AtomicInteger nearbyCalls = new AtomicInteger();
        final AtomicInteger equipmentCalls = new AtomicInteger();
        final AtomicInteger settingsCalls = new AtomicInteger();
        final List<Dispatched> events = new ArrayList<>();

        final Player mover = fakePlayer(UUID.randomUUID(), radius -> {
            nearbyCalls.incrementAndGet();
            return List.of();
        }, equipmentCalls);

        AuraListener.dispatchMove(
                cache,
                mover,
                new Location(null, 0, 64, 0),
                new Location(null, 1, 64, 0),
                () -> {
                    settingsCalls.incrementAndGet();
                    return settings(Map.of("Blizzard", 4.0));
                },
                (a, b) -> true,
                aura -> true,
                (s, t, e, l) -> events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l))
        );

        assertEquals(0, nearbyCalls.get(), "empty aura cache must not query nearby entities");
        assertEquals(0, settingsCalls.get(), "empty aura cache must not fork tuning settings");
        assertEquals(0, equipmentCalls.get(), "move must never read equipment");
        assertTrue(events.isEmpty());
    }

    @Test
    void sameBlockMoveExitsBeforeScanning() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID moverId = UUID.randomUUID();
        AuraListener.updatePlayerAuras(cache, moverId, List.of(new AuraListener.WornAura("Blizzard", 2)));

        final AtomicInteger nearbyCalls = new AtomicInteger();
        final AtomicInteger equipmentCalls = new AtomicInteger();
        final Player mover = fakePlayer(moverId, radius -> {
            nearbyCalls.incrementAndGet();
            return List.of();
        }, equipmentCalls);

        AuraListener.dispatchMove(
                cache,
                mover,
                new Location(null, 5.1, 64.0, 5.2),
                new Location(null, 5.9, 64.9, 5.8),
                () -> settings(Map.of("Blizzard", 4.0)),
                (a, b) -> true,
                aura -> true,
                (s, t, e, l) -> {}
        );

        assertEquals(0, nearbyCalls.get());
        assertEquals(0, equipmentCalls.get());
    }

    @Test
    void bidirectionalOrderDuplicatesAllFiveCanonicalAurasAndNoEquipmentReads() throws IOException {
        final List<String> canonical = canonicalAuraNamesFromEnum();
        assertEquals(List.of("Blizzard", "Acid Rain", "Sand Storm", "Radiant", "Intimidate"), canonical);

        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID moverId = UUID.randomUUID();
        final UUID nearId = UUID.randomUUID();
        final UUID farId = UUID.randomUUID();

        // Mover wears duplicate Blizzard across two armor slots (feet-to-head order) + Intimidate.
        AuraListener.updatePlayerAuras(cache, moverId, List.of(
                new AuraListener.WornAura("Blizzard", 1),
                new AuraListener.WornAura("Intimidate", 2),
                new AuraListener.WornAura("Blizzard", 3)
        ));
        // Nearby player wears Radiant (short radius), Acid Rain (max radius), and Sand Storm (short radius).
        AuraListener.updatePlayerAuras(cache, nearId, List.of(
                new AuraListener.WornAura("Radiant", 1),
                new AuraListener.WornAura("Acid Rain", 2),
                new AuraListener.WornAura("Sand Storm", 4)
        ));
        // Far player wears Acid Rain, outside Radiant/Intimidate/Sand Storm short radius.
        AuraListener.updatePlayerAuras(cache, farId, List.of(
                new AuraListener.WornAura("Acid Rain", 1)
        ));

        final AtomicInteger moverEquipmentCalls = new AtomicInteger();
        final AtomicInteger otherEquipmentCalls = new AtomicInteger();
        final Map<Double, Integer> queriesByRadius = new HashMap<>();

        final Player near = fakePlayer(nearId, r -> List.of(), otherEquipmentCalls);
        final Player far = fakePlayer(farId, r -> List.of(), otherEquipmentCalls);
        final Player sameUuidAsMover = fakePlayer(moverId, r -> List.of(), otherEquipmentCalls);
        final Entity nonPlayer = (Entity) Proxy.newProxyInstance(
                Entity.class.getClassLoader(),
                new Class<?>[]{Entity.class},
                (proxy, method, args) -> { throw new AssertionError("Non-player inspected: " + method.getName()); }
        );
        final Player mover = fakePlayer(moverId, radius -> {
            queriesByRadius.merge(radius, 1, Integer::sum);
            return radius >= 6.0 ? List.of(sameUuidAsMover, near, nonPlayer, far)
                    : List.of(nonPlayer, near, sameUuidAsMover);
        }, moverEquipmentCalls);

        final List<Dispatched> events = new ArrayList<>();
        final ForkEnchantSettings cfg = settings(Map.of(
                "Blizzard", 6.0,
                "Acid Rain", 6.0,
                "Sand Storm", 3.0,
                "Intimidate", 3.0,
                "Radiant", 3.0
        ));

        AuraListener.dispatchMove(
                cache,
                mover,
                new Location(null, 0, 64, 0),
                new Location(null, 1, 64, 0),
                () -> cfg,
                (a, b) -> true,
                aura -> true,
                (s, t, e, l) -> events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l))
        );

        assertEquals(0, moverEquipmentCalls.get(), "mover equipment must not be read on move");
        assertEquals(0, otherEquipmentCalls.get(), "other equipment must not be read on move");
        assertEquals(Map.of(6.0, 1, 3.0, 1), queriesByRadius, "each distinct radius should be queried once lazily");

        assertEquals(List.of(
                // Mover -> others first, in worn feet-to-head order.
                new Dispatched(moverId, nearId, "Blizzard", 1),
                new Dispatched(moverId, farId, "Blizzard", 1),
                new Dispatched(moverId, nearId, "Intimidate", 2),
                new Dispatched(moverId, nearId, "Blizzard", 3),
                new Dispatched(moverId, farId, "Blizzard", 3),
                // Others -> mover second, in nearby order then worn feet-to-head order.
                new Dispatched(nearId, moverId, "Radiant", 1),
                new Dispatched(nearId, moverId, "Acid Rain", 2),
                new Dispatched(nearId, moverId, "Sand Storm", 4),
                new Dispatched(farId, moverId, "Acid Rain", 1)
        ), events);
    }

    @Test
    void nonAuraMoverStillTriggersCachedNearbyAuraWithoutReadingEquipment() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID moverId = UUID.randomUUID();
        final UUID wearerId = UUID.randomUUID();
        AuraListener.updatePlayerAuras(cache, wearerId, List.of(new AuraListener.WornAura("Sand Storm", 2)));

        final AtomicInteger equipmentCalls = new AtomicInteger();
        final Player wearer = fakePlayer(wearerId, r -> List.of(), equipmentCalls);
        final Player mover = fakePlayer(moverId, r -> List.of(wearer), equipmentCalls);
        final List<Dispatched> events = new ArrayList<>();

        AuraListener.dispatchMove(
                cache,
                mover,
                new Location(null, 0, 64, 0),
                new Location(null, 1, 64, 0),
                () -> settings(Map.of("Sand Storm", 5.0)),
                (a, b) -> true,
                aura -> true,
                (s, t, e, l) -> events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l))
        );

        assertEquals(0, equipmentCalls.get());
        assertEquals(List.of(new Dispatched(wearerId, moverId, "Sand Storm", 2)), events);
    }

    @Test
    void activeGuardAndOwnershipRecheckAtEmissionFilterDispatches() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID moverId = UUID.randomUUID();
        final UUID ownedId = UUID.randomUUID();
        final UUID movedOutId = UUID.randomUUID();

        AuraListener.updatePlayerAuras(cache, moverId, List.of(
                new AuraListener.WornAura("Blizzard", 2),
                new AuraListener.WornAura("Radiant", 1)
        ));
        AuraListener.updatePlayerAuras(cache, movedOutId, List.of(new AuraListener.WornAura("Acid Rain", 3)));

        final AtomicInteger equipmentCalls = new AtomicInteger();
        final AtomicInteger nearbyCalls = new AtomicInteger();
        final Player owned = fakePlayer(ownedId, r -> List.of(), equipmentCalls);
        final Player movedOut = fakePlayer(movedOutId, r -> List.of(), equipmentCalls);
        final Player mover = fakePlayer(moverId, r -> {
            nearbyCalls.incrementAndGet();
            return List.of(owned, movedOut);
        }, equipmentCalls);

        final List<Dispatched> events = new ArrayList<>();
        final ForkEnchantSettings cfg = settings(Map.of("Blizzard", 5.0, "Radiant", 5.0, "Acid Rain", 5.0));

        // Unowned mover skips nearby scan completely.
        AuraListener.dispatchMove(
                cache,
                mover,
                new Location(null, 0, 64, 0),
                new Location(null, 1, 64, 0),
                () -> cfg,
                (sender, target) -> false,
                aura -> true,
                (s, t, e, l) -> events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l))
        );
        assertEquals(0, nearbyCalls.get());
        assertTrue(events.isEmpty());

        // Simulate an earlier AuraActiveEvent moving `movedOut` off the current region mid-dispatch.
        final AtomicBoolean movedOutStillOwned = new AtomicBoolean(true);
        AuraListener.dispatchMove(
                cache,
                mover,
                new Location(null, 0, 64, 0),
                new Location(null, 1, 64, 0),
                () -> cfg,
                (sender, target) -> movedOutStillOwned.get()
                        || (!movedOutId.equals(sender.getUniqueId()) && !movedOutId.equals(target.getUniqueId())),
                aura -> !"Radiant".equals(aura),
                (s, t, e, l) -> {
                    events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l));
                    movedOutStillOwned.set(false);
                }
        );

        assertEquals(1, nearbyCalls.get());
        assertEquals(List.of(new Dispatched(moverId, ownedId, "Blizzard", 2)), events,
                "participant moved off-region by an earlier event must not receive subsequent dispatches");
    }

    @Test
    void rawCollectionPreservesFeetToHeadDuplicatesAndSkipsNonAuras() {
        final org.bukkit.inventory.ItemStack boots = fakeItem(false);
        final org.bukkit.inventory.ItemStack empty = fakeItem(true);
        final org.bukkit.inventory.ItemStack chest = fakeItem(false);
        final org.bukkit.inventory.ItemStack helm = fakeItem(false);

        final Map<org.bukkit.inventory.ItemStack, Map<String, Integer>> stored = new java.util.IdentityHashMap<>();
        stored.put(boots, Map.of("Blizzard", 1, "Overload", 3));
        stored.put(chest, Map.of("Acid Rain", 2));
        stored.put(helm, Map.of("Blizzard", 4, "AcidRain", 2)); // wrong spacing must be ignored

        final java.util.Set<String> canonical = java.util.Set.of("Blizzard", "Acid Rain", "Sand Storm", "Radiant", "Intimidate");
        final List<AuraListener.WornAura> collected = AuraListener.collectWornAuras(
                new org.bukkit.inventory.ItemStack[]{boots, empty, chest, helm},
                canonical::contains,
                stored::get
        );

        assertEquals(List.of(
                new AuraListener.WornAura("Blizzard", 1),
                new AuraListener.WornAura("Acid Rain", 2),
                new AuraListener.WornAura("Blizzard", 4)
        ), collected);
    }

    @Test
    void activationChangeAppliesImmediatelyToCachedRawSnapshot() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID moverId = UUID.randomUUID();
        final UUID targetId = UUID.randomUUID();
        AuraListener.updatePlayerAuras(cache, moverId, List.of(new AuraListener.WornAura("Acid Rain", 3)));

        final AtomicInteger equipmentCalls = new AtomicInteger();
        final Player target = fakePlayer(targetId, r -> List.of(), equipmentCalls);
        final Player mover = fakePlayer(moverId, r -> List.of(target), equipmentCalls);
        final ForkEnchantSettings cfg = settings(Map.of("Acid Rain", 5.0));
        final AtomicBoolean active = new AtomicBoolean(false);
        final List<Dispatched> events = new ArrayList<>();

        // Inactive at first: cached raw entry is skipped.
        AuraListener.dispatchMove(cache, mover, new Location(null, 0, 64, 0), new Location(null, 1, 64, 0),
                () -> cfg, (a, b) -> true, name -> active.get(),
                (s, t, e, l) -> events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l)));
        assertTrue(events.isEmpty());

        // Activated outside reload: same cached snapshot fires immediately without reading equipment.
        active.set(true);
        AuraListener.dispatchMove(cache, mover, new Location(null, 1, 64, 0), new Location(null, 2, 64, 0),
                () -> cfg, (a, b) -> true, name -> active.get(),
                (s, t, e, l) -> events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l)));
        assertEquals(0, equipmentCalls.get());
        assertEquals(List.of(new Dispatched(moverId, targetId, "Acid Rain", 3)), events);
    }

    @Test
    void moverLosingOwnershipMidDispatchSkipsSubsequentRangeQuery() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID moverId = UUID.randomUUID();
        final UUID targetId = UUID.randomUUID();
        AuraListener.updatePlayerAuras(cache, moverId, List.of(
                new AuraListener.WornAura("Blizzard", 1),
                new AuraListener.WornAura("Radiant", 2)
        ));

        final AtomicInteger equipmentCalls = new AtomicInteger();
        final AtomicInteger nearbyCalls = new AtomicInteger();
        final Player target = fakePlayer(targetId, r -> List.of(), equipmentCalls);
        final Player mover = fakePlayer(moverId, r -> {
            nearbyCalls.incrementAndGet();
            return List.of(target);
        }, equipmentCalls);
        final ForkEnchantSettings cfg = settings(Map.of("Blizzard", 6.0, "Radiant", 3.0));
        final AtomicBoolean moverOwned = new AtomicBoolean(true);
        final List<Dispatched> events = new ArrayList<>();

        AuraListener.dispatchMove(cache, mover, new Location(null, 0, 64, 0), new Location(null, 1, 64, 0),
                () -> cfg,
                (sender, receiver) -> moverOwned.get(),
                name -> true,
                (s, t, e, l) -> {
                    events.add(new Dispatched(s.getUniqueId(), t.getUniqueId(), e, l));
                    moverOwned.set(false);
                });

        assertEquals(1, nearbyCalls.get(), "must not run a second range query after mover loses ownership");
        assertEquals(List.of(new Dispatched(moverId, targetId, "Blizzard", 1)), events);
    }

    @Test
    void emptyUpdateRemovesWearer() {
        final Map<UUID, List<AuraListener.WornAura>> cache = new ConcurrentHashMap<>();
        final UUID id = UUID.randomUUID();

        AuraListener.updatePlayerAuras(cache, id, List.of(new AuraListener.WornAura("Blizzard", 1)));
        assertEquals(1, cache.get(id).size());

        AuraListener.updatePlayerAuras(cache, id, List.of());
        assertNull(cache.get(id));
    }

    private static ForkEnchantSettings settings(final Map<String, Double> radii) {
        final Map<String, ForkEnchantSettings.Aura> auras = new HashMap<>(radii.size());
        double max = 0.0;
        for (final Map.Entry<String, Double> entry : radii.entrySet()) {
            final double radius = entry.getValue();
            auras.put(entry.getKey(), new ForkEnchantSettings.Aura(radius, 40, 0, false));
            if (radius > max) max = radius;
        }
        return new ForkEnchantSettings(
                Map.copyOf(auras), max,
                null, null, null, null, null, 0, null, null, 0, null,
                null, 0, null, 0, null, 0, null, 0, 0, 0, null, null,
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null
        );
    }

    private static org.bukkit.inventory.ItemStack fakeItem(final boolean empty) {
        return new org.bukkit.inventory.ItemStack() {
            @Override
            public boolean isEmpty() {
                return empty;
            }
        };
    }

    private static Player fakePlayer(final UUID id,
                                     final java.util.function.DoubleFunction<List<Entity>> nearby,
                                     final AtomicInteger equipmentCalls) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getNearbyEntities" -> nearby.apply(((Number) args[0]).doubleValue());
                    case "getEquipment" -> {
                        equipmentCalls.incrementAndGet();
                        throw new AssertionError("getEquipment must not be called on move");
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> id.hashCode();
                    case "toString" -> "FakePlayer(" + id + ")";
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
    }
}
