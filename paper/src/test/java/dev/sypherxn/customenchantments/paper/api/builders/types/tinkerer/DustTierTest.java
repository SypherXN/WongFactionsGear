package dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer;

import com.google.gson.Gson;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DustData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DustTierTest {

    @Test
    void dustTiersNormalizeToCanonicalRarityNames() {
        assertEquals("Simple", TinkererManager.normalizeDustTier("simple"));
        assertEquals("Legendary", TinkererManager.normalizeDustTier(" Legendary "));
        assertNull(TinkererManager.normalizeDustTier("mythic"));
        assertNull(TinkererManager.normalizeDustTier(" "));
        assertNull(TinkererManager.normalizeDustTier(null));
    }

    @Test
    void tierBoundDustOnlyMatchesTheSameBookTier() {
        assertTrue(TinkererManager.dustAllowsTier(null, "Simple"), "untiered dust still works on any book");
        assertTrue(TinkererManager.dustAllowsTier("Elite", "elite"));
        assertFalse(TinkererManager.dustAllowsTier("Elite", "Unique"));
        assertFalse(TinkererManager.dustAllowsTier("Elite", null), "an ambiguous book cannot accept tier-bound dust");
    }

    @Test
    void tieredDustPercentStaysInsideFiveToTwentyFive() {
        assertEquals(5, TinkererManager.MIN_TIERED_DUST_PERCENT);
        assertEquals(25, TinkererManager.MAX_TIERED_DUST_PERCENT);
        assertEquals(25, TinkererManager.clampTieredDustPercent(0));
        assertEquals(5, TinkererManager.clampTieredDustPercent(1));
        assertEquals(15, TinkererManager.clampTieredDustPercent(15));
        assertEquals(25, TinkererManager.clampTieredDustPercent(80));
    }

    @Test
    void dustDataKeepsOldDustCompatibleAndStoresTier() {
        final Gson gson = new Gson();
        final DustData old = gson.fromJson(
                "{\"name\":\"Mystery-Dust\",\"min\":30,\"max\":30,\"chance\":5}", DustData.class);

        assertNull(old.getTier());
        assertEquals(1, old.getRollMinimum());

        final DustData oldTinkered = gson.fromJson(
                "{\"name\":\"Mystery-Dust\",\"min\":30,\"max\":30,\"chance\":5,\"rollFromZero\":true}", DustData.class);

        assertEquals(0, oldTinkered.getRollMinimum());

        final DustData tiered = new DustData("Mystery-Dust", 25, 25, 25, true, "Legendary", 5);
        final DustData restored = gson.fromJson(gson.toJson(tiered), DustData.class);

        assertEquals("Legendary", restored.getTier());
        assertEquals(5, restored.getRollMinimum());
        assertEquals(25, restored.getChance());
    }

    @Test
    void tinkererBindsRewardToBookTierAndMysteryDustCarriesItForward() throws IOException {
        final String menu = Files.readString(Path.of(
                "src/main/java/dev/sypherxn/customenchantments/paper/api/builders/types/tinkerer/TinkererMenu.java"));
        final String listener = Files.readString(Path.of(
                "src/main/java/dev/sypherxn/customenchantments/paper/listeners/DustControlListener.java"));
        final String command = Files.readString(Path.of(
                "src/main/java/dev/sypherxn/customenchantments/paper/commands/types/admin/DustCommand.java"));

        assertTrue(menu.contains("Dust.MYSTERY_DUST.getDust("));
        assertTrue(menu.contains("TinkererManager.getBookTier(book)"));
        assertTrue(menu.contains("TinkererManager.MIN_TIERED_DUST_PERCENT"));
        assertTrue(menu.contains("TinkererManager.MAX_TIERED_DUST_PERCENT"));
        assertTrue(listener.contains("TinkererManager.dustAllowsTier(dustData.getTier(), bookTier)"));
        assertTrue(listener.contains("Messages.DUST_TIER_MISMATCH"));
        assertTrue(listener.contains("pickDust().getDust(rolled, 1, false, tier, rollMinimum)"));
        assertTrue(command.contains("TinkererManager.clampTieredDustPercent(percent)"));
        assertTrue(command.contains("dust.getDust(capped, amount, true, tier, min)"));
    }

    @Test
    void dustTierLabelIsColouredFromCategoryIdentity() {
        assertEquals("&7Any", TinkererManager.colorDustTier(null, java.util.List.of()));
        assertEquals("&fElite", TinkererManager.colorDustTier("elite", java.util.List.of()));
        assertEquals("&fmythic", TinkererManager.colorDustTier("mythic", java.util.List.of()));
    }

    @Test
    void bundledDustLoreUsesColouredTierPlaceholder() throws IOException {
        final String config = Files.readString(Path.of("src/main/resources/config.yml"));

        assertFalse(config.contains("Tier: &f%tier%"));
        assertEquals(4, config.split("Tier: %tier%", -1).length - 1);
    }

    @Test
    void mysteryDustCanFailAndHonoursToggles() {
        assertEquals("failed", dev.sypherxn.customenchantments.paper.listeners.DustControlListener
                .chooseMysteryDust(true, true, true, 25, 24, 0));
        assertEquals("success", dev.sypherxn.customenchantments.paper.listeners.DustControlListener
                .chooseMysteryDust(true, true, true, 25, 25, 0));
        assertEquals("destroy", dev.sypherxn.customenchantments.paper.listeners.DustControlListener
                .chooseMysteryDust(true, true, true, 25, 25, 1));
        assertEquals("success", dev.sypherxn.customenchantments.paper.listeners.DustControlListener
                .chooseMysteryDust(true, true, false, 100, 0, 0));
        assertEquals("failed", dev.sypherxn.customenchantments.paper.listeners.DustControlListener
                .chooseMysteryDust(false, false, true, 0, 99, 0));
    }

    @Test
    void bundledDustConfigIncludesFailureChanceAndTieredMysteryName() throws IOException {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());

        assertEquals(25, config.getInt("Settings.Dust.MysteryDust.Fail-Chance"));
        assertTrue(config.getString("Settings.Dust.MysteryDust.Name", "").contains("%tier%"));
        assertFalse(config.getString("Settings.Dust.MysteryDust.Item", "").equalsIgnoreCase(
                config.getString("Settings.Dust.FailedDust.Item", "")), "Mystery and Failed Dust must use different items");
    }

    @Test
    void bundledDustRangesAreFiveToTwentyFive() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());

        for (final String dust : new String[]{"MysteryDust", "SuccessDust", "DestroyDust"}) {
            final String path = "Settings.Dust." + dust + ".PercentRange.";
            assertEquals(5, config.getInt(path + "Min"), dust + " min");
            assertEquals(25, config.getInt(path + "Max"), dust + " max");
        }
    }
}
