package com.badbones69.customenchantments.paper.commands.types.player;

import com.badbones69.customenchantments.paper.api.builders.types.ShopMenu;
import com.badbones69.customenchantments.paper.api.enums.Messages;
import com.badbones69.customenchantments.paper.api.managers.ShopManager;
import com.badbones69.customenchantments.paper.commands.EnchantCommand;
import dev.triumphteam.cmd.bukkit.annotation.Permission;
import dev.triumphteam.cmd.core.annotations.Command;
import dev.triumphteam.cmd.core.annotations.Syntax;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionDefault;

public class HelpCommand extends EnchantCommand {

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
    public void execute(final CommandSender sender) {
        sender.sendMessage(Messages.HELP.getMessage());
    }
}