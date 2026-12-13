package dev.durabilitymodifier;

import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

public final class DurabilityCommand implements CommandExecutor, TabCompleter {

    private final DurabilityModule plugin;

    public DurabilityCommand(DurabilityModule plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("durabilitymodifier.admin")) {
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
                            "Failed to reload durability.yml (kept previous settings): " + result.errorMessage(),
                            NamedTextColor.RED));
                } else if (result.skippedRules() > 0) {
                    sender.sendMessage(Component.text(
                            "DurabilityModifier reloaded durability.yml (" + result.loadedRules() + " rule(s), "
                                    + result.skippedRules() + " skipped; see console).",
                            NamedTextColor.YELLOW));
                } else {
                    sender.sendMessage(Component.text(
                            "DurabilityModifier reloaded durability.yml (" + result.loadedRules() + " rule(s)).",
                            NamedTextColor.GREEN));
                }
            }
            case "debug" -> toggleDebug(sender);
            case "tag" -> tag(sender, args);
            default -> usage(sender, label);
        }
        return true;
    }

    private void toggleDebug(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can toggle event debugging.", NamedTextColor.RED));
            return;
        }
        boolean enabled = this.plugin.toggleDebug(player.getUniqueId());
        player.sendMessage(Component.text("Event debugging " + (enabled ? "enabled" : "disabled") + ".",
                enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
    }

    private void tag(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can tag the held item.", NamedTextColor.RED));
            return;
        }
        if (args.length < 2) {
            player.sendMessage(Component.text("Usage: /durabilitymodifier tag <multiplier> [max_loss]", NamedTextColor.RED));
            return;
        }

        double multiplier;
        Integer maxLoss = null;
        try {
            multiplier = Double.parseDouble(args[1]);
            if (!Double.isFinite(multiplier) || multiplier < 0) {
                throw new NumberFormatException("out of range");
            }
            if (args.length > 2) {
                maxLoss = Integer.parseInt(args[2]);
            }
        } catch (NumberFormatException ex) {
            player.sendMessage(Component.text("Invalid number. Usage: /durabilitymodifier tag <multiplier> [max_loss]", NamedTextColor.RED));
            return;
        }

        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir()) {
            player.sendMessage(Component.text("You must hold an item to tag it.", NamedTextColor.RED));
            return;
        }
        ItemMeta meta = held.getItemMeta();
        if (meta == null) {
            player.sendMessage(Component.text("This item cannot hold persistent data.", NamedTextColor.RED));
            return;
        }

        meta.getPersistentDataContainer().set(ItemTags.MULTIPLIER, PersistentDataType.DOUBLE, multiplier);
        if (maxLoss != null) {
            meta.getPersistentDataContainer().set(ItemTags.MAX_LOSS, PersistentDataType.INTEGER, maxLoss);
        } else {
            meta.getPersistentDataContainer().remove(ItemTags.MAX_LOSS);
        }
        if (!held.setItemMeta(meta)) {
            player.sendMessage(Component.text("Failed to write the tag onto the held item.", NamedTextColor.RED));
            return;
        }

        String cap = maxLoss == null || maxLoss < 0 ? "no item cap" : String.valueOf(maxLoss);
        player.sendMessage(Component.text("Tagged " + held.getType() + " with multiplier " + multiplier + " (max loss: " + cap + ").",
                NamedTextColor.GREEN));
    }

    private static void usage(CommandSender sender, String label) {
        sender.sendMessage(Component.text("Usage:", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("/" + label + " reload", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " debug", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " tag <multiplier> [max_loss]", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("max_loss: -1 disables the item cap; 0 prevents wear.", NamedTextColor.GRAY));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("durabilitymodifier.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return List.of("reload", "debug", "tag").stream()
                    .filter(option -> option.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("tag")) {
            return List.of("0.25", "0.5", "1.0");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("tag")) {
            return List.of("1", "2");
        }
        return List.of();
    }
}
