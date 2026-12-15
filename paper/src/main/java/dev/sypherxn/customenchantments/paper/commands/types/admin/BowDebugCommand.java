package dev.sypherxn.customenchantments.paper.commands.types.admin;

import dev.sypherxn.customenchantments.paper.api.utils.BowDebug;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import org.bukkit.command.CommandSender;

public class BowDebugCommand extends dev.sypherxn.customenchantments.paper.commands.EnchantCommand {

    public void execute(final CommandSender sender) {
        BowDebug.toggle();

        sender.sendMessage(ColorUtils.color("&7[bowdebug] now &6" + (BowDebug.isEnabled() ? "ON" : "OFF")));
    }
}
