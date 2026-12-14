package com.badbones69.customenchantments.paper;

import com.badbones69.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.durabilitymodifier.ItemTags;
import dev.gearsets.service.GearSetsService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the PDC key namespaces: {@code customenchantments} for CE (clean break) and preserved
 * {@code durabilitymodifier}/{@code gearsets} namespaces.
 */
class LegacyNamespaceTest {

    @Test
    void pdcNamespacesMatchExpected() {
        assertEquals("customenchantments", DataKeys.dust.getNamespacedKey().getNamespace());
        assertEquals("durabilitymodifier", ItemTags.MULTIPLIER.getNamespace());
        assertEquals("durabilitymodifier", ItemTags.MAX_LOSS.getNamespace());

        GearSetsService gearSetsService = new GearSetsService(null, null);
        assertEquals("gearsets", gearSetsService.setKey().getNamespace());
        assertEquals("gearsets", gearSetsService.pieceKey().getNamespace());
    }
}
