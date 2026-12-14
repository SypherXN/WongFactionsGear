package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.EnchantedArrow;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

class WeaponHitTest {

    @Test
    void swordEnchantReadsTheHeldAxe() {
        assertMeleeWeapon(Material.IRON_AXE, "Execute");
    }

    @Test
    void axeEnchantReadsTheHeldSword() {
        assertMeleeWeapon(Material.IRON_SWORD, "Rekt");
    }

    @Test
    void missingPlayerDamagerDoesNotReadEnchants() {
        final Entity nonPlayer = proxy(Entity.class, "", null);

        assertNull(WeaponHit.meleeAttacker(nonPlayer));
        assertNull(WeaponHit.melee(nonPlayer, item -> fail("must not read enchants without a player")));
        assertNull(WeaponHit.melee(null, item -> fail("must not read enchants without a damager")));
    }

    @Test
    void projectileReadsTheRecordedWeaponWithoutAMaterialGate() {
        final ItemStack crossbow = stack(Material.CROSSBOW);
        final Player shooter = proxy(Player.class, "", null);
        final AbstractArrow arrow = proxy(AbstractArrow.class, getters(
                "getShooter", shooter,
                "getWeapon", crossbow));
        final Map<CEnchantment, Integer> stored = new HashMap<>();

        final WeaponHit hit = WeaponHit.arrow(arrow,
                ignored -> fail("recorded weapon must not fall back to the snapshot"),
                weapon -> {
                    assertSame(crossbow, weapon, "read the arrow's recorded crossbow");
                    return stored;
                });

        assertSame(shooter, hit.attacker());
        assertSame(crossbow, hit.weapon());
        assertEquals(WeaponHit.Delivery.ARROW, hit.delivery());
        assertSame(stored, hit.enchantments());
    }

    @Test
    void projectileFallsBackToTheShotSnapshotWeapon() {
        final Player shooter = proxy(Player.class, "", null);
        final ItemStack empty = emptyStack();
        final AbstractArrow arrow = proxy(AbstractArrow.class, getters(
                "getShooter", shooter,
                "getWeapon", empty));
        final ItemStack snapshotBow = stack(Material.BOW);
        final EnchantedArrow snapshot = new EnchantedArrow(null, snapshotBow, Map.of());
        final Map<CEnchantment, Integer> stored = new HashMap<>();

        final WeaponHit hit = WeaponHit.arrow(arrow,
                tracked -> snapshot,
                weapon -> {
                    assertEquals(Material.BOW, weapon.getType(), "use the snapshot bow");
                    return stored;
                });

        assertSame(shooter, hit.attacker());
        assertSame(snapshot.bow(), hit.weapon());
        assertEquals(WeaponHit.Delivery.ARROW, hit.delivery());
    }

    @Test
    void tridentUsesItsItemStackAndTridentDelivery() {
        final ItemStack tridentStack = stack(Material.TRIDENT);
        final Player shooter = proxy(Player.class, "", null);
        final Trident trident = proxy(Trident.class, getters(
                "getShooter", shooter,
                "getWeapon", emptyStack(),
                "getItemStack", tridentStack));
        final Map<CEnchantment, Integer> stored = new HashMap<>();

        final WeaponHit hit = WeaponHit.arrow(trident,
                ignored -> fail("trident item stack is the recorded weapon"),
                weapon -> {
                    assertSame(tridentStack, weapon);
                    return stored;
                });

        assertEquals(WeaponHit.Delivery.TRIDENT, hit.delivery());
        assertSame(tridentStack, hit.weapon());
    }

    @Test
    void missingShooterOrWeaponDoesNotReadEnchants() {
        final AbstractArrow noShooter = proxy(AbstractArrow.class, getters(
                "getShooter", null,
                "getWeapon", stack(Material.BOW)));
        final AbstractArrow noWeapon = proxy(AbstractArrow.class, getters(
                "getShooter", proxy(Player.class, "", null),
                "getWeapon", emptyStack()));

        assertNull(WeaponHit.arrow(noShooter,
                ignored -> fail("no shooter must not read a snapshot"),
                weapon -> fail("no shooter must not read enchants")));
        assertNull(WeaponHit.arrow(noWeapon,
                ignored -> null,
                weapon -> fail("no weapon must not read enchants")));
        assertNull(WeaponHit.arrow(null,
                ignored -> fail("no projectile must not read a snapshot"),
                weapon -> fail("no projectile must not read enchants")));
    }

    private static void assertMeleeWeapon(final Material material, final String storedEnchant) {
        final ItemStack held = stack(material);
        final PlayerInventory inventory = proxy(PlayerInventory.class, "getItemInMainHand", held);
        final Player attacker = proxy(Player.class, "getInventory", inventory);
        // Registry entries need a live plugin. Treat the canonical reader's map as opaque here.
        final Map<CEnchantment, Integer> stored = new HashMap<>();

        final WeaponHit hit = WeaponHit.melee(attacker, item -> {
            assertSame(held, item, "read " + storedEnchant + " from the actual main-hand item");
            return stored;
        });

        assertSame(attacker, hit.attacker());
        assertSame(held, hit.weapon());
        assertEquals(WeaponHit.Delivery.MELEE, hit.delivery());
        assertSame(stored, hit.enchantments(), "pass the stored enchants through without applying material rules");
    }

    private static ItemStack stack(final Material material) {
        return new ItemStack() {
            @Override
            public Material getType() {
                return material;
            }

            @Override
            public boolean isEmpty() {
                return false;
            }

            @Override
            public ItemStack clone() {
                return stack(material);
            }
        };
    }

    private static ItemStack emptyStack() {
        return new ItemStack() {
            @Override
            public Material getType() {
                return Material.AIR;
            }

            @Override
            public boolean isEmpty() {
                return true;
            }
        };
    }

    private static <T> T proxy(final Class<T> type, final String getter, final Object value) {
        if (getter == null || getter.isEmpty()) return proxy(type, Map.of());
        return proxy(type, getters(getter, value));
    }

    private static Map<String, Object> getters(final Object... entries) {
        final Map<String, Object> map = new HashMap<>();
        for (int i = 0; i + 1 < entries.length; i += 2) map.put((String) entries[i], entries[i + 1]);
        return map;
    }

    private static <T> T proxy(final Class<T> type, final Map<String, Object> getters) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    if (getters.containsKey(method.getName())) return getters.get(method.getName());
                    if (method.getName().equals("toString")) return type.getSimpleName() + "Proxy";
                    if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName().equals("equals")) return proxy == args[0];
                    return fail("unexpected call: " + method.getName());
                }));
    }
}
