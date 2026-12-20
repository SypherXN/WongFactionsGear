package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.managers.AllyManager;
import dev.sypherxn.customenchantments.paper.api.objects.AllyMob;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

final class ArmorAllyPolicy {

    private static final long ALLY_INDEX_NANOS = 50_000_000L; // one tick

    private final SupportUtils support;
    private final Supplier<AllyManager> allyManager;
    private volatile AllyIndex allyIndex;

    private record AllyIndex(Map<UUID, AllyMob> byAlly, long takenAt) {}

    ArmorAllyPolicy(final SupportUtils support, final Supplier<AllyManager> allyManager) {
        this.support = support;
        this.allyManager = allyManager;
    }

    boolean isSupportAlly(final Player wearer, final Entity target) {
        if (this.support.isFriendly(wearer, target)) return true;
        if (target instanceof Player) return false;

        if (target instanceof Tameable pet) {
            final UUID ownerId = pet.getOwnerUniqueId();
            if (ownerId != null) {
                if (ownerId.equals(wearer.getUniqueId())) return true;
                final Player owner = Bukkit.getPlayer(ownerId);
                if (owner != null && Bukkit.isOwnedByCurrentRegion(owner) && this.support.isFriendly(wearer, owner)) return true;
            }
        }

        // Resolve the exact entity through the index, not the shared mutable list.
        final AllyMob ally = allyIndex().get(target.getUniqueId());

        if (ally == null) return false;

        final Player owner = ally.getOwner();

        return owner == wearer || (owner != null && Bukkit.isOwnedByCurrentRegion(owner) && this.support.isFriendly(wearer, owner));
    }

    /**
     * Shared cache for the support and proximity lanes. Copy the list rather than iterate
     * it across regions, and retain the last snapshot if a concurrent mutation prevents a copy.
     */
    private Map<UUID, AllyMob> allyIndex() {
        final long now = System.nanoTime();
        final AllyIndex current = this.allyIndex;

        if (current != null && now - current.takenAt() < ALLY_INDEX_NANOS) return current.byAlly();

        final Map<UUID, AllyMob> byAlly;

        try {
            final Object[] entries = this.allyManager.get().getAllyMobs().toArray();

            if (entries.length == 0) {
                final AllyIndex empty = new AllyIndex(Map.of(), now);

                this.allyIndex = empty;

                return empty.byAlly();
            }

            byAlly = new HashMap<>();

            for (final Object entry : entries) {
                if (!(entry instanceof AllyMob ally)) continue;

                final LivingEntity entity = ally.getAlly();

                if (entity != null) byAlly.putIfAbsent(entity.getUniqueId(), ally);
            }
        } catch (final RuntimeException mutation) {
            // A concurrent add or remove can make the plain list throw mid-copy. The previous
            // index is still correct enough for this tick; the next pulse tries again.
            return current == null ? Map.of() : current.byAlly();
        }

        final AllyIndex next = new AllyIndex(Map.copyOf(byAlly), now);

        this.allyIndex = next;

        return next.byAlly();
    }
}
