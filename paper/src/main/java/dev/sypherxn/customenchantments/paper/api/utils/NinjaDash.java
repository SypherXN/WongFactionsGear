package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ninja: a real grounded jump arms one mid-air double jump. A second jump
 * press (a fresh rising edge of {@link Input#isJump()}) in that airtime dashes
 * the wearer horizontally along their facing, up to the configured blocks per
 * worn Ninja level, approximately. The dash is a horizontal velocity impulse
 * applied from the owning region: vanilla physics handles collisions, no
 * teleport (and no teleport event) occurs, vertical velocity is kept, and flight
 * state is never touched. A per-player cooldown survives world changes and
 * rejoins; the armed jump state does not.
 */
public final class NinjaDash implements Listener {

    /** Vanilla horizontal air drag applied to velocity every tick. */
    static final double AIR_DRAG = 0.91;

    /** Hard ceiling on the launch speed (blocks/tick), bounding unsafe enchant levels. */
    static final double MAX_IMPULSE = 1.5;

    /**
     * How soon after a grounded jump event its own input packet may still arrive.
     * The client sends the input and move packets together, so in the opposite
     * packet order the first jump press lands within this window; anything later
     * is a new press, not the jump that armed this airtime.
     */
    static final long INPUT_ORDER_WINDOW_MILLIS = 100L;

    private final CustomEnchantments plugin;
    private final Starter starter;
    private final EnchantmentBookSettings enchantmentBookSettings;

    private final ConcurrentHashMap<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();

    public NinjaDash(final CustomEnchantments plugin, final Starter starter) {
        this.plugin = plugin;
        this.starter = starter;
        this.enchantmentBookSettings = starter.getEnchantmentBookSettings();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerInput(final PlayerInputEvent event) {
        final Player player = event.getPlayer();
        final Input input = event.getInput();

        onOwner(player, () -> handleInput(player, input));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJump(final PlayerJumpEvent event) {
        final Player player = event.getPlayer();

        onOwner(player, () -> handleJump(player));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(final PlayerMoveEvent event) {
        final Player player = event.getPlayer();
        final Session session = this.sessions.get(player.getUniqueId());

        if (session == null) return;
        if (!Bukkit.isOwnedByCurrentRegion(player)) return;

        if (player.isOnGround()) session.land();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerArmorChange(final PlayerArmorChangeEvent event) {
        final Player player = event.getPlayer();
        final Session session = this.sessions.get(player.getUniqueId());

        if (session == null) return;

        onOwner(player, () -> {
            if (wornNinjaLevel(player) <= 0) session.disarm();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        // Expired entries only: a running cooldown must survive a relog.
        TuningConfig.fork().ninja().prune(this.cooldowns, nowMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(final PlayerQuitEvent event) {
        this.sessions.remove(event.getPlayer().getUniqueId());

        // Keep an active cooldown across the reconnect; remove only entries that already elapsed.
        TuningConfig.fork().ninja().prune(this.cooldowns, nowMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(final PlayerTeleportEvent event) {
        this.sessions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(final PlayerChangedWorldEvent event) {
        this.sessions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(final PlayerDeathEvent event) {
        this.sessions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        this.sessions.remove(event.getPlayer().getUniqueId());
    }

    private void handleInput(final Player player, final Input input) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) return;
        if (!player.isOnline() || !player.isValid()) return;

        final UUID id = player.getUniqueId();
        final boolean onGround = player.isOnGround();
        final long now = nowMillis();
        final Session session = this.sessions.computeIfAbsent(id, ignored -> new Session());

        // A rising edge only: holding jump through the first jump is not a second press.
        if (!session.press(input.isJump(), onGround, now)) return;

        final GameMode mode = player.getGameMode();

        if (!mayDash(!player.isDead(), onGround, player.isFlying(), player.getAllowFlight(),
                player.isGliding(), player.isRiptiding(), player.isClimbing(), player.isInsideVehicle(),
                mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE,
                this.starter.getSprintLock().isLocked(id, now))) return;

        final ForkEnchantSettings.Ninja settings = TuningConfig.fork().ninja();

        if (settings.onCooldown(this.cooldowns, id, now)) return;

        final int level = wornNinjaLevel(player);

        if (level <= 0) {
            session.disarm();

            return;
        }

        if (!(impulseSpeed(settings.distance(level)) > 0.0)) return;
        if (!settings.claim(this.cooldowns, id, now)) return;

        // The cooldown and the airtime charge are spent when the impulse is applied.
        session.consume();
        dash(player, level, settings);
    }

    private void handleJump(final Player player) {
        if (!Bukkit.isOwnedByCurrentRegion(player)) return;
        if (!player.isOnline() || player.isDead() || !player.isValid()) return;

        final GameMode mode = player.getGameMode();

        if (mode != GameMode.SURVIVAL && mode != GameMode.ADVENTURE) return;
        if (player.getAllowFlight() || player.isFlying() || player.isInsideVehicle()
                || player.isGliding() || player.isRiptiding()) return;

        if (wornNinjaLevel(player) <= 0) return;

        final Session session = this.sessions.computeIfAbsent(player.getUniqueId(), ignored -> new Session());

        session.arm(nowMillis());
    }

    private int wornNinjaLevel(final Player player) {
        final CEnchantment ninja = CEnchantments.NINJA.getEnchantment();

        if (ninja == null || !ninja.isActivated()) return 0;
        if (player.getEquipment() == null) return 0;

        final ItemStack[] armor = player.getEquipment().getArmorContents();
        final int[] levels = new int[armor.length];

        for (int i = 0; i < armor.length; i++) {
            final ItemStack piece = armor[i];

            if (piece == null || piece.isEmpty()) continue;

            levels[i] = this.enchantmentBookSettings.getEnchantments(piece).getOrDefault(ninja, 0);
        }

        return highestLevel(levels);
    }

    /**
     * Horizontal launch speed (blocks/tick) that carries the player roughly
     * {@code distance} blocks in open air. Vanilla air travel moves the player by
     * the current velocity each tick and then multiplies it by the 0.91 air drag,
     * so a launch speed v covers v * (1 + 0.91 + 0.91^2 + ...) = v / 0.09 blocks.
     * The inverse, v = distance * 0.09, is the formula used here. It is an
     * approximation: it ignores the small input acceleration a held movement key
     * adds, the client's own prior momentum (the impulse replaces it), and ends
     * early on landing or on hitting a wall. The result is capped at
     * {@link #MAX_IMPULSE}.
     */
    static double impulseSpeed(final double distance) {
        if (!(distance > 0.0) || !Double.isFinite(distance)) return 0.0;

        return Math.min(MAX_IMPULSE, distance * (1.0 - AIR_DRAG));
    }

    private void dash(final Player player, final int level, final ForkEnchantSettings.Ninja settings) {
        final double speed = impulseSpeed(settings.distance(level));

        if (!(speed > 0.0)) return;

        final double radians = Math.toRadians(player.getLocation().getYaw());
        final double dirX = -Math.sin(radians);
        final double dirZ = Math.cos(radians);

        // Replace (not add to) the horizontal velocity: the server-side velocity of a
        // client-driven player is unreliable, and the velocity packet overwrites the
        // client's motion anyway, so replacing keeps the distance predictable.
        // Vertical velocity is passed through unchanged.
        final Vector current = player.getVelocity();

        player.setVelocity(new Vector(dirX * speed, current.getY(), dirZ * speed));
    }

    /**
     * The complete player eligibility gate. Flight, allow-flight (Wings or another
     * plugin), creative/spectator and Trap/Tether's sprint lock all leave the
     * player's own movement untouched rather than being overridden.
     */
    static boolean mayDash(final boolean alive, final boolean onGround, final boolean flying,
                           final boolean allowFlight, final boolean gliding, final boolean riptiding,
                           final boolean climbing, final boolean insideVehicle,
                           final boolean survivalOrAdventure, final boolean sprintLocked) {
        return alive && !onGround && !flying && !allowFlight && !gliding && !riptiding && !climbing
                && !insideVehicle && survivalOrAdventure && !sprintLocked;
    }

    /** Highest worn Ninja level; copies never add and empty slots read as zero. */
    static int highestLevel(final int... levels) {
        int best = 0;

        for (final int level : levels) {
            if (level > best) best = level;
        }

        return best;
    }

    /**
     * Per-player input state. Thread-confined to the player's own region through
     * the listener's owner hop; methods are synchronized as a cheap guard so a
     * lifecycle event on another path cannot observe a half transition.
     */
    static final class Session {
        private boolean jumpHeld;
        private boolean groundPress;
        private boolean armed;
        private boolean used;
        private boolean awaitingFirstInput;
        private long awaitingSinceMillis;

        /**
         * Records an input snapshot. Returns true only when Jump rose from not-held
         * to held while airborne and this airtime is still armed for a dash.
         */
        synchronized boolean press(final boolean jump, final boolean onGround, final long nowMillis) {
            final boolean rising = jump && !this.jumpHeld;

            this.jumpHeld = jump;

            if (!rising) {
                if (!jump) this.groundPress = false;

                return false;
            }

            // The jump event can arrive before its own input packet. That first press belongs
            // to the grounded jump, so consume it silently and only keep the arming if it
            // really was sent together with the jump. A late press is not that jump's input.
            if (this.awaitingFirstInput) {
                final boolean prompt = nowMillis - this.awaitingSinceMillis <= INPUT_ORDER_WINDOW_MILLIS;

                this.awaitingFirstInput = false;
                this.awaitingSinceMillis = 0L;
                this.groundPress = false;

                if (!prompt || onGround) {
                    this.armed = false;
                    this.used = false;
                }

                return false;
            }

            this.groundPress = onGround;

            if (onGround) {
                this.armed = false;
                this.used = false;

                return false;
            }

            return this.armed && !this.used;
        }

        /**
         * A grounded jump arms after a fresh ground press, or waits for the first press
         * packet when the jump move packet arrived first. A held key with no fresh ground
         * press (knockback or plugin launch) cannot arm.
         */
        synchronized boolean arm(final long nowMillis) {
            if (this.jumpHeld) {
                if (!this.groundPress) return false;

                this.groundPress = false;
                this.armed = true;
                this.used = false;
                this.awaitingFirstInput = false;

                return true;
            }

            this.armed = true;
            this.used = false;
            this.awaitingFirstInput = true;
            this.awaitingSinceMillis = nowMillis;

            return true;
        }

        synchronized void consume() {
            this.armed = false;
            this.used = true;
        }

        synchronized void land() {
            this.armed = false;
            this.used = false;
            this.groundPress = false;
            this.awaitingFirstInput = false;
        }

        synchronized void disarm() {
            this.armed = false;
            this.used = false;
            this.groundPress = false;
            this.awaitingFirstInput = false;
        }
    }

    private void onOwner(final Player player, final Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            action.run();

            return;
        }

        try {
            player.getScheduler().run(this.plugin, task -> {
                if (player.isOnline() && player.isValid()) action.run();
            }, null);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is leaving or the scheduler is shutting down.
        }
    }

    private static long nowMillis() {
        return System.nanoTime() / 1_000_000L;
    }
}
