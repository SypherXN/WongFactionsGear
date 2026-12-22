package dev.sypherxn.customenchantments.paper.commands.types.admin;

import dev.sypherxn.customenchantments.paper.api.builders.types.MenuManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.ShopMenu;
import dev.sypherxn.customenchantments.paper.api.managers.ShopManager;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.api.utils.ProcNotify;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.objects.CEBook;
import dev.sypherxn.customenchantments.paper.commands.types.admin.crystal.CrystalCommand;
import dev.sypherxn.customenchantments.paper.commands.types.admin.crystal.ScramblerCommand;
import dev.sypherxn.customenchantments.paper.commands.types.admin.crystal.SlotCrystalCommand;
import dev.sypherxn.customenchantments.paper.commands.types.admin.debug.CheckCommand;
import dev.sypherxn.customenchantments.paper.commands.types.admin.debug.ConvertCommand;
import dev.sypherxn.customenchantments.paper.commands.types.admin.debug.DebugCommand;
import dev.sypherxn.customenchantments.paper.commands.types.admin.debug.FixCommand;
import com.ryderbelserion.fusion.core.utils.StringUtils;
import dev.triumphteam.cmd.bukkit.annotation.Permission;
import dev.triumphteam.cmd.core.annotations.ArgName;
import dev.triumphteam.cmd.core.annotations.Command;
import dev.triumphteam.cmd.core.annotations.Flag;
import dev.triumphteam.cmd.core.annotations.Join;
import dev.triumphteam.cmd.core.annotations.Suggestion;
import dev.triumphteam.cmd.core.annotations.Syntax;
import dev.triumphteam.cmd.core.argument.keyed.Flags;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.permissions.PermissionDefault;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class EnchantCommand extends dev.sypherxn.customenchantments.paper.commands.EnchantCommand {

    private final BookCommand bookCommand = new BookCommand();
    private final BottleCommand bottleCommand = new BottleCommand();
    private final BowDebugCommand bowDebugCommand = new BowDebugCommand();
    private final DustCommand dustCommand = new DustCommand();
    private final LostBookCommand lostBookCommand = new LostBookCommand();
    private final NameTagCommand nameTagCommand = new NameTagCommand();
    private final ProcTestCommand procTestCommand = new ProcTestCommand();
    private final RandomGearCommand randomGearCommand = new RandomGearCommand();
    private final ReloadCommand reloadCommand = new ReloadCommand();
    private final ScrollCommand scrollCommand = new ScrollCommand();
    private final CrystalCommand crystalCommand = new CrystalCommand();
    private final ScramblerCommand scramblerCommand = new ScramblerCommand();
    private final SlotCrystalCommand slotCrystalCommand = new SlotCrystalCommand();
    private final CheckCommand checkCommand = new CheckCommand();
    private final ConvertCommand convertCommand = new ConvertCommand();
    private final DebugCommand debugCommand = new DebugCommand();
    private final FixCommand fixCommand = new FixCommand();

    @Command
    @Permission(value = "customenchantments.gui", def = PermissionDefault.TRUE)
    @Syntax("/customenchantments")
    public void gui(final Player player) {
        final ShopManager shopManager = this.starter.getShopManager();
        player.openInventory(new ShopMenu(player, shopManager.getInventorySize(), shopManager.getInventoryName()).build().getInventory());
    }

    @Command("help")
    @Permission(value = "customenchantments.help", def = PermissionDefault.TRUE)
    @Syntax("/customenchantments help")
    public void help(final CommandSender sender) {
        sender.sendMessage(Messages.HELP.getMessage());
    }

    @Command("limit")
    @Permission(value = "customenchantments.limit", def = PermissionDefault.TRUE)
    @Syntax("/customenchantments limit")
    public void limit(final Player player) {
        final Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%bypass%", String.valueOf(player.hasPermission("customenchantments.bypass.limit")));
        final ItemStack item = player.getInventory().getItemInMainHand();
        int limit = this.customManager.getPlayerMaxEnchantments(player);
        int baseLimit = this.customManager.getPlayerBaseEnchantments(player);
        int slotModifier = item.isEmpty() ? 0 : this.customManager.getEnchantmentLimiter(item);
        int enchantAmount = item.isEmpty() ? 0 : this.bookSettings.getEnchantmentAmount(item, this.customManager.checkVanillaLimit());
        int canAdd = Math.min(baseLimit - slotModifier, limit);
        placeholders.put("%limit%", String.valueOf(limit));
        placeholders.put("%baseLimit%", String.valueOf(baseLimit));
        placeholders.put("%vanilla%", String.valueOf(this.customManager.checkVanillaLimit()));
        placeholders.put("%item%", String.valueOf(enchantAmount));
        placeholders.put("%slotCrystal%", String.valueOf(-slotModifier));
        placeholders.put("%space%", String.valueOf(canAdd - enchantAmount));
        placeholders.put("%canHave%", String.valueOf(canAdd));
        placeholders.put("%limitSetInConfig%", String.valueOf(this.customManager.useConfigLimit()));
        player.sendMessage(Messages.LIMIT_COMMAND.getMessage(placeholders));
    }

    @Command("procnotify")
    @Permission(value = "customenchantments.procnotify", def = PermissionDefault.TRUE)
    @Syntax("/customenchantments procnotify")
    public void procnotify(final Player player) {
        final ProcNotify.Mode mode = ProcNotify.cycle(player.getUniqueId());
        final String state = switch (mode) {
            case OFF -> "&cOFF";
            case ACTIONBAR -> "&aACTION BAR";
            case CHAT -> "&aCHAT";
        };
        player.sendMessage(ColorUtils.color("&7[customenchantments] Proc messages are now " + state + "&7."));
    }

    @Command(value = "add")
    @Permission(value = "customenchantments.add", def = PermissionDefault.OP)
    @Syntax("/customenchantments add <enchantment> <level>")
    public void add(final Player player, @ArgName("custom_enchantment") @Suggestion("enchantments") final String enchantment, @Suggestion("enchantment_numbers") final int level) {
        final PlayerInventory inventory = player.getInventory();

        final ItemStack itemStack = inventory.getItemInMainHand();

        if (itemStack.isEmpty()) {
            player.sendMessage(Messages.DOESNT_HAVE_ITEM_IN_HAND.getMessage());

            return;
        }

        final Map<String, String> placeholders = new HashMap<>();

        Optional.ofNullable(this.customManager.getEnchantmentFromName(enchantment)).ifPresentOrElse(context -> {
            this.customManager.addEnchantment(itemStack, context, level);
        }, () -> Optional.ofNullable(this.methods.getEnchantment(enchantment)).ifPresentOrElse(context -> {
            itemStack.addUnsafeEnchantment(context, level);
        }, () -> {
            placeholders.put("%Enchantment%", enchantment);

            player.sendMessage(Messages.NOT_AN_ENCHANTMENT.getMessage(placeholders));
        }));
    }

    @Command(value = "spawn")
    @Permission(value = "customenchantments.spawn", def = PermissionDefault.OP)
    @Flag(flag = "enchantment", suggestion = "custom_enchantments", argument = String.class)
    @Flag(flag = "category", suggestion = "categories", argument = String.class)
    @Flag(flag = "world", suggestion = "worlds", argument = String.class)
    @Flag(flag = "level", suggestion = "numbers", argument = String.class)
    @Flag(flag = "x", argument = Integer.class)
    @Flag(flag = "y", argument = Integer.class)
    @Flag(flag = "z", argument = Integer.class)
    @Syntax("/customenchantments spawn [-enchantment/-category] [-world,-level,-x,-y,-z]")
    public void spawn(final CommandSender sender, final Flags flags) {
        if (!flags.hasFlags()) {
            sender.sendRichMessage("<red>You are lacking command flags for this command!");

            return;
        }

        final Location location = sender instanceof Player player ? player.getLocation() : new Location(this.server.getWorlds().getFirst(), 0, 0, 0);

        final AtomicInteger level = new AtomicInteger(1);

        if (flags.hasFlag("w")) {
            flags.getFlagValue("w").ifPresent(name -> {
                final NamespacedKey key = NamespacedKey.fromString(name);

                if (key != null) {
                    final World world = this.server.getWorld(key);

                    if (world != null) {
                        location.setWorld(world);
                    }
                }
            });
        }

        if (flags.hasFlag("x")) {
            flags.getFlagValue("x").flatMap(StringUtils::tryParseInt).ifPresent(context -> location.setX(context.intValue()));
        }

        if (flags.hasFlag("y")) {
            flags.getFlagValue("y").flatMap(StringUtils::tryParseInt).ifPresent(context -> location.setY(context.intValue()));
        }

        if (flags.hasFlag("z")) {
            flags.getFlagValue("z").flatMap(StringUtils::tryParseInt).ifPresent(context -> location.setZ(context.intValue()));
        }

        if (flags.hasFlag("level")) {
            flags.getFlagValue("level").ifPresent(value -> {
                if (value.contains("-")) {
                    level.set(this.methods.getRandomNumber(value));

                    return;
                }

                level.set(StringUtils.tryParseInt(value).orElse(1).intValue());
            });
        }

        final Map<String, String> placeholders = new HashMap<>();

        final World world = location.getWorld();

        final AtomicReference<ItemStack> reference = new AtomicReference<>(ItemStack.empty());

        final AtomicReference<String> enchantReference = new AtomicReference<>();

        if (flags.hasFlag("e")) {
            flags.getFlagValue("e").flatMap(context -> {
                enchantReference.set(context);

                return Optional.ofNullable(this.customManager.getEnchantmentFromName(context));
            }).ifPresent(enchantment -> reference.set(new CEBook(enchantment, level.get()).buildBook()));
        } else if (flags.hasFlag("c")) {
            flags.getFlagValue("c").flatMap(context -> {
                enchantReference.set(context);

                return Optional.ofNullable(this.bookSettings.getCategory(context));
            }).ifPresent(category -> reference.set(category.getLostBook().getLostBook(category).build()));
        }

        final ItemStack itemStack = reference.get();

        if (itemStack.isEmpty()) {
            placeholders.put("%Enchantment%", enchantReference.get());

            sender.sendMessage(Messages.NOT_AN_ENCHANTMENT.getMessage(placeholders));

            return;
        }

        // The command can run on another region's thread (or the console), so the
        // drop is handed to the region that owns the target location.
        final Location dropLocation = location.clone();

        this.server.getRegionScheduler().execute(this.plugin, dropLocation, () -> world.dropItemNaturally(dropLocation, itemStack));

        placeholders.put("%World%", location.getWorld().getName());
        placeholders.put("%X%", String.valueOf(location.getBlockX()));
        placeholders.put("%Y%", String.valueOf(location.getBlockY()));
        placeholders.put("%Z%", String.valueOf(location.getBlockZ()));

        sender.sendMessage(Messages.SPAWNED_BOOK.getMessage(placeholders));
    }

    @Command(value = "info")
    @Permission(value = "customenchantments.info", def = PermissionDefault.TRUE)
    @Syntax("/customenchantments info [enchantment]")
    public void info(final Player player, @dev.triumphteam.cmd.core.annotations.Optional @Suggestion("enchantments_info") final String enchantment) {
        if (enchantment == null || enchantment.isBlank()) {
            MenuManager.openInfoMenu(player);

            return;
        }

        final Map<String, String> placeholders = new HashMap<>();

        Optional.ofNullable(this.methods.getFromName(enchantment)).ifPresentOrElse(context -> MenuManager.openInfoMenu(player, context), () ->
                Optional.ofNullable(this.customManager.getEnchantmentFromName(enchantment)).ifPresentOrElse(context -> {
                    player.sendMessage(context.getInfoName());
                    context.getInfoDescription().forEach(player::sendMessage);
                }, () -> {
                    placeholders.put("%Enchantment%", enchantment);

                    player.sendMessage(Messages.NOT_AN_ENCHANTMENT.getMessage(placeholders));
                }));
    }

    @Command(value = "remove")
    @Permission(value = "customenchantments.remove", def = PermissionDefault.OP)
    @Syntax("/customenchantments remove <enchantment>")
    public void remove(final Player player, @Suggestion("player_enchantments") final String enchantment) {
        final PlayerInventory inventory = player.getInventory();

        final ItemStack itemStack = inventory.getItemInMainHand();

        if (itemStack.isEmpty()) {
            player.sendMessage(Messages.DOESNT_HAVE_ITEM_IN_HAND.getMessage());

            return;
        }

        final Map<String, String> placeholders = new HashMap<>();

        Optional.ofNullable(this.customManager.getEnchantmentFromName(enchantment)).ifPresentOrElse(context -> {
            if (this.bookSettings.getEnchantments(itemStack).containsKey(context)) {
                this.methods.setItemInHand(player, this.bookSettings.removeEnchantment(itemStack, context));

                placeholders.put("%Enchantment%", context.getCustomName());

                player.sendMessage(Messages.REMOVED_ENCHANTMENT.getMessage(placeholders).replace("&", ""));
            }
        }, () -> Optional.ofNullable(this.methods.getEnchantment(enchantment)).ifPresentOrElse(itemStack::removeEnchantment, () -> {
            placeholders.put("%Enchantment%", enchantment);

            player.sendMessage(Messages.DOESNT_HAVE_ENCHANTMENT.getMessage(placeholders));
        }));
    }

    @Command(value = "dust")
    @Permission(value = "customenchantments.dust", def = PermissionDefault.OP)
    @Syntax("/customenchantments dust <destroy,failed,mystery,success> <amount> [player] [percent] [tier]")
    public void dust(final CommandSender sender, @Suggestion("dust") final String name, @Suggestion("numbers") final int amount, final Player player, @Suggestion("numbers") final int percent, @dev.triumphteam.cmd.core.annotations.Optional @Suggestion("tiers") final String tier) {
        this.dustCommand.execute(sender, name, amount, player, percent, tier);
    }

    @Command(value = "scroll")
    @Permission(value = "customenchantments.scroll", def = PermissionDefault.OP)
    @Syntax("/customenchantments scroll <White/Black/Transmog> <amount> [player]")
    public void scroll(final CommandSender sender, @Suggestion("scrolls") final String name, @Suggestion("numbers") final int amount, final Player player) {
        this.scrollCommand.execute(sender, name, amount, player);
    }

    @Command("reload")
    @Permission(value = "customenchantments.reload", def = PermissionDefault.OP)
    @Syntax("/customenchantments reload")
    public void reload(final CommandSender sender) {
        this.reloadCommand.execute(sender);
    }

    @Command("fix")
    @Permission(value = "customenchantments.fix", def = PermissionDefault.OP)
    @Syntax("/customenchantments fix")
    public void fix(final CommandSender sender) {
        this.fixCommand.execute(sender);
    }

    @Command("randomgear")
    @Permission(value = "customenchantments.randomgear", def = PermissionDefault.OP)
    @Syntax("/customenchantments randomgear <hand|material> <rarity|any|mixed> <count|min-max> [player]")
    public void randomgear(final CommandSender player, final String source, final String rarity, final String count,
                           @Suggestion("players") @dev.triumphteam.cmd.core.annotations.Optional final Player target) {
        this.randomGearCommand.execute(player, source, rarity, count, target);
    }

    @Command("debug")
    @Permission(value = "customenchantments.debug", def = PermissionDefault.OP)
    @Syntax("/customenchantments debug")
    public void debug(final CommandSender sender) {
        this.debugCommand.execute(sender);
    }

    @Command("proctest")
    @Permission(value = "customenchantments.proctest", def = PermissionDefault.OP)
    @Syntax("/customenchantments proctest <player>")
    public void proctest(final CommandSender sender, final Player target) {
        this.procTestCommand.execute(sender, target);
    }

    @Command(value = "bowdebug", alias = "cebowdebug")
    @Permission(value = "customenchantments.bowdebug", def = PermissionDefault.OP)
    @Syntax("/customenchantments bowdebug")
    public void bowdebug(final CommandSender sender) {
        this.bowDebugCommand.execute(sender);
    }

    @Command("nametag")
    @Permission(value = "customenchantments.nametag", def = PermissionDefault.OP)
    @Syntax("/customenchantments nametag <amount> [player]")
    public void nametag(final CommandSender sender, @Suggestion("numbers") final int amount, @dev.triumphteam.cmd.core.annotations.Optional final Player target) {
        this.nameTagCommand.give(sender, amount, target);
    }

    @Command("nametagset")
    @Syntax("/customenchantments nametagset <token> <name>")
    public void nametagset(final Player player, final String token, @Join final String name) {
        this.nameTagCommand.setName(player, token, name);
    }

    @Command("nametagconfirm")
    @Syntax("/customenchantments nametagconfirm <token>")
    public void nametagconfirm(final Player player, final String token) {
        this.nameTagCommand.confirm(player, token);
    }

    @Command("nametagcancel")
    @Syntax("/customenchantments nametagcancel <token>")
    public void nametagcancel(final Player player, final String token) {
        this.nameTagCommand.cancel(player, token);
    }

    @Command(value = "book")
    @Permission(value = "customenchantments.book", def = PermissionDefault.OP)
    @Syntax("/customenchantments book <enchantment> <level> <amount> [player]")
    public void book(final CommandSender sender, @ArgName("custom_enchantment") @Suggestion("custom_enchantments") final String name, @Suggestion("ce_enchantment_numbers") final int level, @Suggestion("numbers") final int amount, final Player player) {
        this.bookCommand.execute(sender, name, level, amount, player);
    }

    @Command("bottle")
    @Permission(value = "customenchantments.bottle", def = PermissionDefault.OP)
    @Syntax("/customenchantments bottle [player] [xp-amount] [amount]")
    public void bottle(final CommandSender sender, final Player player, @Suggestion("numbers") final int xp, @Suggestion("numbers") final int amount) {
        this.bottleCommand.execute(sender, player, xp, amount);
    }

    @Command("convert")
    @Permission(value = "customenchantments.convert", def = PermissionDefault.OP)
    @Syntax("/customenchantments convert")
    public void convert(final CommandSender sender) {
        this.convertCommand.execute(sender);
    }

    @Command(value = "lostbook", alias = {"lb"})
    @Permission(value = "customenchantments.lostbook", def = PermissionDefault.OP)
    @Syntax("/customenchantments lostbook <category> <amount> [player]")
    public void lostbook(final CommandSender sender, @Suggestion("categories") final String name, @Suggestion("numbers") final int amount, final Player player) {
        this.lostBookCommand.execute(sender, name, amount, player);
    }

    @Command(value = "check", alias = "checkenchants")
    @Permission(value = "customenchantments.check", def = PermissionDefault.OP)
    @Syntax("/customenchantments check [player]")
    public void check(final CommandSender sender, @Suggestion("players") final Player player) {
        this.checkCommand.execute(sender, player);
    }

    @Command("crystal")
    @Permission(value = "customenchantments.crystal", def = PermissionDefault.OP)
    @Syntax("/customenchantments crystal [amount] [player]")
    public void crystal(final CommandSender sender, @Suggestion("numbers") final int amount, final Player player) {
        this.crystalCommand.execute(sender, amount, player);
    }

    @Command("slotcrystal")
    @Permission(value = "customenchantments.slotcrystal", def = PermissionDefault.OP)
    @Syntax("/customenchantments slotcrystal [amount] [player]")
    public void slotcrystal(final CommandSender sender, @Suggestion("numbers") final int amount, final Player player) {
        this.slotCrystalCommand.execute(sender, amount, player);
    }

    @Command("scrambler")
    @Permission(value = "customenchantments.scrambler", def = PermissionDefault.OP)
    @Syntax("/customenchantments scrambler [amount] [player]")
    public void scrambler(final CommandSender sender, @Suggestion("numbers") final int amount, final Player player) {
        this.scramblerCommand.execute(sender, amount, player);
    }
}
