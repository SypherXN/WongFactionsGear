package dev.sypherxn.customenchantments.paper.api;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GKitCooldownDataTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void writingCooldownsPreservesUnknownStoredKitsAndOtherPlayers() {
        final YamlConfiguration data = new YamlConfiguration();
        data.set("Players." + PLAYER + ".GKitz.Locked", 100L);
        data.set("Players." + PLAYER + ".GKitz.VIP", 200L);
        data.set("Players." + PLAYER + ".GKitz.Unloaded", 300L);
        data.set("Players." + PLAYER + ".Other", "kept");
        data.set("Players." + OTHER + ".GKitz.Stale", 400L);

        CustomManager.writeStoredGKitCooldowns(data, PLAYER, Map.of("Locked", 150L));

        assertEquals(150L, data.get("Players." + PLAYER + ".GKitz.Locked"), "current cooldown updated");
        assertEquals(200L, data.get("Players." + PLAYER + ".GKitz.VIP"), "unknown stored kit preserved");
        assertEquals(300L, data.get("Players." + PLAYER + ".GKitz.Unloaded"), "unloaded kit preserved");
        assertEquals("kept", data.get("Players." + PLAYER + ".Other"));
        assertEquals(400L, data.get("Players." + OTHER + ".GKitz.Stale"), "other players untouched");
    }

    @Test
    void writingNoCooldownsLeavesStoredSectionAlone() {
        final YamlConfiguration data = new YamlConfiguration();
        data.set("Players." + PLAYER + ".GKitz.Locked", 100L);
        data.set("Players." + OTHER + ".GKitz.Locked", 200L);

        CustomManager.writeStoredGKitCooldowns(data, PLAYER, Map.of());

        assertEquals(100L, data.get("Players." + PLAYER + ".GKitz.Locked"), "write does not wipe unknown/unloaded kits");
        assertEquals(200L, data.get("Players." + OTHER + ".GKitz.Locked"));
    }

    @Test
    void pruningDropsExpiredCooldownsAndEmptySectionsOnly() {
        final YamlConfiguration data = new YamlConfiguration();
        final long now = 10_000L;
        final UUID keepsOther = UUID.fromString("00000000-0000-0000-0000-000000000004");

        data.set("Top", "kept");
        data.set("Players." + PLAYER + ".Other", "kept");
        data.set("Players." + PLAYER + ".GKitz.Future", now + 1L);
        data.set("Players." + PLAYER + ".GKitz.Boundary", now);
        data.set("Players." + PLAYER + ".GKitz.Past", now - 1L);
        data.set("Players." + OTHER + ".GKitz.Expired", now - 500L);
        data.set("Players." + keepsOther + ".Other", "kept");
        data.set("Players." + keepsOther + ".GKitz.Old", now);

        assertEquals(4, CustomManager.pruneExpiredGKitCooldowns(data, now));

        assertEquals(now + 1L, data.get("Players." + PLAYER + ".GKitz.Future"), "future cooldown is kept");
        assertFalse(data.contains("Players." + PLAYER + ".GKitz.Boundary"), "exact expiry is expired");
        assertFalse(data.contains("Players." + PLAYER + ".GKitz.Past"));
        assertTrue(data.contains("Players." + PLAYER + ".GKitz"), "section stays while a future cooldown exists");
        assertEquals("kept", data.get("Players." + PLAYER + ".Other"));
        assertFalse(data.contains("Players." + OTHER), "expired-only player section is removed");
        assertFalse(data.contains("Players." + keepsOther + ".GKitz"), "empty GKitz section is removed");
        assertEquals("kept", data.get("Players." + keepsOther + ".Other"));
        assertEquals("kept", data.get("Top"));

        final YamlConfiguration empty = new YamlConfiguration();
        empty.set("Players." + OTHER + ".GKitz.Expired", now - 1L);
        assertEquals(1, CustomManager.pruneExpiredGKitCooldowns(empty, now));
        assertFalse(empty.contains("Players"), "an empty Players section is removed");
    }

    @Test
    void disableUnloadsAllPlayersWithOneSaveAndSavePrunesExpiredData() throws IOException {
        final Path root = Files.exists(Path.of("src/main/java")) ? Path.of(".") : Path.of("paper");
        final String plugin = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java")).replace("\r\n", "\n");
        final String manager = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/api/CustomManager.java")).replace("\r\n", "\n");

        assertTrue(plugin.contains("manager.unloadAllCEPlayers();"));
        assertFalse(plugin.contains("server.getOnlinePlayers().forEach(manager::unloadCEPlayer)"),
                "disable does not save once per player");

        final int unload = manager.indexOf("public void unloadCEPlayer(Player player)");
        final int batch = manager.indexOf("public void unloadAllCEPlayers()");
        final int reset = manager.indexOf("public void resetGKitCooldown(", batch);
        final String unloadBody = manager.substring(unload, batch);
        final String batchBody = manager.substring(batch, reset);

        assertTrue(unload > 0 && batch > unload, "unloadCEPlayer exists before unloadAllCEPlayers");
        assertTrue(unloadBody.contains("final CEPlayer cePlayer = this.players.get(uuid);"));
        assertTrue(unloadBody.contains("if (cePlayer == null) return;"),
                "a no-op quit for an unloaded player returns before touching data");
        assertTrue(unloadBody.indexOf("if (cePlayer == null) return;") < unloadBody.indexOf("writeCEPlayer("));
        assertTrue(unloadBody.indexOf("if (cePlayer == null) return;") < unloadBody.indexOf("this.dataDirty = true;"));
        assertTrue(unloadBody.indexOf("if (cePlayer == null) return;") < unloadBody.indexOf("saveDataNow()"));
        assertTrue(unloadBody.indexOf("if (cePlayer == null) return;") < unloadBody.indexOf("scheduleDataSave()"));
        assertEquals(1, occurrences(unloadBody, "this.dataDirty = true;"), "dirty only after a real write");

        assertTrue(batch > 0 && reset > batch, "batch unload helper exists before resetGKitCooldown");
        assertTrue(batchBody.contains("synchronized (this.playerDataLock)"));
        assertTrue(batchBody.contains("this.players.clear()"));
        assertTrue(batchBody.contains("writeCEPlayer(data, cePlayer)"));
        assertEquals(1, occurrences(batchBody, "saveDataNow()"), "all players are saved once");
        assertFalse(batchBody.contains("scheduleDataSave()"), "disable does not reschedule a task");

        final int schedule = manager.indexOf("private void scheduleDataSave()");
        final int save = manager.indexOf("private void saveDataNow()");
        final int backup = manager.indexOf("public void backupCEPlayer(", save);
        final String scheduleBody = manager.substring(schedule, save);
        final String saveBody = manager.substring(save, backup);

        assertTrue(schedule > 0 && save > schedule);
        assertTrue(scheduleBody.contains("synchronized (this.playerDataLock)"),
                "save scheduling and handle updates share the data lock");
        assertTrue(scheduleBody.indexOf("synchronized (this.playerDataLock)") < scheduleBody.indexOf("runDelayed("),
                "the pending-task check and assignment are synchronized");
        assertTrue(scheduleBody.contains("if (this.pendingDataSave == scheduled) this.pendingDataSave = null;"),
                "a callback clears only its own pending handle");
        assertTrue(scheduleBody.contains("if (!this.dataDirty) return;"), "nothing is scheduled when clean");

        assertTrue(saveBody.contains("pruneExpiredGKitCooldowns(FileKeys.DATA.getConfiguration(), System.currentTimeMillis())"));
        assertTrue(saveBody.indexOf("pruneExpiredGKitCooldowns(") < saveBody.indexOf("FileKeys.DATA.save()"),
                "expired entries are pruned before the file write");

        final int writer = manager.indexOf("private static void writeCEPlayer(");
        final String writerBody = manager.substring(writer, manager.indexOf("static void writeStoredGKitCooldowns(", writer));

        assertTrue(writerBody.contains("expiryMillis <= nowMillis"), "expired in-memory cooldowns are not written");
        assertTrue(writerBody.indexOf("expiryMillis <= nowMillis") < writerBody.indexOf("cooldowns.put("));
    }

    @Test
    void clearingOneStoredCooldownLeavesOtherKitsAndPlayers() {
        final YamlConfiguration data = new YamlConfiguration();
        data.set("Players." + PLAYER + ".GKitz.Locked", 100L);
        data.set("Players." + PLAYER + ".GKitz.VIP", 200L);
        data.set("Players." + OTHER + ".GKitz.VIP", 300L);

        CustomManager.clearStoredGKitCooldown(data, PLAYER, "VIP");

        assertFalse(data.contains("Players." + PLAYER + ".GKitz.VIP"));
        assertEquals(100L, data.get("Players." + PLAYER + ".GKitz.Locked"));
        assertEquals(300L, data.get("Players." + OTHER + ".GKitz.VIP"));
    }

    private static int occurrences(final String text, final String token) {
        return text.split(java.util.regex.Pattern.quote(token), -1).length - 1;
    }

    @Test
    void resetWiringClearsMemoryAndStoredDataUnderTheLock() throws IOException {
        final Path root = Files.exists(Path.of("src/main/java")) ? Path.of(".") : Path.of("paper");
        final String command = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/commands/types/KitCommand.java")).replace("\r\n", "\n");
        final String manager = Files.readString(root.resolve(
                "src/main/java/dev/sypherxn/customenchantments/paper/api/CustomManager.java")).replace("\r\n", "\n");

        assertTrue(command.contains("this.customManager.resetGKitCooldown(cePlayer.getUuid(), gkit);"));
        assertFalse(command.contains("cePlayer.removeCoolDown(gkit);"), "reset goes through the persisted helper");

        final int reset = manager.indexOf("public void resetGKitCooldown(");
        final int end = manager.indexOf("private void scheduleDataSave()", reset);

        assertTrue(reset > 0 && end > reset, "resetGKitCooldown exists before scheduleDataSave");

        final String resetBody = manager.substring(reset, end);

        assertTrue(resetBody.contains("synchronized (this.playerDataLock)"));
        assertTrue(resetBody.contains("cePlayer.removeCoolDown(kit)"));
        assertTrue(resetBody.contains("clearStoredGKitCooldown(FileKeys.DATA.getConfiguration(), uuid, kit.getName())"));
        assertTrue(resetBody.contains("this.dataDirty = true"));
        assertTrue(resetBody.contains("scheduleDataSave()") && resetBody.contains("saveDataNow()"));

        final int writer = manager.indexOf("private static void writeCEPlayer(");

        assertTrue(writer > 0);
        assertTrue(manager.substring(writer, manager.indexOf("static void writeStoredGKitCooldowns(", writer))
                .contains("writeStoredGKitCooldowns(data, cePlayer.getUuid(), cooldowns)"));
    }
}
