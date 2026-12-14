package dev.sypherxn.customenchantments.paper.enchantments;

import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.projectiles.BlockProjectileSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * An arrow's shooter is a {@code ProjectileSource}: a player, a mob, or a
 * dispenser's {@link BlockProjectileSource}. The last one is not even an
 * {@code Entity}, so the bow stages must never cast it. Unfocus is stored under
 * the victim's UUID by any shooter, so the living-shooter resolution is also what
 * keeps a debuffed mob's own arrows scaled.
 */
class BowShooterResolutionTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void aDispenserShooterIsNotAnEntityAndMustNotThrow() {
        final AbstractArrow arrow = arrow(proxy(BlockProjectileSource.class, Map.of()));

        // The old `(Entity) arrow.getShooter()` threw ClassCastException here.
        assertNull(BowEnchantments.livingShooter(arrow));
    }

    @Test
    void aMobShooterIsALivingShooterEvenWithoutAPlayer() {
        final LivingEntity skeleton = proxy(LivingEntity.class, Map.of());

        assertSame(skeleton, BowEnchantments.livingShooter(arrow(skeleton)),
                "a mob's arrow keeps its shooter, so Unfocus still scales it");
    }

    @Test
    void aPlayerShooterResolvesAsALivingShooter() {
        final Player player = proxy(Player.class, Map.of());

        assertSame(player, BowEnchantments.livingShooter(arrow(player)));
    }

    @Test
    void arrowDamageCastsNoShooterAndUnfocusPrecedesThePlayerGate() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");

        final String damage = method(source, "public void onArrowDamage(");
        assertFalse(damage.contains("(Entity) entityArrow.getShooter()"), "no unchecked shooter cast");
        assertFalse(damage.contains("getShooter()"), "the shared WeaponHit resolver resolves the shooter safely");
        assertTrue(damage.contains("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)"));

        final String modifiers = method(source, "public void onBowDamageModifiers(");
        assertTrue(modifiers.contains("livingShooter(arrow)"), "the gate is a living shooter, not just a player");
        final int unfocus = modifiers.indexOf("HitAccumulator.multiply(event, effect.multiplier())");
        final int resolve = modifiers.indexOf("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)");
        assertTrue(unfocus >= 0 && resolve > unfocus,
                "Unfocus runs for any living shooter, independently of player weapon resolution");
        assertFalse(modifiers.contains("if (!(shooter instanceof Player player)) return;"),
                "mob-shooter Unfocus must not depend on a player-only gate");
    }

    @Test
    void unfocusAndLongbowCheckRegionOwnershipBeforeReadingShooterState() throws IOException {
        final String modifiers = method(read(JAVA + "enchantments/BowEnchantments.java"),
                "public void onBowDamageModifiers(");

        final int arrowOwned = modifiers.indexOf("Bukkit.isOwnedByCurrentRegion(arrow)");
        final int hitOwned = modifiers.indexOf("Bukkit.isOwnedByCurrentRegion(hit)");
        final int shooterRead = modifiers.indexOf("livingShooter(arrow)");
        final int shooterOwned = modifiers.indexOf("Bukkit.isOwnedByCurrentRegion(shooter)");
        final int ignored = modifiers.indexOf("isIgnored(arrow) || isIgnored(shooter) || isIgnored(hit)");
        assertTrue(arrowOwned >= 0 && hitOwned >= 0 && shooterRead > arrowOwned
                && shooterRead > hitOwned, "ownership of the arrow and victim precedes the shooter read");
        assertTrue(shooterOwned > shooterRead && ignored > shooterOwned,
                "shooter ownership precedes ignored-UUID and shooter state reads");
        final int unfocus = modifiers.indexOf("HitAccumulator.multiply(event, effect.multiplier())");
        assertTrue(unfocus > ignored, "Unfocus still scales the hit after the ownership gates");
    }

    private static AbstractArrow arrow(final Object shooter) {
        return proxy(AbstractArrow.class, Map.of("getShooter", shooter));
    }

    private static String method(final String source, final String signature) {
        final int start = source.indexOf(signature);
        assertTrue(start >= 0, "missing method: " + signature);
        return source.substring(start, source.indexOf("\n    }\n", start));
    }

    private static String read(final String path) throws IOException {
        final Path direct = Path.of(path);
        return Files.readString(Files.exists(direct) ? direct : Path.of("paper").resolve(path)).replace("\r\n", "\n");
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
