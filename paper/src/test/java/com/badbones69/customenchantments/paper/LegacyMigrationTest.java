package com.badbones69.customenchantments.paper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyMigrationTest {

    @Test
    void migratesLegacyFoldersWhenDataDirMissing(@TempDir Path pluginsDir) throws IOException {
        Path legacyCe = pluginsDir.resolve("CrazyEnchantments");
        Files.createDirectories(legacyCe.resolve("nested"));
        Files.writeString(legacyCe.resolve("config.yml"), "ce-config");
        Files.writeString(legacyCe.resolve("nested").resolve("enchantments.yml"), "enchants");

        Path legacyGearSets = pluginsDir.resolve("GearSets");
        Files.createDirectories(legacyGearSets);
        Files.writeString(legacyGearSets.resolve("sets.yml"), "gear-sets");

        Path legacyDurability = pluginsDir.resolve("DurabilityModifier");
        Files.createDirectories(legacyDurability);
        Files.writeString(legacyDurability.resolve("config.yml"), "durability-config");

        Path dataDir = pluginsDir.resolve("WongFactionsGear");
        LegacyMigration.migrate(pluginsDir, dataDir);

        assertEquals("ce-config", Files.readString(dataDir.resolve("config.yml")));
        assertEquals("enchants", Files.readString(dataDir.resolve("nested").resolve("enchantments.yml")));
        assertEquals("gear-sets", Files.readString(dataDir.resolve("sets.yml")));
        assertEquals("durability-config", Files.readString(dataDir.resolve("durability.yml")));

        // Legacy folders remain intact
        assertTrue(Files.exists(legacyCe.resolve("config.yml")));
        assertTrue(Files.exists(legacyGearSets.resolve("sets.yml")));
        assertTrue(Files.exists(legacyDurability.resolve("config.yml")));
    }

    @Test
    void migratesWhenDataDirExistsButEmptyAndSkipsExistingTargetFiles(@TempDir Path pluginsDir) throws IOException {
        Path legacyCe = pluginsDir.resolve("CrazyEnchantments");
        Files.createDirectories(legacyCe);
        Files.writeString(legacyCe.resolve("sets.yml"), "from-ce");

        Path legacyGearSets = pluginsDir.resolve("GearSets");
        Files.createDirectories(legacyGearSets);
        Files.writeString(legacyGearSets.resolve("sets.yml"), "from-gearsets");

        Path dataDir = pluginsDir.resolve("WongFactionsGear");
        Files.createDirectories(dataDir);

        LegacyMigration.migrate(pluginsDir, dataDir);

        assertEquals("from-ce", Files.readString(dataDir.resolve("sets.yml")));
    }

    @Test
    void skipsMigrationWhenDataDirIsNotEmpty(@TempDir Path pluginsDir) throws IOException {
        Path legacyCe = pluginsDir.resolve("CrazyEnchantments");
        Files.createDirectories(legacyCe);
        Files.writeString(legacyCe.resolve("config.yml"), "legacy-ce");

        Path dataDir = pluginsDir.resolve("WongFactionsGear");
        Files.createDirectories(dataDir);
        Files.writeString(dataDir.resolve("existing.yml"), "keep");

        LegacyMigration.migrate(pluginsDir, dataDir);

        assertFalse(Files.exists(dataDir.resolve("config.yml")));
        assertEquals("keep", Files.readString(dataDir.resolve("existing.yml")));
    }
}
