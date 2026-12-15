package dev.sypherxn.customenchantments.paper;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * One-time copy of legacy standalone plugin data folders into the unified plugin data folder.
 * Never deletes or modifies the legacy folders.
 */
public final class LegacyMigration {

    private static final String LEGACY_ENCHANTMENTS_FOLDER = "CrazyEnchantments";

    private LegacyMigration() {
    }

    public static void run(JavaPlugin plugin) {
        File dataFolder = plugin.getDataFolder();
        File pluginsFolder = dataFolder.getParentFile();
        if (pluginsFolder == null) {
            return;
        }
        try {
            migrate(pluginsFolder.toPath(), dataFolder.toPath(), plugin.getLogger());
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Failed to migrate legacy plugin data", ex);
        }
    }

    static void migrate(Path pluginsDir, Path dataDir) throws IOException {
        migrate(pluginsDir, dataDir, null);
    }

    static void migrate(Path pluginsDir, Path dataDir, Logger logger) throws IOException {
        if (Files.exists(dataDir)) {
            if (!Files.isDirectory(dataDir)) {
                return;
            }
            try (Stream<Path> entries = Files.list(dataDir)) {
                if (entries.findAny().isPresent()) {
                    return;
                }
            }
        }

        Path legacyCe = pluginsDir.resolve(LEGACY_ENCHANTMENTS_FOLDER);
        if (Files.isDirectory(legacyCe)) {
            copyDirectory(legacyCe, dataDir);
            if (logger != null) {
                logger.info("Migrated legacy enchantment data folder to " + dataDir.getFileName());
            }
        }

        Path legacySets = pluginsDir.resolve("GearSets").resolve("sets.yml");
        if (Files.isRegularFile(legacySets)) {
            Files.createDirectories(dataDir);
            Path targetSets = dataDir.resolve("sets.yml");
            if (!Files.exists(targetSets)) {
                Files.copy(legacySets, targetSets);
                if (logger != null) {
                    logger.info("Migrated legacy GearSets/sets.yml to " + dataDir.getFileName() + "/sets.yml");
                }
            }
        }

        Path legacyDurability = pluginsDir.resolve("DurabilityModifier").resolve("config.yml");
        if (Files.isRegularFile(legacyDurability)) {
            Files.createDirectories(dataDir);
            Path targetDurability = dataDir.resolve("durability.yml");
            if (!Files.exists(targetDurability)) {
                Files.copy(legacyDurability, targetDurability);
                if (logger != null) {
                    logger.info("Migrated legacy DurabilityModifier/config.yml to " + dataDir.getFileName() + "/durability.yml");
                }
            }
        }
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path dest = target.resolve(source.relativize(file));
                if (!Files.exists(dest)) {
                    Files.copy(file, dest);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
