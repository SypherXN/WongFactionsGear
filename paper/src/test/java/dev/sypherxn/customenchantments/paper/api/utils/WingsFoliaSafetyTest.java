package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wings' nearby-enemy check must stay on the owning region: nearby players in another
 * region are skipped, and the cloud ticker emits particles through each player's own
 * scheduler. Source guard, matching the project's listener/scheduler guard style.
 */
class WingsFoliaSafetyTest {

    private static final String WINGS = "src/main/java/dev/sypherxn/customenchantments/paper/api/utils/WingsUtils.java";

    @Test
    void enemyCheckSkipsPlayersOwnedByAnotherRegionBeforeAnyAccess() throws IOException {
        final String source = read(WINGS);
        final int canFly = source.indexOf("public static boolean canFly(");
        final String method = source.substring(canFly, source.indexOf("private static List<Player>", canFly) > 0
                ? source.indexOf("private static List<Player>", canFly) : source.length());

        assertTrue(canFly > 0);
        assertTrue(method.contains("Bukkit.isOwnedByCurrentRegion(player)"), "the player must be owned before the scan");
        assertTrue(method.contains("Bukkit.isOwnedByCurrentRegion(target)"), "nearby players in another region are skipped");
        assertTrue(method.indexOf("Bukkit.isOwnedByCurrentRegion(target)") < method.indexOf("target.hasLineOfSight(player)"),
                "ownership is checked before line-of-sight/state reads");
        assertTrue(method.indexOf("Bukkit.isOwnedByCurrentRegion(target)") < method.indexOf("target.setFlying("),
                "ownership is checked before mutating the enemy");
        assertTrue(method.indexOf("Bukkit.isOwnedByCurrentRegion(player)") < method.indexOf("player.setFlying("),
                "ownership is checked before mutating the wearer");

        assertTrue(source.contains("for (final Entity entity : player.getNearbyEntities(radius, radius, radius))"),
                "iterates nearby entities directly without an intermediate players list");
        assertFalse(source.contains("getNearbyPlayers("), "no per-call List allocation");
        assertFalse(source.contains("ArrayList"), "no per-call List allocation");
        assertFalse(source.contains("assert "), "no stale-state assertions");
    }

    @Test
    void cloudTickerStillRunsPlayerParticlesOnThePlayerScheduler() throws IOException {
        final String source = read(WINGS);
        final int start = source.indexOf("public static void startWings()");
        final int checkArmor = source.indexOf("public static void checkArmor(");
        final String ticker = source.substring(start, checkArmor);

        assertTrue(start > 0 && checkArmor > start);
        assertTrue(ticker.contains("if (!wingsManager.isCloudsEnabled()) return;"));
        assertTrue(ticker.contains("player.getScheduler().run(plugin"));
        assertTrue(ticker.contains("player.getWorld().spawnParticle("));
        assertTrue(ticker.contains("wingsManager.removeFlyingPlayer(uuid)"), "stale offline UUIDs are cleaned");
        assertFalse(ticker.contains("getNearbyEntities"), "the ticker does not scan nearby entities");
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);

        if (!Files.exists(direct)) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
