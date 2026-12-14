package dev.sypherxn.customenchantments.paper.api.objects;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnchantedArrowTest {

    @Test
    void snapshotOwnsDefensiveCopiesOfTheBowAndEnchantmentMap() {
        final boolean[] cloned = {false};
        final ItemStack bow = bow(cloned);
        final Map<CEnchantment, Integer> source = new HashMap<>();
        source.put(null, 5);

        final EnchantedArrow snapshot = new EnchantedArrow(null, bow, source);

        assertTrue(cloned[0], "the bow item is cloned when the snapshot is built");
        assertNotSame(bow, snapshot.bow());
        assertNotSame(source, snapshot.enchantments());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.enchantments().clear(),
                "later callers cannot mutate the snapshot map");

        source.clear();
        assertEquals(5, snapshot.enchantments().get(null), "the snapshot kept its own copy");
        assertEquals(Material.BOW, snapshot.bow().getType());
    }

    private static ItemStack bow(final boolean[] cloned) {
        return new ItemStack() {
            @Override
            public Material getType() {
                return Material.BOW;
            }

            @Override
            public boolean isEmpty() {
                return false;
            }

            @Override
            public ItemStack clone() {
                cloned[0] = true;
                return bow(new boolean[1]);
            }
        };
    }
}
