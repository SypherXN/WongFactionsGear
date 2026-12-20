package dev.sypherxn.customenchantments.paper.controllers;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shutdown and quit cleanup for boss bars: concurrent storage, stale-UUID null
 * checks, one-save-safe disable teardown and player quit cleanup. Source guards
 * because the controller needs a booted Paper server.
 */
class BossBarShutdownTest {

    private static final String CONTROLLER = "src/main/java/dev/sypherxn/customenchantments/paper/controllers/BossBarController.java";
    private static final String PLUGIN = "src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java";
    private static final String MISC = "src/main/java/dev/sypherxn/customenchantments/paper/listeners/MiscListener.java";

    @Test
    void controllerStoresBarsConcurrentlyAndSkipsStalePlayers() throws IOException {
        final String source = read(CONTROLLER);
        final int removeAll = source.indexOf("public void removeAllBossBars()");
        final String method = source.substring(removeAll);

        assertTrue(source.contains("ConcurrentHashMap<>()"), "boss bars are stored in a concurrent map");
        assertFalse(source.contains("new HashMap<>()"), "no plain HashMap remains");
        assertFalse(method.contains("assert player != null"), "a stale UUID must not assert/NPE");
        assertTrue(method.contains("player == null || !player.isOnline()"), "offline/stale players are skipped");
        assertTrue(method.contains("plugin.getServer().getPlayer(entry.getKey())"));
        assertTrue(method.contains("bossBars.clear()"), "the map is cleared even on teardown failure");
        assertTrue(method.indexOf("finally") > 0, "cleanup is in a finally");
        assertTrue(method.contains("Could not hide a boss bar"), "a single player failure is logged, not fatal");
        assertTrue(source.contains("bossBars.remove(player.getUniqueId())"), "quit removal is atomic");
        assertTrue(source.contains("player.isOnline()"), "quit removal skips offline players");

        assertTrue(source.contains("private BossBar createBossBars("), "creation helper returns the installed bar");
        assertTrue(source.contains("if (!player.isOnline()) return null;"), "creation skips offline players");
        assertTrue(source.contains("final BossBar existing = bossBars.get(uuid);"));
        assertTrue(source.contains("if (existing != null) return existing;"),
                "an already installed bar is returned, not null");
        assertTrue(source.contains("final BossBar previous = bossBars.putIfAbsent(uuid, bossBar);"));
        assertTrue(source.contains("if (previous != null) return previous;"),
                "a putIfAbsent loser returns the winner's bar");
        final int create = source.indexOf("private BossBar createBossBars(");
        final int update = source.indexOf("public void updateBossBar(Player player, Component text, float progress)", create);
        final String createBody = source.substring(create, update);

        assertFalse(createBody.contains("showBossBar"), "the helper does not show; the caller shows once");
        assertEquals(1, occurrences(createBody, "runDelayed(600L)"), "only the winning insertion schedules expiry once");
        assertTrue(createBody.indexOf("if (previous != null) return previous;") < createBody.indexOf("runDelayed(600L)"),
                "the loser returns before scheduling expiry");
        assertTrue(source.contains("BossBar bossBar = bossBars.get(uuid);"),
                "update reads the bar once");
        assertTrue(source.contains("bossBars.computeIfPresent(uuid, (id, current) -> current.name(text).progress(progress))"),
                "update mutates only a currently registered bar");
        assertTrue(source.contains("if (bossBar != null && bossBars.get(uuid) == bossBar && player.isOnline()) player.showBossBar(bossBar);"),
                "update null-checks and verifies current state before showing");

        final int gradual = source.indexOf("public void updateBossBarGradually(", update);
        final String updateBody = source.substring(update, gradual);

        assertFalse(updateBody.contains("hasBossBar(player)"), "update does not double-read state");
        assertFalse(updateBody.contains("getBossBar(player)"), "update does not fetch the bar twice");
        final String gradualBody = source.substring(gradual, source.indexOf("public void removeBossBar(", gradual));

        assertFalse(gradualBody.contains("getBossBar(player)"), "gradual update also reads the bar once");
        assertTrue(gradualBody.contains("bossBars.computeIfPresent(uuid"), "gradual update is one atomic map operation");
        assertFalse(gradualBody.contains("bossBars.replace("), "no mutate/replace race remains");
        assertTrue(gradualBody.contains("return updated.progress(progress);"), "final state is name+progress");
    }

    @Test
    void quitCleansUpThePlayersBossBar() throws IOException {
        final String misc = read(MISC);
        final int quit = misc.indexOf("public void onPlayerQuit(");
        final String method = misc.substring(quit);

        assertTrue(misc.contains("BossBarController bossBarController"));
        assertTrue(method.contains("this.bossBarController.removeBossBar(event.getPlayer())"));
        assertTrue(method.indexOf("removeBossBar(event.getPlayer())") < method.indexOf("unloadCEPlayer(event.getPlayer())"),
                "boss bar is hidden while the player is still online during quit");
    }

    @Test
    void disableCannotSkipOtherCleanupWhenBossBarRemovalThrows() throws IOException {
        final String plugin = read(PLUGIN);
        final int start = plugin.indexOf("private void disableCustomEnchantments()");
        final int end = plugin.indexOf("public Starter getStarter()", start);
        final String method = plugin.substring(start, end);

        assertTrue(start > 0 && end > start);
        assertTrue(method.contains("removeAllBossBars();"));
        assertTrue(method.contains("try {\n                this.bossBarController.removeAllBossBars();\n            } catch (final RuntimeException exception)"));
        assertTrue(method.indexOf("Failed to clear boss bars during disable") > 0);
        assertTrue(method.indexOf("this.bossBarController.removeAllBossBars();") < method.indexOf("this.starter.getNameTagListener().clearAll()"),
                "boss bar cleanup still runs before the remaining teardown");
        assertTrue(method.indexOf("try {\n                this.bossBarController.removeAllBossBars();") < method.indexOf("ProcTest.clear()"),
                "everything after boss bar cleanup remains reachable after a failure");
    }

    private static int occurrences(final String text, final String token) {
        return text.split(java.util.regex.Pattern.quote(token), -1).length - 1;
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);

        if (!Files.exists(direct)) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
