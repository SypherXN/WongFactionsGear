package dev.sypherxn.customenchantments.paper.commands.types.admin.debug;

import dev.sypherxn.customenchantments.paper.api.MigrateManager;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.commands.EnchantCommand;
import org.bukkit.command.CommandSender;

public class ConvertCommand extends EnchantCommand {

    public void execute(final CommandSender sender) {
        sender.sendMessage(ColorUtils.color("""
                            \n&8&m=======================================================
                            &eTrying to update config FileKeys.
                            &eMake sure to check console for more information.
                            &8&m=======================================================
                            """));

        MigrateManager.convert();
    }
}
