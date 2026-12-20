package dev.sypherxn.customenchantments.paper.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reload safety: static lookup maps are published by atomic snapshot swap, scroll/dust
 * loads are not duplicated, and reloading online players keeps their live CEPlayer.
 * Source guards because these enum and manager classes need a booted plugin.
 */
class ReloadSafetyTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void managerLoadsScrollsAndDustOnlyOnce() throws IOException {
        final String source = read(JAVA + "api/CustomManager.java");

        assertEquals(1, occurrences(source, "Scrolls.loadScrolls();"), "one scroll load per reload");
        assertEquals(1, occurrences(source, "Dust.loadDust();"), "one dust load per reload");
        assertTrue(source.indexOf("Scrolls.loadScrolls();") < source.indexOf("ShopOption.loadShopOptions();"),
                "scrolls load before shop options use their builders");
        assertTrue(source.indexOf("Dust.loadDust();") < source.indexOf("ShopOption.loadShopOptions();"),
                "dust loads before shop options use their builders");
    }

    @Test
    void reloadKeepsAlreadyLoadedPlayers() throws IOException {
        final String source = read(JAVA + "api/CustomManager.java");
        final int start = source.indexOf("public void loadCEPlayer(Player player)");
        final int end = source.indexOf("public void unloadCEPlayer(", start);
        final String method = source.substring(start, end);

        assertTrue(start > 0 && end > start);
        assertTrue(method.contains("if (getCEPlayer(uuid).isPresent()) return;"),
                "an existing CEPlayer is kept across reload");
        assertTrue(method.indexOf("getCEPlayer(uuid).isPresent()") < method.indexOf("new CEPlayer(uuid"),
                "the check happens before constructing a replacement");
        assertTrue(method.contains("addCEPlayer(uuid, new CEPlayer(uuid, gkitCoolDowns));"),
                "only a missing player is initialized from stored data");
    }

    @Test
    void reloadBacksUpPlayersBeforeReloading() throws IOException {
        final String command = read(JAVA + "commands/types/admin/ReloadCommand.java");

        assertTrue(command.indexOf("backupOnlinePlayers()") < command.indexOf("customManager.load()"),
                "live player data is backed up before the manager reloads");
    }

    @Test
    void dustAndScrollsSwapImmutableSnapshotsInsteadOfClearing() throws IOException {
        final String dust = read(JAVA + "api/enums/Dust.java");
        final String scrolls = read(JAVA + "api/enums/Scrolls.java");

        assertTrue(dust.contains("private static volatile Map<Dust, DustType> dustTypes = Map.of();"));
        assertTrue(dust.contains("private record DustType(ItemBuilder itemBuilder, int min, int max) {}"),
                "builder and percent range publish together as one immutable entry");
        assertTrue(dust.contains("dustTypes = Map.copyOf(next);"), "the whole map swaps once");
        assertTrue(dust.contains("final Map<Dust, DustType> next = new EnumMap<>(Dust.class);"));
        assertFalse(dust.contains("private volatile int max;") || dust.contains("private volatile int min;"),
                "no separate volatile range fields remain");
        assertTrue(dust.contains("final DustType type = dustTypes.get(this);"), "getDust reads one snapshot");
        assertTrue(dust.contains("return createDust(rollPercent(type.min(), type.max()), amount, false, null, null, type);"),
                "a range roll and its issuance use the same snapshot");
        assertFalse(dust.contains("itemBuilderDust.clear()"), "no in-place clear during reload");
        assertFalse(dust.contains("HashMap"), "no mutable shared map");

        assertTrue(scrolls.contains("private static volatile Map<Scrolls, ItemBuilder> itemBuilderScrolls = Map.of();"));
        assertTrue(scrolls.contains("itemBuilderScrolls = Map.copyOf(next);"));
        assertTrue(scrolls.contains("final Map<Scrolls, ItemBuilder> next = new EnumMap<>(Scrolls.class);"));
        assertTrue(scrolls.contains("new ItemBuilder(itemBuilderScrolls.get(this)).setAmount(amount).build();"),
                "scroll amounts copy the shared builder before setAmount");
        assertFalse(scrolls.contains("itemBuilderScrolls.clear()"), "no in-place clear during reload");
        assertFalse(scrolls.contains("HashMap"), "no mutable shared map");
    }

    @Test
    void sharedItemBuildersAreCopiedBeforeAmountMutation() throws IOException {
        final String protection = read(JAVA + "controllers/settings/ProtectionCrystalSettings.java");
        final String scrambler = read(JAVA + "listeners/ScramblerListener.java");

        assertTrue(protection.contains("new ItemBuilder(this.crystal).setAmount(amount).build()"),
                "protection crystal amounts copy the shared builder");
        assertTrue(scrambler.contains("new ItemBuilder(this.scramblerItem).setAmount(amount).build()"),
                "scrambler amounts copy the shared builder");
    }

    @Test
    void shopOptionsAndMenuTypesSwapSnapshotsAndKeepOldOptionsOnFailure() throws IOException {
        final String shop = read(JAVA + "api/enums/ShopOption.java");
        final String menu = read(JAVA + "api/builders/types/MenuManager.java");

        assertTrue(shop.contains("private static volatile Map<ShopOption, Option> shopOptions = Map.of();"));
        assertTrue(shop.contains("shopOptions = Map.copyOf(next);"));
        assertTrue(shop.contains("final Map<ShopOption, Option> next = new EnumMap<>(ShopOption.class);"));
        assertFalse(shop.contains("shopOptions.clear()"), "no in-place clear during reload");
        assertFalse(shop.contains("HashMap"), "no mutable shared map");
        assertTrue(shop.contains("final Option old = previous.get(shopOption);"), "a failed option keeps its prior value");
        assertTrue(shop.contains("next.put(shopOption, old != null ? old : fallbackOption());"),
                "a first-load failure gets a non-null fallback option");
        assertTrue(shop.contains("return option != null ? option : fallbackOption();"),
                "getters remain non-null if an option is absent");

        assertTrue(menu.contains("private static volatile List<EnchantmentType> enchantmentTypes = List.of();"));
        assertTrue(menu.contains("enchantmentTypes = List.copyOf(next);"));
        assertTrue(menu.contains("enchantmentTypes = List.of();"), "a missing Types section swaps to empty safely");
        assertFalse(menu.contains("enchantmentTypes.clear()"), "no in-place clear during reload");
        assertFalse(menu.contains("enchantmentTypes.add("), "new types are built off-thread before publication");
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
