package com.badbones69.customenchantments.paper.commands.types.admin;

import com.badbones69.customenchantments.paper.api.builders.types.MenuManager;
import com.badbones69.customenchantments.paper.api.builders.types.blacksmith.BlackSmithManager;
import com.badbones69.customenchantments.paper.api.builders.types.gkitz.KitsManager;
import com.badbones69.customenchantments.paper.api.enums.Messages;
import com.badbones69.customenchantments.paper.api.utils.ProcNotify;
import com.badbones69.customenchantments.paper.api.utils.ProcTest;
import com.badbones69.customenchantments.paper.commands.EnchantCommand;
import dev.triumphteam.cmd.bukkit.annotation.Permission;
import dev.triumphteam.cmd.core.annotations.Command;
import dev.triumphteam.cmd.core.annotations.Syntax;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionDefault;

public class ReloadCommand extends EnchantCommand {

    @Command("reload")
    @Permission(value = "customenchantments.reload", def = PermissionDefault.OP)
    @Syntax("/customenchantments reload")
    public void execute(final CommandSender sender) {
        // One write of every loaded player and one file save, not one per player.
        this.crazyManager.backupOnlinePlayers();

        this.platform.reload();

        if (this.starter.getNameTagListener() != null) this.starter.getNameTagListener().clearAll();

        MenuManager.load(); // Load crazyManager after as it will set the enchants in each category.

        this.crazyManager.load();

        BlackSmithManager.load();

        KitsManager.load();

        // The 100% proc test switch is session state, so a reload drops it too.
        ProcTest.clear();
        ProcNotify.clear();

        sender.sendMessage(Messages.CONFIG_RELOAD.getMessage());
    }
}