package dev.gearsets;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Folia and partial-enable safety for GearSets: per-player entity schedulers instead of the
 * Bukkit scheduler, rollback/cleanup on enable failure, and plugin.yml Folia declaration.
 * Source guards, matching the project's pattern for listener wiring that needs a booted server.
 */
class GearSetsFoliaSafetyTest {

    private static final String MODULE = "src/main/java/dev/gearsets/GearSetsModule.java";
    private static final String LISTENERS = "src/main/java/dev/gearsets/listener/GearSetsListeners.java";
    private static final String SERVICE = "src/main/java/dev/gearsets/service/GearSetsService.java";
    private static final String COMMAND = "src/main/java/dev/gearsets/command/GearSetsCommand.java";
    private static final String PLUGIN = "src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java";

    @Test
    void moduleSchedulesPerPlayerTickersAndRollsBackOnFailure() throws IOException {
        final String source = read(MODULE);

        assertFalse(source.contains("plugin.getServer().getScheduler()"), "no Bukkit scheduler in GearSets");
        assertFalse(source.contains("runTaskTimer"), "no Bukkit timer");
        assertFalse(source.contains("BukkitTask"), "no BukkitTask handle");

        assertTrue(source.contains("player.getScheduler().runAtFixedRate(this.plugin"));
        assertTrue(source.contains("current.tick(player, TICK_PERIOD, this::spawnAura)"),
                "the ticker runs service work on the player's own region thread");
        assertTrue(source.contains("this.tickers.get(playerId) != scheduled"),
                "a stale ticker cannot act after replacement or disable");
        assertTrue(source.contains("ConcurrentHashMap.newKeySet()"), "aura warnings are thread-safe");
        assertTrue(source.contains("catch (final RuntimeException | Error failure) {\n            disable();\n            throw failure;"),
                "enable failure rolls back listener, tickers and service");
        assertTrue(source.indexOf("for (final Player player : List.copyOf(plugin.getServer().getOnlinePlayers()))")
                        < source.indexOf("plugin.getServer().getPluginManager().registerEvents(newListeners, plugin)"),
                "listeners register only after initial player setup");
        assertTrue(source.contains("HandlerList.unregisterAll(this.listeners)"), "disable removes the listener");
        assertTrue(source.contains("task.cancel()") && source.contains("this.service.shutdown()"),
                "disable cancels tickers and shuts the service down");
        assertTrue(source.contains("new GearSetsCommand(this, newService, plugin)"),
                "the command is registered last with the module's plugin");

        final int respawn = source.indexOf("public void respawnPlayer(final Player player)");
        final int respawnEnd = source.indexOf("private void scheduleRefresh(", respawn);
        final String respawnBody = source.substring(respawn, respawnEnd);

        assertTrue(respawn > 0 && respawnEnd > respawn);
        assertTrue(respawnBody.contains("this.tickers.remove(player.getUniqueId())"),
                "respawn removes the stale UUID mapping before restarting");
        assertTrue(respawnBody.indexOf("this.tickers.remove(player.getUniqueId())") < respawnBody.indexOf("ensureTicker(player)"),
                "the old player-bound ticker is replaced before ensureTicker");
        assertTrue(respawnBody.contains("previous.cancel()"), "the old respawned-player ticker is cancelled");

        final int enableStart = source.indexOf("public void enable()");
        final int disableStart = source.indexOf("public void disable()");
        final int disableEnd = source.indexOf("public void trackPlayer(", disableStart);
        assertTrue(enableStart > 0 && disableStart > enableStart && disableEnd > disableStart);

        final String enableBody = source.substring(enableStart, disableStart);
        assertTrue(enableBody.contains("setWeaponEnchantProvider("),
                "enable registers the virtual weapon enchant provider");
        assertTrue(enableBody.contains("Bukkit.isOwnedByCurrentRegion(holder)"),
                "the weapon enchant provider checks region ownership for the holder");
        assertTrue(enableBody.indexOf("Bukkit.isOwnedByCurrentRegion(holder)") < enableBody.indexOf("weaponFor(holder, item)"),
                "the holder ownership guard precedes the gear read");

        final String disableBody = source.substring(disableStart, disableEnd);
        assertTrue(disableBody.contains("setWeaponEnchantProvider(null)"),
                "disable (and enable-failure rollback) clears the weapon enchant provider");
    }

    @Test
    void listenersDelegatePlayerWorkToTheModuleSchedulers() throws IOException {
        final String source = read(LISTENERS);

        assertFalse(source.contains("getServer().getScheduler()"), "no Bukkit scheduler in listeners");
        assertFalse(source.contains("runTask(plugin"), "no Bukkit runTask");
        assertTrue(source.contains("module.trackPlayer(event.getPlayer())"),
                "join hands off to the player's own scheduler through the module");
        assertTrue(source.contains("module.respawnPlayer(event.getPlayer())"),
                "respawn explicitly restarts the player-bound ticker");
        assertTrue(source.contains("module.untrackPlayer(event.getPlayer())"), "quit cancels the ticker and clears state");
        assertTrue(source.contains("service.clear(event.getEntity())"), "death clear is preserved");
    }

    @Test
    void serviceTicksOnePlayerAndReloadsOnPlayerSchedulers() throws IOException {
        final String source = read(SERVICE);

        assertTrue(source.contains("ConcurrentHashMap<UUID, ActiveState> active = new ConcurrentHashMap<>()"),
                "per-player region threads share a concurrent active map");
        assertTrue(source.contains("public void tick(Player player, int elapsedTicks, BiConsumer<Player, GearSet> spawnAura)"),
                "the ticker ticks one player on that player's region thread");
        assertTrue(source.contains("player.getScheduler().run(this.plugin"),
                "reload re-evaluates each player on their own scheduler");

        final int tick = source.indexOf("public void tick(Player player");
        final int pulse = source.indexOf("private void pulsePotions(", tick);

        assertFalse(source.substring(tick, pulse).contains("Bukkit.getOnlinePlayers"),
                "a per-player tick never walks online players across regions");
    }

    @Test
    void armourReadUsesPdcViewDirectlyAndStopsAtTheFirstMissingTag() throws IOException {
        final String source = read(SERVICE);

        assertTrue(source.contains("item.getPersistentDataContainer()"), "reads the Paper PDC view directly");
        assertFalse(source.contains("getItemMeta()"), "no ItemMeta copy per slot");
        assertTrue(source.contains("if (!hasRequiredTags(helmetTag))"),
                "setFor returns early when helmet is missing required tags");
        assertTrue(source.contains("if (!hasRequiredTags(chestTag))"),
                "setFor returns early when chestplate is missing required tags");
        assertTrue(source.contains("if (!hasRequiredTags(legsTag))"),
                "setFor returns early when leggings are missing required tags");
        assertTrue(source.contains("if (!hasRequiredTags(bootsTag))"),
                "setFor returns early when boots are missing required tags");
        assertTrue(source.indexOf("hasRequiredTags(") < source.indexOf("SetDetector.resolve("),
                "the early exit happens before resolution");
    }

    @Test
    void onDamagePrepareChecksGuardsAndRegionOwnershipBeforeReadingGear() throws IOException {
        final String source = read(LISTENERS);
        final int start = source.indexOf("public void onDamagePrepare(EntityDamageByEntityEvent event)");
        assertTrue(start >= 0);
        final String header = source.substring(Math.max(0, start - 96), start);
        assertTrue(header.contains("@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)"),
                "onDamagePrepare runs at LOWEST with ignoreCancelled=true");

        final String body = source.substring(start, source.indexOf("\n    }\n", start));
        assertTrue(body.contains("SyntheticHit.isBleedTick()"), "skips bleed tick synthetic hits");
        assertTrue(body.contains("EventUtils.isIgnoredEvent(event)"), "skips ignored events");
        assertTrue(body.contains("EventUtils.isIgnoredUUID(attacker.getUniqueId())"), "skips ignored attackers");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(victim)"),
                "checks region ownership for victim");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(attacker)"),
                "checks region ownership for attacker");
        assertTrue(body.indexOf("Bukkit.isOwnedByCurrentRegion(victim)") < body.indexOf("service.setFor(attacker)"),
                "victim region ownership guard precedes the gear read");
        assertTrue(body.indexOf("Bukkit.isOwnedByCurrentRegion(attacker)") < body.indexOf("service.setFor(attacker)"),
                "attacker region ownership guard precedes the gear read");
        assertTrue(body.contains("!service.hasWeapons()"), "returns early when no set defines weapons");
        assertTrue(body.indexOf("!service.hasWeapons()") < body.indexOf("resolveAttacker("),
                "inert check precedes any attacker resolution");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(event.getDamager())"),
                "checks region ownership for the direct damager");
        assertTrue(body.indexOf("Bukkit.isOwnedByCurrentRegion(event.getDamager())") < body.indexOf("resolveAttacker("),
                "damager ownership precedes projectile shooter resolution");
        assertTrue(body.contains("HitOverrides.begin("), "installs hit overrides on matching weapon");
        assertFalse(body.contains("HitOverrides.finish("), "never clears hit overrides early");
    }

    @Test
    void onDamageChecksSyntheticBleedIgnoredAndRegionOwnership() throws IOException {
        final String source = read(LISTENERS);
        final int start = source.indexOf("public void onDamage(EntityDamageByEntityEvent event)");
        assertTrue(start >= 0);
        final String body = source.substring(start, source.indexOf("\n    }\n", start));

        assertTrue(body.contains("SyntheticHit.isBleedTick()"), "skips bleed tick synthetic hits");
        assertTrue(body.contains("EventUtils.isIgnoredEvent(event)"), "skips ignored events");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(attacker)"),
                "checks region ownership for attacker");
        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(victim)"),
                "checks region ownership for victim");
    }

    @Test
    void onMobDeathChecksRegionOwnershipBeforeReadingGear() throws IOException {
        final String source = read(LISTENERS);
        final int start = source.indexOf("public void onMobDeath(EntityDeathEvent event)");
        assertTrue(start >= 0);
        final String body = source.substring(start, source.indexOf("\n    }\n", start));

        assertTrue(body.contains("Bukkit.isOwnedByCurrentRegion(killer)"), "checks region ownership for killer");
        assertTrue(body.indexOf("Bukkit.isOwnedByCurrentRegion(killer)") < body.indexOf("service.setFor(killer)"),
                "the ownership guard precedes the gear read");
    }

    @Test
    void foliaSupportIsDeclaredAndModuleFailureCleansUp() throws IOException {
        final String yaml = read("src/main/resources/plugin.yml");
        final String command = read(COMMAND);
        final String plugin = read(PLUGIN);

        assertTrue(yaml.contains("folia-supported: true"), "plugin.yml declares Folia support");
        assertTrue(command.contains("target.getScheduler().run(this.plugin"),
                "admin give touches the target's inventory on the target's region thread");
        assertTrue(plugin.contains("gearsets = new GearSetsModule(this)"));
        assertTrue(plugin.contains("if (gearsets != null) gearsets.disable();"),
                "the parent catch disables the local module before dropping it");
        assertTrue(plugin.contains("this.gearSetsModule = null;"));
    }

    @Test
    void itemHeldAndSwapHandsHandlersUseServiceWithoutBukkitScheduler() throws IOException {
        final String source = read(LISTENERS);
        assertFalse(source.contains("Bukkit.getScheduler"), "no Bukkit global scheduler in listeners");

        for (final String signature : new String[]{
                "public void onItemHeld(PlayerItemHeldEvent event)",
                "public void onSwapHands(PlayerSwapHandItemsEvent event)"}) {
            final int start = source.indexOf(signature);
            assertTrue(start >= 0, signature + " exists");
            final int next = source.indexOf("@EventHandler", start + signature.length());
            final String body = source.substring(start, next < 0 ? source.length() : next);

            assertFalse(body.contains("Bukkit.getScheduler"), signature + " never uses the global scheduler");
            assertTrue(body.contains("service.update("), signature + " re-evaluates through the service");
        }
    }

    @Test
    void hitOverridesFinishRunsAtMonitorWithoutIgnoringCancelledHits() throws IOException {
        final String source = read(PLUGIN);
        final int finish = source.indexOf("HitOverrides.finish(hit)");
        assertTrue(finish >= 0, "HitOverrides.finish is registered in CustomEnchantments");

        final int registration = source.lastIndexOf("registerEvent(EntityDamageEvent.class, hitOverrides", finish);
        final int end = source.indexOf(";", source.indexOf("}, this", finish)) + 1;
        assertTrue(registration >= 0 && end > registration, "finish registration is located");

        // Whitespace-insensitive so formatting changes do not break the guard.
        final String call = source.substring(registration, end).replaceAll("\\s+", "");
        assertTrue(call.contains("EventPriority.MONITOR,"), "finish runs at MONITOR");
        assertTrue(call.endsWith("},this,false);"),
                "finish is registered with ignoreCancelled = false so cancelled hits are cleared too");
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);

        if (!Files.exists(direct)) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
