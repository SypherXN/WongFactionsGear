package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Temporary diagnostics for the bow chain: names the first place a shot stops.
 * Off by default, toggled with /customenchantments bowdebug, never reads config.
 */
public final class BowDebug {

    private static final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private static volatile boolean enabled = false;

    private BowDebug() {}

    public static void toggle() {
        enabled = !enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void log(final String message) {
        if (!enabled) return;

        plugin.getLogger().info("[bowdebug] " + message);
    }
}
