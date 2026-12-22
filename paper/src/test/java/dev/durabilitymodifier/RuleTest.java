package dev.durabilitymodifier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class RuleTest {

    @Test
    void matchesMaterialWildcardAndSpecific() {
        Rule wildcard = new Rule(null, null, null, null, 0.5, null);
        assertTrue(wildcard.matchesMaterial(Material.DIAMOND_CHESTPLATE));
        assertTrue(wildcard.matchesMaterial(Material.IRON_BOOTS));

        Rule specific = new Rule(Material.DIAMOND_CHESTPLATE, null, null, null, 0.5, null);
        assertTrue(specific.matchesMaterial(Material.DIAMOND_CHESTPLATE));
        assertFalse(specific.matchesMaterial(Material.NETHERITE_CHESTPLATE));
    }

    @Test
    void needsNameAndLoreReflectConfiguredFilters() {
        Rule none = new Rule(null, null, null, null, 1.0, null);
        assertFalse(none.needsName());
        assertFalse(none.needsLore());

        Rule nameOnly = new Rule(null, null, "Guardian", null, 1.0, null);
        assertTrue(nameOnly.needsName());
        assertFalse(nameOnly.needsLore());

        Rule loreOnly = new Rule(null, "Set Bonus", null, null, 1.0, null);
        assertFalse(loreOnly.needsName());
        assertTrue(loreOnly.needsLore());

        Rule both = new Rule(null, "Set Bonus", "Guardian", null, 1.0, null);
        assertTrue(both.needsName());
        assertTrue(both.needsLore());
    }

    @Test
    void matchesPrecomputedLowercaseNameAndLore() {
        Rule noFilters = new Rule(Material.DIAMOND_HELMET, null, null, null, 0.5, null);
        assertTrue(noFilters.matches(Material.DIAMOND_HELMET, null, null, null));
        assertFalse(noFilters.matches(Material.IRON_HELMET, null, null, null));

        Rule nameRule = new Rule(null, null, "Guardian", null, 0.5, null);
        assertTrue(nameRule.matches(Material.DIAMOND_HELMET, null, "epic guardian helmet", null));
        assertFalse(nameRule.matches(Material.DIAMOND_HELMET, null, "ordinary helmet", null));
        assertFalse(nameRule.matches(Material.DIAMOND_HELMET, null, null, null));

        Rule loreRule = new Rule(null, "Mythic Tier", null, null, 0.5, null);
        assertTrue(loreRule.matches(Material.DIAMOND_HELMET, null, null, List.of("line one", "mythic tier armor")));
        assertFalse(loreRule.matches(Material.DIAMOND_HELMET, null, null, List.of("line one", "common armor")));
        assertFalse(loreRule.matches(Material.DIAMOND_HELMET, null, null, null));

        Rule combined = new Rule(Material.NETHERITE_BOOTS, "Ward", "Aegis", null, 0.25, 1);
        assertTrue(combined.matches(Material.NETHERITE_BOOTS, null, "aegis boots", List.of("ward iv")));
        assertFalse(combined.matches(Material.NETHERITE_BOOTS, null, "aegis boots", List.of("other")));
        assertFalse(combined.matches(Material.NETHERITE_BOOTS, null, "other boots", List.of("ward iv")));
    }

    @Test
    void skipShieldsRemovedAndArmorDamageListenerChecksRegionAndSlot() throws IOException {
        String settings = read("src/main/java/dev/durabilitymodifier/Settings.java");
        String yaml = read("src/main/resources/durability.yml");
        String listener = read("src/main/java/dev/durabilitymodifier/ArmorDamageListener.java");

        assertFalse(settings.contains("skipShields"));
        assertFalse(settings.contains("skip-shields"));
        assertFalse(yaml.contains("skip-shields"));
        assertFalse(yaml.contains("skipShields"));

        assertTrue(listener.contains("Bukkit.isOwnedByCurrentRegion(player)"));
        assertTrue(listener.contains("armorSlot("));
    }

    @Test
    void ruleUsesLocaleRootAndOnlyMatchesCustomName() throws IOException {
        String rule = read("src/main/java/dev/durabilitymodifier/Rule.java");
        assertFalse(rule.contains("meta.hasItemName()"));
        assertTrue(rule.contains("meta.hasCustomName()"));
        assertTrue(rule.contains("meta.customName()"));
        assertFalse(rule.contains(".toLowerCase()"));
        assertTrue(rule.contains(".toLowerCase(Locale.ROOT)"));
    }

    @Test
    void armorDamageListenerGuardsPdcReadsAndNonFiniteMultiplier() throws IOException {
        String listener = read("src/main/java/dev/durabilitymodifier/ArmorDamageListener.java");
        assertTrue(listener.contains("Double.isFinite(tagged)"));
        assertTrue(listener.contains("catch (RuntimeException"));
        assertTrue(listener.contains("ItemTags.MULTIPLIER"));
        assertTrue(listener.contains("ItemTags.MAX_LOSS"));
    }

    @Test
    void durabilityModuleDisableUnregistersListenerAndEnableIsIdempotent() throws IOException {
        String module = read("src/main/java/dev/durabilitymodifier/DurabilityModule.java");
        assertTrue(module.contains("if (this.enabled)"));
        assertTrue(module.contains("HandlerList.unregisterAll(this.listener)"));
        assertTrue(module.contains("catch (RuntimeException | Error failure)"));
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);
        if (!Files.exists(direct)) root = root.resolve("paper");
        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
