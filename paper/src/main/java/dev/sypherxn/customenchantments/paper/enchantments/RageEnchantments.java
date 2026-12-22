package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.BowUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.PacifySettings;
import dev.sypherxn.customenchantments.paper.api.utils.PacifySettings.PacifyState;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.api.utils.WeaponHit;
import dev.sypherxn.customenchantments.paper.controllers.BossBarController;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Rage is weapon-agnostic: any item carrying it can build stacks, whether the
 * attacker swings it directly or shoots/throws it (bow, crossbow, trident). Registered after
 * the shared damage layer and before the weapon lanes at HIGHEST, so it keeps
 * its old position on melee hits and runs at the start of the bow lane, before
 * Overdraw. The stacks live on CEPlayer, so they are shared per player across
 * every weapon.
 */
public class RageEnchantments implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final SupportUtils support = this.platform.getSupport();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    @NotNull
    private final BowUtils bowUtils = this.starter.getBowUtils();

    @NotNull
    private final BossBarController bossBarController = this.plugin.getBossBarController();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        if (!(event.getEntity() instanceof LivingEntity en)) return;
        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null || en.isDead()) return;

        final Player damager = hit.attacker();
        if (!Bukkit.isOwnedByCurrentRegion(damager) || EventUtils.isIgnoredUUID(damager.getUniqueId())) return;
        if (event.getDamager() instanceof AbstractArrow arrow) {
            if (EventUtils.isIgnoredUUID(arrow.getUniqueId())) return;
            if (!this.support.isCombatEnabled(arrow.getLocation())) return;
        }
        if (this.support.isFriendly(damager, en)) return;

        final ItemStack item = hit.weapon();
        final Map<CEnchantment, Integer> enchantments = hit.enchantments();

        this.customManager.getCEPlayer(damager).ifPresent(cePlayer -> {
            // Check if CEPlayer is null as plugins like citizen use Player objects.
            final var rageHit = PacifySettings.rageHit(PacifyState.remainingMillis(damager.getUniqueId()) > 0L, cePlayer.hasRage(),
                    levelOf(enchantments, CEnchantments.RAGE) > 0,
                    () -> EnchantUtils.isEventActive(CEnchantments.RAGE, damager, item, enchantments));
            if (rageHit != PacifySettings.RageHit.NONE) {
                if (cePlayer.hasRage()) {
                    final var task = cePlayer.getRageTask();
                    if (task != null) task.cancel();

                    if (rageHit == PacifySettings.RageHit.GAIN) {
                        final double rageMax = this.customManager.getRageMaxLevel();
                        final double gained = gainedRageMultiplier(cePlayer.getRageMultiplier(),
                                enchantments.get(CEnchantments.RAGE.getEnchantment()),
                                customManager.getRageIncrement(), rageMax);
                        cePlayer.setRageMultiplier(gained);

                        final int rageUp = raisedRageLevel(gained, cePlayer.getRageLevel());

                        if (rageUp > cePlayer.getRageLevel()) {
                            rageInformPlayer(damager, Messages.RAGE_RAGE_UP, Map.of("%Level%", String.valueOf(rageUp)), ((float) rageUp / (float) (this.customManager.getRageMaxLevel() + 1)));
                            cePlayer.setRageLevel(rageUp);
                        }
                    }

                    HitAccumulator.captureDoubleStrikeBase(event);
                    HitAccumulator.multiply(event, cePlayer.getRageMultiplier());
                } else {
                    cePlayer.setRageMultiplier(1.0);
                    cePlayer.setRage(true);
                    cePlayer.setRageLevel(1);

                    rageInformPlayer(damager, Messages.RAGE_BUILDING, ((float) cePlayer.getRageLevel() / (float) this.customManager.getRageMaxLevel()));
                }

                cePlayer.setRageTask(new FoliaScheduler(this.plugin, null, damager) {
                    @Override
                    public void run() {
                        final long frozenMillis = PacifyState.remainingMillis(damager.getUniqueId());
                        if (frozenMillis > 0L) {
                            // Fusion's scheduler wrapper is one-shot; requeue this body on the same entity.
                            cePlayer.setRageTask(damager.getScheduler().runDelayed(RageEnchantments.this.plugin,
                                    task -> this.run(), null, (frozenMillis + 49L) / 50L));
                            return;
                        }

                        cePlayer.setRageMultiplier(0.0);
                        cePlayer.setRage(false);
                        cePlayer.setRageLevel(0);

                        rageInformPlayer(damager, Messages.RAGE_COOLED_DOWN, 0f);
                    }
                }.runDelayed(TuningConfig.classic().rage().decayTicks()));
            }
        });
    }

    /**
     * Rage's one gain step: the hit's increment, hard-capped at the configured
     * maximum. {@code MaxRageLevel 4} means the stack can never pass 4.0.
     */
    static double gainedRageMultiplier(final double current, final int level, final double increment, final double max) {
        return Math.min(current + level * increment, max);
    }

    /** Rage rises one level once the multiplier's whole part reaches it. */
    static int raisedRageLevel(final double multiplier, final int level) {
        final int next = level + 1;
        return (int) multiplier >= next ? next : level;
    }

    private static int levelOf(final Map<CEnchantment, Integer> enchantments, final CEnchantments enchant) {
        final CEnchantment key = enchant.getEnchantment();

        return key == null ? 0 : enchantments.getOrDefault(key, 0);
    }

    private void rageInformPlayer(Player player, Messages message, Map<String, String> placeholders, float progress) {
        informPlayer(this.customManager, this.bossBarController, player, message, placeholders, progress);
    }

    private void rageInformPlayer(Player player, Messages message, float progress) {
        informPlayer(this.customManager, this.bossBarController, player, message, progress);
    }

    static void informPlayer(CustomManager customManager, BossBarController bossBarController,
                             Player player, Messages message, Map<String, String> placeholders, float progress) {
        if (message.getMessageNoPrefix().isBlank()) return;

        if (customManager.useRageBossBar()) {
            bossBarController.updateBossBar(player, message.getMessageNoPrefix(placeholders), progress);
        } else {
            // Action bar instead of chat: rage fires on every hit, so chat would flood.
            player.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(message.getMessageNoPrefix(placeholders)));
        }
    }

    static void informPlayer(CustomManager customManager, BossBarController bossBarController,
                             Player player, Messages message, float progress) {
        informPlayer(customManager, bossBarController, player, message, Map.of(), progress);
    }
}
