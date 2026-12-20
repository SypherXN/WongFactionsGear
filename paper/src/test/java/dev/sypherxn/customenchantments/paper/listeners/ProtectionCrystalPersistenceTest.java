package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Protection Crystal saved drops persist in the player's PDC and are consumed once on
 * join/respawn, so leaving on the death screen, a restart or a crash cannot lose or
 * duplicate them. Source guards because the listener/settings need a booted player.
 */
class ProtectionCrystalPersistenceTest {

    private static final String LISTENER = "src/main/java/dev/sypherxn/customenchantments/paper/listeners/ProtectionCrystalListener.java";
    private static final String SETTINGS = "src/main/java/dev/sypherxn/customenchantments/paper/controllers/settings/ProtectionCrystalSettings.java";

    @Test
    void pendingItemsKeyIsAByteArrayOnTheLegacyNamespace() {
        assertEquals("customenchantments:pending_protected_items", DataKeys.pending_protected_items.getNamespacedKey().toString());
        assertEquals(PersistentDataType.BYTE_ARRAY, DataKeys.pending_protected_items.getType());
    }

    @Test
    void settingsPersistItemsAndConsumeThemAtomically() throws IOException {
        final String source = read(SETTINGS);

        assertFalse(source.contains("crystalItems"), "the player PDC is the sole pending-items store");
        assertTrue(source.contains("ItemStack.serializeItemsAsBytes(new ArrayList<>(items))"), "items are serialized for persistence");
        assertTrue(source.contains("player.getPersistentDataContainer().set(key, PersistentDataType.BYTE_ARRAY, data)"),
                "serialized bytes are stored on the player PDC");
        assertTrue(source.contains("player.getPersistentDataContainer().remove(DataKeys.pending_protected_items.getNamespacedKey())"),
                "empty saves and explicit removes clear the PDC key");

        final int read = source.indexOf("public List<ItemStack> readPendingItems(Player player)");
        final int clear = source.indexOf("public void clearPendingItems(Player player)");
        final int methodsEnd = source.indexOf("public boolean isProtectionSuccessful(", clear);
        final String readBody = source.substring(read, clear);
        final String clearBody = source.substring(clear, methodsEnd);

        assertTrue(read > 0 && clear > read && methodsEnd > clear);
        assertTrue(readBody.contains("ItemStack.deserializeItemsFromBytes(data)"), "persisted items are deserialized");
        assertFalse(readBody.contains("player.getPersistentDataContainer().remove(key)"),
                "reading must not remove the PDC key before the items are delivered");
        assertTrue(readBody.contains("leaving them stored"),
                "corrupt deserialization keeps the stored key instead of silently deleting it");
        assertTrue(clearBody.contains("player.getPersistentDataContainer().remove(DataKeys.pending_protected_items.getNamespacedKey())"),
                "clearing removes the persisted key after a successful restore");
        assertFalse(source.contains("clearCachedItems"), "no cache-only quit cleanup remains");
        assertFalse(source.contains("takePendingItems"), "unused consumption helper removed with the cache");
    }

    @Test
    void listenerPersistsOnDeathAndRestoresOnJoinAndRespawn() throws IOException {
        final String source = read(LISTENER);
        final int death = source.indexOf("public void onPlayerDeath(");
        final int join = source.indexOf("public void onPlayerJoin(");
        final int respawn = source.indexOf("public void onPlayerRespawn(");
        final int deathEnd = source.indexOf("@EventHandler", death + 10);
        final String deathBody = source.substring(death, deathEnd);

        assertTrue(source.contains("this.protectionCrystalSettings.addPlayer(player, savedItems);"));
        assertTrue(deathBody.indexOf("this.protectionCrystalSettings.addPlayer(player, savedItems);")
                        < deathBody.indexOf("savedItems.forEach(item -> event.getDrops().remove(item));"),
                "items are persisted before they are removed from the death drops");
        assertTrue(source.contains("if (event.getKeepInventory()) return;"), "keepInventory deaths are untouched");

        assertTrue(join > 0 && respawn > join, "join and respawn both restore");
        assertTrue(source.contains("restorePendingItems(player, player.getLocation())"), "join restores at the player");
        assertTrue(source.contains("restorePendingItems(player, respawnLocation)"), "respawn restores once");
        assertTrue(source.contains("runOnPlayerLater(player, () -> {"), "respawn schedules one tick later");
        assertTrue(source.contains("player.getScheduler().runDelayed(this.plugin, task -> action.run(), null, 1L)"),
                "one-tick respawn work runs on the player's own scheduler");
        assertTrue(source.contains("readPendingItems(player)"), "restore reads without consuming first");
        assertFalse(source.contains("takePendingItems(player)"), "restore clears only after delivery");
        assertTrue(source.contains("player.getInventory().addItem(restored)"));
        assertTrue(source.contains("dropLocation.getWorld().dropItemNaturally(dropLocation, drop)"),
                "leftover restored items are dropped at the player rather than lost");
        assertTrue(source.contains("this.protectionCrystalSettings.addPlayer(player, pending)"),
                "progress/failure rewrites pending items for a later restore");
        assertTrue(source.contains("leaving them pending"), "a failed restore keeps the remaining items instead of losing them");
        assertTrue(source.contains("Lose-Protection-On-Death"), "the lose-protection setting is still honoured");
        assertTrue(source.contains("Settings.ProtectionCrystal.Lose-Protection-On-Death\", true)"),
                "missing config still defaults to losing protection");
        assertTrue(source.contains("this.protectionCrystalSettings.removeProtection(item)"));
        assertFalse(source.contains("onPlayerQuit"), "no cache-only quit cleanup remains");

        assertTrue(source.contains("Bukkit.isOwnedByCurrentRegion(player)"), "Folia ownership is checked before PDC access");
        assertTrue(source.contains("player.getScheduler().run(this.plugin, task -> action.run(), null)"),
                "non-owned join/respawn work is handed to the player's scheduler");
        assertTrue(source.contains("!player.isDead() && player.getHealth() > 0.0")
                        || source.contains("player.isDead() || player.getHealth() <= 0.0"),
                "a join still on the death screen keeps pending items for respawn");
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);

        if (!Files.exists(direct)) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
