package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlightStateTest {

    private static final double EPS = 1e-9;

    @Test
    void blightAndCauterizeCoexistUsingTheStrongestActiveReduction() {
        final UUID id = UUID.randomUUID();
        try {
            BlightState.applyBlight(id, 0.35, 5_000L, 1_000L);
            BlightState.applyCauterize(id, 0.50, 3_000L, 1_000L);
            assertEquals(5.0, BlightState.reduced(id, 10.0, 1_500L), EPS); // Cauterize 50% beats Blight 35%

            // Cauterize expires at 4_000; Blight is still running at 35%.
            assertEquals(6.5, BlightState.reduced(id, 10.0, 4_000L), EPS);
        } finally {
            BlightState.clear(id);
        }
    }

    @Test
    void applyingOneSourceNeverErasesTheOther() {
        final UUID id = UUID.randomUUID();
        try {
            BlightState.applyCauterize(id, 0.50, 5_000L, 1_000L);
            BlightState.applyBlight(id, 0.20, 5_000L, 1_000L);
            assertEquals(5.0, BlightState.reduced(id, 10.0, 2_000L), EPS);

            BlightState.applyBlight(id, 0.35, 5_000L, 1_000L);
            BlightState.applyCauterize(id, 0.10, 5_000L, 1_000L);
            assertEquals(6.5, BlightState.reduced(id, 10.0, 2_000L), EPS);
        } finally {
            BlightState.clear(id);
        }
    }

    @Test
    void expiredWindowsRestoreHealingAndClearRemovesBothSources() {
        final UUID id = UUID.randomUUID();
        try {
            BlightState.applyBlight(id, 0.60, 1_000L, 1_000L); // expires 2_000
            BlightState.applyCauterize(id, 0.50, 2_000L, 1_000L); // expires 3_000
            assertEquals(4.0, BlightState.reduced(id, 10.0, 1_500L), EPS);
            assertEquals(5.0, BlightState.reduced(id, 10.0, 2_000L), EPS);
            assertEquals(10.0, BlightState.reduced(id, 10.0, 3_000L), EPS);

            BlightState.applyBlight(id, 0.35, 5_000L, 4_000L);
            BlightState.applyCauterize(id, 0.50, 5_000L, 4_000L);
            BlightState.clear(id);
            assertEquals(10.0, BlightState.reduced(id, 10.0, 5_000L), EPS);
        } finally {
            BlightState.clear(id);
        }
    }

    @Test
    void pruneExpiredRemovesOnlyVictimsWithNoRunningSource() {
        final UUID expired = UUID.randomUUID();
        final UUID runningCauterize = UUID.randomUUID();
        final UUID mixed = UUID.randomUUID();
        try {
            BlightState.applyBlight(expired, 0.35, 1_000L, 1_000L); // passes at 2_000
            BlightState.applyCauterize(runningCauterize, 0.50, 3_000L, 1_000L); // passes at 4_000
            BlightState.applyBlight(mixed, 0.35, 1_000L, 1_000L); // passes at 2_000
            BlightState.applyCauterize(mixed, 0.30, 4_000L, 1_000L); // passes at 5_000

            assertEquals(1, BlightState.pruneExpired(2_000L), "only the fully expired victim is swept");
            assertEquals(10.0, BlightState.reduced(expired, 10.0, 1_500L), EPS,
                    "the swept entry is gone, not merely skipped");
            assertEquals(5.0, BlightState.reduced(runningCauterize, 10.0, 2_000L), EPS,
                    "a running Cauterize entry stays");
            assertEquals(7.0, BlightState.reduced(mixed, 10.0, 2_000L), EPS,
                    "an entry with one source still running stays; only the running Cauterize applies");
            assertEquals(0, BlightState.pruneExpired(2_000L), "nothing active is pruned again");

            assertEquals(1, BlightState.pruneExpired(4_000L), "Cauterize at its exact expiry passes");
            assertEquals(10.0, BlightState.reduced(runningCauterize, 10.0, 3_000L), EPS, "the swept entry is gone");
            assertEquals(0, BlightState.pruneExpired(4_999L), "the mixed victim still has Cauterize running");
            assertEquals(7.0, BlightState.reduced(mixed, 10.0, 4_999L), EPS);
            assertEquals(1, BlightState.pruneExpired(5_000L));
        } finally {
            BlightState.clear(expired);
            BlightState.clear(runningCauterize);
            BlightState.clear(mixed);
        }
    }

    @Test
    void thePluginSweepsExpiredEntriesAndCancelsTheSweepOnDisable() throws IOException {
        final Path root = Files.exists(Path.of("src/main/java")) ? Path.of(".") : Path.of("paper");
        final String plugin = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java")).replace("\r\n", "\n");

        assertTrue(plugin.contains("BlightState.pruneExpired(System.currentTimeMillis())"), "the periodic sweep runs");
        assertTrue(plugin.contains("getGlobalRegionScheduler().runAtFixedRate(this,"), "the sweep uses a Folia-safe global task");
        assertTrue(plugin.contains("server.getGlobalRegionScheduler().cancelTasks(this);"), "disable cancels the sweep");
    }
}
