package dev.sypherxn.customenchantments.paper.tasks.processors;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Movement-driven armor checks.
 *
 * <p>Every pass reads the player's inventory, attributes and health, so it must run
 * on the region thread that owns the player. Movement fires once per block, so the
 * pass is also coalesced: at most one pass per player is queued at a time.</p>
 */
public class ArmorProcessor {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final FusionPaper fusion = this.platform.getFusion();

    private final SupportUtils support = this.platform.getSupport();

    private final Starter starter = this.plugin.getStarter();

    private final Methods methods = this.starter.getMethods();

    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    // One queued pass per player. The entry is dropped when the pass runs, when the
    // player is gone or when the scheduler refuses the task.
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();

    public ArmorProcessor() {}

    public void add(UUID id){
        if (!this.pending.add(id)) return;

        final Player player = this.plugin.getServer().getPlayer(id);

        if (player == null) {
            this.pending.remove(id);

            return;
        }

        // Paper's entity scheduler runs the task on the region that owns the player and
        // retires it when that player is gone, which is the only supported way to reach
        // the owning thread.
        try {
            final ScheduledTask task = player.getScheduler().run(this.plugin, scheduled -> {
                this.pending.remove(id);

                process(id);
            }, () -> this.pending.remove(id));

            if (task == null) this.pending.remove(id);
        } catch (final IllegalPluginAccessException exception) {
            this.pending.remove(id);

            if (this.plugin.isEnabled()) throw exception;
        }
    }

    public void process(UUID playerId) {
        Player player = this.plugin.getServer().getPlayer(playerId);

        if (player == null) return;
        if (!hasProcessorPayload(player)) return;

        for (final ItemStack armor : Objects.requireNonNull(player.getEquipment()).getArmorContents()) {
            Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(armor);

            if (enchantments.isEmpty()) continue;

            final Optional<AttributeInstance> instance = Optional.ofNullable(player.getAttribute(Attribute.MAX_HEALTH));

            final double health = player.getHealth();

            instance.ifPresentOrElse(action -> {
                final double attribute = action.getValue();

                if (attribute > health && health > 0) {
                    checkNursery(armor, player, enchantments, attribute);
                }
            }, () -> this.fusion.log(Level.WARNING, "Player %s did not have the MAX_HEALTH attribute!", player.getName()));

            // Implants runs on its own interval in ArmorEnchantments, not on movement.

            checkCommander(armor, player, enchantments);

            checkAngel(armor, player, enchantments);

            useHellForge(player, armor, enchantments);
        }

        PlayerInventory inv = player.getInventory();

        useHellForge(player, inv.getItemInMainHand(), this.enchantmentBookSettings.getEnchantments(inv.getItemInMainHand()));
        useHellForge(player, inv.getItemInOffHand(), this.enchantmentBookSettings.getEnchantments(inv.getItemInOffHand()));
    }

    private static boolean hasProcessorPayload(final Player player) {
        final var inventory = player.getInventory();

        return hasEnchantData(inventory.getHelmet()) || hasEnchantData(inventory.getChestplate())
                || hasEnchantData(inventory.getLeggings()) || hasEnchantData(inventory.getBoots())
                || hasEnchantData(inventory.getItemInMainHand()) || hasEnchantData(inventory.getItemInOffHand());
    }

    private static boolean hasEnchantData(final ItemStack item) {
        return item != null && !item.isEmpty()
                && item.getPersistentDataContainer().has(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING);
    }

    private void checkCommander(ItemStack armor, Player player, Map<CEnchantment, Integer> enchantments) {
        if (!EnchantUtils.isMoveEventActive(CEnchantments.COMMANDER, player, enchantments)) return;

        int radius = 4 + enchantments.get(CEnchantments.COMMANDER.getEnchantment());

        if (!EnchantUtils.normalEnchantEvent(CEnchantments.COMMANDER, player, armor)) return;

        final PotionEffect fastDigging = new PotionEffect(PotionEffectType.HASTE, 3 * 20, 1);

        // The wearer is their own closest ally. Ally providers only describe
        // faction/party mates, so without one (or while solo) the old code handed
        // Haste to nobody and the proc looked dead.
        player.addPotionEffect(fastDigging);

        for (final Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof Player otherPlayer)) continue;

            if (Bukkit.isOwnedByCurrentRegion(otherPlayer)) {
                if (otherPlayer.isOnline() && !otherPlayer.isDead() && this.support.isFriendly(player, otherPlayer)) {
                    otherPlayer.addPotionEffect(fastDigging);
                }
            } else {
                new FoliaScheduler(this.plugin, null, otherPlayer) {
                    @Override
                    public void run() {
                        if (!otherPlayer.isOnline() || otherPlayer.isDead()) return;
                        if (support.isFriendly(player, otherPlayer)) {
                            otherPlayer.addPotionEffect(fastDigging);
                        }
                    }
                }.runNextTick();
            }
        }
    }

    /**
     * Angel. Nothing is collected here: every target's regeneration is applied by a task
     * on that target's own region, after re-checking it there. A piece without Angel is
     * not a level 0 proc, it is simply no proc, so the level is read before anything else
     * and the rest of the pass keeps running.
     */
    private void checkAngel(ItemStack armor, Player player, Map<CEnchantment, Integer> enchantments) {
        final Integer angel = enchantments.get(CEnchantments.PROTECTION.getEnchantment());

        if (angel == null || angel < 1) return;

        if (!EnchantUtils.isMoveEventActive(CEnchantments.PROTECTION, player, enchantments)) return;

        final int radius = 4 + angel;

        if (!EnchantUtils.normalEnchantEvent(CEnchantments.PROTECTION, player, armor)) return;

        final PotionEffect regeneration = new PotionEffect(PotionEffectType.REGENERATION, 3 * 20, 0);

        // The wearer is their own closest ally: without an ally provider the loop
        // below finds nobody, so the enchant never did anything for a solo player.
        player.addPotionEffect(regeneration);

        for (final Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof Player otherPlayer)) continue;

            if (Bukkit.isOwnedByCurrentRegion(otherPlayer)) {
                if (otherPlayer.isOnline() && !otherPlayer.isDead() && this.support.isFriendly(player, otherPlayer)) {
                    otherPlayer.addPotionEffect(regeneration);
                }
            } else {
                new FoliaScheduler(plugin, null, otherPlayer) {
                    @Override
                    public void run() {
                        if (!otherPlayer.isOnline() || otherPlayer.isDead()) return;
                        if (support.isFriendly(player, otherPlayer)) otherPlayer.addPotionEffect(regeneration);
                    }
                }.runNextTick();
            }
        }
    }

    private void checkNursery(ItemStack armor, Player player, Map<CEnchantment, Integer> enchantments, double maxHealth) {
        final var settings = TuningConfig.fork().nursery();
        if (!EnchantUtils.isMoveEventActive(CEnchantments.NURSERY, player, enchantments, settings.intervalTicks())) return;

        if (!EnchantUtils.normalEnchantEvent(CEnchantments.NURSERY, player, armor)) return;

        final double health = player.getHealth();
        final double heal = BlightState.reduced(player, settings.healHp());

        if (health + heal <= maxHealth) {
            player.setHealth(health + heal);
        }

        if (health + heal >= maxHealth) {
            player.setHealth(maxHealth);
        }
    }

    private void useHellForge(Player player, ItemStack item, Map<CEnchantment, Integer> enchantments) {
        if (item == null || item.isEmpty()) return;
        final CEnchantment hellForged = CEnchantments.HELLFORGED.getEnchantment();
        if (hellForged == null) return;
        if (!EnchantUtils.isMoveEventActive(CEnchantments.HELLFORGED, player, enchantments)) return;

        if (!EnchantUtils.normalEnchantEvent(CEnchantments.HELLFORGED, player, item)) return;

        final int armorDurability = this.methods.getDurability(item);

        if (armorDurability <= 0) return;

        int finalArmorDurability = armorDurability - enchantments.get(hellForged);

        this.methods.setDurability(item, finalArmorDurability);
    }
}
