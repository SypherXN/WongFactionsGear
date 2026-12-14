package com.badbones69.customenchantments.paper.api.utils;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ShackleMaterialTest {
    @Test
    void onlySwordsPassTheRuntimeMaterialGuard() throws Exception {
        assertTrue(ShackleSupport.isSword(Material.WOODEN_SWORD));
        assertTrue(ShackleSupport.isSword(Material.COPPER_SWORD));
        assertTrue(ShackleSupport.isSword(Material.NETHERITE_SWORD));
        for (Material material : new Material[]{Material.IRON_AXE, Material.BOW, Material.CROSSBOW, Material.TRIDENT, Material.MACE}) {
            assertFalse(ShackleSupport.isSword(material));
        }
        final String source = Files.readString(Path.of("src/main/java/com/badbones69/customenchantments/paper/api/utils/ShackleSupport.java"));
        assertTrue(source.contains("isSword(weapon.getType())"));
        assertTrue(source.contains("shackle.canEnchantItem(weapon)"));
    }
}
