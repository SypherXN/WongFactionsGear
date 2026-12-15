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
    void tieredDustPercentStaysInsideOneToTen() {
        assertEquals(1, TinkererManager.MIN_TIERED_DUST_PERCENT);
        assertEquals(10, TinkererManager.MAX_TIERED_DUST_PERCENT);
        assertEquals(10, TinkererManager.clampTieredDustPercent(0));
        assertEquals(10, TinkererManager.clampTieredDustPercent(-5));
        assertEquals(1, TinkererManager.clampTieredDustPercent(1));
        assertEquals(7, TinkererManager.clampTieredDustPercent(7));
        assertEquals(10, TinkererManager.clampTieredDustPercent(10));
        assertEquals(10, TinkererManager.clampTieredDustPercent(80));
    }

    @Test
    void dustPotencyAndConfiguredRangesStayInsideOneToTen() {
        assertEquals(1, TinkererManager.clampDustPotency(Integer.MIN_VALUE));
        assertEquals(1, TinkererManager.clampDustPotency(0));
        assertEquals(1, TinkererManager.clampDustPotency(1));
        assertEquals(10, TinkererManager.clampDustPotency(10));
        assertEquals(10, TinkererManager.clampDustPotency(25));
        assertEquals(10, TinkererManager.clampDustPotency(Integer.MAX_VALUE));

        assertEquals(5, TinkererManager.clampDustRangeMin(5, 25), "existing 5..25 config stays in range");
        assertEquals(10, TinkererManager.clampDustRangeMax(5, 25), "existing 5..25 config stays in range");
        assertEquals(3, TinkererManager.clampDustRangeMin(3, 7), "a narrower valid range is honoured");
        assertEquals(7, TinkererManager.clampDustRangeMax(3, 7), "a narrower valid range is honoured");
        assertEquals(2, TinkererManager.clampDustRangeMin(7, 2), "inverted bounds are ordered");
        assertEquals(7, TinkererManager.clampDustRangeMax(7, 2), "inverted bounds are ordered");
    }

    @Test
    void issuedDustLoreAndStoredPotencyUseClampedValue() {
        final TinkererManager.DustIssuance issued = TinkererManager.issueDust(
                "Success-Dust", 1, 10, 25, false, null, null);

        assertEquals("10", issued.lorePercent());
        assertEquals(10, issued.data().getChance());

        final TinkererManager.DustIssuance low = TinkererManager.issueDust(
                "Mystery-Dust", 3, 7, 0, true, "Legendary", 1);

        assertEquals("1", low.lorePercent());
        assertEquals(1, low.data().getChance());
        assertEquals(3, low.data().getMin(), "narrower configured range is kept");
        assertEquals(7, low.data().getMax(), "narrower configured range is kept");
        assertEquals("Legendary", low.data().getTier());
    }

    @Test
    void legacyTieredMysterySuppliesFiveToTenBeforeRolling() {
        final TinkererManager.DustRollBounds legacy = TinkererManager.dustRollBounds(25, 5);

        assertEquals(5, legacy.min());
        assertEquals(10, legacy.max());

        final TinkererManager.DustRollBounds untiered = TinkererManager.dustRollBounds(25, 1);
        assertEquals(1, untiered.min());
        assertEquals(10, untiered.max());

        final TinkererManager.DustRollBounds inverted = TinkererManager.dustRollBounds(3, 9);
        assertEquals(3, inverted.min(), "min never exceeds max");
        assertEquals(3, inverted.max());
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
    void bundledDustRangesAreOneToTen() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/config.yml").toFile());

        for (final String dust : new String[]{"MysteryDust", "SuccessDust", "DestroyDust"}) {
            final String path = "Settings.Dust." + dust + ".PercentRange.";
            assertEquals(1, config.getInt(path + "Min"), dust + " min");
            assertEquals(10, config.getInt(path + "Max"), dust + " max");
        }
    }
}
