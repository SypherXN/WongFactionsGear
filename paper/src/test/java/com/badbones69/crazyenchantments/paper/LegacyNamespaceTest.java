package com.badbones69.crazyenchantments.paper;

import com.badbones69.crazyenchantments.paper.api.enums.pdc.DataKeys;
import dev.durabilitymodifier.ItemTags;
import dev.gearsets.service.GearSetsService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the legacy PDC key namespaces so unified-plugin items stay compatible with existing player gear.
 */
class LegacyNamespaceTest {

    @Test
    void legacyPdcNamespacesArePreserved() {
        assertEquals("crazyenchantments", DataKeys.dust.getNamespacedKey().getNamespace());
        assertEquals("durabilitymodifier", ItemTags.MULTIPLIER.getNamespace());
        assertEquals("durabilitymodifier", ItemTags.MAX_LOSS.getNamespace());

        GearSetsService gearSetsService = new GearSetsService(null, null);
        assertEquals("gearsets", gearSetsService.setKey().getNamespace());
        assertEquals("gearsets", gearSetsService.pieceKey().getNamespace());
    }
}
