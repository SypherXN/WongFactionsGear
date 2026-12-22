package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer.TinkererManager;
import dev.sypherxn.customenchantments.paper.api.enums.Dust;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DustData;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.EnchantedBook;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import com.google.gson.Gson;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class DustControlListener implements Listener {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    private void setBookLore(ItemStack item, int percent, String rate, CEnchantment enchantment, EnchantedBook data) {
        final List<Component> lore = new ArrayList<>();

        if (rate.equalsIgnoreCase("Success")) {
            data.setSuccessChance(percent);
        } else {
            data.setDestroyChance(percent);
        }

        final YamlConfiguration configuration = FileKeys.CONFIG.getConfiguration();

        for (final String line : configuration.getStringList("Settings.EnchantmentBookLore")) {
            if (line.toLowerCase().contains("%description%")) {
                enchantment.getInfoDescription().forEach(lines -> lore.add(ColorUtils.legacyTranslateColourCodes(lines)));

                continue;
            }

            TextComponent lineToAdd = ColorUtils.legacyTranslateColourCodes(line.replaceAll("(%Success_Rate%|%success_rate%)", String.valueOf(data.getSuccessChance())).replaceAll("(%Destroy_Rate%|%destroy_rate%)", String.valueOf(data.getDestroyChance())));

            lore.add(lineToAdd);
        }

        item.editPersistentDataContainer(container -> container.set(DataKeys.stored_enchantments.getNamespacedKey(), PersistentDataType.STRING, Methods.getGson().toJson(data)));

        item.setData(DataComponentTypes.LORE, ItemLore.lore().addLines(lore).build());
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) { // dust use
        if (event.getCurrentItem() == null) return;

        Player player = (Player) event.getWhoClicked();

        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        ItemStack book = event.getCurrentItem();
        ItemStack dust = event.getCursor();

        if (book.getAmount() > 1) return;

        final PersistentDataContainerView container = dust.getPersistentDataContainer();
        final PersistentDataContainerView bookContainer = book.getPersistentDataContainer();

        final Gson gson = Methods.getGson();

        final DustData dustData = gson.fromJson(container.get(DataKeys.dust.getNamespacedKey(), PersistentDataType.STRING), DustData.class);
        final EnchantedBook bookData = EnchantedBook.fromJson(bookContainer.get(DataKeys.stored_enchantments.getNamespacedKey(), PersistentDataType.STRING)); //Once Books have PDC

        if (bookData == null || dustData == null) return;

        boolean toggle = false;

        CEnchantment enchantment = null;

        for (CEnchantment en : this.customManager.getRegisteredEnchantments()) {
            if (en.getName().equalsIgnoreCase(bookData.getName())) {
                enchantment = en;
                toggle = true;
                break;
            }
        }

        if (!toggle) return;

        final String bookTier = TinkererManager.getBookTier(enchantment);

        if (!TinkererManager.dustAllowsTier(dustData.getTier(), bookTier)) {
            player.sendMessage(Messages.DUST_TIER_MISMATCH.getMessage(Map.of(
                    "%tier%",
                    TinkererManager.normalizeDustTier(dustData.getTier())
            )));

            return;
        }

        final String configName = dustData.getConfigName();

        if (configName.equalsIgnoreCase(Dust.SUCCESS_DUST.getConfigName())) {
            int per = dustData.getChance();

            if (this.methods.hasArgument("%success_rate%", config.getStringList("Settings.EnchantmentBookLore"))) {
                int total = bookData.getSuccessChance();

                if (total >= 100) return;

                if (player.getGameMode() == GameMode.CREATIVE && dust.getAmount() > 1) {
                    player.sendMessage(ColorUtils.getPrefix() + ColorUtils.color("&cPlease unstack the dust for them to work."));
                    return;
                }

                per += total;

                if (per < 0) per = 0;
                if (per > 100) per = 100;

                event.setCancelled(true);

                setBookLore(book, per, "Success", enchantment, bookData);

                player.setItemOnCursor(this.methods.removeItem(dust));
            }

            return;
        }

        if (configName.equalsIgnoreCase(Dust.DESTROY_DUST.getConfigName())) {
            int per = dustData.getChance();

            if (this.methods.hasArgument("%destroy_rate%", config.getStringList("Settings.EnchantmentBookLore"))) {
                int total = bookData.getDestroyChance();
                if (total <= 0) return;

                if (player.getGameMode() == GameMode.CREATIVE && dust.getAmount() > 1) {
                    player.sendMessage(ColorUtils.getPrefix() + ColorUtils.color("&cPlease unstack the dust for them to work."));
                    return;
                }

                per = total - per;

                if (per < 0) per = 0;
                if (per > 100) per = 100;

                event.setCancelled(true);

                setBookLore(book, per, "Destroy", enchantment, bookData);

                player.setItemOnCursor(this.methods.removeItem(dust));
            }
        }
    }

    @EventHandler
    public void openDust(PlayerInteractEvent event) {
        final EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) return;

        Player player = event.getPlayer();

        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        openAnyHandDust(player, event, hand == EquipmentSlot.HAND);
    }

    private boolean openAnyHandDust(final Player player, final PlayerInteractEvent event, final boolean mainHand) {
        final PlayerInventory inventory = player.getInventory();

        final ItemStack item = mainHand ? inventory.getItemInMainHand() : inventory.getItemInOffHand();

        if (item.isEmpty()) return false;

        final DustData data = Methods.getGson().fromJson(item.getPersistentDataContainer().get(DataKeys.dust.getNamespacedKey(), PersistentDataType.STRING), DustData.class);

        if (data == null) return false;

        if (data.getConfigName().equals(Dust.SUCCESS_DUST.getConfigName())) {
            event.setCancelled(true);
        } else if (data.getConfigName().equals(Dust.DESTROY_DUST.getConfigName())) {
            event.setCancelled(true);
        } else if (data.getConfigName().equals(Dust.MYSTERY_DUST.getConfigName())) {
            event.setCancelled(true);

            if (this.methods.isInventoryFull(player)) {
                player.sendMessage(Messages.INVENTORY_FULL.getMessage());

                return true;
            }

            if (mainHand) {
                inventory.setItemInMainHand(this.methods.removeItem(item));
            } else {
                inventory.setItemInOffHand(this.methods.removeItem(item));
            }

            // Bound persisted bounds before rolling so old dust (5..25) cannot
            // produce out-of-range items or skew toward an endpoint.
            final String tier = data.getTier();
            final TinkererManager.DustRollBounds bounds = TinkererManager.dustRollBounds(data.getChance(), data.getRollMinimum());
            final int rolled = this.methods.percentPick(bounds.max() + 1, bounds.min());
            final Integer rollMinimum = tier == null ? null : TinkererManager.MIN_TIERED_DUST_PERCENT;
            ItemStack item2 = pickDust().getDust(rolled, 1, false, tier, rollMinimum);

            inventory.addItem(item2);

            player.playSound(player.getLocation(), Sound.BLOCK_LAVA_POP, 1, 1);

            final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

            if (config.getBoolean("Settings.Dust.MysteryDust.Firework.Toggle", true)) {
                final List<Color> colors = new ArrayList<>();

                ColorUtils.color(colors, config.getString("Settings.Dust.MysteryDust.Firework.Colors", "Black, Gray, Lime"));

                this.methods.fireWork(player.getLocation().add(0, 1, 0), colors);
            }
        }

        return true;
    }

    private Dust pickDust() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();
        final boolean success = config.getBoolean("Settings.Dust.MysteryDust.Dust-Toggle.Success", true);
        final boolean destroy = config.getBoolean("Settings.Dust.MysteryDust.Dust-Toggle.Destroy", true);
        final boolean failed = config.getBoolean("Settings.Dust.MysteryDust.Dust-Toggle.Failed", true);
        final int failChance = config.getInt("Settings.Dust.MysteryDust.Fail-Chance", 25);
        final Random random = new Random();

        final String outcome = chooseMysteryDust(success, destroy, failed, failChance, random.nextInt(100), random.nextInt(100));

        return switch (outcome) {
            case "failed" -> Dust.FAILED_DUST;
            case "destroy" -> Dust.DESTROY_DUST;
            default -> Dust.SUCCESS_DUST;
        };
    }

    public static String chooseMysteryDust(final boolean success, final boolean destroy, final boolean failed,
                                           final int failChance, final int failRoll, final int pickRoll) {
        if (!success && !destroy) return failed ? "failed" : "success";

        final int clampedChance = Math.max(0, Math.min(100, failChance));

        if (failed && failRoll < clampedChance) return "failed";

        if (success && destroy) return (pickRoll & 1) == 0 ? "success" : "destroy";

        return success ? "success" : "destroy";
    }
}