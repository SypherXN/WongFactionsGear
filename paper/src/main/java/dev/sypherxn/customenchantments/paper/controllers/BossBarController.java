package dev.sypherxn.customenchantments.paper.controllers;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class BossBarController {

    private final ConcurrentHashMap<UUID, BossBar> bossBars = new ConcurrentHashMap<>();
    private final CustomEnchantments plugin;

    public BossBarController(CustomEnchantments plugin) {
        this.plugin = plugin;
    }

    /**
     *
     * @param player {@link Player}
     * @return true if the player currently has a boss bar.
     */
    public boolean hasBossBar(Player player) {
        return bossBars.containsKey(player.getUniqueId());
    }

    /**
     *
     * @param player the {@link Player} whose boss bar you want to get
     * @return the current boss bar or null.
     */
    public BossBar getBossBar(Player player) {
        return bossBars.get(player.getUniqueId());
    }

    private BossBar createBossBars(Player player, Component displayText, float progress) {
        if (!player.isOnline()) return null;

        final UUID uuid = player.getUniqueId();
        final BossBar existing = bossBars.get(uuid);

        if (existing != null) return existing;

        final BossBar bossBar = BossBar.bossBar(displayText, progress, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        final BossBar previous = bossBars.putIfAbsent(uuid, bossBar);

        if (previous != null) return previous;

        new FoliaScheduler(this.plugin, null, player) {
            @Override
            public void run() {
                removeBossBar(player);
            }
        }.runDelayed(600L);

        return bossBar;
    }

    /**
     * Updates the current boss bar or creates a
     * new one if the player does not have one yet
     * @param player {@link Player} whose boss bar you want to update
     * @param text the message that you want to be displayed by the boss bar
     * @param progress value between 0f and 1f of how much the progress bar should be filled
     */
    public void updateBossBar(Player player, Component text, float progress) {
        if (!player.isOnline()) return;

        final UUID uuid = player.getUniqueId();
        BossBar bossBar = bossBars.get(uuid);

        if (bossBar == null) {
            bossBar = createBossBars(player, text, progress);
        } else {
            bossBar = bossBars.computeIfPresent(uuid, (id, current) -> current.name(text).progress(progress));
        }

        if (bossBar != null && bossBars.get(uuid) == bossBar && player.isOnline()) player.showBossBar(bossBar);
    }

    /**
     * @see #updateBossBar(Player, Component, float)
     */
    public void updateBossBar(Player player, String text, float progress) {
        updateBossBar(player, ColorUtils.legacyTranslateColourCodes(text), progress);
    }

    /**
     * Updates the boss bar repeatedly in order to make it appear smooth.
     * @param intervals amount of times that the
     * boss bar is updated to get to the final value
     * @see #updateBossBar
     */
    public void updateBossBarGradually(Player player, String text, float progress, int intervals) {
        if (!player.isOnline()) return;

        Component newText = ColorUtils.legacyTranslateColourCodes(text);
        final UUID uuid = player.getUniqueId();
        BossBar bossBar = bossBars.get(uuid);

        if (bossBar == null) {
            bossBar = createBossBars(player, newText, progress);
        } else {
            bossBar = bossBars.computeIfPresent(uuid, (id, current) -> {
                final BossBar updated = current.name(newText);
                float from = updated.progress();
                float difference = (progress - from) / intervals;

                if (from != progress) {
                    for (int i = 0; i < intervals; ++i) {
                        from += difference;

                        if (from > 1f || from < 0f) break;

                        updated.progress(from);
                    }
                }

                return updated.progress(progress);
            });
        }

        if (bossBar != null && bossBars.get(uuid) == bossBar && player.isOnline()) player.showBossBar(bossBar);
    }

    /**
     * Removes the players boss bar
     * @param player the {@link Player} whose boss bar you wish to remove
     */
    public void removeBossBar(Player player) {
        final BossBar bossBar = bossBars.remove(player.getUniqueId());

        if (bossBar != null && player.isOnline()) player.hideBossBar(bossBar);
    }

    /**
     * Deletes all boss bars, skipping players whose UUID is no longer online.
     */
    public void removeAllBossBars() {
        if (bossBars.isEmpty()) return;

        try {
            for (Map.Entry<UUID, BossBar> entry : bossBars.entrySet()) {
                final Player player = plugin.getServer().getPlayer(entry.getKey());

                if (player == null || !player.isOnline()) continue;

                try {
                    player.hideBossBar(entry.getValue());
                } catch (final RuntimeException exception) {
                    plugin.getLogger().log(Level.WARNING,
                            "Could not hide a boss bar for " + entry.getKey(), exception);
                }
            }
        } finally {
            bossBars.clear();
        }
    }
}
