package dev.sypherxn.customenchantments.paper.enchantments;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Restricting an enchant's carrier material belongs to book application only.
 * Activation reads the stored enchants for the item that actually did the work;
 * only mechanic/data guards remain (block broken, wear to repair, mcMMO skill family).
 */
class ActivationMaterialGateTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void toolAndUtilityConsumersNeverGateActivationOnCarrierMaterial() throws IOException {
        final String tools = read("enchantments/ToolEnchantments.java");
        assertFalse(tools.contains("canEnchantItem"));
        assertFalse(tools.contains("EnchantMaterialRules"));
        assertFalse(tools.contains("getType()"));
        assertTrue(tools.contains("EnchantUtils.isEventActive(enchant, player, item, enchantments)"));
        assertTrue(tools.contains("return magnet != null && this.enchantmentBookSettings.getEnchantments(item).containsKey(magnet);"));

        final String picks = read("enchantments/PickaxeEnchantments.java");
        assertFalse(picks.contains("canEnchantItem"));
        assertTrue(picks.contains("enchantments.containsKey(enchantment)"));
        assertTrue(picks.contains("EnchantUtils.isEventActive(CEnchantments.OBSIDIAN_DESTROYER"));

        final String armor = read("tasks/processors/ArmorProcessor.java");
        assertFalse(armor.contains("canEnchantItem"));
        assertFalse(armor.contains("EnchantMaterialRules"));
        assertTrue(armor.contains("if (armorDurability <= 0) return;"), "Hell Forged still needs damage to repair");

        final String mcmmo = read("listeners/McMMOExperienceListener.java");
        assertFalse(mcmmo.contains("canEnchantItem"));
        assertFalse(mcmmo.contains("EnchantMaterialRules"));
        assertFalse(mcmmo.contains("isTrainingWeapon"));
        assertTrue(mcmmo.contains("McMMOXpLogic.isSkillingSkill(skillName)"));
        assertTrue(mcmmo.contains("McMMOXpLogic.isTrainingSkill(skillName)"));

        final String autoSell = read("api/utils/AutoSellSupport.java");
        assertFalse(autoSell.contains("canEnchantItem"));
        assertTrue(autoSell.contains("if (level < 1) return;"));
        assertTrue(autoSell.contains("EnchantUtils.isEventActive(CEnchantments.AUTO_SELL"));
    }

    @Test
    void deathCreditReadersUseTheKillersItemWithoutMaterialGates() throws IOException {
        for (final String file : new String[]{"enchantments/SwordEnchantments.java", "enchantments/AxeEnchantments.java",
                "enchantments/ArmorEnchantments.java"}) {
            final String source = read(file);
            assertFalse(source.contains("canEnchantItem"), file);
            assertFalse(source.contains("EnchantMaterialRules"), file);
        }

        final String sword = read("enchantments/SwordEnchantments.java");
        final String headless = between(sword, "public void onPlayerDeath(", "private void revengeOnAllyDeath(");
        assertTrue(headless.contains("this.enchantmentBookSettings.getEnchantments(damager, item)"));
        assertTrue(headless.contains("EnchantUtils.isEventActive(CEnchantments.HEADLESS"));
        final String kills = between(sword, "public void onEntityDeath(", "private void runOnOwner(");
        for (final String enchant : new String[]{"INQUISITIVE", "BOUNTY", "HEADLESS", "CHARGE"}) {
            assertTrue(kills.contains("CEnchantments." + enchant), "death credit missing: " + enchant);
        }

        final String axe = read("enchantments/AxeEnchantments.java");
        final String decapitation = between(axe, "public void onPlayerDeath(", "private void removeBadPotions(");
        assertTrue(decapitation.contains("this.enchantmentBookSettings.getEnchantments(damager, item)"));
        assertTrue(decapitation.contains("CEnchantments.DECAPITATION"));

        final String armor = read("enchantments/ArmorEnchantments.java");
        final String death = between(armor, "public void onPlayerDeath(PlayerDeathEvent event)", "public void onPlayerFallDamage(");
        assertTrue(death.contains("this.enchantmentBookSettings.getEnchantments(item)"));
        assertTrue(death.contains("CEnchantments.SELFDESTRUCT"));
        assertTrue(death.contains("CEnchantments.RECOVER"));
    }

    private static String read(final String relative) throws IOException {
        return Files.readString(Path.of(JAVA + relative)).replace("\r\n", "\n");
    }

    private static String between(final String source, final String start, final String end) {
        final int from = source.indexOf(start);
        assertTrue(from >= 0, start);
        final int to = source.indexOf(end, from + start.length());
        assertTrue(to >= 0, end);
        return source.substring(from, to);
    }
}
