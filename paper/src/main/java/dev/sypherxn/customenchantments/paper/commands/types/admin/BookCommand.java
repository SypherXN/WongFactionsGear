package dev.sypherxn.customenchantments.paper.commands.types.admin;

import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.Scrolls;
import dev.sypherxn.customenchantments.paper.api.objects.CEBook;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class BookCommand extends dev.sypherxn.customenchantments.paper.commands.EnchantCommand {

    public void execute(final CommandSender sender, final String name, final int level, final int amount, final Player player) {
        final PlayerInventory inventory = player.getInventory();

        if (inventory.firstEmpty() == -1) {
            player.sendMessage(Messages.INVENTORY_FULL.getMessage());

            return;
        }
        
        Optional.ofNullable(this.customManager.getEnchantmentFromName(name)).ifPresentOrElse(book -> {
            final ItemStack itemStack = new CEBook(book, level, amount).buildBook(); //todo() random support

            if (itemStack.isEmpty()) {
                sender.sendMessage(Messages.ITEM_CANNOT_BE_EMPTY.getMessage(Map.of(
                        "%command%",
                        "book"
                )));

                return;
            }
            
            inventory.addItem(itemStack);

            final Map<String, String> placeholders = new HashMap<>();

            placeholders.put("%Player%", player.getName());

            sender.sendMessage(Messages.SEND_ENCHANTMENT_BOOK.getMessage(placeholders));
        }, () -> {
            final Map<String, String> placeholders = new HashMap<>();

            placeholders.put("%Category%", name);

            sender.sendMessage(Messages.NOT_A_CATEGORY.getMessage(placeholders));
        });
    }
}