package dev.strengthmodifier;

import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

public final class StrengthCommand implements CommandExecutor, TabCompleter {

    private final StrengthModule plugin;

    public StrengthCommand(StrengthModule plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("strengthmodifier.admin")) {
            sender.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            usage(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                var result = this.plugin.reloadSettings();
                if (!result.success()) {
                    sender.sendMessage(Component.text(
                            "Failed to reload strength.yml (kept previous settings): " + result.errorMessage(),
                            NamedTextColor.RED));
                } else {
                    sender.sendMessage(Component.text(
                            "StrengthModifier reloaded strength.yml (strength-damage-per-level="
                                    + result.strengthDamagePerLevel() + ").",
                            NamedTextColor.GREEN));
                }
            }
            default -> usage(sender, label);
        }
        return true;
    }

    private static void usage(CommandSender sender, String label) {
        sender.sendMessage(Component.text("Usage:", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("/" + label + " reload", NamedTextColor.WHITE));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("strengthmodifier.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return List.of("reload").stream()
                    .filter(option -> option.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        return List.of();
    }
}
