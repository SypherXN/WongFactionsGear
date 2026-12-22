package dev.sypherxn.customenchantments.paper.api.objects;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.gkitz.GKitz;
import dev.sypherxn.customenchantments.paper.api.objects.gkitz.GkitCoolDown;
import com.ryderbelserion.fusion.paper.builders.folia.Scheduler;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Server;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

//todo() register gkit permissions
public class CEPlayer {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final Server server = this.plugin.getServer();

    @NotNull
    private final Methods methods = this.plugin.getStarter().getMethods();

    private final UUID uuid;
    private final List<GkitCoolDown> gkitCoolDowns;
    private volatile Double rageMultiplier;
    private volatile boolean hasRage;
    private volatile int rageLevel;
    private volatile ScheduledTask rageTask;
    private final ConcurrentHashMap<CEnchantments, Long> onCooldown = new ConcurrentHashMap<>();
    
    /**
     * Used to make a new CEPlayer.
     * @param uuid The player uuid.
     * @param gkitCoolDowns The cool-downs the player has.
     */
    public CEPlayer(UUID uuid, List<GkitCoolDown> gkitCoolDowns) {
        this.gkitCoolDowns = gkitCoolDowns;
        this.hasRage = false;
        this.rageLevel = 0;
        this.rageMultiplier = 0.0;
        this.rageTask = null;
        this.uuid = uuid;
    }
    
    /**
     * Get the player from the CEPlayer.
     * @return Player from the CEPlayer.
     */
    public Optional<Player> getPlayer() {
        return Optional.ofNullable(this.server.getPlayer(this.uuid));
    }

    public UUID getUuid() {
        return this.uuid;
    }

    /**
     * Give a player a gkit.
     * @param kit The gkit you wish to give them.
     */
    public void giveGKit(GKitz kit) {
        getPlayer().ifPresent(player -> {
            final EntityEquipment equipment = player.getEquipment();

            for (ItemStack item : kit.getKitItems()) {
                if (kit.canAutoEquip()) {
                    switch (item.getType().toString().contains("_") ? item.getType().toString().toLowerCase().split("_")[1] : "No") {
                        case "helmet" -> {
                            if (isOccupied(equipment.getHelmet())) break;

                            equipment.setHelmet(item);

                            continue;
                        }
                        case "chestplate" -> {
                            if (isOccupied(equipment.getChestplate())) break;

                            equipment.setChestplate(item);

                            continue;
                        }
                        case "leggings" -> {
                            if (isOccupied(equipment.getLeggings())) break;

                            equipment.setLeggings(item);

                            continue;
                        }
                        case "boots" -> {
                            if (isOccupied(equipment.getBoots())) break;

                            equipment.setBoots(item);

                            continue;
                        }
                    }

                }

                this.methods.addItemToInventory(player, item);
            }

            new FoliaScheduler(this.plugin, Scheduler.global_scheduler) {
                @Override
                public void run() {
                    final String name = player.getName();

                    final ConsoleCommandSender sender = server.getConsoleSender();

                    for (final String cmd : kit.getCommands()) {
                        server.dispatchCommand(sender, cmd.replace("%Player%", name).replace("%player%", name));
                    }
                }
            }.runNow();
        });
    }
    
    private static boolean isOccupied(final ItemStack armor) {
        return armor != null && !armor.isEmpty();
    }

    /**
     * If the player has permission to use the gkit.
     * @param kit The gkit you are checking.
     * @return True if they can use it and false if they can't.
     */
    public boolean hasGkitPermission(GKitz kit) {
        final Optional<Player> optional = getPlayer();

        if (optional.isEmpty()) {
            return true;
        }

        final Player player = optional.get();

        return player.hasPermission("customenchantments.bypass.gkitz") || player.hasPermission("customenchantments.gkitz." + kit.getName().toLowerCase());
    }
    
    /**
     * If the player can use the gkit. Checks their cool-downs and permissions.
     * @param kit The gkit you want to check.
     * @return True if they don't have a cool-down, and they have permission.
     */
    public boolean canUseGKit(GKitz kit) {
        final Optional<Player> optional = getPlayer();

        if (optional.isEmpty()) {
            return true;
        }

        final Player player = optional.get();

        if (player.hasPermission("customenchantments.bypass.gkitz")) {
            return true;
        } else {
            if (player.hasPermission("customenchantments.gkitz." + kit.getName().toLowerCase())) {
                final GkitCoolDown coolDown = getCoolDown(kit);

                if (coolDown != null) return coolDown.isCoolDownOver();
            } else {
                return false;
            }
        }

        return true;
    }
    
    /**
     * Get all the cool-downs the player has.
     * @return The cool-downs the player has.
     */
    public List<GkitCoolDown> getCoolDowns() {
        return this.gkitCoolDowns;
    }
    
    /**
     * Get a cool-down of a gkit.
     * @param kit The gkit you are checking.
     * @return The cool-down object the player has.
     */
    public GkitCoolDown getCoolDown(GKitz kit) {
        if (kit == null) return null;

        for (GkitCoolDown gkitCoolDown : this.gkitCoolDowns) {
            final GKitz cooldownKit = gkitCoolDown.getGKitz();

            if (cooldownKit != null && cooldownKit.getName().equalsIgnoreCase(kit.getName())) return gkitCoolDown;
        }

        return null;
    }
    
    /**
     * Add a cool-down to a player.
     * @param gkitCoolDown The cool-down you are adding.
     */
    public void addCoolDown(GkitCoolDown gkitCoolDown) {
        List<GkitCoolDown> playerGkitCoolDowns = new ArrayList<>();

        for (GkitCoolDown c : getCoolDowns()) {
            if (c.getGKitz().getName().equalsIgnoreCase(gkitCoolDown.getGKitz().getName())) playerGkitCoolDowns.add(c);
        }

        this.gkitCoolDowns.removeAll(playerGkitCoolDowns);
        this.gkitCoolDowns.add(gkitCoolDown);
    }
    
    /**
     * Add a cool-down of a gkit to a player.
     * @param kit The gkit you want to get the cool-down for.
     */
    public void addCoolDown(GKitz kit) {
        Calendar coolDown = Calendar.getInstance();

        for (String i : kit.getCooldown().toLowerCase().split(" ")) {
            if (i.contains("d")) addCoolDownPart(coolDown, Calendar.DATE, i.replace("d", ""), kit);

            if (i.contains("h")) addCoolDownPart(coolDown, Calendar.HOUR, i.replace("h", ""), kit);

            if (i.contains("m")) addCoolDownPart(coolDown, Calendar.MINUTE, i.replace("m", ""), kit);

            if (i.contains("s")) addCoolDownPart(coolDown, Calendar.SECOND, i.replace("s", ""), kit);
        }

        addCoolDown(new GkitCoolDown(kit, coolDown));
    }

    // A malformed config token is skipped instead of failing the whole kit claim.
    private void addCoolDownPart(final Calendar coolDown, final int field, final String amount, final GKitz kit) {
        try {
            coolDown.add(field, Integer.parseInt(amount.trim()));
        } catch (final NumberFormatException exception) {
            this.plugin.getLogger().warning("Ignoring invalid cooldown value '" + amount + "' for gkit " + kit.getName());
        }
    }
    
    /**
     * Remove a cool-down from a player.
     * @param gkitCoolDown The cool-down you want to remove.
     */
    public void removeCoolDown(GkitCoolDown gkitCoolDown) {
        this.gkitCoolDowns.remove(gkitCoolDown);
    }
    
    /**
     * Remove a cool-down from a player.
     * @param kit The gkit cool-down you want to remove.
     */
    public void removeCoolDown(GKitz kit) {
        List<GkitCoolDown> playerGkitCoolDowns = new ArrayList<>();

        for (GkitCoolDown gkitCoolDown : getCoolDowns()) {
            if (gkitCoolDown.getGKitz().getName().equalsIgnoreCase(kit.getName())) playerGkitCoolDowns.add(gkitCoolDown);
        }

        this.gkitCoolDowns.removeAll(playerGkitCoolDowns);
    }
    
    /**
     * Get the player's rage damage multiplier.
     */
    public Double getRageMultiplier() {
        return this.rageMultiplier;
    }
    
    /**
     * Set the player's rage damage multiplier.
     * @param rageMultiplier The player's new rage damage multiplier.
     */
    public void setRageMultiplier(Double rageMultiplier) {
        this.rageMultiplier = rageMultiplier;
    }
    
    /**
     * Check if the player is in rage.
     */
    public boolean hasRage() {
        return this.hasRage;
    }
    
    /**
     * Toggle on/off the player's rage.
     * @param hasRage If the player has rage.
     */
    public void setRage(boolean hasRage) {
        this.hasRage = hasRage;
    }
    
    /**
     * Get the level of rage the player is in.
     */
    public int getRageLevel() {
        return this.rageLevel;
    }
    
    /**
     * Set the level of rage the player is in.
     * @param rageLevel The player's new rage level.
     */
    public void setRageLevel(int rageLevel) {
        this.rageLevel = rageLevel;
    }
    
    /**
     * Get the cooldown task the player's rage has till they calm down.
     */
    public ScheduledTask getRageTask() {
        return this.rageTask;
    }
    
    /**
     * Set the new cooldown task for the player's rage.
     * @param rageTask The new cooldown task for the player.
     */
    public void setRageTask(ScheduledTask rageTask) {
        this.rageTask = rageTask;
    }

    /**
     * Checks if the player currently has the specified enchant on cooldown.
     * If not on cooldown, adds one to the player for the specified enchant.
     * @param enchant {@link CEnchantments} to check for.
     * @param delay Delay in ticks to add a cooldown for.
     * @return True if they already had a cooldown.
     */
    public boolean onEnchantCooldown(final CEnchantments enchant, final int delay) {
        return onCooldown(this.onCooldown, enchant, delay, System.currentTimeMillis());
    }

    /**
     * Atomically claims the enchant's window if absent or expired, without scheduling a task.
     * At exactly {@code expiryMillis} the enchant is ready again; a still-running window is
     * never extended. Package-private for the expiry/concurrency tests.
     *
     * @return True if the enchant was already cooling down.
     */
    static <E> boolean onCooldown(final ConcurrentHashMap<E, Long> cooldowns,
                                  final E enchant, final int delay, final long nowMillis) {
        final Long current = cooldowns.get(enchant);

        if (current != null && current > nowMillis) return true;

        final boolean[] claimed = {false};
        final long expiryMillis = nowMillis + delay * 50L;

        cooldowns.compute(enchant, (key, existing) -> {
            if (existing != null && existing > nowMillis) return existing;

            claimed[0] = true;

            return expiryMillis;
        });

        return !claimed[0];
    }
}