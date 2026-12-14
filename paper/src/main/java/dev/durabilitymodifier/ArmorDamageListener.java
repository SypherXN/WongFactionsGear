package dev.durabilitymodifier;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Applies the configured scaling to armor durability damage.
 *
 * <p>Vanilla fires {@link PlayerItemDamageEvent} once per damaged item, so a hit
 * on a full armor set produces up to four independent events. Each piece is
 * scaled on its own; there is deliberately no per-hit total clamping.</p>
 */
public final class ArmorDamageListener implements Listener {

    private final DurabilityModule plugin;

    public ArmorDamageListener(DurabilityModule plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        this.plugin.clearVulnerability(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerItemDamage(PlayerItemDamageEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        int incoming = event.getDamage();
        if (incoming <= 0 || item == null || item.getType().isAir()) {
            return;
        }

        // Creative players never reach this event (processDurabilityChange returns 0
        // for hasInfiniteMaterials), but guard anyway in case another plugin forces it.
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return;
        }

        Settings settings = this.plugin.settings();
        if (!isArmorInArmorSlot(item, player, settings)) {
            return;
        }

        if (settings.skipChance() > 0 && ThreadLocalRandom.current().nextDouble() < settings.skipChance()) {
            event.setDamage(0);
            debug(player, "skip-chance hit for " + item.getType() + ", incoming=" + incoming + " -> 0");
            return;
        }

        double itemMultiplier = 1.0;
        int cap = DurabilityMath.smallestCap(-1, settings.maxLossPerHit());
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            var pdc = meta.getPersistentDataContainer();
            Double tagged = pdc.get(ItemTags.MULTIPLIER, PersistentDataType.DOUBLE);
            if (tagged != null) {
                itemMultiplier *= Math.max(0, tagged);
            }
            cap = DurabilityMath.smallestCap(cap, pdc.get(ItemTags.MAX_LOSS, PersistentDataType.INTEGER));

            for (Rule rule : settings.rules()) {
                if (rule.matches(item.getType(), meta)) {
                    itemMultiplier *= Math.max(0, rule.multiplier());
                    cap = DurabilityMath.smallestCap(cap, rule.maxLoss());
                }
            }
        }

        Vulnerability vuln = this.plugin.activeVulnerability(player.getUniqueId());
        double effectiveGlobal = settings.multiplier();
        if (vuln != null) {
            effectiveGlobal *= vuln.multiplierFactor();
            cap = DurabilityMath.applyCapBonus(cap, vuln.capBonus());
        }

        double scaled = DurabilityMath.scale(incoming, cap, effectiveGlobal, itemMultiplier, settings.floor());
        int result = DurabilityMath.probabilisticRound(scaled, ThreadLocalRandom.current().nextDouble());

        // Extension point: a cancellable ArmorDurabilityCalcEvent would be fired
        // here, after `result` is computed and before it is applied, so other
        // plugins can adjust it in Java. Deliberately not implemented yet; see README.
        event.setDamage(result);

        if (this.plugin.isDebugging(player.getUniqueId())) {
            String vulnInfo = vuln != null ? " vuln=x" + vuln.multiplierFactor() + "/+" + vuln.capBonus() : "";
            debug(player, "in=" + incoming + " cap=" + cap + " global=" + effectiveGlobal
                    + " item=" + itemMultiplier + " floor=" + settings.floor() + vulnInfo
                    + " scaled=" + scaled + " out=" + result + " item=" + item.getType());
        }
    }

    private static boolean isArmorInArmorSlot(ItemStack item, Player player, Settings settings) {
        Material type = item.getType();
        if (settings.skipShields() && type == Material.SHIELD) {
            return false;
        }
        if (settings.skipElytra() && type == Material.ELYTRA) {
            return false;
        }
        if (!isArmorType(type)) {
            return false;
        }
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            if (armor != null && armor.isSimilar(item)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isArmorType(Material type) {
        if (type == Material.ELYTRA || type == Material.TURTLE_HELMET) {
            return true;
        }
        String name = type.name();
        return name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS");
    }

    private void debug(Player player, String message) {
        if (this.plugin.isDebugging(player.getUniqueId())) {
            this.plugin.getLogger().info("[debug] " + player.getName() + ": " + message);
        }
    }
}
