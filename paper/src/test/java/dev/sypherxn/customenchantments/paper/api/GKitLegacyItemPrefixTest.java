package dev.sypherxn.customenchantments.paper.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GKitLegacyItemPrefixTest {

    @Test
    void legacyItemPrefixIsNormalized() {
        assertEquals("speed 1", CustomManager.normalizeItemString("crazyenchantments:speed 1"));
        assertEquals("speed 1", CustomManager.normalizeItemString("customenchantments:speed 1"));
        assertEquals("speed 1", CustomManager.normalizeItemString("enchantments:speed 1"));
        assertEquals("speed 1, amount:2", CustomManager.normalizeItemString("crazyenchantments:speed 1, amount:2"));
    }
}
