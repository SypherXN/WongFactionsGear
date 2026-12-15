package dev.sypherxn.customenchantments.paper.commands.types.admin;

import dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer.TinkererManager;
import dev.sypherxn.customenchantments.paper.api.enums.Dust;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class DustCommand extends dev.sypherxn.customenchantments.paper.commands.EnchantCommand {

    public void execute(final CommandSender sender, final String name, final int amount, final Player player, final int percent, final String tierArgument) {
        final PlayerInventory inventory = player.getInventory();

        if (inventory.firstEmpty() == -1) {
            player.sendMessage(Messages.INVENTORY_FULL.getMessage());

            return;
        }

        final boolean unrestricted = tierArgument == null || tierArgument.equalsIgnoreCase("any") || tierArgument.equalsIgnoreCase("none");
        final String tier = unrestricted ? null : TinkererManager.normalizeDustTier(tierArgument);

        if (!unrestricted && tier == null) {
            sender.sendMessage(Messages.INVALID_TIER.getMessage(Map.of(
                    "%tier%",
                    tierArgument
            )));

            return;
        }

        Optional.ofNullable(Dust.getFromName(name)).ifPresentOrElse(dust -> {
            final ItemStack itemStack;

            if (tier == null) {
                itemStack = dust.getDust(percent, amount);
            } else {
                final int min = TinkererManager.MIN_TIERED_DUST_PERCENT;
                final int max = TinkererManager.MAX_TIERED_DUST_PERCENT;
                final int capped = TinkererManager.clampTieredDustPercent(percent);

                if (dust == Dust.MYSTERY_DUST) {
                    itemStack = dust.getDust(capped, amount, true, tier, min);
                } else {
                    final int chance = percent > 0 ? capped : this.methods.percentPick(max + 1, min);
                    itemStack = dust.getDust(chance, amount, false, tier, null);
                }
            }

            if (itemStack.isEmpty()) {
                sender.sendMessage(Messages.ITEM_CANNOT_BE_EMPTY.getMessage(Map.of(
                        "%command%",
                        "dust"
                )));

                return;
            }

            final Map<String, String> placeholders = new HashMap<>();

            placeholders.put("%Amount%", String.valueOf(amount));
            placeholders.put("%Player%", player.getName());

            inventory.addItem(itemStack);

            switch (dust) {
                case SUCCESS_DUST -> {
                    player.sendMessage(Messages.GET_SUCCESS_DUST.getMessage(placeholders));
                    sender.sendMessage(Messages.GIVE_SUCCESS_DUST.getMessage(placeholders));
                }

                case DESTROY_DUST -> {
                    player.sendMessage(Messages.GET_DESTROY_DUST.getMessage(placeholders));
                    sender.sendMessage(Messages.GIVE_DESTROY_DUST.getMessage(placeholders));
                }

                case MYSTERY_DUST -> {
                    player.sendMessage(Messages.GET_MYSTERY_DUST.getMessage(placeholders));
                    sender.sendMessage(Messages.GIVE_MYSTERY_DUST.getMessage(placeholders));
                }
            }
        }, () -> {
            final Map<String, String> placeholders = new HashMap<>();

            placeholders.put("%Category%", name);

            sender.sendMessage(Messages.NOT_A_CATEGORY.getMessage(placeholders));
        });
    }
}