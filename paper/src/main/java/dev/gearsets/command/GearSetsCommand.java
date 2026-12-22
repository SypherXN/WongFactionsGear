package dev.gearsets.command;

import dev.gearsets.GearSetsModule;
import dev.gearsets.config.GearSet;
import dev.gearsets.config.SetConfig;
import dev.gearsets.item.ItemFactory;
import dev.gearsets.logic.SetDetector;
import dev.gearsets.service.GearSetsService;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
            } else {
                for (int i = 2; i < lore.size(); i++) {
                    sender.sendMessage(Component.text(" - ", NamedTextColor.DARK_GRAY).append(lore.get(i)));
                }
            }
            sendWeapons(sender, set, " - ", "     ");
        }
    }

    /** One header line per configured weapon followed by its bonus lines; nothing for weaponless sets. */
    private static void sendWeapons(CommandSender sender, GearSet set, String headerPrefix, String linePrefix) {
        for (GearSet.Weapon weapon : set.weapons().values()) {
            sender.sendMessage(Component.text(headerPrefix, NamedTextColor.DARK_GRAY)
                    .append(Component.text("Weapon: ", NamedTextColor.GRAY))
                    .append(Component.text(weapon.name(), set.display().color()))
                    .append(Component.text(" (" + weapon.id() + ")", NamedTextColor.DARK_GRAY)));
            List<Component> lore = ItemFactory.weaponLore(set, weapon);
            for (int i = 2; i < lore.size(); i++) {
                sender.sendMessage(Component.text(linePrefix, NamedTextColor.DARK_GRAY).append(lore.get(i)));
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
            return matching(giveSuggestions(service.sets().get(args[2].toLowerCase(Locale.ROOT))), args[3]);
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

        GiveSelection selection = resolveGive(set, args.length > 3 ? args[3] : null);
        if (selection.error() != null) {
            sender.sendMessage(Component.text(selection.error(), NamedTextColor.RED));
            return;
        }

        List<ItemStack> items = new ArrayList<>();
        for (GearSet.Piece piece : selection.pieces()) {
            items.add(ItemFactory.create(set, piece, service.setKey(), service.pieceKey()));
        }
        for (GearSet.Weapon weapon : selection.weapons()) {
            items.add(ItemFactory.createWeapon(set, weapon, service.setKey(), service.weaponKey()));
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
                        .append(Component.text(selection.label(), set.display().color()))
                        .append(Component.text(" to " + target.getName() + ".", NamedTextColor.GRAY)));
                if (!leftover.isEmpty()) {
                    sender.sendMessage(Component.text(leftover.size()
                            + " item(s) did not fit and were dropped at the player.", NamedTextColor.YELLOW));
                }
            }, null);
        } catch (final IllegalPluginAccessException exception) {
            // The plugin is shutting down; tell the sender nothing was delivered.
            sender.sendMessage(Component.text("Could not give the set: the plugin is shutting down.",
                    NamedTextColor.RED));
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
            sendWeapons(sender, set, "     ", "       ");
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

        ItemStack mainHand = inventory.getItemInMainHand();
        GearSet.Weapon weapon = service.heldWeaponFor(player);
        if (weapon != null) {
            sender.sendMessage(Component.text("Active weapon: ", NamedTextColor.GRAY)
                    .append(Component.text(weapon.id() + " (" + weapon.name() + ")",
                            active != null ? active.display().color() : NamedTextColor.GRAY)));
        } else {
            sender.sendMessage(Component.text("Active weapon: none (" + inactiveWeaponReason(active,
                    service.weaponTagsOf(mainHand), mainHand == null ? null : mainHand.getType()) + ")",
                    NamedTextColor.GRAY));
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
                "Usage: /gearsets info [set] | give <player> <set> [piece|weapon|all|full] | list | reload | debug",
                NamedTextColor.GRAY));
    }

    private static EquipmentSlot slotOf(String arg) {
        return SetConfig.lookupSlot(arg);
    }

    /**
     * What a {@code give} argument resolves to: the armor pieces and weapons to hand over plus the
     * label for the confirmation message, or an {@code error} (pieces/weapons then empty).
     */
    record GiveSelection(List<GearSet.Piece> pieces, List<GearSet.Weapon> weapons, String label, String error) {
        static GiveSelection failure(String message) {
            return new GiveSelection(List.of(), List.of(), null, message);
        }
    }

    /** Armor pieces in fixed head-to-feet order (the set's piece map has no defined order). */
    private static List<GearSet.Piece> armorOf(GearSet set) {
        List<GearSet.Piece> pieces = new ArrayList<>(4);
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            GearSet.Piece piece = set.pieces().get(slot);
            if (piece != null) {
                pieces.add(piece);
            }
        }
        return pieces;
    }

    /**
     * Resolves the optional fourth {@code give} argument: null/{@code all} = armor only (the
     * pre-weapon behaviour), {@code full} = armor plus every configured weapon, a slot name or
     * alias = that piece, otherwise a weapon id of the set (case-insensitive). Pure; no Bukkit state.
     */
    static GiveSelection resolveGive(GearSet set, String arg) {
        String key = arg == null ? "all" : arg.trim().toLowerCase(Locale.ROOT);
        if (key.equals("all")) {
            return new GiveSelection(armorOf(set), List.of(), "the full " + set.name() + " set", null);
        }
        if (key.equals("full")) {
            if (set.weapons().isEmpty()) {
                return new GiveSelection(armorOf(set), List.of(), "the full " + set.name() + " set", null);
            }
            return new GiveSelection(armorOf(set), List.copyOf(set.weapons().values()),
                    "the full " + set.name() + " set with its weapons", null);
        }
        EquipmentSlot slot = slotOf(key);
        if (slot != null) {
            GearSet.Piece piece = set.pieces().get(slot);
            if (piece == null) {
                return GiveSelection.failure("Set '" + set.id() + "' has no " + key + " piece.");
            }
            return new GiveSelection(List.of(piece), List.of(), piece.name(), null);
        }
        GearSet.Weapon weapon = set.weapons().get(key);
        if (weapon != null) {
            return new GiveSelection(List.of(), List.of(weapon), weapon.name(), null);
        }
        return GiveSelection.failure(unknownGiveMessage(set, arg));
    }

    static String unknownGiveMessage(GearSet set, String arg) {
        String message = "Unknown piece or weapon '" + arg + "'. Use all, full, head, chest, legs or feet";
        if (set.weapons().isEmpty()) {
            return message + ".";
        }
        return message + ", or a weapon: " + String.join(", ", set.weapons().keySet()) + ".";
    }

    /** Fourth-argument completions for {@code give}; {@code full} only when the set has weapons. */
    static List<String> giveSuggestions(GearSet set) {
        List<String> options = new ArrayList<>(PIECE_ARGS);
        if (set != null && !set.weapons().isEmpty()) {
            options.add("full");
            options.addAll(set.weapons().keySet());
        }
        return options;
    }

    /**
     * Why a main-hand item is not an active set weapon, mirroring the checks in
     * {@code GearSetsService.weaponFor}. Pure; {@code material} may be null for an empty hand.
     */
    static String inactiveWeaponReason(GearSet active, GearSetsService.WeaponTag tag, Material material) {
        if (material == null || material == Material.AIR) {
            return "main hand is empty";
        }
        if (tag == null || tag.weapon() == null) {
            return "main hand item has no weapon tags";
        }
        if (active == null) {
            return "no full armor set is active";
        }
        if (active.weapons().isEmpty()) {
            return "set " + active.id() + " has no weapons";
        }
        if (tag.set() == null || !tag.set().equals(active.id())) {
            return "weapon belongs to set " + tag.set() + ", active set is " + active.id();
        }
        if (tag.weapon() == null || tag.weapon().isBlank()) {
            return "weapon tag has no id";
        }
        GearSet.Weapon configured = active.weapons().get(tag.weapon().trim().toLowerCase(Locale.ROOT));
        if (configured == null) {
            return "unknown weapon id " + tag.weapon() + " for set " + active.id();
        }
        if (configured.material() != material) {
            return "material " + material + " does not match configured " + configured.material();
        }
        return "weapon did not match";
    }

    private static List<String> matching(Collection<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .sorted()
                .toList();
    }
}
