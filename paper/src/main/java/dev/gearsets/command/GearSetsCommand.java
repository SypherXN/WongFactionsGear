package dev.gearsets.command;

import dev.gearsets.GearSetsModule;
import dev.gearsets.config.GearSet;
import dev.gearsets.item.ItemFactory;
import dev.gearsets.logic.SetDetector;
import dev.gearsets.service.GearSetsService;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class GearSetsCommand implements BasicCommand {

    private static final String PERMISSION = "gearsets.admin";
    private static final List<String> SUBCOMMANDS = List.of("info", "give", "list", "reload", "debug");
    private static final List<String> PIECE_ARGS = List.of("all", "head", "chest", "legs", "feet");

    private final GearSetsModule module;
    private final GearSetsService service;
    private final Plugin plugin;

    public GearSetsCommand(GearSetsModule module, GearSetsService service, Plugin plugin) {
        this.module = module;
        this.service = service;
        this.plugin = plugin;
    }

    /**
     * {@code info} is player-facing, so the command itself is registration-open; the admin
     * subcommands check {@link #PERMISSION} in {@link #execute} instead.
     */
    @Override
    public String permission() {
        return null;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (args.length == 0) {
            info(sender, null);
            return;
        }
        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if (!subcommand.equals("info") && !sender.hasPermission(PERMISSION)) {
            sender.sendMessage(Component.text("You do not have permission to use GearSets.", NamedTextColor.RED));
            return;
        }
        switch (subcommand) {
            case "info" -> info(sender, args.length > 1 ? args[1] : null);
            case "list" -> list(sender);
            case "reload" -> reload(sender);
            case "debug" -> debug(sender);
            case "give" -> give(sender, args);
            default -> usage(sender);
        }
    }

    /**
     * Player-facing description of the configured sets, built from the same lore as the issued
     * pieces so the menu and the tooltip cannot drift apart.
     */
    private void info(CommandSender sender, String requested) {
        if (service.sets().isEmpty()) {
            sender.sendMessage(Component.text("No gear sets are loaded.", NamedTextColor.GRAY));
            return;
        }
        Collection<GearSet> sets;
        if (requested == null) {
            sets = service.sets().values();
        } else {
            GearSet set = service.sets().get(requested.toLowerCase(Locale.ROOT));
            if (set == null) {
                sender.sendMessage(Component.text("Unknown set '" + requested + "'. Known: "
                        + String.join(", ", service.sets().keySet()), NamedTextColor.RED));
                return;
            }
            sets = List.of(set);
        }
        for (GearSet set : sets) {
            sender.sendMessage(Component.text()
                    .append(Component.text(set.name(), set.display().color()))
                    .append(Component.text(" (" + set.id() + ")", NamedTextColor.DARK_GRAY))
                    .build());
            List<Component> lore = ItemFactory.lore(set);
            if (lore.isEmpty()) {
                sender.sendMessage(Component.text(" - no bonuses configured", NamedTextColor.GRAY));
                continue;
            }
            for (int i = 2; i < lore.size(); i++) {
                sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY).append(lore.get(i)));
            }
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        boolean admin = source.getSender().hasPermission(PERMISSION);
        List<String> visible = admin ? SUBCOMMANDS : List.of("info");
        if (args.length <= 1) {
            return matching(visible, args.length == 0 ? "" : args[0]);
        }
        if (args[0].equalsIgnoreCase("info")) {
            return args.length == 2 ? matching(service.sets().keySet(), args[1]) : List.of();
        }
        if (!args[0].equalsIgnoreCase("give") || !admin) {
            return List.of();
        }
        if (args.length == 2) {
            return matching(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        if (args.length == 3) {
            return matching(service.sets().keySet(), args[2]);
        }
        if (args.length == 4) {
            return matching(PIECE_ARGS, args[3]);
        }
        return List.of();
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender);
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("Player '" + args[1] + "' is not online.", NamedTextColor.RED));
            return;
        }
        GearSet set = service.sets().get(args[2].toLowerCase(Locale.ROOT));
        if (set == null) {
            sender.sendMessage(Component.text("Unknown set '" + args[2] + "'. Known: "
                    + String.join(", ", service.sets().keySet()), NamedTextColor.RED));
            return;
        }

        List<GearSet.Piece> pieces = new ArrayList<>();
        String pieceArg = args.length > 3 ? args[3] : "all";
        if (pieceArg.equalsIgnoreCase("all")) {
            pieces.addAll(set.pieces().values());
        } else {
            EquipmentSlot slot = slotOf(pieceArg);
            if (slot == null) {
                sender.sendMessage(Component.text("Unknown piece '" + pieceArg + "'. Use all, head, chest, legs or feet.",
                        NamedTextColor.RED));
                return;
            }
            pieces.add(set.pieces().get(slot));
        }

        List<ItemStack> items = new ArrayList<>();
        for (GearSet.Piece piece : pieces) {
            items.add(ItemFactory.create(set, piece, service.setKey(), service.pieceKey()));
        }
        try {
            target.getScheduler().run(this.plugin, task -> {
                if (!target.isOnline()) {
                    return;
                }
                Map<Integer, ItemStack> leftover = target.getInventory().addItem(items.toArray(new ItemStack[0]));
                for (ItemStack drop : leftover.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), drop);
                }
                sender.sendMessage(Component.text("Gave ", NamedTextColor.GRAY)
                        .append(Component.text(pieceArg.equalsIgnoreCase("all") ? "the full " + set.name() + " set" : pieces.get(0).name(),
                                set.display().color()))
                        .append(Component.text(" to " + target.getName() + ".", NamedTextColor.GRAY)));
                if (!leftover.isEmpty()) {
                    sender.sendMessage(Component.text(leftover.size()
                            + " piece(s) did not fit and were dropped at the player.", NamedTextColor.YELLOW));
                }
            }, null);
        } catch (final IllegalPluginAccessException ignored) {
            // The target left or the plugin is shutting down.
        }
    }

    private void list(CommandSender sender) {
        if (service.sets().isEmpty()) {
            sender.sendMessage(Component.text("No gear sets are loaded.", NamedTextColor.GRAY));
            return;
        }
        sender.sendMessage(Component.text("Gear sets:", NamedTextColor.GRAY));
        for (GearSet set : service.sets().values()) {
            sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(set.id(), NamedTextColor.GRAY))
                    .append(Component.text(" " + set.name(), set.display().color())));
            List<Component> lore = ItemFactory.lore(set);
            for (int i = 2; i < lore.size(); i++) {
                sender.sendMessage(Component.text("     ", NamedTextColor.DARK_GRAY).append(lore.get(i)));
            }
        }
    }

    private void reload(CommandSender sender) {
        boolean ok = module.reloadGearSets();
        sender.sendMessage(Component.text(ok ? "GearSets reloaded." : "Reload failed; check the console.",
                ok ? NamedTextColor.GREEN : NamedTextColor.RED));
    }

    private void debug(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Run /gearsets debug as a player.", NamedTextColor.RED));
            return;
        }
        PlayerInventory inventory = player.getInventory();
        sender.sendMessage(Component.text("GearSets debug for " + player.getName() + ":", NamedTextColor.GRAY));
        debugSlot(sender, "head", inventory.getHelmet());
        debugSlot(sender, "chest", inventory.getChestplate());
        debugSlot(sender, "legs", inventory.getLeggings());
        debugSlot(sender, "feet", inventory.getBoots());

        GearSet active = service.setFor(player);
        if (active == null) {
            sender.sendMessage(Component.text("Active set: none (all four tagged pieces, correct slots and materials required)",
                    NamedTextColor.GRAY));
        } else {
            sender.sendMessage(Component.text("Active set: ", NamedTextColor.GRAY)
                    .append(Component.text(active.id() + " (" + active.name() + ")", active.display().color())));
        }
    }

    private void debugSlot(CommandSender sender, String slot, ItemStack item) {
        SetDetector.Tag tag = service.tagsOf(item);
        String description = item == null || item.getType().isAir()
                ? "empty"
                : item.getType() + (tag == null
                        ? " (no GearSets tags)"
                        : " (set=" + tag.set() + ", piece=" + tag.piece() + ")");
        sender.sendMessage(Component.text(" - " + slot + ": " + description, NamedTextColor.DARK_GRAY));
    }

    private void usage(CommandSender sender) {
        sender.sendMessage(Component.text(
                "Usage: /gearsets info [set] | give <player> <set> [piece|all] | list | reload | debug",
                NamedTextColor.GRAY));
    }

    private static EquipmentSlot slotOf(String arg) {
        return switch (arg.toLowerCase(Locale.ROOT)) {
            case "head", "helmet" -> EquipmentSlot.HEAD;
            case "chest", "chestplate" -> EquipmentSlot.CHEST;
            case "legs", "leggings" -> EquipmentSlot.LEGS;
            case "feet", "boots" -> EquipmentSlot.FEET;
            default -> null;
        };
    }

    private static List<String> matching(Collection<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .sorted()
                .toList();
    }
}
