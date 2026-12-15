package dev.sypherxn.customenchantments.paper.commands.types.admin;

import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class LostBookCommand extends dev.sypherxn.customenchantments.paper.commands.EnchantCommand {

    public void execute(final CommandSender sender, final String name, final int amount, final Player player) {
        final PlayerInventory inventory = player.getInventory();

        if (inventory.firstEmpty() == -1) {
            player.sendMessage(Messages.INVENTORY_FULL.getMessage());

            return;
        }

        Optional.ofNullable(this.bookSettings.getCategory(name)).ifPresentOrElse(category -> {
            final ItemStack itemStack = category.getLostBook().getLostBook(category, amount).build();

            if (itemStack.isEmpty()) {
                sender.sendMessage(Messages.ITEM_CANNOT_BE_EMPTY.getMessage(Map.of(
                        "%command%",
                        "lostbook"
                )));

                return;
            }

            inventory.addItem(itemStack);

            final Map<String, String> placeholders = new HashMap<>();

            placeholders.putIfAbsent("%category%", category.getName());

            player.sendMessage(Messages.GET_LOSTBOOK.getMessage(placeholders));

            placeholders.putIfAbsent("%player%", player.getName());

            sender.sendMessage(Messages.GIVE_LOSTBOOK.getMessage(placeholders));
        }, () -> {
            final Map<String, String> placeholders = new HashMap<>();

            placeholders.put("%Category%", name);

            sender.sendMessage(Messages.NOT_A_CATEGORY.getMessage(placeholders));
        });
    }
}