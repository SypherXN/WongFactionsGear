package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SprintLockTest {

    @Test
    void lockKeepsTheLongerWindowAndIsPerPlayer() {
        final SprintLock lock = new SprintLock();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();

        lock.lockUntil(first, 1_000L);
        lock.lockUntil(first, 400L);
        assertTrue(lock.isLocked(first, 999L), "a shorter overlap must not shorten the existing lock");
        assertFalse(lock.isLocked(first, 1_000L), "sprint is allowed again at the exact deadline");
        assertFalse(lock.isLocked(second, 100L), "another player has no lock");

        lock.lockUntil(first, 2_000L);
        lock.lockUntil(first, 1_500L);
        assertTrue(lock.isLocked(first, 1_999L));
        assertFalse(lock.isLocked(first, 2_000L), "expiry cleaned the entry; an earlier lock cannot come back");
        lock.lockUntil(first, 500L);
        assertFalse(lock.isLocked(first, 600L));
    }

    @Test
    void pruneDropsExpiredEntriesAndKeepsActiveOnes() {
        final SprintLock lock = new SprintLock();
        final UUID active = UUID.randomUUID();
        final UUID expired = UUID.randomUUID();

        lock.lockUntil(active, 1_000L);
        lock.lockUntil(expired, 100L);
        lock.prune(100L);
        assertTrue(lock.isLocked(active, 999L), "prune must keep an active lock");

        lock.lockUntil(expired, 50L);
        assertFalse(lock.isLocked(expired, 60L), "the expired entry was removed, so a past deadline cannot resurrect");
    }

    @Test
    void concurrentExtensionAndPruneNeverLoseTheLongerLock() throws Exception {
        final SprintLock lock = new SprintLock();
        try (var executor = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 50; round++) {
                final UUID player = UUID.randomUUID();
                lock.lockUntil(player, 100L);
                final Future<?> extend = executor.submit(() -> {
                    for (int i = 0; i < 200; i++) lock.lockUntil(player, 300L + i);
                });
                final Future<?> prune = executor.submit(() -> {
                    for (int i = 0; i < 200; i++) lock.prune(200L);
                });
                extend.get(5, SECONDS);
                prune.get(5, SECONDS);
                assertTrue(lock.isLocked(player, 200L), "the longer extension survived a concurrent prune");
            }
        }
    }

    @Test
    void lockUsesAtomicMergeAndConditionalRemoval() throws IOException {
        final String source = read("src/main/java/dev/sypherxn/customenchantments/paper/api/utils/SprintLock.java");

        assertTrue(source.contains("this.lockedUntil.merge(player, untilMillis, Math::max);"),
                "overlap keeps the longer expiry atomically");
        assertTrue(source.contains("this.lockedUntil.remove(id, until);"),
                "cleanup removes only the expired value it observed");
        assertFalse(source.contains("values().removeIf"), "cleanup cannot race an extension by value view");
        assertTrue(source.contains("computeIfPresent"), "the toggle expiry check is atomic per player");
    }

    @Test
    void tetherAndTrapShareOnePluginScopedLockAndOneToggleHandler() throws IOException {
        final String starter = read("src/main/java/dev/sypherxn/customenchantments/paper/Starter.java");
        final String plugin = read("src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java");
        final String bow = read("src/main/java/dev/sypherxn/customenchantments/paper/enchantments/BowEnchantments.java");
        final String sword = read("src/main/java/dev/sypherxn/customenchantments/paper/enchantments/SwordEnchantments.java");
        final String lock = read("src/main/java/dev/sypherxn/customenchantments/paper/api/utils/SprintLock.java");

        assertTrue(starter.contains("private final SprintLock sprintLock = new SprintLock();"),
                "the plugin-scoped Starter owns the one lock");
        assertTrue(starter.contains("public SprintLock getSprintLock()"));
        assertTrue(plugin.contains("this.pluginManager.registerEvents(this.starter.getSprintLock(), this);"),
                "the shared toggle handler is registered once");
        assertEquals(1, count(plugin, "this.starter.getSprintLock()"));
        assertFalse(plugin.contains("new SprintLock("), "the plugin has only one lock instance");

        assertTrue(bow.contains("private final SprintLock sprintLock = this.starter.getSprintLock();"));
        assertTrue(sword.contains("private final SprintLock sprintLock = this.starter.getSprintLock();"));
        assertTrue(bow.contains("this.sprintLock.lockUntil(player.getUniqueId(), nowMillis() + ticks * 50L);"),
                "Tether keeps its configured re-sprint lock through the shared owner");
        assertTrue(bow.contains("this.sprintLock.prune(now);"), "Tether's existing cleanup prunes the shared lock");
        assertTrue(sword.contains("this.sprintLock.lockUntil(trapVictim.getUniqueId()"),
                "Trap shares the same lock");

        for (final String other : new String[]{starter, plugin, bow, sword}) {
            assertFalse(other.contains("PlayerToggleSprintEvent"), "one toggle handler only");
            assertFalse(other.contains("onSprintToggle"), "one toggle handler only");
        }
        assertTrue(lock.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                        + "    public void onSprintToggle(final PlayerToggleSprintEvent event)"));
        assertFalse(bow.contains("tetherSprintBlockedUntil"), "Tether's private map is removed");
    }

    private static int count(final String source, final String needle) {
        int found = 0;

        for (int at = source.indexOf(needle); at >= 0; at = source.indexOf(needle, at + needle.length())) found++;

        return found;
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
