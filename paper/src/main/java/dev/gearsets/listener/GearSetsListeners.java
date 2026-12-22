package dev.gearsets.listener;

import dev.gearsets.GearSetsModule;
import dev.gearsets.config.GearSet;
import dev.gearsets.logic.DamageMath;
import dev.gearsets.logic.MobRewards;
import dev.gearsets.service.GearSetsService;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Re-evaluates sets on every equip path and applies combat modifiers. Damage runs at HIGHEST so the
 * set percentage composes after ordinary handlers; the host plugin's enchantment listeners also use
 * HIGHEST, so live ordering between the two modules cannot be guaranteed by unit tests.
 *
 * <p>Combat effects read worn armour through {@link GearSetsService#setFor(Player)} at event time,
 * so there is no cached-state window where a removed piece still counts. XP and drop bonuses apply
 * to any credited mob kill; there is no spawner-origin check.</p>
 */
public final class GearSetsListeners implements Listener {

    private final GearSetsModule module;
    private final GearSetsService service;

    public GearSetsListeners(GearSetsModule module, GearSetsService service) {
        this.module = module;
        this.service = service;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onArmorChange(PlayerArmorChangeEvent event) {
        service.update(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquipmentChanged(EntityEquipmentChangedEvent event) {
        if (event.getEntity() instanceof Player player) {
            service.update(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        module.trackPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        module.respawnPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        service.clear(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        module.untrackPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) {
            return;
        }
        Player attacker = resolveAttacker(event.getDamager());
        boolean attackerOwned = attacker != null && Bukkit.isOwnedByCurrentRegion(attacker);
        if (attackerOwned && EventUtils.isIgnoredUUID(attacker.getUniqueId())) {
            return;
        }

        if (event.getEntity() instanceof Player victim) {
            boolean victimOwned = Bukkit.isOwnedByCurrentRegion(victim);
            GearSet victimSet = victimOwned ? service.setFor(victim) : null;
            double taken = victimSet == null ? 0.0 : victimSet.effects().damageTaken();
            if (attacker == null || attacker == victim) {
                // Mob hits and self-hits still get the victim's reduction, but no attacker bonus.
                if (taken > 0.0) {
                    HitAccumulator.multiply(event, DamageMath.takenMultiplier(taken));
                    HitAccumulator.clampNonNegative(event);
                }
                return;
            }
            GearSet attackerSet = attackerOwned ? service.setFor(attacker) : null;
            if (attackerSet == null && victimSet == null) {
                return;
            }
            double dealt = attackerSet == null ? 0.0 : attackerSet.effects().damageDealt();
            if (attackerSet != null
                    && DamageMath.bowBonusApplies(firedWeapon(event.getDamager()))) {
                dealt += attackerSet.effects().bowDamageDealt();
            }
            // Last lane, and taken stays its own multiplicative factor so it can never
            // merge into the CustomEnchantments additive bonus cap.
            if (dealt != 0.0) {
                HitAccumulator.multiply(event, DamageMath.dealtMultiplier(dealt));
            }
            if (taken > 0.0) {
                HitAccumulator.multiply(event, DamageMath.takenMultiplier(taken));
            }
            // adjust() always clamped the final value once a set was involved.
            HitAccumulator.clampNonNegative(event);
            return;
        }
        if (attackerOwned && event.getEntity() instanceof Mob) {
            GearSet attackerSet = service.setFor(attacker);
            if (attackerSet == null) {
                return;
            }
            double dealt = attackerSet.effects().mobDamageDealt();
            if (DamageMath.bowBonusApplies(firedWeapon(event.getDamager()))) {
                dealt += attackerSet.effects().bowDamageDealt();
            }
            if (dealt > 0.0) {
                HitAccumulator.multiply(event, DamageMath.dealtMultiplier(dealt));
                HitAccumulator.clampNonNegative(event);
            }
        }
    }

    /**
     * Runs before most custom-loot handlers so the vanilla drops it sees are still the baseline.
     * Only a kill credited to the wearer by the final damage source counts; environmental finishes
     * and automated grinders leave both rewards untouched.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMobDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) {
            return;
        }
        Player killer = mob.getKiller();
        if (killer == null || !creditedKill(event.getDamageSource(), killer)) {
            return;
        }
        if (!Bukkit.isOwnedByCurrentRegion(killer)) {
            return;
        }
        GearSet set = service.setFor(killer);
        if (set == null) {
            return;
        }
        GearSet.Effects effects = set.effects();
        if (effects.mobXpMultiplier() != 1.0) {
            event.setDroppedExp(MobRewards.multipliedXp(event.getDroppedExp(), effects.mobXpMultiplier()));
        }
        if (effects.mobDropsMultiplier() > 1.0) {
            addExtraDrops(event.getDrops(), mob, effects.mobDropsMultiplier());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKnockback(EntityKnockbackEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        GearSet set = service.setFor(player);
        if (set != null && set.effects().knockback() > 0.0) {
            event.setKnockback(event.getKnockback()
                    .multiply(DamageMath.knockbackMultiplier(set.effects().knockback())));
        }
    }

    private static Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    /** Paper records the item an arrow was fired from; melee and non-arrow damage has none. */
    private static Material firedWeapon(Entity damager) {
        if (damager instanceof AbstractArrow arrow) {
            ItemStack weapon = arrow.getWeapon();
            if (weapon != null) {
                return weapon.getType();
            }
        }
        return null;
    }

    private static boolean creditedKill(DamageSource source, Player killer) {
        Entity causing = source == null ? null : source.getCausingEntity();
        return causing != null && causing.getUniqueId().equals(killer.getUniqueId());
    }

    /**
     * Adds plain copies of eligible vanilla drops without mutating the originals. Extra stacks are
     * split at the material's stack size and capped per drop by {@link MobRewards}. A plugin item
     * that is byte-for-byte identical to plain vanilla is indistinguishable from vanilla here.
     */
    private static void addExtraDrops(List<ItemStack> drops, Mob mob, double multiplier) {
        List<ItemStack> extras = new ArrayList<>();
        for (ItemStack drop : drops) {
            if (drop == null || drop.getType().isAir()) {
                continue;
            }
            if (!MobRewards.isEligibleDrop(mob.getType(), drop.getType())) {
                continue;
            }
            if (!drop.isSimilar(new ItemStack(drop.getType()))) {
                continue;
            }
            int remaining = MobRewards.extraDropCount(drop.getAmount(), multiplier);
            int stackSize = Math.max(1, drop.getType().getMaxStackSize());
            while (remaining > 0) {
                int size = Math.min(remaining, stackSize);
                extras.add(new ItemStack(drop.getType(), size));
                remaining -= size;
            }
        }
        drops.addAll(extras);
    }
}
