package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.api.utils.NinjaDash.Session;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings.Ninja;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ninja is a double jump after a real grounded jump press, not a flight toggle:
 * the first input edge arms the jump, a held jump never counts as the second
 * press, and only a fresh press in that airtime can dash. The pure state,
 * cooldown and impulse-derivation pieces are exercised directly; the Paper
 * wiring is pinned as source text in the style of the other plugin tests. No
 * Bukkit server is loaded.
 */
class NinjaDashTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";
    private static final String NINJA = JAVA + "api/utils/NinjaDash.java";
    private static final String STARTER = JAVA + "Starter.java";
    private static final String PLUGIN = JAVA + "CustomEnchantments.java";
    private static final String MANAGER = JAVA + "api/CustomManager.java";

    // ---- input state machine ----

    private static final long T = 10_000L;

    @Test
    void theFirstJumpPressCannotBeReadAsTheSecond() {
        final Session session = new Session();

        assertFalse(session.press(true, true, T), "the ground press that starts a jump is not a dash");
        assertTrue(session.arm(T), "the grounded jump arms one airtime");
        assertFalse(session.press(true, false, T + 1), "holding jump through the first jump is not a second press");
        assertFalse(session.press(true, false, T + 2), "repeated held input is never a second press");
        assertFalse(session.press(false, false, T + 3), "releasing jump is not a dash");
        assertTrue(session.press(true, false, T + 4), "a fresh jump press in the same airtime is the dash");
    }

    @Test
    void whenTheJumpEventArrivesBeforeItsOwnInputTheFirstPressIsStillSilent() {
        final Session session = new Session();

        assertTrue(session.arm(T), "the jump event arms, awaiting its own input packet");
        assertFalse(session.press(true, false, T + 20), "that first press belongs to the jump, not a dash");
        assertFalse(session.press(false, false, T + 50), "releasing jump is not a dash");
        assertTrue(session.press(true, false, T + 100), "a later fresh press in the same airtime dashes");
    }

    @Test
    void aLatePressAfterAJumpEventWithoutItsInputIsNotADash() {
        final Session session = new Session();

        assertTrue(session.arm(T), "a jump move with no press yet waits for its input");
        assertFalse(session.press(true, false, T + 200), "a late press is not the jump's own input");
        assertFalse(session.press(false, false, T + 250));
        assertFalse(session.press(true, false, T + 300), "no armed airtime remains after a launch with no jump press");
    }

    @Test
    void anAirbornePressBeforeAnyGroundedJumpDoesNotArm() {
        final Session session = new Session();

        assertFalse(session.press(true, false, T), "an airborne press is not a grounded jump press");
        assertFalse(session.arm(T), "an airborne press cannot arm a grounded jump");
        assertFalse(session.press(false, false, T + 50));
        assertFalse(session.press(true, false, T + 100), "still nothing armed to activate");
    }

    @Test
    void steppingOffALedgeNeverArmsTheDoubleJump() {
        final Session session = new Session();

        assertFalse(session.press(true, false, T), "falling press is not a grounded jump press");
        assertFalse(session.arm(T), "there was no grounded jump, so nothing is armed");
        assertFalse(session.press(false, false, T + 50));
        assertFalse(session.press(true, false, T + 100), "a second falling press still has nothing to activate");
    }

    @Test
    void landingClearsTheArmedAirtimeAndTheNextJumpRearmsOnce() {
        final Session session = new Session();

        assertFalse(session.press(true, true, T));
        assertTrue(session.arm(T));

        session.land();
        assertFalse(session.press(false, false, T + 50));
        assertFalse(session.press(true, false, T + 100), "a press after landing cannot use the previous airtime");

        assertFalse(session.press(false, true, T + 150));
        assertFalse(session.press(true, true, T + 200), "a new grounded press is not itself a dash");
        assertTrue(session.arm(T + 200), "the next real grounded jump arms a fresh airtime");
        assertFalse(session.press(false, false, T + 250));
        assertTrue(session.press(true, false, T + 300));
        session.consume();
        assertFalse(session.press(false, false, T + 350));
        assertFalse(session.press(true, false, T + 400), "one dash per airtime");
    }

    @Test
    void consumingADashPreventsAnotherOneInTheSameAirtime() {
        final Session session = new Session();

        assertFalse(session.press(true, true, T));
        assertTrue(session.arm(T));
        assertFalse(session.press(false, false, T + 50));
        assertTrue(session.press(true, false, T + 100));
        session.consume();

        assertFalse(session.press(false, false, T + 150));
        assertFalse(session.press(true, false, T + 200), "a second press in the same airtime must not dash again");
    }

    @Test
    void removingNinjaDisarmsTheArmedAirtimeUntilANewGroundedJump() {
        final Session session = new Session();

        assertFalse(session.press(true, true, T));
        assertTrue(session.arm(T));
        session.disarm();
        assertFalse(session.press(false, false, T + 50));
        assertFalse(session.press(true, false, T + 100), "no stale dash after the armor was removed");
    }

    // ---- level scaling and cooldown ----

    @Test
    void twoBlocksPerLevelScalesAndTheCooldownIsSevenSecondsPerPlayer() {
        final Ninja ninja = new Ninja(2.0, 7);

        assertEquals(2.0, ninja.distance(1), 1e-9);
        assertEquals(4.0, ninja.distance(2), 1e-9);
        assertEquals(0.0, ninja.distance(0), 1e-9);
        assertEquals(7000L, ninja.cooldownMillis());

        final ConcurrentHashMap<UUID, Long> readyAt = new ConcurrentHashMap<>();
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();

        assertTrue(ninja.claim(readyAt, first, 1_000L), "the first dash claims its cooldown");
        assertTrue(ninja.onCooldown(readyAt, first, 1_000L + 6_999L), "still cooling down just before 7s");
        assertFalse(ninja.claim(readyAt, first, 1_000L + 6_999L), "a second dash is refused during the cooldown");
        assertTrue(ninja.claim(readyAt, first, 1_000L + 7_000L), "ready again at exactly 7s");
        assertTrue(ninja.claim(readyAt, second, 1_000L), "the cooldown is per player");
    }

    @Test
    void pruningOnlyDropsElapsedCooldownsSoARelogCannotResetAnActiveOne() {
        final Ninja ninja = new Ninja(2.0, 7);
        final ConcurrentHashMap<UUID, Long> readyAt = new ConcurrentHashMap<>();
        final UUID active = UUID.randomUUID();
        final UUID expired = UUID.randomUUID();

        assertTrue(ninja.claim(readyAt, active, 10_000L)); // ready at 17_000
        assertTrue(ninja.claim(readyAt, expired, 1_000L)); // ready at 8_000

        ninja.prune(readyAt, 8_000L);

        assertTrue(readyAt.containsKey(active), "an active cooldown survives cleanup");
        assertFalse(readyAt.containsKey(expired), "an elapsed cooldown is dropped");
        assertTrue(ninja.onCooldown(readyAt, active, 16_999L), "the surviving cooldown is still enforced");
        assertFalse(ninja.onCooldown(readyAt, active, 17_000L));
    }

    @Test
    void highestWornLevelWinsWithoutSumming() {
        assertEquals(2, NinjaDash.highestLevel(1, 2, 0, 1));
        assertEquals(1, NinjaDash.highestLevel(1, 1, 0));
        assertEquals(0, NinjaDash.highestLevel());
    }

    // ---- impulse derivation ----

    @Test
    void impulseCoversTheNominalDistanceUnderVanillaAirDrag() {
        for (final double distance : new double[]{2.0, 4.0, 6.0}) {
            final double speed = NinjaDash.impulseSpeed(distance);
            double travelled = 0.0;
            double v = speed;

            for (int tick = 0; tick < 400; tick++) {
                travelled += v;
                v *= NinjaDash.AIR_DRAG;
            }

            assertEquals(distance, travelled, distance * 0.01,
                    "summing drag-decayed ticks reaches the nominal distance");
        }
    }

    @Test
    void impulseIsCappedAndRejectsNonsense() {
        assertEquals(NinjaDash.MAX_IMPULSE, NinjaDash.impulseSpeed(1_000.0), 1e-9, "unsafe levels are capped");
        assertEquals(0.0, NinjaDash.impulseSpeed(0.0), 1e-9);
        assertEquals(0.0, NinjaDash.impulseSpeed(-3.0), 1e-9);
        assertEquals(0.0, NinjaDash.impulseSpeed(Double.NaN), 1e-9);
        assertEquals(0.0, NinjaDash.impulseSpeed(Double.POSITIVE_INFINITY), 1e-9);
    }

    @Test
    void blockedStateGateRefusesFlightCreativeAndSprintLocks() {
        assertTrue(NinjaDash.mayDash(true, false, false, false, false, false, false, false, true, false));

        assertFalse(NinjaDash.mayDash(true, true, false, false, false, false, false, false, true, false), "grounded");
        assertFalse(NinjaDash.mayDash(true, false, true, false, false, false, false, false, true, false), "flying");
        assertFalse(NinjaDash.mayDash(true, false, false, true, false, false, false, false, true, false), "allowFlight");
        assertFalse(NinjaDash.mayDash(true, false, false, false, true, false, false, false, true, false), "gliding");
        assertFalse(NinjaDash.mayDash(true, false, false, false, false, true, false, false, true, false), "riptiding");
        assertFalse(NinjaDash.mayDash(true, false, false, false, false, false, true, false, true, false), "climbing");
        assertFalse(NinjaDash.mayDash(true, false, false, false, false, false, false, true, true, false), "vehicle");
        assertFalse(NinjaDash.mayDash(true, false, false, false, false, false, false, false, false, false), "not survival/adventure");
        assertFalse(NinjaDash.mayDash(true, false, false, false, false, false, false, false, true, true), "sprint locked by Trap/Tether");
        assertFalse(NinjaDash.mayDash(false, false, false, false, false, false, false, false, true, false), "dead");
    }

    // ---- wiring guards ----

    @Test
    void paperHooksUseInputRisingEdgeAndGroundedJumpWithoutFlightChanges() throws IOException {
        final String source = read(NINJA);

        assertTrue(source.contains("PlayerInputEvent"), "input changes come from PlayerInputEvent");
        assertTrue(source.contains("event.getInput()"), "the input snapshot is read from the event");
        assertTrue(source.contains("input.isJump()"), "jump is tracked from the input's jump key");
        assertTrue(source.contains("PlayerJumpEvent"), "the first jump is the grounded Paper jump event");
        assertTrue(source.contains("isOwnedByCurrentRegion"), "Folia ownership is checked");
        assertFalse(source.contains("setAllowFlight"), "Ninja must not take away or grant flight");
        assertFalse(source.contains("setFlying("), "Ninja must not toggle flight");
        assertFalse(source.contains("setGliding"), "Ninja must not change elytra flight");
        assertTrue(source.contains("getAllowFlight()"), "Wings/plugin flight is skipped, not disabled");
        assertTrue(source.contains("isLocked(id, now)"), "Trap/Tether sprint locks block the dash");
        assertTrue(source.contains("getEquipment().getArmorContents()"),
                "the worn Ninja level is read live from the equipment, never a stale snapshot");
    }

    @Test
    void theDashIsAHorizontalVelocityImpulseWithoutTeleportOrCollisionCode() throws IOException {
        final String source = read(NINJA);

        assertTrue(source.contains("player.setVelocity(new Vector(dirX * speed, current.getY(), dirZ * speed))"),
                "horizontal impulse along facing with vertical velocity unchanged");
        assertTrue(source.contains("impulseSpeed("), "the impulse is derived from the nominal distance");
        assertFalse(source.contains(".teleport("), "no teleport, so no teleport event or Folia sync teleport");
        assertFalse(source.contains("teleportAsync"), "no async teleport either");
        assertFalse(source.contains("getBoundingBox()"), "vanilla physics handles collisions");
        assertFalse(source.contains("getWorldBorder()"), "no custom border handling");
        assertTrue(source.indexOf("settings.claim(") < source.indexOf("dash(player, level, settings)"),
                "the cooldown is claimed when the impulse is applied");
    }

    @Test
    void lifecycleCleansArmedStateButDoesNotResetAnActiveCooldown() throws IOException {
        final String source = read(NINJA);
        final String quit = method(source, "public void onPlayerQuit(");

        assertTrue(quit.contains("this.sessions.remove(event.getPlayer().getUniqueId())"),
                "quitting clears any armed jump");
        assertTrue(quit.contains("prune(this.cooldowns, nowMillis())"),
                "quitting prunes only elapsed cooldowns, keeping an active one");
        assertFalse(source.contains("this.cooldowns.clear()"), "no code resets every cooldown");
        assertTrue(source.contains("onPlayerArmorChange") && source.contains("session.disarm()"),
                "removing the Ninja armor disarms without touching the cooldown");

        for (final String handler : new String[]{"onPlayerTeleport(", "onPlayerChangedWorld(", "onPlayerDeath(", "onPlayerRespawn("}) {
            assertTrue(method(source, "public void " + handler).contains("this.sessions.remove("),
                    handler + " must clear stale armed state");
        }
    }

    @Test
    void ninjaDashIsRegisteredOnceAndNinjaHasNoWornPotionStats() throws IOException {
        final String starter = read(STARTER);
        final String plugin = read(PLUGIN);
        final String manager = read(MANAGER);

        assertTrue(starter.contains("private NinjaDash ninjaDash;"));
        assertTrue(starter.contains("this.ninjaDash = new NinjaDash(this.plugin, this);"));
        assertTrue(starter.contains("public NinjaDash getNinjaDash()"));
        assertTrue(plugin.contains("this.pluginManager.registerEvents(this.starter.getNinjaDash(), this);"),
                "the listener is registered with the plugin");
        assertEquals(1, count(plugin, "this.starter.getNinjaDash()"), "one registration instance");
        assertFalse(manager.contains("CEnchantments.NINJA"),
                "Ninja no longer contributes worn Speed/Health Boost potion effects");
    }

    private static String method(final String source, final String signature) {
        final int start = source.indexOf(signature);

        assertTrue(start >= 0, "missing method: " + signature);

        final int end = source.indexOf("\n    }", start);

        assertTrue(end > start, "unterminated method: " + signature);

        return source.substring(start, end);
    }

    private static int count(final String source, final String token) {
        int count = 0;
        for (int at = source.indexOf(token); at >= 0; at = source.indexOf(token, at + token.length())) count++;
        return count;
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
