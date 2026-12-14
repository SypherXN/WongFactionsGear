package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ShackleMaterialTest {
    @Test
    void carrierMaterialIsNotAnActivationGate() throws Exception {
        final String source = Files.readString(Path.of("src/main/java/dev/sypherxn/customenchantments/paper/api/utils/ShackleSupport.java"));
        assertFalse(source.contains("isSword("));
        assertFalse(source.contains("canEnchantItem"));
        assertTrue(source.contains("EnchantUtils.isEventActive(CEnchantments.SHACKLE"));
    }
}
