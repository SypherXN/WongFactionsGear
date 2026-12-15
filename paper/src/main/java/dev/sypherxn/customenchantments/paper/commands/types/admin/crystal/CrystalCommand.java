package dev.sypherxn.customenchantments.paper.commands.types.admin.crystal;

import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.commands.EnchantCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import java.util.HashMap;
import java.util.Map;

public class CrystalCommand extends EnchantCommand {

    public void execute(final CommandSender sender, final int amount, final Player player) {
        final ItemStack itemStack = this.crystal.getCrystal(amount);
        
        if (itemStack.isEmpty()) {
            sender.sendMessage(Messages.ITEM_CANNOT_BE_EMPTY.getMessage(Map.of(
                    "%command%",
                    "crystal"
            )));
            
            return;
        }

        final PlayerInventory inventory = player.getInventory();

        if (inventory.firstEmpty() == -1) {
            player.sendMessage(Messages.INVENTORY_FULL.getMessage());

            return;
        }

        final Map<String, String> placeholders = new HashMap<>();
        
        placeholders.put("%Amount%", String.valueOf(amount));
        placeholders.put("%Player%", player.getName());
        
        inventory.addItem(itemStack);

        sender.sendMessage(Messages.GIVE_PROTECTION_CRYSTAL.getMessage(placeholders));
        player.sendMessage(Messages.GET_PROTECTION_CRYSTAL.getMessage(placeholders));
    }
}