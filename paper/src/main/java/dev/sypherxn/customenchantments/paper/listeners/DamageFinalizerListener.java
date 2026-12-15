package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * Writes the one accumulated damage value at the end of the HIGHEST cluster.
 * Registered after the GearSets listener so set bonuses are the last lane and
 * still scale every CustomEnchantments flat bonus. Without {@code ignoreCancelled},
 * the finalizer also clears the accumulator for a hit somebody cancelled.
 */
public class DamageFinalizerListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(final EntityDamageEvent event) {
        HitAccumulator.finish(event);
    }
}
