package dev.sypherxn.customenchantments.paper.api.objects;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CEPlayerCooldownTest {

    @Test
    void cooldownStartsOnFirstCallAndExpiresAtTheExactBoundary() {
        final ConcurrentHashMap<String, Long> cooldowns = new ConcurrentHashMap<>();
        final long now = 10_000L;
        final long expiry = now + 40 * 50L;

        assertFalse(CEPlayer.onCooldown(cooldowns, "Ninja", 40, now), "first proc starts the window");
        assertTrue(CEPlayer.onCooldown(cooldowns, "Ninja", 40, now + 1L), "repeat while active is blocked");
        assertTrue(CEPlayer.onCooldown(cooldowns, "Ninja", 40, expiry - 1L), "one millisecond early is blocked");
        assertEquals(expiry, cooldowns.get("Ninja"), "being blocked never extends the window");

        assertFalse(CEPlayer.onCooldown(cooldowns, "Ninja", 40, expiry), "ready exactly at expiry");
        assertEquals(expiry + 40 * 50L, cooldowns.get("Ninja"), "the new proc starts a fresh window");
        assertTrue(CEPlayer.onCooldown(cooldowns, "Ninja", 40, expiry + 1L), "the fresh window blocks again");
    }

    @Test
    void eachEnchantHasItsOwnCooldown() {
        final ConcurrentHashMap<String, Long> cooldowns = new ConcurrentHashMap<>();

        assertFalse(CEPlayer.onCooldown(cooldowns, "Ninja", 20, 5_000L));
        assertFalse(CEPlayer.onCooldown(cooldowns, "Springs", 20, 5_000L),
                "a different enchant has its own window");
        assertTrue(CEPlayer.onCooldown(cooldowns, "Ninja", 20, 5_001L));
        assertTrue(CEPlayer.onCooldown(cooldowns, "Springs", 20, 5_001L));
    }

    @Test
    void simultaneousProcsClaimTheWindowOnlyOnce() throws Exception {
        final ConcurrentHashMap<String, Long> cooldowns = new ConcurrentHashMap<>();
        final int callers = 8;
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(callers);

        try {
            final List<Future<Boolean>> results = new ArrayList<>();

            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();

                    return CEPlayer.onCooldown(cooldowns, "Haste", 20, 5_000L);
                }));
            }

            start.countDown();

            int started = 0;

            for (final Future<Boolean> result : results) {
                if (!result.get()) started++;
            }

            assertEquals(1, started, "only one concurrent caller starts the cooldown");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void startingACooldownSchedulesNoTask() throws IOException {
        final Path root = Files.exists(Path.of("src/main/java")) ? Path.of(".") : Path.of("paper");
        final String source = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/api/objects/CEPlayer.java")).replace("\r\n", "\n");

        assertTrue(source.contains("private final ConcurrentHashMap<CEnchantments, Long> onCooldown = new ConcurrentHashMap<>();"),
                "cooldown state is a concurrent expiry map");

        final int start = source.indexOf("public boolean onEnchantCooldown(");
        final String cooldownMethods = source.substring(start);

        assertTrue(start > 0, "public onEnchantCooldown signature is kept");
        assertTrue(cooldownMethods.contains("static <E> boolean onCooldown("));
        assertFalse(cooldownMethods.contains("FoliaScheduler"), "no per-proc scheduler task");
        assertFalse(cooldownMethods.contains("runDelayed"), "no delayed removal task");
        assertFalse(cooldownMethods.contains("async_scheduler"), "no async scheduler use");

        assertTrue(cooldownMethods.contains("final Long current = cooldowns.get(enchant);"),
                "unexpired cooldowns take the fast read path");
        assertTrue(cooldownMethods.contains("if (current != null && current > nowMillis) return true;"));
        assertTrue(cooldownMethods.indexOf("cooldowns.get(enchant)") < cooldownMethods.indexOf("cooldowns.compute("),
                "fast path precedes the atomic compute/recheck");
    }

    @Test
    void gkitCooldownsMatchByKitNameAcrossReloadInstances() throws IOException {
        final Path root = Files.exists(Path.of("src/main/java")) ? Path.of(".") : Path.of("paper");
        final String source = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/api/objects/CEPlayer.java")).replace("\r\n", "\n");
        final int canUse = source.indexOf("public boolean canUseGKit(");
        final int cooldown = source.indexOf("public GkitCoolDown getCoolDown(GKitz kit)");
        final int add = source.indexOf("public void addCoolDown(GkitCoolDown gkitCoolDown)");
        final int remove = source.indexOf("public void removeCoolDown(GKitz kit)");

        assertTrue(canUse > 0 && cooldown > canUse && add > cooldown && remove > add);

        final String canUseBody = source.substring(canUse, cooldown);
        final String getBody = source.substring(cooldown, add);

        assertTrue(canUseBody.contains("getCoolDown(kit)"), "canUseGKit uses the name-matched lookup");
        assertTrue(canUseBody.contains("isCoolDownOver()"));
        assertTrue(getBody.contains("equalsIgnoreCase(kit.getName())"), "reload-rebuilt GKitz matches by name");
        assertFalse(getBody.contains("== kit"), "reference equality breaks after reload");
        assertTrue(source.substring(add, remove).contains("equalsIgnoreCase("), "addCoolDown matches by name");
        assertTrue(source.substring(remove).contains("equalsIgnoreCase("), "removeCoolDown matches by name");
    }
}
