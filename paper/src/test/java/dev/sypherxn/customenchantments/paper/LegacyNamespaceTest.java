package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.durabilitymodifier.ItemTags;
import dev.gearsets.service.GearSetsService;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the PDC key namespaces: {@code customenchantments} for CE (clean break) and preserved
 * {@code durabilitymodifier}/{@code gearsets} namespaces.
 */
class LegacyNamespaceTest {

    @Test
    void pdcNamespacesMatchExpected() {
        assertEquals("customenchantments:custom_dust", DataKeys.dust.getNamespacedKey().toString());
        assertEquals("customenchantments:customenchants", DataKeys.enchantments.getNamespacedKey().toString());
        assertEquals("customenchantments:custom_scroll", DataKeys.scroll.getNamespacedKey().toString());
        assertEquals("durabilitymodifier", ItemTags.MULTIPLIER.getNamespace());
        assertEquals("durabilitymodifier", ItemTags.MAX_LOSS.getNamespace());

        GearSetsService gearSetsService = new GearSetsService(null, null);
        assertEquals("gearsets", gearSetsService.setKey().getNamespace());
        assertEquals("gearsets", gearSetsService.pieceKey().getNamespace());
        assertEquals("gearsets", gearSetsService.weaponKey().getNamespace());
    }

    @Test
    void pluginDescriptorUsesTheRenamedEntrypointAndAliases() throws IOException {
        final Map<?, ?> descriptor = new Yaml().load(Files.readString(Path.of("src/main/resources/plugin.yml")));

        assertEquals(CustomEnchantments.class.getName(), descriptor.get("main"));
        assertEquals(List.of("CustomEnchantments", "GearSets", "DurabilityModifier", "StrengthModifier"),
                descriptor.get("provides"));
    }
}
