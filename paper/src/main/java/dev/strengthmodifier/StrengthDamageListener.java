package dev.strengthmodifier;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Trims the server jar's Strength bonus at {@link EventPriority#NORMAL}, before
 * HIGHEST multipliers scale the reduced hit.
 */
public final class StrengthDamageListener implements Listener {

    private final StrengthModule plugin;

    public StrengthDamageListener(StrengthModule plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onStrengthDamage(final EntityDamageByEntityEvent event) {
        if (this.plugin.shouldSkip(event)) return;

        // Vanilla Strength raises melee damage only, so a player's own hit is the only case.
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!Bukkit.isOwnedByCurrentRegion(attacker)) return;

        final PotionEffect strength = attacker.getPotionEffect(PotionEffectType.STRENGTH);
        if (strength == null) return;

        event.setDamage(StrengthDamage.strengthDamage(event.getDamage(), strength.getAmplifier() + 1,
                this.plugin.settings().strengthDamagePerLevel()));
    }
}
