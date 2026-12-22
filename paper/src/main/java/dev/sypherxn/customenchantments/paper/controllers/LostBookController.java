package dev.sypherxn.customenchantments.paper.controllers;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.objects.CEBook;
import dev.sypherxn.customenchantments.paper.api.objects.Category;
import dev.sypherxn.customenchantments.paper.api.objects.LostBook;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.HashMap;
import java.util.concurrent.ThreadLocalRandom;

public class LostBookController implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBookClean(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;

        Player player = event.getPlayer();
        Category category = null;

        if ((event.getItem() == null || event.getAction() != Action.RIGHT_CLICK_AIR) && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = this.methods.getItemInHand(player);

        String data = item.getPersistentDataContainer().get(DataKeys.lost_book.getNamespacedKey(), PersistentDataType.STRING);

        if (data == null) return;

        for (Category eachCategory : enchantmentBookSettings.getCategories()) {
            if (!data.equalsIgnoreCase(eachCategory.getName())) continue;

            category = eachCategory;
        }

        if (category == null) return;

        event.setCancelled(true);

        if (this.methods.isInventoryFull(player)) return;

        LostBook lostBook = category.getLostBook();

        CEBook book = customManager.getRandomEnchantmentBook(category, ThreadLocalRandom.current());

        if (book == null) {
            player.sendMessage(ColorUtils.getPrefix("&cThe category &6" + category.getName() + " &chas no enchantments assigned to it."));
            return;
        }

        ItemStack revealedBook = book.buildBook();
        if (revealedBook.isEmpty()) return;

        this.methods.removeItem(item, player);
        player.getInventory().addItem(revealedBook);

        HashMap<String, String> placeholders = new HashMap<>();

        placeholders.put("%Found%", book.getItemBuilder().getName());

        player.sendMessage(Messages.CLEAN_LOST_BOOK.getMessage(placeholders));

        if (lostBook.useFirework()) this.methods.fireWork(player.getLocation().add(0, 1, 0), lostBook.getFireworkColors());

        if (lostBook.playSound()) player.playSound(player.getLocation(), lostBook.getSound(), 1, 1);
    }
}
