package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.utils.BowUtils;
import dev.sypherxn.customenchantments.paper.api.utils.ShackleSupport;
import dev.sypherxn.customenchantments.paper.api.utils.WeaponHit;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityKnockbackByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.Nullable;

/**
 * Shackle: cancels the knockback a wielder causes to a spawner-spawned mob.
 * Only the entity that caused the knockback is compared, and only a mob that
 * carries the spawner tag (or, for an untagged mob, still reports
 * {@link org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason#SPAWNER}) is
 * affected; see {@link ShackleSupport}. Melee uses the wielder's main hand;
 * ranged knockback uses the projectile's firing weapon. The listener reads
 * entities only on their owning Folia region.
 */
public class ShackleListener implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final EnchantmentBookSettings books = this.plugin.getStarter().getEnchantmentBookSettings();

    private final BowUtils bowUtils = this.plugin.getStarter().getBowUtils();

    private final NamespacedKey fireworkWeapon = new NamespacedKey("customenchantments", "shackle_firework_weapon");

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFireworkShot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player) || !(event.getProjectile() instanceof Firework firework)
                || !Bukkit.isOwnedByCurrentRegion(firework)) return;

        // Crossbow rockets don't expose their firing weapon through the projectile API.
        final ItemStack weapon = event.getBow();
        final var shackle = CEnchantments.SHACKLE.getEnchantment();
        if (shackle != null && weapon != null && !weapon.isEmpty()
                && this.books.getImmutableEnchantments(player, weapon).containsKey(shackle)) {
            firework.getPersistentDataContainer().set(this.fireworkWeapon, PersistentDataType.BYTE_ARRAY, weapon.serializeAsBytes());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKnockback(EntityKnockbackByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity victim)) return;
        if (!Bukkit.isOwnedByCurrentRegion(victim)) return;
        if (victim.isDead() || !victim.isValid()) return;

        if (!ShackleSupport.isSpawnerMob(victim)) return;

        final Entity source = event.getSourceEntity();
        if (!Bukkit.isOwnedByCurrentRegion(source)) return;
        final var attacker = source instanceof Projectile projectile ? projectile.getShooter() : source;
        if (!(attacker instanceof Player wielder) || !Bukkit.isOwnedByCurrentRegion(wielder)) return;

        final WeaponHit hit = switch (source) {
            case AbstractArrow arrow -> WeaponHit.arrow(arrow, this.books, this.bowUtils);
            case Firework firework -> fireworkHit(wielder, firework);
            case Projectile ignored -> null;
            default -> WeaponHit.melee(wielder, this.books);
        };
        if (hit == null) return;

        if (!ShackleSupport.suppressesKnockback(victim, hit.attacker(), hit.weapon(), hit.enchantments())) return;

        event.setCancelled(true);
    }

    private @Nullable WeaponHit fireworkHit(final Player wielder, final Firework firework) {
        final byte[] bytes = firework.getPersistentDataContainer().get(this.fireworkWeapon, PersistentDataType.BYTE_ARRAY);
        if (bytes == null) return null;

        final ItemStack weapon = ItemStack.deserializeBytes(bytes);
        if (weapon.isEmpty()) return null;

        return new WeaponHit(wielder, weapon, WeaponHit.Delivery.ARROW, this.books.getImmutableEnchantments(wielder, weapon));
    }
}
