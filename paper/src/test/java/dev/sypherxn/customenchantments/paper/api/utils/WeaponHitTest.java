package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.EnchantedArrow;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Trident;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.projectiles.ProjectileSource;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

class WeaponHitTest {

    private static final Entity VICTIM = proxy(Entity.class, Map.of());

    @Test
    void rejectsIndirectCausesAndMismatchedDamagersBeforeWeaponReads() {
        final Player player = proxy(Player.class, Map.of());
        assertRejected(DamageCause.THORNS, player, null);
        assertRejected(DamageCause.ENTITY_EXPLOSION, player, null);
        assertRejected(DamageCause.PROJECTILE, player, null);
        assertRejected(DamageCause.ENTITY_ATTACK, proxy(AbstractArrow.class, Map.of()), null);
        assertRejected(DamageCause.ENTITY_SWEEP_ATTACK, proxy(Entity.class, Map.of()), null);
        assertRejected(DamageCause.PROJECTILE, proxy(Firework.class, Map.of()), null);
        assertRejected(DamageCause.PROJECTILE, proxy(Snowball.class, Map.of()), null);
        assertRejected(DamageCause.PROJECTILE, proxy(AbstractArrow.class, "getShooter",
                proxy(ProjectileSource.class, Map.of())), null);
    }

    @Test
    void unownedParticipantsStopResolutionBeforeLiveReads() {
        final Player player = proxy(Player.class, Map.of());
        final AbstractArrow arrow = proxy(AbstractArrow.class, Map.of());
        assertRejected(DamageCause.ENTITY_ATTACK, player, VICTIM);
        assertRejected(DamageCause.ENTITY_ATTACK, player, player);
        assertRejected(DamageCause.PROJECTILE, arrow, VICTIM);
        assertRejected(DamageCause.PROJECTILE, arrow, arrow);
        assertRejected(DamageCause.PROJECTILE, proxy(AbstractArrow.class, "getShooter", player), player);
    }

    private static void assertRejected(final DamageCause cause, final Entity damager, final Entity unowned) {
        assertNull(WeaponHit.fromDamage(cause, VICTIM, damager, entity -> entity != unowned,
                arrow -> fail("unexpected snapshot read"), weapon -> fail("unexpected enchant read")));
    }

    @Test
    void switchedHandCannotReplaceTheFiredBowOrSupplyAMissingWeapon() {
        // Any getInventory call on this shooter fails, even when the shot has no snapshot.
        final Player shooter = proxy(Player.class, Map.of());
        final ItemStack bow = stack(Material.BOW);
        final AbstractArrow arrow = proxy(AbstractArrow.class, getters("getShooter", shooter, "getWeapon", bow));
        final WeaponHit hit = WeaponHit.fromDamage(DamageCause.PROJECTILE, VICTIM, arrow, entity -> true,
                ignored -> fail("recorded bow takes precedence"), weapon -> Map.of());
        assertSame(bow, hit.weapon());

        final AbstractArrow missing = proxy(AbstractArrow.class, getters("getShooter", shooter, "getWeapon", null));
        assertNull(WeaponHit.fromDamage(DamageCause.PROJECTILE, VICTIM, missing, entity -> true,
                ignored -> null, weapon -> fail("no weapon")));
    }

    @Test
    void swordEnchantReadsTheHeldAxe() {
        assertMeleeWeapon(DamageCause.ENTITY_ATTACK, Material.IRON_AXE, "Execute");
    }

    @Test
    void axeEnchantReadsTheHeldSword() {
        assertMeleeWeapon(DamageCause.ENTITY_SWEEP_ATTACK, Material.IRON_SWORD, "Rekt");
    }

    @Test
    void boomOnAHeldSwordOrAxeIsReadByTheMeleeHit() {
        assertMeleeWeapon(DamageCause.ENTITY_ATTACK, Material.NETHERITE_SWORD, "Boom");
        assertMeleeWeapon(DamageCause.ENTITY_ATTACK, Material.NETHERITE_AXE, "Boom");
        assertMeleeWeapon(DamageCause.ENTITY_ATTACK, Material.BOW, "Boom");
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

        final WeaponHit hit = WeaponHit.fromDamage(DamageCause.PROJECTILE, VICTIM, arrow, entity -> true,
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

        final WeaponHit hit = WeaponHit.fromDamage(DamageCause.PROJECTILE, VICTIM, arrow, entity -> true,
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

        final WeaponHit hit = WeaponHit.fromDamage(DamageCause.PROJECTILE, VICTIM, trident, entity -> true,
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

    private static void assertMeleeWeapon(final DamageCause cause, final Material material, final String storedEnchant) {
        final ItemStack held = stack(material);
        final PlayerInventory inventory = proxy(PlayerInventory.class, "getItemInMainHand", held);
        final Player attacker = proxy(Player.class, "getInventory", inventory);
        // Registry entries need a live plugin. Treat the canonical reader's map as opaque here.
        final Map<CEnchantment, Integer> stored = new HashMap<>();

        final WeaponHit hit = WeaponHit.fromDamage(cause, VICTIM, attacker, entity -> true,
                arrow -> fail("melee must not read snapshots"), item -> {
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
