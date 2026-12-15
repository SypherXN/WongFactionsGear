package dev.sypherxn.customenchantments.paper.api.managers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopManagerSlotTest {

    @Test
    void nineSlotGuiValidatesZeroBasedShopItemIndexes() {
        // Configured 1-based slot 1 -> index 0; slots 0 and 10 -> indexes -1 and 9.
        assertTrue(ShopManager.isValidSlot(1 - 1, 9));
        assertFalse(ShopManager.isValidSlot(0 - 1, 9));
        assertFalse(ShopManager.isValidSlot(10 - 1, 9));

        assertTrue(ShopManager.isValidSlot(0, 9));
        assertTrue(ShopManager.isValidSlot(8, 9));
        assertFalse(ShopManager.isValidSlot(-1, 9));
        assertFalse(ShopManager.isValidSlot(9, 9));
    }
}
