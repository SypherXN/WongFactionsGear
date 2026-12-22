package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.utils.ChestplateDamageLogic;
import dev.sypherxn.customenchantments.paper.api.utils.Cooldowns;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings.LastStand;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

final class ArmorChestplateDefense {

    private final ArmorPieces armorPieces;
    private final ConcurrentHashMap<UUID, Long> lastStandCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> bulwarkCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> undyingCooldowns = new ConcurrentHashMap<>();

    // Bulwark applies at NORMAL but may only spend its cooldown if the event is
    // still an uncancelled, applied hit at MONITOR.
    private final Map<EntityDamageEvent, BulwarkClaim> pendingBulwark = Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<UUID> pendingBulwarkIds = ConcurrentHashMap.newKeySet();

    private record BulwarkClaim(UUID wearer, long now) {}

    ArmorChestplateDefense(final ArmorPieces armorPieces) {
        this.armorPieces = armorPieces;
    }

    void onTenacity(final EntityDamageEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final double damage = event.getFinalDamage();

        if (!(damage > 0.0)) return;

        final ItemStack chestplate = wearer.getEquipment().getChestplate();

        if (chestplate == null || chestplate.isEmpty()) return;

        final int level = this.armorPieces.wornLevel(wearer, CEnchantments.TENACITY, chestplate);

        if (level < 1) return;

        final AttributeInstance maxHealth = wearer.getAttribute(Attribute.MAX_HEALTH);

        if (maxHealth == null) return;

        final double reduction = TuningConfig.fork().tenacity().reduction(level, wearer.getHealth(), maxHealth.getValue());

        if (reduction <= 0.0) return;

        targetFinalDamage(event, damage * (1.0 - reduction));
    }

    void onBulwark(final EntityDamageEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final double damage = event.getFinalDamage();

        if (!(damage > 0.0)) return;

        final ItemStack chestplate = wearer.getEquipment().getChestplate();

        if (chestplate == null || chestplate.isEmpty()) return;

        final int level = this.armorPieces.wornLevel(CEnchantments.BULWARK, chestplate);

        if (level < 1) return;

        final var settings = TuningConfig.fork().bulwark();
        final UUID id = wearer.getUniqueId();
        final long now = Cooldowns.nowMillis();

        if (!ChestplateDamageLogic.ready(this.bulwarkCooldowns.get(id), now, settings.cooldownMillis())) return;

        final double absorb = settings.absorb(level);

        if (absorb <= 0.0) return;
        if (!this.pendingBulwarkIds.add(id)) return;

        if (!EnchantUtils.isArmorEventActive(wearer, CEnchantments.BULWARK, chestplate)) {
            this.pendingBulwarkIds.remove(id);

            return;
        }

        this.pendingBulwark.put(event, new BulwarkClaim(id, now));

        targetFinalDamage(event, damage * (1.0 - absorb));
    }

    void onBulwarkResolved(final EntityDamageEvent event) {
        final BulwarkClaim claim = this.pendingBulwark.remove(event);

        if (claim == null) return;

        this.pendingBulwarkIds.remove(claim.wearer());

        if (event.isCancelled() || !(event.getFinalDamage() > 0.0)) return;

        this.bulwarkCooldowns.put(claim.wearer(), claim.now());
    }

    void onLastStand(final EntityDamageEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final ItemStack chestplate = wearer.getEquipment().getChestplate();

        if (chestplate == null || chestplate.isEmpty()) return;

        if (this.armorPieces.wornLevel(CEnchantments.LAST_STAND, chestplate) < 1) return;

        final AttributeInstance maxHealth = wearer.getAttribute(Attribute.MAX_HEALTH);

        if (maxHealth == null) return;

        final LastStand settings = TuningConfig.fork().lastStand();

        if (!settings.triggers(wearer.getHealth() - HitAccumulator.finalDamage(event), maxHealth.getValue())) return;

        final UUID id = wearer.getUniqueId();
        final long now = Cooldowns.nowMillis();
        final Long last = this.lastStandCooldowns.get(id);

        if (last != null && now < last + settings.cooldownMillis()) return;
        if (!EnchantUtils.isArmorEventActive(wearer, CEnchantments.LAST_STAND, chestplate)) return;

        this.lastStandCooldowns.put(id, now);

        // Commit the lanes folded so far before Absorption/Resistance change the
        // event's modifier functions, so they are not recomputed under effects that
        // were not active when they were earned. A LastStand proc therefore writes
        // twice: here and at the finalizer.
        HitAccumulator.flush(event);

        wearer.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, settings.absorptionSeconds() * 20, settings.absorptionAmplifier()));
        wearer.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, settings.resistanceSeconds() * 20, settings.resistanceAmplifier()));
    }

    void onUndying(final EntityDamageEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final double health = wearer.getHealth();
        final double damage = event.getFinalDamage();

        if (!(damage > 0.0) || !(health > 0.0)) return;

        final var settings = TuningConfig.fork().undying();

        if (!settings.saves(health, damage)) return;

        final ItemStack chestplate = wearer.getEquipment().getChestplate();

        if (chestplate == null || chestplate.isEmpty()) return;

        if (this.armorPieces.wornLevel(CEnchantments.UNDYING, chestplate) < 1) return;

        final UUID id = wearer.getUniqueId();
        final long now = Cooldowns.nowMillis();

        if (!ChestplateDamageLogic.ready(this.undyingCooldowns.get(id), now, settings.cooldownMillis())) return;
        if (!EnchantUtils.isArmorEventActive(wearer, CEnchantments.UNDYING, chestplate)) return;

        final double after = settings.damageAfterSave(health);

        targetFinalDamage(event, after);

        // A wearer below the leave threshold would keep less than the configured
        // health after a zero-damage save; restore just enough to reach it.
        if (after <= 0.0 && health < settings.leaveHealthHp()) {
            final AttributeInstance maxHealth = wearer.getAttribute(Attribute.MAX_HEALTH);
            final double cap = maxHealth == null ? settings.leaveHealthHp() : maxHealth.getValue();

            wearer.setHealth(Math.min(settings.leaveHealthHp(), cap));
        }

        this.undyingCooldowns.put(id, now);
    }

    /**
     * Targets a final-damage value exactly: Bukkit recomputes armor, resistance
     * and absorption from the base damage, so a raw base scale would not leave
     * the wanted final amount. The shared helper searches the base whose final
     * damage is the target, never above it.
     */
    private static void targetFinalDamage(final EntityDamageEvent event, final double targetFinal) {
        if (!(targetFinal > 0.0)) {
            event.setDamage(0.0);

            return;
        }

        event.setDamage(DamageModifiers.baseForFinal(event.getDamage(), targetFinal, candidate -> {
            event.setDamage(candidate);

            return event.getFinalDamage();
        }));
    }

    void clearCooldowns(final UUID id) {
        this.lastStandCooldowns.remove(id);
        this.bulwarkCooldowns.remove(id);
        this.undyingCooldowns.remove(id);
    }

    void clearPendingBulwark(final UUID id) {
        synchronized (this.pendingBulwark) {
            this.pendingBulwark.values().removeIf(claim -> claim.wearer().equals(id));
        }

        this.pendingBulwarkIds.remove(id);
    }

    void clear() {
        this.lastStandCooldowns.clear();
        this.bulwarkCooldowns.clear();
        this.undyingCooldowns.clear();
        this.pendingBulwark.clear();
        this.pendingBulwarkIds.clear();
    }
}
