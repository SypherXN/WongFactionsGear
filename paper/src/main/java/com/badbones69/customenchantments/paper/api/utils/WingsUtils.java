package com.badbones69.customenchantments.paper.api.utils;

import com.badbones69.customenchantments.paper.CrazyEnchantments;
import com.badbones69.customenchantments.paper.Starter;
import com.badbones69.customenchantments.paper.api.CrazyPlatform;
import com.badbones69.customenchantments.paper.api.enums.CEnchantments;
import com.badbones69.customenchantments.paper.api.managers.WingsManager;
import com.badbones69.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import com.badbones69.customenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.paper.builders.folia.Scheduler;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import net.kyori.adventure.util.TriState;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class WingsUtils {

    private static final CrazyEnchantments plugin = JavaPlugin.getPlugin(CrazyEnchantments.class);

    private static final Server server = plugin.getServer();

    private static final CrazyPlatform platform = plugin.getPlatform();

    private static final SupportUtils support = platform.getSupport();

    @NotNull
    private static final Starter starter = plugin.getStarter();

    private static final EnchantmentBookSettings settings = starter.getEnchantmentBookSettings();

    @NotNull
    private static final WingsManager wingsManager = starter.getWingsManager();

    public static void startWings() {
        if (!wingsManager.isWingsEnabled()) {
            wingsManager.endWingsTask();
            return;
        }

        wingsManager.setWingsTask(new FoliaScheduler(plugin, Scheduler.async_scheduler, TimeUnit.MILLISECONDS) {
            @Override
            public void run() {
                if (!wingsManager.isCloudsEnabled()) return;

                for (UUID uuid : wingsManager.getFlyingPlayers()) {
                    final Player player = server.getPlayer(uuid);

                    if (player == null) {
                        wingsManager.removeFlyingPlayer(uuid);
                        continue;
                    }

                    player.getScheduler().run(plugin, scheduled -> {
                        if (player.isFlying() && player.getEquipment().getBoots() != null && settings.getEnchantments(player.getEquipment().getBoots()).containsKey(CEnchantments.WINGS.getEnchantment())) {
                            final Location location = player.getLocation().subtract(0, .25, 0);

                            if (wingsManager.isCloudsEnabled()) player.getWorld().spawnParticle(Particle.CLOUD, location, 100, .25, 0, .25, 0);
                        }
                    }, null);
                }
            }
        // ponytail: 1-tick cadence keeps the original cloud density; the waste removed here is the
        // per-player-per-tick FoliaScheduler allocation and the dead `return` on a null player.
        }.runAtFixedRate(50L, 50L));
    }

    public static void checkArmor(ItemStack newArmorPiece, boolean newArmor, ItemStack oldArmorPiece, Player player) {
        CEnchantments wings = CEnchantments.WINGS;

        if (newArmor) {
            if (settings.getEnchantments(newArmorPiece).containsKey(wings.getEnchantment()) && canFly(player) && checkGameMode(player)) player.setAllowFlight(true);

            return;
        }

        if (settings.getEnchantments(oldArmorPiece).containsKey(wings.getEnchantment()) && checkGameMode(player)) player.setAllowFlight(false);
    }

    public static boolean checkGameMode(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL;
    }

    public static boolean canFly(@NonNull final Player player) {
        if (wingsManager.inLimitlessFlightWorld(player) || wingsManager.inWhitelistedWorld(player)) {
            return true; // they can fly
        }

        if (wingsManager.inBlacklistedWorld(player)) {
            return false; // they can't fly
        }

        if (wingsManager.isEnemyCheckEnabled() && !player.hasPermission("customenchantments.bypass.wings")) {
            final List<Player> players = getNearbyPlayers(player, wingsManager.getEnemyRadius());

            for (final Player target : players) {
                if (!target.hasLineOfSight(player)) {
                    continue;
                }

                if (!support.isFriendly(player, target)) {
                    if (player.isFlying()) {
                        wingsManager.removeFlyingPlayer(player);

                        player.setFlyingFallDamage(TriState.FALSE);
                        player.setFlying(false);
                    }

                    if (target.isFlying()) {
                        wingsManager.removeFlyingPlayer(target);

                        target.setFlyingFallDamage(TriState.FALSE);
                        target.setFlying(false);
                    }

                    return false;
                }
                // A friendly player does not prove the airspace is empty; keep looking for
                // one that is visible and not friendly.
            }
        }

        // Wings work anywhere: a world that is not blacklisted and has no visible enemy in
        // range no longer needs a claim or a whitelist entry, which used to make the enchant
        // dead on an ordinary survival world.
        return true;
    }

    private static List<Player> getNearbyPlayers(Player player, int radius) {
        final List<Player> players = new ArrayList<>();

        for (final Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (entity instanceof Player target) {
                players.add(target);
            }
        }

        return players;
    }
}