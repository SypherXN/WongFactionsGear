package dev.sypherxn.customenchantments.paper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rage is weapon-agnostic: one shared handler covers any held item in melee
 * and any item on an arrow's weapon. These source guards keep Rage out of the
 * per-weapon handlers (no double apply) and keep its lane position.
 */
class RageEnchantLogicTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void rageLivesInOneSharedWeaponAgnosticHandler() throws IOException {
        final String rage = read(JAVA + "enchantments/RageEnchantments.java");
        final String sword = read(JAVA + "enchantments/SwordEnchantments.java");
        final String axe = read(JAVA + "enchantments/AxeEnchantments.java");
        final String bow = read(JAVA + "enchantments/BowEnchantments.java");

        assertTrue(rage.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                + "    public void onDamage(EntityDamageByEntityEvent event)"));
        assertTrue(rage.contains("if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;"));

        final int resolve = rage.indexOf("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)");
        assertTrue(resolve >= 0 && rage.indexOf("en.isDead()") > resolve);
        assertTrue(rage.contains("if (hit == null || en.isDead()) return;"));
        assertTrue(rage.contains("EventUtils.isIgnoredUUID(damager.getUniqueId())"));
        assertTrue(rage.contains("this.support.isFriendly(damager, en)"));
        assertTrue(rage.contains("event.getDamager() instanceof AbstractArrow arrow"));
        assertTrue(rage.contains("EventUtils.isIgnoredUUID(arrow.getUniqueId())"));
        assertTrue(rage.contains("!this.support.isCombatEnabled(arrow.getLocation())"));
        assertFalse(rage.contains("instanceof Trident"), "Rage must not exclude thrown tridents");
        assertFalse(rage.contains("arrow.getShooter()"));
        assertFalse(rage.contains("this.weapon(arrow)"));
        assertFalse(rage.contains("arrow.getWeapon()"));
        assertFalse(rage.contains("getEnchantedArrow"));

        // No weapon-class gate on Rage itself.
        for (final String gate : new String[]{"EnchantMaterialRules", "Material.BOW", "isBow", "_SWORD",
                "isSword", "isAxe", "canEnchantItem"}) {
            assertFalse(rage.contains(gate), "Rage must not gate on weapon class: " + gate);
        }

        // Shared per-player state and stacking rules stay in the one handler.
        assertTrue(rage.contains("this.customManager.getCEPlayer(damager)"));
        assertTrue(rage.contains("PacifySettings.rageHit("));
        assertTrue(rage.contains("HitAccumulator.multiply(event, cePlayer.getRageMultiplier());"));
        assertTrue(rage.contains("gainedRageMultiplier("));
        assertTrue(rage.contains("final double rageMax = this.customManager.getRageMaxLevel();"));
        assertTrue(rage.contains("}.runDelayed(TuningConfig.classic().rage().decayTicks()));"));

        // Nothing of Rage's hit logic may remain in the per-weapon handlers.
        for (final String source : new String[]{sword, axe, bow}) {
            assertFalse(source.contains("CEnchantments.RAGE"), "Rage hit logic must only live in RageEnchantments");
            assertFalse(source.contains("PacifySettings.rageHit("), "Rage hit logic must only live in RageEnchantments");
        }
    }

    @Test
    void rageIsRegisteredAfterTheSharedLayerAndBeforeWeaponLanes() throws IOException {
        final String plugin = read(JAVA + "CustomEnchantments.java");
        final String bow = read(JAVA + "enchantments/BowEnchantments.java");

        final int modifiers = plugin.indexOf("new DamageModifierListener()");
        final int rage = plugin.indexOf("new RageEnchantments()");
        final int sword = plugin.indexOf("new SwordEnchantments()");
        final int armor = plugin.indexOf("new ArmorEnchantments()");
        final int axe = plugin.indexOf("new AxeEnchantments()");
        final int bowListener = plugin.indexOf("registerEvents(bow, this)");

        assertTrue(modifiers >= 0 && rage > modifiers && sword > rage,
                "Rage sits right after the shared damage layer and before the sword lane");
        assertTrue(armor > sword && axe > armor,
                "the sword and axe lane order is unchanged");
        assertTrue(bowListener > axe, "the bow listener still runs after the melee lanes");

        // Rage runs before Overdraw: both are HIGHEST and Overdraw is applied inside
        // BowEnchantments.onArrowDamage, which is registered after RageEnchantments.
        final int overdraw = bow.indexOf("public void onArrowDamage(");
        assertTrue(overdraw >= 0);
        final String damage = bow.substring(bow.lastIndexOf("@EventHandler", overdraw), bow.indexOf("\n    }\n", overdraw));
        assertTrue(damage.contains("priority = EventPriority.HIGHEST"));
        assertTrue(damage.contains("HitAccumulator.multiply(event, overdraw)"));
        assertTrue(rage < bowListener, "Rage precedes the bow lane and therefore Overdraw");
    }

    private static String read(final String path) throws IOException {
        final Path direct = Path.of(path);
        return Files.readString(Files.exists(direct) ? direct : Path.of("paper").resolve(path)).replace("\r\n", "\n");
    }
}
