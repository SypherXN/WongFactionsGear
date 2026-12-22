package dev.sypherxn.customenchantments.paper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compact source-contract regression guards for audit fixes covering areas that
 * require a booted Paper/Folia server or plugin.yml wiring.
 */
class AuditFixesRegressionTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void pluginYmlDeclaresEssentialsSoftdependAndAdminWildcardChildren() throws IOException {
        final String yaml = read("src/main/resources/plugin.yml");
        final int softdepend = yaml.indexOf("softdepend:");
        assertTrue(softdepend >= 0);
        assertTrue(yaml.substring(softdepend).contains("- Essentials"));

        final int admin = yaml.indexOf("customenchantments.admin.*:");
        assertTrue(admin >= 0);
        final String children = yaml.substring(admin, yaml.indexOf("customenchantments.add:", admin) + 40);
        assertTrue(children.contains("customenchantments.add: true"));
        assertTrue(yaml.contains("customenchantments.spawn: true"));
        assertTrue(yaml.contains("customenchantments.reload: true"));
        assertTrue(yaml.contains("customenchantments.book: true"));
        assertTrue(yaml.contains("customenchantments.debug: true"));
    }

    @Test
    void tinkererMenuAccumulatesTotalReturnsFailedPayoutAndDoesNotCacheConfigOrSlots() throws IOException {
        final String source = read(JAVA + "api/builders/types/tinkerer/TinkererMenu.java");

        assertTrue(source.contains("total += TinkererManager.getTotalXP(source, configuration);"));
        assertFalse(source.contains("total = TinkererManager.getTotalXP("));
        assertTrue(source.contains("if (total != 0 && !this.api.tryGiveCurrency(player, currency, total))"));
        assertTrue(source.contains("paidItems.forEach(item -> giveBack(player, item));"));
        assertFalse(source.contains("private final FileConfiguration"));
        assertFalse(source.contains("private FileConfiguration"));
        assertFalse(source.contains("private final Map<Integer, Integer> slots"));
        assertFalse(source.contains("private Map<Integer, Integer> slots"));
    }

    @Test
    void cePlayerAutoEquipChecksOccupiedAndRageFieldsAreVolatile() throws IOException {
        final String source = read(JAVA + "api/objects/CEPlayer.java");

        assertTrue(source.contains("if (isOccupied(equipment.getHelmet())) break;"));
        assertTrue(source.contains("if (isOccupied(equipment.getChestplate())) break;"));
        assertTrue(source.contains("if (isOccupied(equipment.getLeggings())) break;"));
        assertTrue(source.contains("if (isOccupied(equipment.getBoots())) break;"));
        assertTrue(source.contains("private volatile Double rageMultiplier;"));
        assertTrue(source.contains("private volatile ScheduledTask rageTask;"));
    }

    @Test
    void interactListenersGuardHand() throws IOException {
        final String dust = read(JAVA + "listeners/DustControlListener.java");
        assertTrue(dust.contains("if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) return;"));
        assertTrue(dust.contains("openAnyHandDust(player, event, hand == EquipmentSlot.HAND);"));
        assertTrue(read(JAVA + "controllers/LostBookController.java")
                .contains("if (event.getHand() != EquipmentSlot.HAND) return;"));
    }

    @Test
    void scramblerAndKitsManagerPreserveDurabilityAndModelKeys() throws IOException {
        final String scrambler = read(JAVA + "listeners/ScramblerListener.java");
        assertTrue(scrambler.contains("methods.setDurability(clone,"));
        assertTrue(scrambler.contains("Settings.Scrambler.Model.Namespace"));
        assertTrue(scrambler.contains("Settings.Scrambler.Model.Key"));
        assertTrue(scrambler.contains("Settings.Scrambler.GUI.Pointer.Model.Namespace"));
        assertTrue(scrambler.contains("Settings.Scrambler.GUI.Pointer.Model.Key"));

        final String kits = read(JAVA + "api/builders/types/gkitz/KitsManager.java");
        assertTrue(kits.contains(".Back-Item.Right.Model.Key"));
        assertTrue(kits.contains(".Back-Item.Left.Model.Key"));
        assertFalse(kits.contains(".Item.Model.Key"));
    }

    @Test
    void bossBarControllerTracksAndCancelsRemovalTasks() throws IOException {
        final String source = read(JAVA + "controllers/BossBarController.java");

        assertTrue(source.contains("ConcurrentHashMap<UUID, ScheduledTask> removalTasks"));
        assertTrue(source.contains("removalTasks.put(uuid, removal)"));
        assertTrue(source.contains("removalTasks.remove(player.getUniqueId())"));
        assertTrue(source.contains("removalTasks.values().forEach(ScheduledTask::cancel)"));
        assertTrue(source.contains("removalTasks.clear()"));
    }

    @Test
    void methodsHandlesOffHandRemovalDurabilityBreakBlastAndRegionCheck() throws IOException {
        final String source = read(JAVA + "Methods.java");

        assertTrue(source.contains("offHand.setAmount(offHand.getAmount() - amount);"));
        assertTrue(source.contains("if (durability + 1 >= maxDurability)"));
        assertTrue(source.contains("item.setAmount(0);"));
        assertTrue(source.contains("SyntheticHit.damageBlast("));

        final int entityEvent = source.indexOf("public void entityEvent(");
        assertTrue(entityEvent >= 0);
        final String body = source.substring(entityEvent, source.indexOf("\n    }\n", entityEvent));
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(entity)"));
        assertTrue(body.indexOf("Bukkit.isOwnedByCurrentRegion(entity)") < body.indexOf("callEvent("));
    }

    @Test
    void allyManagerAndEnchantmentsAreThreadSafeAndCancelFriendlyTargeting() throws IOException {
        final String manager = read(JAVA + "api/managers/AllyManager.java");
        assertTrue(manager.contains("new CopyOnWriteArrayList<>()"));
        assertTrue(manager.contains("new ConcurrentHashMap<>()"));
        assertFalse(manager.contains("getUniqueId() =="));

        final String enchantments = read(JAVA + "enchantments/AllyEnchantments.java");
        assertFalse(enchantments.contains("getUniqueId() =="));
        final int target = enchantments.indexOf("public void onAllyTarget(EntityTargetEvent event)");
        assertTrue(target >= 0);
        final String body = enchantments.substring(target, enchantments.indexOf("\n    }\n", target));
        assertTrue(body.contains("playerTarget.getUniqueId().equals(allyMob.getOwner().getUniqueId())"));
        assertTrue(body.contains("this.support.isFriendly(allyMob.getOwner(), playerTarget)"));
        assertTrue(body.contains("event.setCancelled(true);"));
        assertTrue(enchantments.contains("entry.getValue() <= now"));
    }

    @Test
    void supportCommandLifecycleManagerBookSettingsAndMigrateFixesRemainWired() throws IOException {
        final String support = read(JAVA + "support/SupportUtils.java");
        assertTrue(support.contains("unregisterTerritorySupport();"));
        assertTrue(support.contains("vanish != null ? vanish : new GenericVanishSupport()"));

        final String command = read(JAVA + "commands/types/admin/EnchantCommand.java");
        assertTrue(command.contains("this.server.getRegionScheduler().execute("));

        final String plugin = read(JAVA + "CustomEnchantments.java");
        assertTrue(plugin.contains("this.pluginManager.registerEvents(new KitsMenu.KitsListener(), this);"));
        assertTrue(plugin.contains("this.metrics.shutdown();"));

        final String customManager = read(JAVA + "api/CustomManager.java");
        assertTrue(customManager.contains("ThreadLocalRandom.current()"));
        assertTrue(customManager.contains("private volatile int rageMaxLevel;"));
        assertTrue(customManager.contains("private volatile double rageIncrement;"));

        final String bookSettings = read(JAVA + "controllers/settings/EnchantmentBookSettings.java");
        assertTrue(bookSettings.contains("stored == null ? null : stored.getLevel(enchant.getName())"));
        assertTrue(bookSettings.contains("if (hadKey) {"));

        final String migrate = read(JAVA + "api/MigrateManager.java");
        assertTrue(migrate.indexOf("firstFile.renameTo(secondFile)") < migrate.indexOf("TINKER.set(\"Settings.Tinker-Version\", tinkerVersion)"));
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);
        if (!Files.exists(direct)) root = root.resolve("paper");
        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
