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
                "public void onStickyShotResolved(",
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
    void emptyWeaponHitsSkipBowWorkButKeepShotTimeOverdraw() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String damage = method(source, "public void onArrowDamage(");
        final int skip = damage.indexOf("if (noEnchants && (arrowId == null || !this.overdrawDamage.containsKey(arrowId))) return;");
        final int drawCleanup = damage.indexOf("this.drawnShots.remove(");
        final int overdraw = damage.indexOf("HitAccumulator.multiply(event, overdraw)");
        final int skipProcs = damage.indexOf("if (noEnchants) return;");
        assertTrue(drawCleanup >= 0 && drawCleanup < skip && skip < damage.indexOf("isCombatEnabled("));
        assertTrue(overdraw >= 0 && overdraw < skipProcs && skipProcs < damage.indexOf("pullVelocity("));

        final String landed = method(source, "public void onLandedBowDamage(");
        final int empty = landed.indexOf("if (enchantments.isEmpty()) return;");
        assertTrue(empty >= 0 && empty < landed.indexOf("isCombatEnabled("));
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
        final int roll = apply.indexOf("isEventActive(CEnchantments.TETHER");
        final int recheck = apply.indexOf("tetherTargetReady(");
        final int mutate = apply.indexOf("setSprinting(false)");
        assertTrue(roll >= 0 && recheck > roll && mutate > recheck, "recheck between the roll and any mutation");
        final int cooldown = apply.indexOf("tryProc(shooter.getUniqueId(), CEnchantments.TETHER");
        assertTrue(cooldown >= 0 && cooldown < roll, "Tether checks the shooter's cooldown before rolling");
    }

    @Test
    void swordAndAxeExcludeSelfHitsAndNonFiniteDamageBeforeAnyRoll() throws IOException {
        final String sword = read(JAVA + "enchantments/SwordEnchantments.java");
        final String axe = read(JAVA + "enchantments/AxeEnchantments.java");
        final String vulnerability = read(JAVA + "enchantments/VulnerabilityHit.java");
        final String self = ".getUniqueId().equals(";

        assertTrue(method(sword, "public void onPlayerDamage(").contains("damager" + self + "en.getUniqueId())"));
        for (final String[] m : new String[][] {
                {vulnerability, "static Player proc("},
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
        final int overdrawRoll = overdraw.indexOf("isEventActive(CEnchantments.OVERDRAW");
        assertTrue(overdraw.indexOf("originalForce >= 0.999f") > 0
                && overdraw.indexOf("originalForce >= 0.999f") < overdrawRoll);
        assertTrue(overdraw.indexOf("!qualifies || heldSeconds <= rampStart") < overdrawRoll);
        assertTrue(overdraw.contains("Double.isFinite(heldSeconds)"));
        assertTrue(overdraw.contains("EnchantUtils.isAvailable(CEnchantments.QUICKDRAW")
                && overdraw.indexOf("EnchantUtils.isAvailable(CEnchantments.QUICKDRAW") < overdrawRoll,
                "a full draw checks Quickdraw availability without rerolling or notifying it");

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

    @Test
    void boomIsAnExtraBlastAfterALandedMeleeOrArrowHitNotAPreImpactExplosion() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String land = method(source, "public void onLand(");
        assertFalse(land.contains("CEnchantments.BOOM") || land.contains("explode"),
                "the old pre-arrow trigger must be gone so Boom cannot fire twice");
        final String blockImpact = method(source, "public void onBowBlockImpact(");
        assertTrue(blockImpact.contains("applyBoomAtBlock("), "Boom also fires at an arrow's block impact");
        final String atBlock = method(source, "private void applyBoomAtBlock(");
        assertTrue(atBlock.contains("isOwnedByCurrentRegion(player)") && atBlock.contains("isOwnedByCurrentRegion(impact)"));
        assertTrue(atBlock.contains("activeLevel(CEnchantments.BOOM") && atBlock.contains("explodeAfterHit(player, null,"),
                "the same synthetic blast with no direct victim");
        assertTrue(atBlock.contains("applyBlastStatuses(player, bow, enchantments, victim)"));

        final String statuses = method(source, "private void applyBlastStatuses(");
        for (final String included : new String[]{"isPotionEnchantment()", "applyVirus(", "applyTether(", "applyHellfire(",
                "CEnchantments.UNFOCUS", "CEnchantments.PACIFY", "eligibleArrowTarget(shooter, victim)"}) {
            assertTrue(statuses.contains(included), included);
        }
        for (final String excluded : new String[]{"LIFESTEAL", "EAGLE_EYE", "STICKY", "PULL", "SNIPER", "LONGBOW", "OVERDRAW",
                "EXPLOSIVE", "INFERNAL", "BOOM", "HitAccumulator", "SyntheticHit", ".damage("}) {
            assertFalse(statuses.contains(excluded), "status-only: " + excluded);
        }
        final String methods = read(JAVA + "Methods.java");
        final String blast = method(methods, "public void explodeAfterHit(");
        assertTrue(blast.contains("onBlastVictim.accept(livingEntity)"));
        assertTrue(blast.contains("directVictim == null")
                        && blast.contains("!livingEntity.getUniqueId().equals(directVictim.getUniqueId())"),
                "the direct victim of a landed hit already took the arrow's own statuses");
        assertTrue(blockImpact.indexOf("isCombatEnabled(impact)") < blockImpact.indexOf("applyBoomAtBlock("));

        final String landed = method(source, "public void onLandedBowDamage(");
        assertTrue(landed.contains("applyBoom(player, target, bow, enchantments, impact, effectiveDamage)"));
        assertTrue(landed.indexOf("if (!(effectiveDamage > 0.0)) return;") < landed.indexOf("applyBoom("),
                "Boom rolls only for a hit that removed health, melee or projectile");
        assertTrue(landed.indexOf("if (!eligibleArrowTarget(player, target)) return;") < landed.indexOf("applyBoom("));

        final String boom = method(source, "private void applyBoom(");
        assertTrue(boom.indexOf("target.getHealth() - effectiveDamage <= 0.0") < boom.indexOf("activeLevel(CEnchantments.BOOM"),
                "a lethal hit never rolls");
        assertTrue(boom.contains("target.getScheduler().runDelayed(this.plugin"), "Folia-safe next-tick blast");
        assertTrue(boom.contains("explodeAfterHit(shooter, target, center,"));
        assertTrue(boom.contains("applyBlastStatuses(shooter, bow, enchantments, victim)"));
        assertFalse(boom.contains("WeaponHit.arrow") || boom.contains("Material"), "no item-type gate: melee must work");

        assertTrue(blast.contains("setNoDamageTicks(0)"), "the hit's own hurt window must not swallow the blast");
        assertTrue(blast.contains("SyntheticHit.damageBlast(shooter, livingEntity, settings.damageHp())"),
                "attributed synthetic blast: no recursive Boom or on-hit enchants");
        assertTrue(blast.contains("isFriendly(shooter, livingEntity)") && blast.contains("isCombatEnabled(center)"));

        final String prefilter = method(methods, "private boolean isBlastCandidate(");
        final int combat = prefilter.indexOf("isCombatEnabled(entity.getLocation())");
        final int ownership = prefilter.indexOf("&& Bukkit.isOwnedByCurrentRegion(entity)");
        assertTrue(combat >= 0 && ownership > combat, "check combat at the candidate before region ownership");
        for (final String lane : new String[]{blast, method(methods, "public void explode(")}) {
            final int query = lane.indexOf("getNearbyEntities(");
            final int guard = lane.indexOf("if (!isBlastCandidate(entity)) continue;");
            final int item = lane.indexOf("entity.getType() == EntityType.ITEM");
            final int remove = lane.indexOf("entity.remove()");
            assertTrue(query >= 0 && guard > query && item > guard && remove > item,
                    "both blast loops must prefilter each candidate before loose-item removal");
        }
    }

    @Test
    void stickyShotWaitsForFinalEntityDamageOrAnUncancelledBlockImpact() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String land = method(source, "public void onLand(");
        final String damage = method(source, "public void onArrowDamage(");
        assertFalse(land.contains("applyStickyShot(") || damage.contains("applyStickyShot("),
                "neither early event lane may roll, place webs or spend the cooldown");
        final String block = method(source, "public void onBowBlockImpact(");
        assertTrue(block.indexOf("event.getHitEntity() != null") < block.indexOf("applyStickyShot(null,"));
        assertTrue(block.contains("() -> !event.isCancelled()"));

        final String entity = method(source, "public void onStickyShotResolved(");
        assertTrue(entity.indexOf("if (!accepted.getAsBoolean()) return;") < entity.indexOf("applyStickyShot(victim,"));
        final String plugin = read(JAVA + "CustomEnchantments.java");
        final int stickyMonitor = plugin.indexOf("bow.onStickyShotResolved(hit)");
        for (final String earlier : new String[]{"feignDeath.onDamageResolved(hit)", "bow.onTetherResolved(hit)",
                "bow.onVenomResolved(hit)", "bow.onArrowLifestealResolved(hit)"}) {
            assertTrue(plugin.indexOf(earlier) >= 0 && plugin.indexOf(earlier) < stickyMonitor, earlier);
        }
        final int registration = plugin.lastIndexOf("registerEvent(", stickyMonitor);
        assertTrue(registration >= 0 && plugin.substring(registration, stickyMonitor).contains("EventPriority.MONITOR"));
    }

    @Test
    void stickyShotChecksEligibilityBeforeItsOnlyRollAndRemovesTheArrowNextTick() throws IOException {
        final String source = read(JAVA + "enchantments/BowEnchantments.java");
        final String ready = method(source, "private boolean stickyShotReady(");
        assertTrue(ready.contains("movementArrowTargetReady(shooter, victim)"));
        assertTrue(ready.contains("isCombatEnabled(victim.getLocation())"));
        final String target = method(source, "private boolean eligibleArrowTarget(");
        assertTrue(target.contains("!this.support.isFriendly(player, target)"));
        final String sticky = method(source, "private void applyStickyShot(");
        assertTrue(sticky.contains("TuningConfig.fork().stickyShotDurationTicks()"));
        assertTrue(sticky.contains("spawnWebs(victim, arrow, ticks,"));
        final int guard = sticky.indexOf("data.has(this.stickyShotAttempted)");
        final int claim = sticky.indexOf("tryProc(shooter.getUniqueId(), CEnchantments.STICKY_SHOT, ticks");
        final int mark = sticky.indexOf("data.set(this.stickyShotAttempted");
        final int roll = sticky.indexOf("isEventActive(CEnchantments.STICKY_SHOT");
        assertTrue(guard >= 0 && guard < claim && claim < mark && mark < roll,
                "each arrow gets one roll, and a shooter already on cooldown does not roll");
        assertTrue(sticky.indexOf("!stickyShotReady(") < claim && sticky.indexOf("&& stickyShotReady(", roll) > roll);

        final String utils = read(JAVA + "api/utils/BowUtils.java");
        assertFalse(utils.contains("spawnWebs(Entity hitEntity, AbstractArrow arrow, WeaponHit hit)"));
        final String placement = method(utils, "final int durationTicks, final BooleanSupplier accept)");
        final int eligible = placement.indexOf("blocks.isEmpty()");
        final int accept = placement.indexOf("accept.getAsBoolean()");
        final int web = placement.indexOf("setType(Material.COBWEB)");
        assertTrue(eligible >= 0 && eligible < accept && accept < web, "roll only with room, place only on acceptance");
        assertTrue(placement.contains("runDelayed(durationTicks)"));
        final int schedule = placement.indexOf("arrow.getScheduler().run(");
        assertTrue(schedule > web && schedule < placement.indexOf("arrow.remove()"), "no synchronous arrow removal");
    }

    @Test
    void snareChecksOnlyItsOwnTargetGateBeforeAndAfterRolling() throws IOException {
        final String damage = method(read(JAVA + "enchantments/BowEnchantments.java"), "public void onArrowDamage(");
        final int snare = damage.indexOf("enchantment == CEnchantments.SNARE");
        final int claim = damage.indexOf("debuffCooldown.tryProc(", snare);
        final int other = damage.indexOf("} else {", claim);
        assertTrue(snare >= 0 && claim > snare && other > claim);
        assertTrue(damage.substring(snare, claim).contains("!movementArrowTargetReady(shooter, entity)"));
        assertTrue(damage.substring(claim, other).contains("&& movementArrowTargetReady(shooter, entity)"));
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
