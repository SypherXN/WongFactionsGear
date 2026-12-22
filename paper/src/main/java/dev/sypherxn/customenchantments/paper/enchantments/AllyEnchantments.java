package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.managers.AllyManager;
import dev.sypherxn.customenchantments.paper.api.objects.AllyMob;
import dev.sypherxn.customenchantments.paper.api.objects.AllyMob.AllyType;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.Cooldowns;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class AllyEnchantments implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final SupportUtils support = this.platform.getSupport();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    // Settings.
    @NotNull
    private final EnchantmentBookSettings bookSettings = this.starter.getEnchantmentBookSettings();

    // Plugin Managers.
    @NotNull
    private final AllyManager allyManager = this.starter.getAllyManager();

    // Keyed per player and enchant, so a Tamer proc cannot swallow the
    // Bee Keeper proc that should have answered the same fight.
    // Concurrent: written from the region thread of whichever player was hit.
    private final Map<String, Long> allyCoolDown = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAllySpawn(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        if (event.getEntity() instanceof Player player && event.getDamager() instanceof LivingEntity enemy) { // Player gets attacked
            // Being hit spawns allies too, whatever hit you.
            this.allyManager.setEnemy(player, enemy);
            checkAndSpawn(player, enemy);
        }

        if (event.getEntity() instanceof LivingEntity enemy && event.getDamager() instanceof Player player) { // Player attacks
            // If the player is trying to hurt their own ally stop the damage.
            if (this.allyManager.isAlly(player, enemy)) {
                event.setCancelled(true);
                return;
            }
            this.allyManager.setEnemy(player, enemy);

            // Checks armor and spawns allies when attacking
            checkAndSpawn(player, enemy);
        }
    }

    private void checkAndSpawn(Player player, LivingEntity enemy) {
        // Cooldowns are recorded once the whole scan is done, so several worn
        // pieces of the same ally enchant can still each answer the same hit.
        final ItemStack[] armor = player.getEquipment().getArmorContents();
        final Set<String> fired = new HashSet<>();
        final Map<CEnchantments, Integer> cooled = new EnumMap<>(CEnchantments.class);

        for (int slot = 0; slot < armor.length; slot++) {
            Map<CEnchantment, Integer> enchants = this.bookSettings.getEnchantments(armor[slot]);

            if (enchants.isEmpty()) continue;

            checkAllyType(enemy, player, enchants, armor[slot], slot, fired, cooled);
        }

        cooled.forEach((enchant, cooldownSeconds) -> markCoolDown(player, enchant, cooldownSeconds));
    }

    private void checkAllyType(LivingEntity enemy, Player player, Map<CEnchantment, Integer> enchants, ItemStack item, int slot,
                               Set<String> fired, Map<CEnchantments, Integer> cooled) {
        final var settings = TuningConfig.fork();
        final var classic = TuningConfig.classic();
        if (canSummon(player, CEnchantments.TAMER, slot, fired) && EnchantUtils.isEventActive(CEnchantments.TAMER, player, item, enchants)) {
            int power = enchants.get(CEnchantments.TAMER.getEnchantment());
            fired.add(pieceKey(CEnchantments.TAMER, slot));
            cooled.put(CEnchantments.TAMER, settings.tamer().cooldownSeconds());
            spawnAllies(player, enemy, AllyType.WOLF, power * settings.tamer().countPerLevel(), settings.tamer().durationSeconds());
        }

        if (canSummon(player, CEnchantments.GUARDIANS, slot, fired) && EnchantUtils.isEventActive(CEnchantments.GUARDIANS, player, item, enchants)) {
            int power = enchants.get(CEnchantments.GUARDIANS.getEnchantment());
            final var guardians = classic.guardians();
            fired.add(pieceKey(CEnchantments.GUARDIANS, slot));
            cooled.put(CEnchantments.GUARDIANS, guardians.cooldownSeconds());
            spawnAllies(player, enemy, AllyType.IRON_GOLEM, power * guardians.countPerLevel(), guardians.durationSeconds());
        }

        if (canSummon(player, CEnchantments.BEEKEEPER, slot, fired) && EnchantUtils.isEventActive(CEnchantments.BEEKEEPER, player, item, enchants)) {
            int power = enchants.get(CEnchantments.BEEKEEPER.getEnchantment());
            fired.add(pieceKey(CEnchantments.BEEKEEPER, slot));
            cooled.put(CEnchantments.BEEKEEPER, settings.beeKeeper().cooldownSeconds());
            spawnAllies(player, enemy, AllyType.BEE, power * settings.beeKeeper().countPerLevel(), settings.beeKeeper().durationSeconds());
        }

        if (canSummon(player, CEnchantments.UNDEAD_RUSE, slot, fired) && EnchantUtils.isEventActive(CEnchantments.UNDEAD_RUSE, player, item, enchants)) {
            int power = enchants.get(CEnchantments.UNDEAD_RUSE.getEnchantment());
            final var undeadRuse = classic.undeadRuse();
            fired.add(pieceKey(CEnchantments.UNDEAD_RUSE, slot));
            cooled.put(CEnchantments.UNDEAD_RUSE, undeadRuse.cooldownSeconds());
            spawnAllies(player, enemy, AllyType.ZOMBIE, power * undeadRuse.countPerLevel(), undeadRuse.durationSeconds());
        }

        if (canSummon(player, CEnchantments.INFESTATION, slot, fired) && EnchantUtils.isEventActive(CEnchantments.INFESTATION, player, item, enchants)) {
            int power = enchants.get(CEnchantments.INFESTATION.getEnchantment());
            final int count = power * settings.infestation().countPerLevel();
            fired.add(pieceKey(CEnchantments.INFESTATION, slot));
            cooled.put(CEnchantments.INFESTATION, settings.infestation().cooldownSeconds());
            spawnAllies(player, enemy, AllyType.ENDERMITE, count, settings.infestation().durationSeconds());
            spawnAllies(player, enemy, AllyType.SILVERFISH, count, settings.infestation().durationSeconds());
        }
    }

    private static String pieceKey(final CEnchantments enchant, final int slot) {
        return enchant.getName() + "#" + slot;
    }

    private boolean canSummon(Player player, CEnchantments enchant, int slot, Set<String> fired) {
        return !fired.contains(pieceKey(enchant, slot)) && !inCoolDown(player, enchant);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onAllyTarget(EntityTargetEvent event) {
        final Entity targetEntity = event.getTarget();

        if (targetEntity == null) return; // For when the entity forgets.

        final AllyMob allyMob = this.allyManager.getAllyMob(event.getEntity());
        if (allyMob == null) return;

        // Stop your pets from targeting you or party members.
        if (targetEntity instanceof Player playerTarget) {
            if (playerTarget.getUniqueId().equals(allyMob.getOwner().getUniqueId())
                    || this.support.isFriendly(allyMob.getOwner(), playerTarget)) {
                event.setCancelled(true);
            }
            return;
        }

        // Stop mob from attacking other mobs owned by the player.
        final AllyMob targetAlly = this.allyManager.getAllyMob(targetEntity);
        if (targetAlly != null && allyMob.getOwner().getUniqueId().equals(targetAlly.getOwner().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onAllyDeath(EntityDeathEvent event) {
        if (!this.allyManager.isAllyMob(event.getEntity())) return;

        event.setDroppedExp(0);
        event.getDrops().clear();
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onAllyDespawn(ChunkUnloadEvent event) {
        if (event.getChunk().getEntities().length < 1) return;

        for (Entity entity : event.getChunk().getEntities()) {
            if (!(entity instanceof LivingEntity livingEntity)) continue;

            final AllyMob ally = this.allyManager.getAllyMob(livingEntity);
            if (ally != null) ally.forceRemoveAlly();
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerLeave(PlayerQuitEvent event) {
        final Player player = event.getPlayer();
        final String prefix = player.getUniqueId() + ":";
        final long now = Cooldowns.nowMillis();
        this.allyCoolDown.entrySet().removeIf(entry -> entry.getKey().startsWith(prefix) && entry.getValue() <= now);
        this.allyManager.forceRemoveAllies(player);
    }

    private void spawnAllies(Player player, LivingEntity enemy, AllyType allyType, int amount, int durationSeconds) {
        for (int i = 0; i < amount; i++) {
            AllyMob ally = new AllyMob(player, allyType);
            ally.spawnAlly(durationSeconds);
            ally.attackEnemy(enemy);
        }
    }

    private void markCoolDown(Player player, CEnchantments enchant, int cooldownSeconds) {
        this.allyCoolDown.put(coolDownKey(player, enchant), Cooldowns.nowMillis() + cooldownSeconds * 1000L);
    }

    private static String coolDownKey(Player player, CEnchantments enchant) {
        return player.getUniqueId() + ":" + enchant.getName();
    }

    private boolean inCoolDown(Player player, CEnchantments enchant) {
        final String key = coolDownKey(player, enchant);
        final Long deadline = this.allyCoolDown.get(key);

        if (deadline != null) {
            // Right now is before the player's cool-down ends.
            if (deadline - Cooldowns.nowMillis() > 0L) return true;

            // Remove only the observed expired deadline so a concurrent mark is kept.
            this.allyCoolDown.remove(key, deadline);
        }

        return false;
    }
}
