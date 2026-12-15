package dev.sypherxn.customenchantments.paper.commands.types.admin;

import dev.sypherxn.customenchantments.paper.api.builders.types.MenuManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.blacksmith.BlackSmithManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.gkitz.KitsManager;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.utils.ProcNotify;
import dev.sypherxn.customenchantments.paper.api.utils.ProcTest;
import dev.sypherxn.customenchantments.paper.commands.EnchantCommand;
import org.bukkit.command.CommandSender;

public class ReloadCommand extends EnchantCommand {

    public void execute(final CommandSender sender) {
        // One write of every loaded player and one file save, not one per player.
        this.customManager.backupOnlinePlayers();

        this.platform.reload();

        if (this.starter.getNameTagListener() != null) this.starter.getNameTagListener().clearAll();

        MenuManager.load(); // Load customManager after as it will set the enchants in each category.

        this.customManager.load();

        BlackSmithManager.load();

        KitsManager.load();

        // The 100% proc test switch is session state, so a reload drops it too.
        ProcTest.clear();
        ProcNotify.clear();

        sender.sendMessage(Messages.CONFIG_RELOAD.getMessage());
    }
}