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
                "public void onBowBlockImpact("}) {
            final String body = method(source, signature);
            assertTrue(body.contains("WeaponHit.arrow("), signature + " must resolve the arrow's weapon");
        }

        for (final String signature : new String[]{
                "public void onArrowDamage(",
                "public void onVenomHit(",
                "public void onBowDamageModifiers(",
                "public void onLandedBowDamage("}) {
            final String body = method(source, signature);
            assertTrue(body.contains("WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils)"),
                    signature + " must resolve melee and projectile hits through the shared resolver");
            assertTrue(body.contains("SyntheticHit.isSynthetic()"), signature + " must ignore synthetic hits");
            assertTrue(body.contains("EventUtils.isIgnoredEvent(event)"), signature + " must ignore legacy-ignored events");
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
    void crossDeliveryStagesAcceptMeleeAndProjectileWithoutAnArrowGate() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");

        for (final String signature : new String[]{
                "public void onArrowDamage(",
                "public void onVenomHit(",
                "public void onLandedBowDamage("}) {
            final String body = method(source, signature);
            assertFalse(body.contains("DamageCause.PROJECTILE"), signature + " is no longer projectile-only");
            assertFalse(body.contains("if (!(event.getDamager() instanceof AbstractArrow"),
                    signature + " no longer returns early for a melee damager");
        }

        final String modifiers = method(source, "public void onBowDamageModifiers(");
        assertTrue(modifiers.contains("event.getCause() == DamageCause.PROJECTILE"),
                "Unfocus stays projectile-only");
        assertFalse(modifiers.contains("if (!(event.getDamager() instanceof AbstractArrow arrow)) return;"),
                "Longbow also resolves through the shared melee/projectile resolver");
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
        final int cancel = dispatcher.indexOf("if (event.isCancelled()) return;");
        final int second = dispatcher.indexOf("onBowDamageModifiers(event);");
        assertTrue(first >= 0 && cancel > first && second > cancel,
                "Overdraw/lanes run before Unfocus/Longbow, and a cancelled hit skips the modifiers stage");

        assertFalse(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                + "    public void onArrowDamage("), "only the explicit dispatcher is registered");
        assertFalse(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n"
                + "    public void onBowDamageModifiers("), "only the explicit dispatcher is registered");
    }

    @Test
    void pullRefusesAZeroLengthDirectionWhenMeleeEntitiesOverlap() throws IOException {
        final String body = method(read(JAVA + "enchantments/BowEnchantments.java"), "public void onArrowDamage(");
        final int validate = body.indexOf("pullVelocity(shooter.getLocation()");
        final int roll = body.indexOf("EnchantUtils.isEventActive(CEnchantments.PULL");
        final int set = body.indexOf("entity.setVelocity(pullVelocity)");

        assertTrue(validate >= 0 && roll > validate, "direction is validated before the Pull roll");
        assertTrue(body.contains("pullVelocity != null\n                && EnchantUtils.isEventActive(CEnchantments.PULL"),
                "an invalid direction short-circuits before the roll");
        final String after = body.substring(roll, set);
        assertTrue(after.contains("Bukkit.isOwnedByCurrentRegion(shooter)")
                && after.contains("Bukkit.isOwnedByCurrentRegion(entity)"),
                "ownership is rechecked after the activation callback");
    }

    @Test
    void eagleEyeValidatesDistanceBeforeTheRoll() throws IOException {
        final String landed = method(read(JAVA + "enchantments/BowEnchantments.java"), "public void onLandedBowDamage(");
        final int distance = landed.indexOf("eagleEyeDistance(origin, impact)");
        final int roll = landed.indexOf("activeLevel(CEnchantments.EAGLE_EYE");

        assertTrue(distance >= 0 && roll > distance, "distance is validated before the roll");
        assertFalse(landed.contains("origin.distance(impact)"), "no unchecked distance after activation");
    }

    @Test
    void tetherChecksOwnershipBeforeLiveReadsAndRechecksAfterActivation() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String helper = method(source, "static boolean tetherTargetReady(");
        assertTrue(helper.indexOf("owned.test(shooter)") < helper.indexOf("shooter.isOnline()"));
        assertTrue(helper.indexOf("owned.test(victim)") < helper.indexOf("victim.isValid()"));

        final String resolved = method(source, "public void onTetherResolved(");
        assertFalse(resolved.contains("isOnline()") || resolved.contains("isValid()"),
                "no live reads outside the ownership-first helper");
        assertTrue(resolved.contains("tetherTargetReady("));

        final String apply = method(source, "private void applyTether(");
        final int roll = apply.indexOf("activeLevel(CEnchantments.TETHER");
        final int recheck = apply.indexOf("tetherTargetReady(");
        final int mutate = apply.indexOf("setSprinting(false)");
        assertTrue(roll >= 0 && recheck > roll && mutate > recheck, "recheck between the roll and any mutation");
    }

    @Test
    void swordAndAxeExcludeSelfHitsAndNonFiniteDamageBeforeAnyRoll() throws IOException {
        final String sword = read(JAVA + "enchantments/SwordEnchantments.java");
        final String axe = read(JAVA + "enchantments/AxeEnchantments.java");
        final String self = ".getUniqueId().equals(";

        assertTrue(method(sword, "public void onPlayerDamage(").contains("damager" + self + "en.getUniqueId())"));
        for (final String[] m : new String[][] {
                {sword, "public void onDisintegrate("}, {axe, "public void onDemonForged("},
                {axe, "public void onPummelCleave("}}) {
            final String body = method(m[0], m[1]);
            final int guard = body.indexOf("damager" + self + "victim.getUniqueId())");
            final int finite = body.indexOf("!(finalDamage > 0.0) || !Double.isFinite(finalDamage)");
            assertTrue(guard >= 0 && finite > guard, m[1] + " self guard then finite damage");
            assertFalse(body.contains("getFinalDamage() <= 0.0"), m[1] + " must not accept NaN damage");
            assertTrue(finite < body.indexOf("isFriendly"), m[1] + " finite damage before friendly check");
        }
        assertTrue(method(axe, "public void onPlayerDamage(").contains("damager" + self + "entity.getUniqueId())"));
    }

    @Test
    void sniperAndEagleEyeStayProjectileOnly() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String damage = method(source, "public void onArrowDamage(");
        final int headshot = damage.indexOf("applyHeadshot(drawnShot");
        assertTrue(headshot >= 0);
        final String beforeHeadshot = damage.substring(0, headshot);
        assertTrue(beforeHeadshot.contains("if (entityArrow != null)"),
                "Sniper only runs when the hit came from an arrow");

        final String landed = method(source, "public void onLandedBowDamage(");
        final int eagle = landed.indexOf("activeLevel(CEnchantments.EAGLE_EYE");
        final int origin = landed.indexOf("origin != null && origin.isWorldLoaded()");
        final int gate = landed.indexOf("if (arrow != null && target instanceof Player victim)");
        assertTrue(gate >= 0 && origin > gate && eagle > origin,
                "Eagle Eye only runs for a projectile with a real shot origin in this world");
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
