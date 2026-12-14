package dev.sypherxn.customenchantments.paper.api.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 4: projectile hits resolve the fired weapon through WeaponHit with no
 * carrier material gate, the two HIGHEST bow stages have one explicit order,
 * and draw/shot-data enchants never roll without their real data.
 */
class BowProjectileHitTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void everyProjectileHitHandlerUsesTheSharedWeaponHitResolver() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");

        for (final String signature : new String[]{
                "public void onLand(",
                "public void onArrowDamage(",
                "public void onVenomHit(",
                "public void onBowDamageModifiers(",
                "public void onLandedBowDamage(",
                "public void onBowBlockImpact("}) {
            final String body = method(source, signature);
            assertTrue(body.contains("WeaponHit.arrow("), signature + " must resolve the arrow's weapon");
        }

        assertFalse(source.contains("bowWeapon("), "the bow-only carrier helper is gone");
        assertFalse(source.contains("getEnchantedArrow("), "no handler requires a bow snapshot to activate");
        assertFalse(method(source, "public void onArrowDamage(").contains("Material."),
                "the fired weapon is not rejected by a material gate");
        assertFalse(method(source, "public void onLandedBowDamage(").contains("Material."),
                "the fired weapon is not rejected by a material gate");
        assertTrue(source.contains("WeaponHit.arrow(entityArrow, this.enchantmentBookSettings, this.bowUtils)"));
        assertTrue(source.contains("WeaponHit.arrow(arrow, this.enchantmentBookSettings, this.bowUtils)"));
    }

    @Test
    void longbowStillRequiresTheTargetToHoldABowButNotTheFiredWeapon() throws IOException {
        final String body = method(read(JAVA + "enchantments/BowEnchantments.java"), "public void onBowDamageModifiers(");

        assertTrue(body.contains("isBow(equipment.getItemInMainHand().getType())"),
                "Longbow's victim condition remains, while the fired weapon comes from WeaponHit");
        assertTrue(body.contains("activeLevel(CEnchantments.LONGBOW, player, weaponHit.weapon(), weaponHit.enchantments())"));
        assertFalse(body.contains("Material.BOW"), "the fired weapon's material is not checked");
    }

    @Test
    void theTwoHighestBowStagesRunInOneExplicitOrder() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String dispatcher = method(source, "public void onArrowHit(");

        assertTrue(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                + "    public void onArrowHit(final EntityDamageByEntityEvent event)"));
        final int first = dispatcher.indexOf("onArrowDamage(event);");
        final int second = dispatcher.indexOf("onBowDamageModifiers(event);");
        assertTrue(first >= 0 && second > first, "Overdraw/lanes run before Unfocus/Longbow");

        assertFalse(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                + "    public void onArrowDamage("), "only the explicit dispatcher is registered");
        assertFalse(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                + "    public void onBowDamageModifiers("), "only the explicit dispatcher is registered");
    }

    @Test
    void drawAndShotDataAreCheckedBeforeAnyRoll() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");

        final String quickdraw = method(source, "public void onQuickdraw(");
        assertTrue(quickdraw.contains("Float.isFinite(force)"));
        assertTrue(quickdraw.indexOf("settings.activates(level, force)") < quickdraw.indexOf("isEventActive(CEnchantments.QUICKDRAW"));

        final String overdraw = method(source, "private void applyOverdraw(");
        assertTrue(overdraw.contains("started == null"));
        assertTrue(overdraw.indexOf("originalForce < 0.999f") < overdraw.indexOf("isEventActive(CEnchantments.OVERDRAW"));
        assertTrue(overdraw.contains("Double.isFinite(heldSeconds)"));

        final String shoot = method(source, "public void onBowShoot(");
        assertTrue(shoot.contains("Float.isFinite(shotForce)"), "missing shot force is not stored as Sniper data");

        final String headshot = method(source, "private void applyHeadshot(");
        assertTrue(headshot.indexOf("shot == null || !shot.impactKnown()") < headshot.indexOf("activeLevel(CEnchantments.SNIPER"));

        final String landed = method(source, "public void onLandedBowDamage(");
        final int origin = landed.indexOf("origin != null && origin.isWorldLoaded()");
        final int eagleRoll = landed.indexOf("activeLevel(CEnchantments.EAGLE_EYE");
        assertTrue(origin >= 0 && eagleRoll > origin, "missing shot origin must not roll Eagle Eye");
    }

    @Test
    void bowSnapshotCopiesTheLiveBowAndEnchantMap() throws IOException {
        final String utils = read(JAVA + "api/utils/BowUtils.java");
        final String addArrow = method(utils, "public void addArrow(");

        assertTrue(addArrow.contains("bow.clone()"), "snapshot the bow item");
        assertTrue(addArrow.contains("Collections.unmodifiableMap(new LinkedHashMap<>(enchantments))"),
                "snapshot the enchant map");
    }

    private static String method(final String source, final String signature) {
        final int start = source.indexOf(signature);
        assertTrue(start >= 0, "missing method: " + signature);
        return source.substring(start, source.indexOf("\n    }\n", start));
    }

    private static String read(final String path) throws IOException {
        final Path direct = Path.of(path);
        return Files.readString(Files.exists(direct) ? direct : Path.of("paper").resolve(path)).replace("\r\n", "\n");
    }
}
