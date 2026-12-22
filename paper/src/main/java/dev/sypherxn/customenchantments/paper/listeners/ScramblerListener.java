package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public class ScramblerListener implements Listener {

    private static final List<Integer> SLOW_SPIN = slowSpin();

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final ComponentLogger logger = this.plugin.getComponentLogger();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // One roll per player: each record holds the task and its consumed book, so finish,
    // cancel and refund claim both atomically.
    private final ScramblerRolls<ScheduledTask, ItemStack> roll = new ScramblerRolls<>(ScheduledTask::cancel);

    private ItemBuilder scramblerItem;
    private ItemBuilder pointer;
    private boolean animationToggle;
    private String guiName;

    public void loadScrambler() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();

        this.scramblerItem = new ItemBuilder().setMaterial(config.getString("Settings.Scrambler.Item", "SUNFLOWER"))
        .setItemModel(config.getString("Settings.Scrambler.Model.Namespace", ""), config.getString("Settings.Scrambler.Model.Key", ""))
        .setName(config.getString("Settings.Scrambler.Name", "Error getting name."))
        .setLore(config.getStringList("Settings.Scrambler.Lore"))
        .setGlow(config.getBoolean("Settings.Scrambler.Glowing", false));

        this.pointer = new ItemBuilder().setMaterial(config.getString("Settings.Scrambler.GUI.Pointer.Item", "REDSTONE_TORCH"))
        .setItemModel(config.getString("Settings.Scrambler.GUI.Pointer.Model.Namespace", ""), config.getString("Settings.Scrambler.GUI.Pointer.Model.Key", ""))
        .setName(config.getString("Settings.Scrambler.GUI.Pointer.Name", "Error getting name."))
        .setLore(config.getStringList("Settings.Scrambler.GUI.Pointer.Lore"));

        this.animationToggle = config.getBoolean("Settings.Scrambler.GUI.Toggle", true);
        this.guiName = ColorUtils.color(config.getString("Settings.Scrambler.GUI.Name", "Error getting name."));
    }

    /**
     * Get the scrambler item stack.
     * @return The scramblers.
     */
    public ItemStack getScramblers() {
        return getScramblers(1);
    }

    /**
     * Get the scrambler item stack.
     * @param amount The amount you want.
     * @return The scramblers.
     */
    public ItemStack getScramblers(int amount) {
        ItemStack item = new ItemBuilder(this.scramblerItem).setAmount(amount).build();

        item.editPersistentDataContainer(container -> {
            container.set(DataKeys.scrambler.getNamespacedKey(), PersistentDataType.BOOLEAN, true);
        });

        return item;
    }

    public boolean isScrambler(ItemStack item) {
        return item.getPersistentDataContainer().has(DataKeys.scrambler.getNamespacedKey());
    }

    private void setGlass(Inventory inv) {
        for (int slot = 0; slot < 9; slot++) {
            if (slot != 4) {
                inv.setItem(slot, ColorUtils.getRandomPaneColor().setName(" ").build());
                inv.setItem(slot + 18, ColorUtils.getRandomPaneColor().setName(" ").build());
            } else {
                inv.setItem(slot, this.pointer.build());
                inv.setItem(slot + 18, this.pointer.build());
            }
        }
    }

    public void openScrambler(Player player, ItemStack book) {
        Inventory inventory = this.plugin.getServer().createInventory(null, 27, this.guiName);

        setGlass(inventory);

        for (int slot = 9; slot < 18; slot++) {
            inventory.setItem(slot, this.enchantmentBookSettings.getNewScrambledBook(book));
        }

        player.openInventory(inventory);
        startScrambler(player, inventory, book);
    }

    private void startScrambler(final Player player, final Inventory inventory, final ItemStack book) {
        final UUID playerId = player.getUniqueId();
        final ItemStack refundCopy = book.clone();
        final ScheduledTask task;

        try {
            task = new FoliaScheduler(this.plugin, null, player) {
                int time = 1;
                int full = 0;
                int open = 0;

                @Override
                public void run() {
                    if (!ScramblerListener.this.roll.isCurrent(playerId, getTask())) {
                        if (getTask() != null) cancel();

                        return;
                    }

                    if (this.full <= 50) { // When spinning.
                        moveItems(inventory, book);

                        setGlass(inventory);

                        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1, 1);
                    }

                    this.open++;

                    if (this.open >= 5) {
                        player.openInventory(inventory);

                        this.open = 0;
                    }

                    this.full++;

                    if (this.full > 51) {
                        if (SLOW_SPIN.contains(this.time)) { // When Slowing Down
                            moveItems(inventory, book);

                            setGlass(inventory);

                            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1, 1);
                        }

                        this.time++;

                        if (this.time == 60) { // When done
                            cancel();

                            // A task cancelled by a re-roll or quit must not pay out its book.
                            if (!ScramblerListener.this.roll.finish(playerId, getTask())) return;

                            final ItemStack item = inventory.getItem(13);

                            // No result to hand out: give the consumed book back instead of losing it.
                            if (item == null || item.isEmpty()) {
                                logger.error("The item at slot 13 is null, We cannot continue!");

                                refundBook(player, refundCopy);

                                return;
                            }

                            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1, 1);

                            final ItemStack clone = item.withType(enchantmentBookSettings.getEnchantmentBookItem().getType());

                            methods.setDurability(clone, methods.getDurability(enchantmentBookSettings.getEnchantmentBookItem()));

                            methods.addItemToInventory(player, clone);

                        } else if (this.time > 60) { // Just in case the cancel fails.
                            cancel();

                            if (ScramblerListener.this.roll.finish(playerId, getTask())) {
                                refundBook(player, refundCopy);
                            }
                        }
                    }
                }
            }.runAtFixedRate(1, 1);
        } catch (final RuntimeException | Error failure) {
            refundBook(player, refundCopy);
            throw failure;
        }

        if (task == null) {
            refundBook(player, refundCopy);

            return;
        }

        final ScramblerRolls.Roll<ScheduledTask, ItemStack> displaced = this.roll.start(playerId, task, refundCopy);

        if (displaced != null) {
            final ItemStack previousBook = displaced.payload();

            if (previousBook != null) refundBook(player, previousBook);
        }
    }

    private void refundBook(final Player player, final ItemStack book) {
        if (book == null) return;

        final Map<Integer, ItemStack> leftover = player.getInventory().addItem(book.clone());

        for (final ItemStack drop : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), drop);
        }
    }

    private void cancelAndRefund(final Player player, final UUID playerId) {
        final ScramblerRolls.Roll<ScheduledTask, ItemStack> cancelled = this.roll.cancelIfActive(playerId);

        if (cancelled == null) return;

        final ItemStack book = cancelled.payload();

        if (book != null) refundBook(player, book);
    }

    /**
     * Cancels every active roll and returns each player's consumed book. Called by the
     * plugin disable path before scheduler tasks are cancelled.
     */
    public void refundActiveRolls() {
        for (final UUID playerId : this.roll.activePlayers()) {
            try {
                final ScramblerRolls.Roll<ScheduledTask, ItemStack> cancelled = this.roll.cancelIfActive(playerId);

                if (cancelled == null) continue;

                final ItemStack book = cancelled.payload();

                if (book == null) continue;

                final Player player = this.plugin.getServer().getPlayer(playerId);

                if (player == null || !player.isOnline()) {
                    this.plugin.getLogger().log(Level.WARNING,
                            "Could not refund a Scrambler book to offline player " + playerId);
                    continue;
                }

                refundBook(player, book);
            } catch (final RuntimeException exception) {
                this.plugin.getLogger().log(Level.WARNING,
                        "Could not refund an active Scrambler roll for " + playerId, exception);
            }
        }
    }

    private static List<Integer> slowSpin() {
        List<Integer> slow = new ArrayList<>();

        // Gaps between spins shrink 15, 14, ... 1 starting from tick 120.
        for (int amount = 120, cut = 15; cut > 0; amount -= cut, cut--) {
            slow.add(amount);
        }

        return List.copyOf(slow);
    }

    private void moveItems(Inventory inv, ItemStack book) {
        List<ItemStack> items = new ArrayList<>();

        for (int slot = 9; slot < 17; slot++) {
            items.add(inv.getItem(slot));
        }

        ItemStack newBook = this.enchantmentBookSettings.getNewScrambledBook(book);

        // Unknown or removed enchant: the row still shifts, slot 9 just keeps its face.
        if (newBook != null) {
            newBook.setType(ColorUtils.getRandomPaneColor().getMaterial());
            inv.setItem(9, newBook);
        }

        for (int amount = 0; amount < 8; amount++) {
            inv.setItem(amount + 10, items.get(amount));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onReRoll(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();

        if (event.getClickedInventory() == null) return;

        ItemStack book = event.getCurrentItem() != null ? event.getCurrentItem() : new ItemStack(Material.AIR);
        ItemStack scrambler = event.getCursor();

        if (book.getType() == Material.AIR || scrambler.getType() == Material.AIR) return;
        if (book.getAmount() != 1 || scrambler.getAmount() != 1) return;
        if (!isScrambler(scrambler) || !this.enchantmentBookSettings.isEnchantmentBook(book)) return;
        if (event.getClickedInventory().getType() != InventoryType.PLAYER) {
            player.sendMessage(Messages.NEED_TO_USE_PLAYER_INVENTORY.getMessage());
            return;
        }

        if (this.roll.isActive(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        event.setCancelled(true);

        // An unknown or removed enchant yields no new book; keep the scrambler and the book.
        final ItemStack scrambled = this.enchantmentBookSettings.getNewScrambledBook(book);

        if (scrambled == null) return;

        player.setItemOnCursor(new ItemStack(Material.AIR));

        if (this.animationToggle) {
            event.setCurrentItem(new ItemStack(Material.AIR));
            openScrambler(player, book);
        } else {
            event.setCurrentItem(scrambled);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInvClick(InventoryClickEvent event) {
        if (event.getView().getTitle().equals(this.guiName)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerLeave(PlayerQuitEvent event) {
        final Player player = event.getPlayer();

        cancelAndRefund(player, player.getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onScramblerClick(PlayerInteractEvent event) {
        final Player player = event.getPlayer();
        final ItemStack mainHand = player.getInventory().getItemInMainHand();
        final ItemStack offHand = player.getInventory().getItemInOffHand();

        if ((!mainHand.isEmpty() && isScrambler(mainHand)) || (!offHand.isEmpty() && isScrambler(offHand))) {
            event.setCancelled(true);
        }
    }
}