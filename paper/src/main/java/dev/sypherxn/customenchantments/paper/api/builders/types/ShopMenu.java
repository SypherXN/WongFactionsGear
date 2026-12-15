package dev.sypherxn.customenchantments.paper.api.builders.types;

import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.builders.InventoryBuilder;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.economy.CurrencyAPI;
import dev.sypherxn.customenchantments.paper.api.managers.ShopManager;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import java.util.HashMap;
import java.util.Map;

public class ShopMenu extends InventoryBuilder {

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final CurrencyAPI currencyAPI = this.starter.getCurrencyAPI();

    private final ShopManager shopManager = this.starter.getShopManager();

    public ShopMenu(Player player, int size, String title) {
        super(player, size, title);
    }

    @Override
    public InventoryBuilder build() {
        HashMap<String, String> placeholders = new HashMap<>();

        for (Currency currency : Currency.values()) {
            placeholders.put("%" + currency.getName() + "%", String.valueOf(this.currencyAPI.getCurrency(getPlayer(), currency)));
        }

        for (Map.Entry<ItemBuilder, Integer> itemBuilders : this.shopManager.getCustomizerItems().entrySet()) {
            final int slot = itemBuilders.getValue();
            if (slot < 0 || slot >= getInventory().getSize()) continue;
            itemBuilders.getKey().setNamePlaceholders(placeholders).setLorePlaceholders(placeholders);
            getInventory().setItem(slot, itemBuilders.getKey().build());
        }

        for (Map.Entry<ItemBuilder, Integer> itemBuilders : this.shopManager.getShopItems().entrySet()) {
            final int slot = itemBuilders.getValue();
            if (slot < 0 || slot >= getInventory().getSize()) continue;
            getInventory().setItem(slot, itemBuilders.getKey().build());
        }

        return this;
    }
}