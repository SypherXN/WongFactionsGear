package dev.sypherxn.customenchantments.sim.data;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimTuningTest {

    private static final Path SHIPPED = Path.of("src/main/resources");
    private static final String CAP = "CosmicEnchants.DamageModifiers.Incoming-Reduction-Cap-PP";
    private static final String CHANCE = "Enchantments.Deathbringer.Chance-System.Base";
    private static final String STRENGTH = "strength-damage-per-level";
    private static final String LIMIT = "Settings.EnchantmentOptions.Limit.";

    @TempDir Path temp;

    @Test
    void shippedValuesMatchLiveYamlAndReloadCreatesANewSnapshot() throws Exception {
        final SimTuning shipped = SimTuning.load(SHIPPED);
        final var enchant = read(SHIPPED, "Enchantments.yml");
        final var config = read(SHIPPED, "config.yml");
        final var sets = read(SHIPPED, "sets.yml");
        assertEquals(enchant.getInt("Enchantments.Deathbringer.MaxPower"), shipped.enchant("Deathbringer").maxLevel());
        assertEquals(enchant.getInt(CHANCE), shipped.enchant("Deathbringer").chanceBase());
        assertEquals(enchant.getInt("Enchantments.Deathbringer.Chance-System.Increase"),
                shipped.enchant("Deathbringer").chanceIncrease());
        assertEquals(enchant.getDouble("Enchantments.Armored.Tuning.Reduction-Per-Level-PP"),
                shipped.enchant("Armored").tuning().number("Reduction-Per-Level-PP"));
        assertEquals(config.getDouble(CAP), shipped.damageModifiers().incomingReductionCapPp());
        assertEquals(config.getDouble("CosmicEnchants.DamageModifiers.Bonus-Damage-Cap-HP"),
                shipped.damageModifiers().bonusDamageCapHp());
        assertEquals(config.getInt("Settings.EnchantmentOptions.MaxRageLevel"), shipped.rage().maxLevel());
        assertEquals(sets.getDouble("sets.phantom.effects.damage-dealt"), shipped.gearSet("phantom").damageDealtPp());
        assertEquals(sets.getStringList("sets.phantom.effects.potion-effects"), shipped.gearSet("phantom").potions()
                .stream().map(potion -> potion.type() + ":" + potion.level()).toList());
        assertEquals(1.0, shipped.strengthDamagePerLevel());

        copyResources();
        config.set(CAP, 41.0);
        config.save(temp.resolve("config.yml").toFile());
        assertEquals(41.0, SimTuning.load(temp).damageModifiers().incomingReductionCapPp());
        assertEquals(read(SHIPPED, "config.yml").getDouble(CAP), shipped.damageModifiers().incomingReductionCapPp());
    }

    @Test
    void validatesBaseAndCrystalCeilingAndKeepsOverridesLocal() throws Exception {
        copyResources();
        final SimTuning shipped = SimTuning.load(temp);
        assertEquals(9, shipped.ceBaseSlotCap());
        assertEquals(12, shipped.ceMaxSlotCap());
        assertEquals(9, shipped.withCeSlotCap(9).ceSlotCap());
        assertEquals(12, shipped.ceSlotCap());
        assertThrows(IllegalArgumentException.class, () -> shipped.withCeSlotCap(13));
        final var config = read(temp, "config.yml");
        config.set(LIMIT + "Default-Base-Limit", 13);
        config.save(temp.resolve("config.yml").toFile());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> SimTuning.load(temp))
                .getMessage().contains(LIMIT + "Default-Base-Limit"));
        config.set(LIMIT + "Default-Limit", -1);
        config.save(temp.resolve("config.yml").toFile());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> SimTuning.load(temp))
                .getMessage().contains(LIMIT + "Default-Limit"));
    }

    @Test
    void strengthUsesTheSameValidationAsThePlugin() throws Exception {
        copyResources();
        for (final Object value : List.of(0.0, 3.0, -1.0, 3.1, "bad", "NaN")) {
            final var config = new YamlConfiguration();
            config.set(STRENGTH, value);
            config.save(temp.resolve("strength.yml").toFile());
            final double expected = value.equals(0.0) ? 0.0 : value.equals(3.0) ? 3.0 : 1.0;
            assertEquals(expected, SimTuning.load(temp).strengthDamagePerLevel());
        }
    }

    @Test
    void namesMissingEnchantOrInvalidChance() throws Exception {
        copyResources();
        final var enchants = read(temp, "Enchantments.yml");
        enchants.set(CHANCE, "bad");
        enchants.save(temp.resolve("Enchantments.yml").toFile());
        assertTrue(assertThrows(IllegalArgumentException.class, () -> SimTuning.load(temp)).getMessage().contains(CHANCE));

        enchants.set("Enchantments.Deathbringer", null);
        enchants.save(temp.resolve("Enchantments.yml").toFile());
        final SimTuning tuning = SimTuning.load(temp);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> tuning.enchant("Deathbringer"))
                .getMessage().contains("Enchantments.Deathbringer"));
    }

    private void copyResources() throws Exception {
        for (final String name : List.of("Enchantments.yml", "config.yml", "strength.yml", "sets.yml")) {
            Files.copy(SHIPPED.resolve(name), temp.resolve(name));
        }
    }

    private static YamlConfiguration read(final Path dir, final String name) throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.load(dir.resolve(name).toFile());
        return yaml;
    }
}
