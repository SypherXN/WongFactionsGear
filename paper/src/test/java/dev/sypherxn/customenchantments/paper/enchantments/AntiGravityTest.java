package dev.sypherxn.customenchantments.paper.enchantments;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Anti Gravity is meant to be the stronger boots jump: Springs I/II/III apply Jump Boost
 * I/II/III, while Anti Gravity I/II/III apply Jump Boost III/IV/V (starting two levels
 * higher and reaching the same Jump Boost as Springs III at level I). Listener behaviour
 * is guarded by reading the source as text, in the style of ArmorDefensiveLogicTest. No
 * Bukkit server is loaded.
 */
class AntiGravityTest {

    private static final String MANAGER = "src/main/java/dev/sypherxn/customenchantments/paper/api/CustomManager.java";

    private static final String ARMOR = "src/main/java/dev/sypherxn/customenchantments/paper/enchantments/ArmorEnchantments.java";

    private static final String ENCHANTMENTS_YML = "src/main/resources/Enchantments.yml";

    @Test
    void antiGravityStartsAtTheSameJumpBoostAsSpringsThree() throws IOException {
        final String manager = read(MANAGER);
        final int springs = jumpOffset(manager, "SPRINGS");
        final int antiGravity = jumpOffset(manager, "ANTIGRAVITY");

        assertEquals(0, ArmorEnchantments.wornBoostAmplifier(1, springs), "Springs I is Jump Boost I");
        assertEquals(2, ArmorEnchantments.wornBoostAmplifier(3, springs), "Springs III is Jump Boost III");
        assertEquals(2, ArmorEnchantments.wornBoostAmplifier(1, antiGravity), "Anti Gravity I is Jump Boost III");
        assertEquals(3, ArmorEnchantments.wornBoostAmplifier(2, antiGravity), "Anti Gravity II is Jump Boost IV");
        assertEquals(4, ArmorEnchantments.wornBoostAmplifier(3, antiGravity), "Anti Gravity III is Jump Boost V");
    }

    @Test
    void springsCapsAtJumpBoostThree() throws IOException {
        final String yaml = read(ENCHANTMENTS_YML);
        final int start = yaml.indexOf("  Springs:");
        final int end = yaml.indexOf("  Gears:", start);
        final String springs = yaml.substring(start, end);

        assertTrue(start >= 0 && end > start, "Enchantments.yml must keep the Springs block before Gears");
        assertTrue(springs.contains("MaxPower: 3\n"), "Springs max level is III");
        assertTrue(springs.contains("Name: '&e&lSprings &7(&bI-&bIII&7)'"), "Springs lore shows I-III");
        assertTrue(springs.contains("'&7Grants Jump Boost I, II, or III'"), "Springs description states I-III");
    }

    @Test
    void onlyJumpBoostAndHealthBoostUseTheOffset() throws IOException {
        final String armor = read(ARMOR);

        // Jump Boost: the strongest effective amplifier wins.
        assertTrue(armor.contains("PotionEffectType.JUMP_BOOST"), "Jump Boost is a branch the offset decides");
        assertTrue(armor.contains("wornBoostAmplifier(level, offset)"), "Jump Boost uses the effective amplifier");
        assertTrue(armor.contains("current.level() - 1 < amplifier"), "the strongest effective Jump Boost wins");

        // Every other effect keeps the pre-change worn selection: raw level, first entry wins.
        assertTrue(armor.contains("current.level() != -1 && current.level() <= offset"), "non-jump selection is unchanged");
        assertTrue(armor.contains("new WornPotion(level, enchant == CEnchantments.HULK)"), "non-jump keeps the raw level");

        // ...and the pre-change amplifier calculation is untouched.
        assertTrue(armor.contains("effect.getValue().level() - 1"));

        // The milk/world-switch refresh already keeps the strongest effective amplifier, jump included.
        assertTrue(read(MANAGER).contains("effects.get(type) >= amplifier"));
    }

    @Test
    void wornAntiGravityCancelsFallDamage() throws IOException {
        final String armor = read(ARMOR);
        final int start = armor.indexOf("public void onPlayerFallDamage(EntityDamageEvent event)");
        final int end = armor.indexOf("private static boolean isDirectMelee(", start);

        assertTrue(start >= 0, "ArmorEnchantments must keep its fall-damage handler");
        assertTrue(end > start, "fall-damage handler must stay before the next method");

        final String handler = armor.substring(start, end);

        assertTrue(handler.contains("CEnchantments.ANTIGRAVITY"), "fall handler checks Anti Gravity");
        assertTrue(handler.contains("player.getEquipment().getBoots()"), "fall handler reads worn boots");
        assertTrue(handler.contains("wornLevel(CEnchantments.ANTIGRAVITY, player.getEquipment().getBoots()) > 0"),
                "any worn Anti Gravity level cancels fall damage");
        assertTrue(handler.contains("event.setCancelled(true)"), "cancels fall damage");
    }

    private static int jumpOffset(final String source, final String enchant) {
        final Matcher matcher = Pattern.compile("enchants\\.get\\(CEnchantments\\." + enchant
                + "\\)\\.put\\(PotionEffectType\\.JUMP_BOOST, (-?\\d+)\\);").matcher(source);

        assertTrue(matcher.find(), "CustomManager must map " + enchant + " to Jump Boost");

        return Integer.parseInt(matcher.group(1));
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
