package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.bleed.BleedSystem;
import dev.sypherxn.customenchantments.paper.api.bleed.BleedTickLandedEvent;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.events.AuraActiveEvent;
import dev.sypherxn.customenchantments.paper.api.managers.ArmorEnchantmentManager;
import dev.sypherxn.customenchantments.paper.api.objects.ArmorEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.PotionEffects;
import dev.sypherxn.customenchantments.paper.api.utils.AegisSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.BloodLustSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BowBlastContext;
import dev.sypherxn.customenchantments.paper.api.utils.Cooldowns;
import dev.sypherxn.customenchantments.paper.api.utils.CreeperArmorSettings;
import dev.sypherxn.customenchantments.paper.api.utils.CurseSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DebuffCooldown;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.RocketEscapeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.WitherSettings;
import dev.sypherxn.customenchantments.paper.api.utils.MetaphysicalSettings;
import dev.sypherxn.customenchantments.paper.api.utils.PotionUtil;
import dev.sypherxn.customenchantments.paper.api.utils.PotionUtil.WornBoost;
import dev.sypherxn.customenchantments.paper.api.utils.ProcTest;
import dev.sypherxn.customenchantments.paper.api.utils.RagdollSettings;
import dev.sypherxn.customenchantments.paper.api.utils.StormcallerSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.controllers.settings.ProtectionCrystalSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import dev.sypherxn.customenchantments.paper.support.api.interfaces.VanishSupport;
import dev.sypherxn.customenchantments.paper.tasks.processors.ArmorProcessor;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import dev.sypherxn.customenchantments.paper.api.utils.EntityUtils;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import static dev.sypherxn.customenchantments.paper.enchantments.ArmorPieces.highest;

public class ArmorEnchantments implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final FusionPaper fusion = this.platform.getFusion();

    private final SupportUtils support = this.platform.getSupport();


    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    // Settings.
    @NotNull
    private final ProtectionCrystalSettings protectionCrystalSettings = this.starter.getProtectionCrystalSettings();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private final ArmorPieces armorPieces = new ArmorPieces(this.enchantmentBookSettings);
    private final ArmorChestplateDefense chestplateDefense = new ArmorChestplateDefense(this.armorPieces);
    private final ArmorFeignDeath feignDeath = new ArmorFeignDeath(this.plugin, this.fusion, this.armorPieces,
            ArmorEnchantments::runOnOwner, this::staleProc, () -> this.supportStopped);
    private final ArmorAllyPolicy allyPolicy = new ArmorAllyPolicy(this.support, this.starter::getAllyManager);
    private final ArmorSupportRuns supportRuns = new ArmorSupportRuns(this.plugin, this.armorPieces, this.allyPolicy,
            () -> this.supportStopped, () -> this.registryUnpublished, () -> this.reloadEpoch.get(), this::staleProc);
    private final ArmorPlagueBursts plagueBursts = new ArmorPlagueBursts(this.plugin, this.support, this.allyPolicy,
            () -> this.supportStopped);
    private final ArmorWornRuns wornRuns = new ArmorWornRuns(this.plugin, this.armorPieces, this.support, this.allyPolicy,
            this.plagueBursts, () -> this.supportStopped, () -> this.registryUnpublished, () -> this.reloadEpoch.get(),
            this::staleProc, ArmorEnchantments::runOnOwner, this::handBackWornHealthBoost);

    // Plugin Managers.
    @NotNull
    private final ArmorEnchantmentManager armorEnchantmentManager = this.starter.getArmorEnchantmentManager();

    private final ArmorProcessor armorProcessor = new ArmorProcessor();

    // Rocket Escape: wearer -> monotonic deadline of the fall immunity the launch grants. A
    // deadline needs no scheduled task, so quitting mid-flight cannot strand immunity, and a
    // later launch only ever pushes the deadline forward.
    private final ConcurrentHashMap<UUID, Long> fallImmunityUntil = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<UUID, Long> bloodLustCooldowns = new ConcurrentHashMap<>();

    // Aegis: wearer -> (distinct attacker -> hit times inside the window). At most
    // TuningConfig.MAX_ANTI_GANK_HISTORY attackers are kept per wearer and an entry that
    // goes idle is dropped on the next read; the whole entry is cleared on death, world
    // change, reload and quit.
    private final ConcurrentHashMap<UUID, Map<UUID, Deque<Long>>> aegisHits = new ConcurrentHashMap<>();

    // Ragdoll: wearer -> nanoTime of the last push. Cleared by the same lifecycle as Aegis.
    private final ConcurrentHashMap<UUID, Long> ragdollCooldowns = new ConcurrentHashMap<>();

    // Stormcaller: wearer -> nanoTime of the last bolt. Cleared by the same lifecycle as Ragdoll.
    private final ConcurrentHashMap<UUID, Long> stormcallerCooldowns = new ConcurrentHashMap<>();

    // Ragdoll: wearer -> the session a queued push belongs to. A death, world change,
    // reload or rejoin drops the entry, so the in-flight push finds no session and is not
    // applied to whoever comes back.
    private final ConcurrentHashMap<UUID, Object> ragdollSessions = new ConcurrentHashMap<>();

    // Creeper Armor: wearer -> nanoTime of the last heal. Cleared by the same lifecycle as Aegis.
    private final ConcurrentHashMap<UUID, Long> creeperHeals = new ConcurrentHashMap<>();

    private volatile boolean supportStopped;

    // True from the moment CustomManager#load starts replacing the tuning records and
    // clearing the registry until it has republished both. A proc admitted in that
    // window could match the old enabled entry, read the new settings and survive
    // reconciliation because its stamp already holds the new record, so every entry
    // point refuses while this is set. Cleared in a finally, so a failed reload cannot
    // leave every armor proc switched off.
    private volatile boolean registryUnpublished;

    // Bumped once per completed reload. Listeners that read tuning but live outside this
    // class (Arrow Deflect, Ender Walker) compare it to discard their per-player state on
    // the same lifecycle points that clear this class's state.
    private final AtomicLong reloadEpoch = new AtomicLong();
    private final DebuffCooldown<CEnchantments> debuffCooldown = new DebuffCooldown<>();

    /**
     * Closes proc admission for a reload. Called by CustomManager#load before the first
     * tuning record is replaced or the registry is cleared; must be paired with
     * {@link #endReload()} in a finally.
     */
    public void beginReload() {
        this.registryUnpublished = true;
        this.debuffCooldown.clear();
    }

    /**
     * Opens proc admission again, after the registry and every manager are published.
     * Called from a finally at the end of CustomManager#load. Each completed reload also
     * starts a new state epoch, so listeners outside this class discard state built on the
     * tuning records the reload replaced.
     */
    public void endReload() {
        this.reloadEpoch.incrementAndGet();
        this.registryUnpublished = false;
    }

    /**
     * True while a reload has replaced the registry or its tuning records without having
     * republished them. Defensive listeners outside this class that read tuning must refuse
     * procs for the same window this class refuses them.
     */
    public boolean isReloading() {
        return this.registryUnpublished;
    }

    /**
     * Increases once per completed reload. A listener that caches per-player state compares
     * it to know the state was built on replaced tuning.
     */
    public long reloadEpoch() {
        return this.reloadEpoch.get();
    }

    /** Other combat listeners share this reload boundary for debuff procs. */
    static long debuffEpoch(final CustomEnchantments plugin) {
        final ArmorEnchantments armor = plugin.getArmorEnchantments();
        if (armor == null) return 0L;
        if (armor.isReloading()) return -1L;
        return armor.reloadEpoch();
    }

    /**
     * True when the reload state moved since a proc began, or a reload is still open.
     * Captured before eligibility work and re-checked after every plugin callback (the
     * cancellable use event and the ally/visibility providers): a reload can begin and
     * finish inside such a callback, so {@link #isReloading()} alone would be open again
     * while the decision was made against the registry the reload replaced.
     */
    private boolean staleProc(final long epoch) {
        return this.registryUnpublished || this.reloadEpoch.get() != epoch;
    }

    // Rocket Escape: wearer -> nanoTime of the last accepted launch. Cleared by the combat-state lifecycle.
    private final ConcurrentHashMap<UUID, Long> rocketCooldowns = new ConcurrentHashMap<>();

    public ArmorEnchantments() {
        // Reload reconciliation is triggered by CustomManager#load after it publishes the new
        // registry and managers, so it can never run against a half-rebuilt registry.

        // A plugin enabled while players are already connected never sees their join, so the
        // per-viewer session every hide is recorded in would not exist and plays would step
        // over them until they reconnected. Seed one session per connected player here: a
        // session is a plain component swap on a concurrent map, and every visibility call
        // made with it is still dispatched to that viewer's owning region.
        for (final Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isConnected()) continue;

            this.feignDeath.seedViewer(player);
        }
    }

    public void stop() {
        this.supportStopped = true;
        this.debuffCooldown.clear();
        this.supportRuns.stopAllSupportRuns();
        this.aegisHits.clear();
        this.ragdollCooldowns.clear();
        this.stormcallerCooldowns.clear();
        this.ragdollSessions.clear();
        this.creeperHeals.clear();
        this.wornRuns.stopAllRuns();
        this.rocketCooldowns.clear();
        this.supportRuns.stopAllRocketEscapeHeals();
        this.fallImmunityUntil.clear();
        this.plagueBursts.stopAllPlague();
        this.feignDeath.endAllRuns();
        this.feignDeath.releaseViewers();
        this.wornRuns.clearPlagueCooldowns();
        this.feignDeath.clearCooldowns();
        this.wornRuns.clearPlagueSpent();
        this.bloodLustCooldowns.clear();
        this.chestplateDefense.clear();

        // Transient Wade modifiers are never persisted; drop them from online
        // players on disable so a reload/disable does not leave a stale amount.
        for (final Player player : Bukkit.getOnlinePlayers()) {
            try {
                this.wornRuns.removeWade(player);
            } catch (final RuntimeException ignored) {
                // The server may already be tearing the player down.
            }
        }
        this.wornRuns.clearDamageChecks();
    }

    @EventHandler
    public void onDeath(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack air = new ItemStack(Material.AIR);

        new FoliaScheduler(this.plugin, null, player) {
            @Override
            public void run() {
                updateEffects(player, air, air);
            }
        }.runDelayed(10);
    }

    @EventHandler
    public void onEquip(EntityEquipmentChangedEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        // updateEffects fires the armor use events for the pieces it touches, and a reload can
        // begin and finish inside one of them. The admission below is therefore made only for a
        // decision that saw the same registry epoch.
        final long epoch = this.reloadEpoch.get();

        final NamespacedKey key = DataKeys.enchantments.getNamespacedKey();

        event.getEquipmentChanges().forEach((slot, action) -> {
            if (slot.isHand()) return;

            final ItemStack newItem = action.newItem();
            final ItemStack oldItem = action.oldItem();

            final PersistentDataContainerView newView = newItem.getPersistentDataContainer();
            final PersistentDataContainerView oldView = oldItem.getPersistentDataContainer();

            if (!newView.has(key) && !oldView.has(key)) return;

            if (Objects.equals(newView.get(key, PersistentDataType.STRING), oldView.get(key, PersistentDataType.STRING))) return;

            updateEffects(player, newItem, oldItem);
        });

        if (staleProc(epoch)) return;

        this.wornRuns.startWornRuns(player);
    }

    /**
     * Checks the players current armor and updates any needed effects that are created by CustomEnchantments.
     * Removes all effects that should no longer be on the player and adds the highest level for the others
     * based on their armor.
     * @param player The player for whom to update effects.
     * @param newItem The new item equipped.
     * @param oldItem The item that had previously been equipped.
     */
    private void updateEffects(@NotNull Player player, @NotNull ItemStack newItem, @NotNull ItemStack oldItem) {
        final Map<CEnchantment, Integer> topEnchants = getCurrentEnchants(player, newItem);
        final Map<PotionEffectType, WornPotion> worn = getTopPotionEffects(topEnchants);

        // Remove all effects that they no longer should have from the armor.
        if (!oldItem.isEmpty()) {
            getTopPotionEffects(this.enchantmentBookSettings.getEnchantments(oldItem)
                            .entrySet().stream()
                            .filter(enchant -> !topEnchants.containsKey(enchant.getKey()))
                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> b)))
                    .forEach((type, ignored) -> {
                        if (!type.equals(PotionEffectType.HEALTH_BOOST)) {
                            player.removePotionEffect(type);

                            return;
                        }

                        // A piece that still grants Health Boost is applied below without ever
                        // removing it, and a finite effect of this type is a potion or another
                        // plugin's: only a worn one whose last worn source is gone is removed.
                        if (worn.containsKey(type)) return;

                        final PotionEffect present = player.getPotionEffect(type);

                        if (present != null && present.getDuration() != PotionEffect.INFINITE_DURATION) return;

                        player.removePotionEffect(type);
                    });
        }

        // Add all new effects that said player should now have.
        final int hulkDuration = TuningConfig.fork().hulkDurationTicks();
        for (final Map.Entry<PotionEffectType, WornPotion> effect : worn.entrySet()) {
            if (effect.getKey() == PotionEffectType.HEALTH_BOOST) {
                applyWornHealthBoost(player, effect.getValue().level() - 1);

                continue;
            }

            final int amplifier = effect.getValue().level() - 1;
            for (final PotionEffect currentEffect : player.getActivePotionEffects()) {
                if (!currentEffect.getType().equals(effect.getKey())) continue;
                if (currentEffect.getAmplifier() <= amplifier) break;

                player.removePotionEffect(effect.getKey());

                break;
            }

            // The wearer's own armor effect (Hulk, Drunk): Metaphysical must never resist it.
            final int duration = effect.getValue().hulk() ? hulkDuration : PotionEffect.INFINITE_DURATION;
            MetaphysicalSettings.runSelfInflicted(() -> player.addPotionEffect(new PotionEffect(effect.getKey(), duration, amplifier)));
        }
    }

    /**
     * The health a wearer keeps when the worn Health Boost changes: never more than they held, so
     * damage is never healed, and never more than the new max health allows, so a downgrade does
     * not cost the hearts the smaller bar still fits.
     */
    static double settledHealth(final double held, final double maxHealth) {
        return Math.min(held, maxHealth);
    }

    /**
     * Applies the worn Health Boost level, replacing an infinite level that differs and a finite
     * one it beats. Nothing is ever added over a present equal or stronger effect, so no infinite
     * effect can hide under one and survive the armor coming off; a finite one is handed over on
     * expiry instead.
     *
     * <p>Health Boost sizes the max health bar, so after a replacement the wearer's real health
     * is settled against the new maximum: put back when the removing tick clamped it, and capped
     * when the new level is smaller. Health actually lost to damage is never restored by that -
     * it only ever reaches the value held before the worn level changed.</p>
     *
     * @param amplifier the Health Boost amplifier the worn armor grants
     */
    private void applyWornHealthBoost(final Player player, final int amplifier) {
        final PotionEffect present = player.getPotionEffect(PotionEffectType.HEALTH_BOOST);
        final WornBoost action = PotionUtil.wornBoostAction(present != null,
                present == null ? 0 : present.getAmplifier(),
                present != null && present.getDuration() == PotionEffect.INFINITE_DURATION,
                amplifier);

        if (action == WornBoost.KEEP) return;

        final double health = player.getHealth();

        if (action == WornBoost.REPLACE) player.removePotionEffect(PotionEffectType.HEALTH_BOOST);

        MetaphysicalSettings.runSelfInflicted(() -> player.addPotionEffect(
                new PotionEffect(PotionEffectType.HEALTH_BOOST, PotionEffect.INFINITE_DURATION, amplifier)));

        final double kept = settledHealth(health, player.getMaxHealth());

        if (kept > 0 && player.getHealth() != kept) player.setHealth(kept);
    }

    /**
     * A finite Health Boost (a potion or another plugin's) that expires on a wearer whose armor
     * still grants one: the worn level is handed over on the wearer's next tick, once the effect
     * is really gone. Only expiry is watched - CE's effects are infinite, so this cannot retrigger
     * itself, and milk, death and world changes already run the full refresh.
     */
    @EventHandler
    public void onHealthBoostExpire(final EntityPotionEffectEvent event) {
        if (event.isCancelled()) return;
        if (event.getAction() != EntityPotionEffectEvent.Action.REMOVED) return;
        if (event.getCause() != EntityPotionEffectEvent.Cause.EXPIRATION) return;

        final PotionEffect gone = event.getOldEffect();

        if (gone == null || !PotionEffectType.HEALTH_BOOST.equals(gone.getType())) return;
        if (this.supportStopped || this.registryUnpublished) return;
        if (!(event.getEntity() instanceof Player player)) return;

        handBackWornHealthBoost(player);
    }

    /** Queues the worn Health Boost hand-over on the wearer's next tick; a leaving player is skipped. */
    private void handBackWornHealthBoost(final Player player) {
        try {
            player.getScheduler().run(this.plugin, task -> reconcileWornHealthBoost(player), null);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    private void reconcileWornHealthBoost(final Player player) {
        if (this.supportStopped || this.registryUnpublished) return;
        if (!player.isConnected() || player.isDead() || !player.isValid()) return;

        final WornPotion boost = getTopPotionEffects(getUpperEnchants(player)).get(PotionEffectType.HEALTH_BOOST);

        if (boost == null) return;

        applyWornHealthBoost(player, boost.level() - 1);
    }

    /**
     * Pulls the data off of all of the enchantments provided and filters out the worst ones.
     * @param topEnchants A list of {@link CEnchantment}'s to filter.
     * @return Returns a list of top potion effects from the provided list of enchantments.
     */
    @NotNull
    private Map<PotionEffectType, WornPotion> getTopPotionEffects(@NotNull Map<CEnchantment, Integer> topEnchants) {
        Map<CEnchantments, HashMap<PotionEffectType, Integer>> enchantmentPotions = this.customManager.getEnchantmentPotions();
        HashMap<PotionEffectType, WornPotion> topPotions = new HashMap<>();

        topEnchants.forEach((key, level) -> enchantmentPotions.forEach((enchant, potions) -> {
            if (!enchant.getEnchantment().equals(key)) return;

            potions.forEach((type, offset) -> {
                final WornPotion current = topPotions.get(type);

                // Aquatic is a single level: its water breathing is infinite, so the enchant
                // level only ever raised the amplifier. Clamp it so no level scales the effect.
                if (enchant == CEnchantments.AQUATIC) {
                    topPotions.put(type, new WornPotion(1, false));

                    return;
                }

                // Jump Boost and Health Boost are the effects two worn sources can fight over:
                // Anti Gravity must outrank a same-level Springs, and the highest effective
                // amplifier wins instead of whichever piece the map loop reaches first. The
                // result cannot depend on iteration order. The stored level stays "amplifier + 1",
                // the value updateEffects turns back into the amplifier.
                if (type.equals(PotionEffectType.JUMP_BOOST) || type.equals(PotionEffectType.HEALTH_BOOST)) {
                    final int amplifier = wornBoostAmplifier(level, offset);

                    if (current == null || current.level() - 1 < amplifier) {
                        topPotions.put(type, new WornPotion(amplifier + 1, false));
                    }

                    return;
                }

                // Every other effect keeps the worn selection it had before: the raw level, with
                // the first entry for a type winning.
                if (current != null && !(current.level() != -1 && current.level() <= offset)) return;

                topPotions.put(type, new WornPotion(level, enchant == CEnchantments.HULK));
            });
        }));

        return topPotions;
    }

    /**
     * The amplifier a worn level grants, using the offset in
     * {@link CustomManager#getEnchantmentPotions()}: Jump Boost I is amplifier 0, and a
     * Health Boost level maps the same way. Anti Gravity's offset is what makes it start
     * two Jump Boost levels higher than a Springs of its own level.
     */
    static int wornBoostAmplifier(final int level, final int offset) {
        return level + offset;
    }

    private record WornPotion(int level, boolean hulk) {}

    /**
     *
     * @param player The player to check.
     * @param newItem The equipped item.
     * @return Returns a map of all current active enchants on the specified player.
     */
    @NotNull
    private Map<CEnchantment, Integer> getCurrentEnchants(@NotNull Player player, @NotNull ItemStack newItem) {
        Map<CEnchantment, Integer> toAdd = getUpperEnchants(player);

        if (!newItem.isEmpty()) {
            this.enchantmentBookSettings.getEnchantments(newItem).entrySet().stream()
                    .filter(ench -> !toAdd.containsKey(ench.getKey()) || toAdd.get(ench.getKey()) <= ench.getValue())
                    .filter(ench -> {
                        CEnchantments type = CEnchantments.fromName(ench.getKey().getName());

                        // Names such as "Creeper Armor" contain spaces, so valueOf() cannot be used here.
                        return type != null && EnchantUtils.isArmorEventActive(player, type, newItem);
                    })
                    .forEach(ench -> toAdd.put(ench.getKey(), ench.getValue()));
        }

        return toAdd;
    }

    /**
     *
     * @param player The player to check for {@link CEnchantments}.
     * @return A list of {@link CEnchantments}'s on the player.
     */
    @NotNull
    private HashMap<CEnchantment, Integer> getUpperEnchants(@NotNull Player player) {
        HashMap<CEnchantment, Integer> topEnchants = new HashMap<>();

        Arrays.stream(player.getEquipment().getArmorContents())
                .map(this.enchantmentBookSettings::getEnchantments)
                .forEach(enchantments -> enchantments.entrySet().stream()
                        .filter(ench -> !topEnchants.containsKey(ench.getKey()) || topEnchants.get(ench.getKey()) <= ench.getValue())
                        .forEach(ench -> topEnchants.put(ench.getKey(), ench.getValue())));

        return topEnchants;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event) || EventUtils.isIgnoredUUID(event.getDamager().getUniqueId())) return;
        final long epoch = this.reloadEpoch.get();
        if (this.registryUnpublished) return;

        if (!(event.getDamager() instanceof LivingEntity damager) || !(event.getEntity() instanceof Player player)) return;

        boolean friendlyChecked = false;
        final UUID wearerId = player.getUniqueId();

        for (ItemStack armor : player.getEquipment().getArmorContents()) {
            Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getImmutableEnchantments(armor);
            if (enchants.isEmpty()) continue;

            if (!friendlyChecked) {
                if (this.support.isFriendly(damager, player)) return;
                friendlyChecked = true;
            }

            for (ArmorEnchantment armorEnchantment : this.armorEnchantmentManager.getArmorEnchantments()) {
                CEnchantments enchantment = armorEnchantment.getEnchantment();
                final Integer level = enchants.get(enchantment.getEnchantment());
                if (level == null) continue;

                final boolean active;
                if (enchantment == CEnchantments.FROZEN || enchantment == CEnchantments.SMOKEBOMB) {
                    final int ticks = armorEnchantment.getPotionEffects().stream().mapToInt(PotionEffects::duration).max().orElse(0);
                    if (enchantment == CEnchantments.SMOKEBOMB
                            && !TuningConfig.smokeBomb().triggers(player.getHealth(), player.getMaxHealth())) {
                        active = false;
                    } else {
                        active = !staleProc(epoch) && this.debuffCooldown.tryProc(wearerId, enchantment, ticks,
                                () -> EnchantUtils.isEventActive(enchantment, player, armor, enchants) && !staleProc(epoch));
                    }
                } else {
                    active = EnchantUtils.isEventActive(enchantment, player, armor, enchants);
                }

                if (active) {
                    if (enchantment == CEnchantments.SMOKEBOMB) {
                        applySmokeBomb(player, armorEnchantment, level);
                    } else if (armorEnchantment.isPotionEnchantment()) {
                        for (PotionEffects effect : armorEnchantment.getPotionEffects()) {
                            final PotionEffect applied = new PotionEffect(effect.potionEffect(), effect.duration(), (armorEnchantment.isLevelAddedToAmplifier() ? level : 0) + effect.amplifier());

                            // The attacker can be owned by another region; the effect is applied there.
                            runOnOwner(damager, () -> damager.addPotionEffect(applied));
                        }
                    } else {
                        HitAccumulator.multiply(event, (armorEnchantment.isLevelAddedToAmplifier() ? level : 0) + armorEnchantment.getDamageAmplifier());
                    }
                }
            }

            if (EnchantUtils.isEventActive(CEnchantments.DODGE, player, armor, enchants)) {
                event.setCancelled(true);
                return;
            }

            if (player.isSneaking() && EnchantUtils.isEventActive(CEnchantments.CROUCH, player, armor, enchants)) {
                // Crouch lowers the running base damage by its share, the same base-space
                // lane the other fractional cuts use. It must not scale FINAL damage into
                // the base, which used to apply armor twice and could zero or invert a hit.
                final double percentageReduced = TuningConfig.fork().crouch().reduction(enchants.get(CEnchantments.CROUCH.getEnchantment()));

                HitAccumulator.multiply(event, Math.max(0.0, 1.0 - percentageReduced));
            }

            if (EnchantUtils.isEventActive(CEnchantments.SHOCKWAVE, player, armor, enchants)) {
                // The direction is read from the wearer this thread owns; the push itself is
                // applied on the attacker's own region.
                final var shockwave = TuningConfig.classic().shockwave();
                final Vector push = player.getLocation().getDirection().multiply(shockwave.horizontalStrength())
                        .setY(shockwave.verticalStrength());

                runOnOwner(damager, () -> {
                    if (damager.isValid()) damager.setVelocity(push);
                });
            }

            if (player.getHealth() <= HitAccumulator.finalDamage(event) && EnchantUtils.isEventActive(CEnchantments.DEATH_GOD, player, armor, enchants)) {
                Optional.ofNullable(player.getAttribute(Attribute.MAX_HEALTH)).ifPresentOrElse(attribute -> {
                    player.setHealth(attribute.getValue());

                    event.setCancelled(true);
                }, () -> this.fusion.log(Level.WARNING, "Player %s did not have the MAX_HEALTH attribute when using %s enchantment!", player.getName(), "System Reboot"));

                return;
            }

            // Rocket Escape: hit while at or below the trigger cut, off cooldown, launches the wearer up.
            final CEnchantment rocket = CEnchantments.ROCKET_ESCAPE.getEnchantment();
            final int rocketLevel = rocket == null ? 0 : enchants.getOrDefault(rocket, 0);

            if (rocketLevel > 0 && rocketEscapeReady(player, rocketLevel)
                    && EnchantUtils.isEventActive(CEnchantments.ROCKET_ESCAPE, player, armor, enchants)) {
                launchRocketEscape(player, rocketLevel);
            }

            // Wither: a worn piece that procs on a hit withers the attacker. The effect is the one the
            // enchant always had; only the item type moved from swords to armor.
            if (EnchantUtils.isEventActive(CEnchantments.WITHER, player, armor, enchants)) {
                final WitherSettings wither = TuningConfig.wither();
                final PotionEffect withered = new PotionEffect(PotionEffectType.WITHER, wither.durationTicks(), wither.amplifier());

                // The attacker can be owned by another region; the effect is applied there.
                runOnOwner(damager, () -> damager.addPotionEffect(withered));
            }

            if (player.getHealth() > 0 && EnchantUtils.isEventActive(CEnchantments.ENLIGHTENED, player, armor, enchants)) {
                double heal = BlightState.reduced(player,
                        TuningConfig.classic().enlightened().healPerLevelHp() * enchants.get(CEnchantments.ENLIGHTENED.getEnchantment()));

                Optional.ofNullable(player.getAttribute(Attribute.MAX_HEALTH)).ifPresentOrElse(attribute -> {
                    final double maxHealth = attribute.getValue();

                    final double playerHealth = player.getHealth();

                    if (playerHealth + heal < maxHealth) player.setHealth(playerHealth + heal);

                    if (playerHealth + heal >= maxHealth) player.setHealth(maxHealth);
                }, () -> this.fusion.log(Level.WARNING, "Player %s did not have the MAX_HEALTH attribute when using %s enchantment!", player.getName(), "Enlightened"));
            }

            if (EnchantUtils.isEventActive(CEnchantments.MOLTEN, player, armor, enchants)) {
                final int fireTicks = enchants.get(CEnchantments.MOLTEN.getEnchantment())
                        * TuningConfig.classic().molten().fireSecondsPerLevel() * 20;

                runOnOwner(damager, () -> {
                    if (damager.isValid()) damager.setFireTicks(fireTicks);
                });
            }

            if (EnchantUtils.isEventActive(CEnchantments.DIMINISH, player, armor, enchants)) HitAccumulator.multiply(event, TuningConfig.classic().diminish().damageMultiplier());

            if (EnchantUtils.isEventActive(CEnchantments.CACTUS, player, armor, enchants)) {
                final double cactus = enchants.get(CEnchantments.CACTUS.getEnchantment())
                        * TuningConfig.classic().cactus().reflectDamagePerLevel();

                runOnOwner(damager, () -> {
                    if (damager.isValid() && !damager.isDead()) damager.damage(cactus);
                });
            }

            // Curse: a chestplate that procs on a direct hit gives the attacker Mining Fatigue. The wearer
            // is never touched. A stronger or longer Mining Fatigue the attacker already has is kept.
            // Like Frozen, one cooldown per wearer is shared by every worn piece: it is checked before the
            // chance roll (a cooling-down wearer gets no proc notification) and only an accepted roll
            // starts it. A hit the attacker's stronger Mining Fatigue would make pointless never rolls.
            final CurseSettings curse = TuningConfig.curse();
            final Integer curseLevel = enchants.get(CEnchantments.CURSE.getEnchantment());

            if (curseLevel != null) {
                tryCurseProc(player, damager, curse, curseLevel, this.debuffCooldown, CEnchantments.CURSE,
                        () -> staleProc(epoch),
                        target -> Bukkit.isOwnedByCurrentRegion(target) ? readMiningFatigue(target) : null,
                        () -> EnchantUtils.isEventActive(CEnchantments.CURSE, player, armor, enchants),
                        ArmorEnchantments::runOnOwner,
                        ArmorEnchantments::readMiningFatigue,
                        (target, effect) -> target.addPotionEffect(
                                new PotionEffect(PotionEffectType.MINING_FATIGUE, effect.durationTicks(), effect.amplifier())));
            }

            // One cooldown per wearer, shared by every worn piece. It is read before the chance
            // roll so a cooling-down wearer gets no proc notification, and it is only spent
            // below, once the bolt is really going to strike.
            final StormcallerSettings stormcaller = TuningConfig.stormcaller();
            final UUID stormWearer = player.getUniqueId();

            if (!stormcaller.onCooldown(this.stormcallerCooldowns, stormWearer, System.nanoTime())
                    && EnchantUtils.isEventActive(CEnchantments.STORMCALLER, player, armor, enchants)) {
                // The bolt is struck at the attacker and the splash is read around the wearer,
                // so the whole proc belongs to this region. A hit from another region is
                // skipped instead of reading that attacker from here.
                if (Bukkit.isOwnedByCurrentRegion(damager)
                        && stormcaller.claim(this.stormcallerCooldowns, stormWearer, System.nanoTime())) {
                    Entity lightning = this.methods.lightning(damager);
                    boolean hitDamager = false;

                    for (LivingEntity en : this.methods.getNearbyLivingEntities(stormcaller.radius(), player)) {
                        if (!Bukkit.isOwnedByCurrentRegion(en)) continue;
                        if (en.getUniqueId().equals(damager.getUniqueId())) hitDamager = true;

                        EntityDamageEvent damageByEntityEvent = new EntityDamageEvent(en, DamageCause.LIGHTNING, DamageSource.builder(DamageType.LIGHTNING_BOLT).withCausingEntity(player).withDirectEntity(lightning).build(), stormcaller.damageHp());
                        this.methods.entityEvent(player, en, damageByEntityEvent);
                    }

                    if (!hitDamager && Bukkit.isOwnedByCurrentRegion(damager) && damager.isValid() && !damager.isDead()) {
                        EntityDamageEvent damagerEvent = new EntityDamageEvent(damager, DamageCause.LIGHTNING, DamageSource.builder(DamageType.LIGHTNING_BOLT).withCausingEntity(player).withDirectEntity(lightning).build(), stormcaller.damageHp());
                        this.methods.entityEvent(player, damager, damagerEvent);
                    }
                }
            }
        }

        if (!(damager instanceof Player attacker)) return;

        // The radius scan and the proc both belong to the attacker's region.
        if (!Bukkit.isOwnedByCurrentRegion(attacker)) return;

        final CEnchantment leadership = CEnchantments.LEADERSHIP.getEnchantment();
        if (leadership == null) return;

        for (ItemStack armor : Objects.requireNonNull(attacker.getEquipment()).getArmorContents()) {
            Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getImmutableEnchantments(armor);
            if (!enchants.containsKey(leadership)) continue;

            if (!friendlyChecked) {
                if (this.support.isFriendly(damager, player)) return;
                friendlyChecked = true;
            }

            final var leadershipSettings = TuningConfig.classic().leadership();
            final double radius = leadershipSettings.baseRadius() + leadershipSettings.radiusPerLevel() * enchants.get(leadership);
            int players = (int) attacker.getNearbyEntities(radius, radius, radius).stream().filter(entity -> entity instanceof Player && this.support.isFriendly(attacker, entity)).count();

            // Leadership belongs to the wearer who is hitting, so its permission and
            // use event are checked against the attacker, not the victim.
            if (players > 0 && EnchantUtils.isEventActive(CEnchantments.LEADERSHIP, attacker, armor, enchants)) {
                HitAccumulator.addFlat(event, players * leadershipSettings.damagePerAlly());
            }
        }
    }

    /**
     * Blood Lust pays out on landed damage only: the pre-damage
     * {@link dev.sypherxn.customenchantments.paper.api.events.BleedTickEvent} can still be
     * reduced or cancelled by armor and protection, so a heal there would pay out for damage
     * that never happened. This is the Bleed-tick trigger; see {@link #onBloodLustHit} for the
     * wearer's own melee hit. Both share one cooldown, so the pair still heals at most once a
     * second.
     *
     * <p>The check order is the cost order: activation, then the wearer's chestplate and
     * health, then the cooldown, and only then the enchant's roll and its cancellable use
     * event. A server without Blood Lust, a full-health wearer and a wearer on cooldown
     * therefore never scan their surroundings or fire a proc event. Only players the
     * victim's region owns are read, and the exact block footprint is unchanged.</p>
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onBleedTickLanded(final BleedTickLandedEvent event) {
        if (this.registryUnpublished) return;

        // Activation first: every Bleed tick reaches here, so a disabled enchant must not
        // pay for a player scan at all.
        final CEnchantment bloodLust = CEnchantments.BLOODLUST.getEnchantment();

        if (bloodLust == null || !bloodLust.isActivated()) return;

        final LivingEntity victim = event.getVictim();

        if (!Bukkit.isOwnedByCurrentRegion(victim)) return;

        final BloodLustSettings settings = TuningConfig.bloodLust();
        final double heal = settings.healForStacks(event.getStacks());
        if (!(heal > 0.0)) return;

        final Location victimLocation = victim.getLocation();

        final int victimX = victimLocation.getBlockX();
        final int victimY = victimLocation.getBlockY();
        final int victimZ = victimLocation.getBlockZ();

        // A local prefilter, never a change of the footprint: the corner of the 7x7x7 block
        // box is radius*sqrt(3) away, so this radius cannot drop a player the exact
        // withinFootprint check would accept, and it does not read every player in the world.
        final double scanRadius = settings.radius() * Math.sqrt(3.0) + 0.5;

        final long now = Cooldowns.nowMillis();

        for (final Player player : victim.getWorld().getNearbyPlayers(victimLocation, scanRadius)) {
            if (victim.getUniqueId().equals(player.getUniqueId())) continue;
            if (!Bukkit.isOwnedByCurrentRegion(player)) continue;
            if (player.isDead() || !player.isConnected()) continue;

            final Location location = player.getLocation();

            if (!settings.withinFootprint(
                    location.getBlockX() - victimX,
                    location.getBlockY() - victimY,
                    location.getBlockZ() - victimZ
            )) continue;

            if (this.support.isFriendly(player, victim)) continue;

            final ItemStack chestplate = player.getEquipment().getChestplate();

            if (chestplate == null || chestplate.isEmpty()) continue;

            final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(chestplate);
            final Integer level = enchantments.get(bloodLust);

            if (level == null || level < 1) continue;

            final AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);

            if (attribute == null) continue;

            final double maxHealth = attribute.getValue();

            // Full health cannot be healed: reject it before the roll and the use event.
            if (player.getHealth() >= maxHealth) continue;
            procBloodLust(player, chestplate, enchantments, settings, now, maxHealth, heal);
        }
    }

    /**
     * Blood Lust also heals from a landed melee hit on a bleeding victim, using the
     * stacks already active when the hit lands. The two triggers share one cooldown.
     *
     * <p>The gate order is the same cost order as the Bleed path: activation, the wearer's
     * chestplate and health, the cooldown, and only then the roll and the cancellable use
     * event. A full-health wearer never rolls.</p>
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBloodLustHit(final EntityDamageByEntityEvent event) {
        if (this.registryUnpublished || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!isDirectMelee(event.getCause()) || !(event.getFinalDamage() > 0.0)) return;

        final CEnchantments enchant = CEnchantments.BLOODLUST;
        final CEnchantment bloodLust = enchant.getEnchantment();

        if (bloodLust == null || !bloodLust.isActivated()) return;
        if (!(event.getDamager() instanceof Player player) || !Bukkit.isOwnedByCurrentRegion(player)) return;
        if (!(event.getEntity() instanceof LivingEntity victim) || !Bukkit.isOwnedByCurrentRegion(victim)
                || victim.getUniqueId().equals(player.getUniqueId())) return;
        if (this.support.isFriendly(player, victim)) return;

        final ItemStack chestplate = player.getEquipment().getChestplate();

        if (chestplate == null || chestplate.isEmpty()) return;

        final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(chestplate);
        final Integer level = enchantments.get(bloodLust);

        if (level == null || level < 1) return;

        final AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);

        if (attribute == null) return;

        final double maxHealth = attribute.getValue();

        if (player.getHealth() >= maxHealth) return;

        final BloodLustSettings settings = TuningConfig.bloodLust();
        final double heal = settings.healForStacks(BleedSystem.stacks(victim));
        if (!(heal > 0.0)) return;

        final long now = Cooldowns.nowMillis();

        procBloodLust(player, chestplate, enchantments, settings, now, maxHealth, heal);
    }

    private void procBloodLust(final Player player, final ItemStack chestplate,
                               final Map<CEnchantment, Integer> enchantments, final BloodLustSettings settings,
                               final long now, final double maxHealth, final double heal) {
        if (!settings.ready(this.bloodLustCooldowns, player.getUniqueId(), now)) return;
        if (!EnchantUtils.isEventActive(CEnchantments.BLOODLUST, player, chestplate, enchantments, settings.chanceMultiplier())) return;
        if (!settings.claim(this.bloodLustCooldowns, player.getUniqueId(), now)) return;

        player.setHealth(Math.min(maxHealth, player.getHealth() + BlightState.reduced(player, heal)));
    }

    /**
     * Tenacity: a flat chestplate cut that applies when health is below the
     * configured threshold. Stage LOW, so the cut applies before Bulwark and
     * before every HIGH/HIGHEST hit modifier. Health is read before the hit.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTenacity(EntityDamageEvent event) {
        if (this.supportStopped || this.registryUnpublished) return;

        this.chestplateDefense.onTenacity(event);
    }

    /**
     * Bulwark: the first hit after the cooldown is partly absorbed. Stage
     * NORMAL, between Tenacity and Last Stand. The cooldown is only spent by
     * {@link #onBulwarkResolved} once the hit survives to MONITOR uncancelled.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBulwark(EntityDamageEvent event) {
        if (this.supportStopped || this.registryUnpublished) return;

        this.chestplateDefense.onBulwark(event);
    }

    /**
     * Commits Bulwark's cooldown only after the hit has resolved. Registered
     * explicitly at MONITOR after Feign Death's final cancel, so a cancelled
     * hit never spends it.
     */
    public void onBulwarkResolved(final EntityDamageEvent event) {
        this.chestplateDefense.onBulwarkResolved(event);
    }

    /**
     * Last Stand: a chestplate save when a hit would leave the wearer at or below
     * the configured cut. Always-on (no roll), gated by a long per-player cooldown.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLastStand(EntityDamageEvent event) {
        if (this.supportStopped || this.registryUnpublished) return;

        this.chestplateDefense.onLastStand(event);
    }

    /**
     * Undying: the last save in the chain. Registered explicitly at MONITOR
     * after the bow splash fold, Creeper Armor's folded-splash reduction and
     * Feign Death's final cancel, and before lifesteal resolves. On a lethal
     * hit it retargets the final damage to leave the configured health, then
     * claims the long cooldown. Because the hit is no longer lethal, vanilla's
     * {@code EntityResurrectEvent} never runs and a Totem of Undying is not
     * consumed. A cooldown that is not ready leaves the hit untouched, so the
     * totem works normally.
     */
    public void onUndying(EntityDamageEvent event) {
        if (this.supportStopped || this.registryUnpublished) return;

        this.chestplateDefense.onUndying(event);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onAura(AuraActiveEvent event) {
        if (this.registryUnpublished) return;

        final Player player = event.getPlayer();
        final Player other = event.getOther();
        final CEnchantments enchant = event.getEnchantment();
        final int level = event.getLevel();
        final Map<CEnchantment, Integer> enchantments = Map.of(enchant.getEnchantment(), level);

        // The wearer's own side of the gate, including the aura roll and its cooldown, is read
        // here, on the thread that fired the event. Only the other player's side is deferred.
        final VanishSupport vanishSupport = this.support.getVanishSupport();
        if ((vanishSupport != null && vanishSupport.isVanished(player)) || !player.canSee(other)) return;
        if (!EnchantUtils.isAuraActive(player, enchant, enchantments)) return;
        final var settings = TuningConfig.fork().auras().get(enchant.getName());
        if (settings == null) return;

        // Every read and mutation of the other player happens on the region that owns it.
        runOnOwner(other, () -> {
            if (!other.isConnected() || other.isDead() || !other.isValid()) return;

            if (!other.canSee(player) || !player.hasLineOfSight(other) || !other.hasLineOfSight(player)) return;

            final VanishSupport currentVanish = this.support.getVanishSupport();
            if (currentVanish != null && currentVanish.isVanished(other)) return;

            if (!this.support.isCombatEnabled(other.getLocation()) || this.support.isFriendly(player, other) || this.methods.hasPermission(other, "bypass.aura", false)) return;

            switch (enchant) {
                case BLIZZARD -> other.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, settings.durationTicks(), settings.amplifierAt(level)));

                case INTIMIDATE -> other.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, settings.durationTicks(), settings.amplifierAt(level)));

                case ACIDRAIN -> other.addPotionEffect(new PotionEffect(PotionEffectType.POISON, settings.durationTicks(), settings.amplifierAt(level)));

                case SANDSTORM -> other.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, settings.durationTicks(), settings.amplifierAt(level)));

                case RADIANT -> other.setFireTicks(settings.durationTicks());
            }
        });
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerMovement(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();

        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ()) return;

        armorProcessor.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();

        if (player.getKiller() == null) return;

        Player killer = player.getKiller();

        if (!this.support.isCombatEnabled(player.getLocation())) return;

        for (ItemStack item : player.getEquipment().getArmorContents()) {
            Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

            if (EnchantUtils.isEventActive(CEnchantments.SELFDESTRUCT, player, item, enchantments)) {
                // FORK Self Destruct now only blasts the surroundings. It used to wipe every
                // death drop except protection-crystal items, which destroyed ordinary gear.
                this.methods.explode(player);
            }

            if (EnchantUtils.isEventActive(CEnchantments.RECOVER, player, item, enchantments)) {
                final var recover = TuningConfig.fork().recover();
                runOnOwner(killer, () -> {
                    if (!killer.isOnline() || killer.isDead()) return;
                    killer.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, recover.absorption().durationTicks(), recover.absorption().amplifier()));
                    killer.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, recover.regeneration().durationTicks(), recover.regeneration().amplifier()));
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerFallDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        if (!DamageCause.FALL.equals(event.getCause())) return;

        if (this.armorPieces.wornLevel(CEnchantments.ANTIGRAVITY, player.getEquipment().getBoots()) > 0) {
            event.setCancelled(true);
            return;
        }

        final Long until = this.fallImmunityUntil.get(player.getUniqueId());

        if (until == null) return;

        if (!RocketEscapeSettings.fallImmunityLive(until, System.nanoTime())) {
            this.fallImmunityUntil.remove(player.getUniqueId(), until);

            return;
        }

        event.setCancelled(true);
    }

    // ---------------------------------------------------------------------------------------------
    // Aegis, Creeper Armor, Hardened, Ragdoll and Metaphysical. All five are always-on.
    // ---------------------------------------------------------------------------------------------

    private static boolean isDirectMelee(final DamageCause cause) {
        return cause == DamageCause.ENTITY_ATTACK || cause == DamageCause.ENTITY_SWEEP_ATTACK;
    }

    /**
     * Drops a wearer's Aegis history once nothing in it is still inside the window, so an
     * idle entry does not outlive the fight that built it.
     */
    private void forgetIdleAegis(final UUID wearer, final Map<UUID, Deque<Long>> hits) {
        if (hits.isEmpty()) this.aegisHits.remove(wearer, hits);
    }

    /**
     * Aegis, step 1. Stage: HIGH on {@link EntityDamageByEntityEvent}, which edits the BASE damage
     * before vanilla armor, resistance and absorption are applied, like the Armored, Heavy and Tank
     * reductions, and before the HIGHEST handlers (so System Reboot sees the halved hit). The wearer's
     * highest worn level sets the threshold and the hit is halved once, never stacked. Only players who
     * hit with direct melee are tracked, matching Anti Gank. The attacker is ranked as if it were
     * already recorded: a new attacker ranks last. Count and rank come from one pass over the history,
     * which also expires it.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAegisHit(final EntityDamageByEntityEvent event) {
        if (this.registryUnpublished || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!isDirectMelee(event.getCause())) return;
        if (!(event.getEntity() instanceof Player wearer) || !(event.getDamager() instanceof Player attacker)) return;
        if (attacker.getUniqueId().equals(wearer.getUniqueId()) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final UUID id = wearer.getUniqueId();
        final Map<UUID, Deque<Long>> hits = this.aegisHits.get(id);

        // No history means at most one attacker, which can never pass the threshold.
        if (hits == null) return;

        // Friendship providers read live state, so they run only for an attacker this region owns.
        if (Bukkit.isOwnedByCurrentRegion(attacker) && this.support.isFriendly(attacker, wearer)) return;

        final int level = highest(this.armorPieces.pieceLevels(wearer, CEnchantments.AEGIS, wearer.getEquipment().getArmorContents()));

        if (level < 1) return;

        final AegisSettings aegis = TuningConfig.aegis();
        final AegisSettings.Reach reach = aegis.reach(hits, attacker.getUniqueId(), System.nanoTime());
        final double multiplier = aegis.multiplier(level, reach.count(), reach.rank());

        if (multiplier < 1.0) event.setDamage(event.getDamage() * multiplier);

        forgetIdleAegis(id, hits);
    }

    /**
     * Aegis, step 2: records a landed melee hit for a wearer who actually wears Aegis. A victim
     * without the enchant has nothing to rank, so no history is built for them. The history is
     * bounded to {@link TuningConfig#MAX_ANTI_GANK_HISTORY} distinct attackers by the tracker
     * itself. Synthetic hits are not attacks.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAegisRecord(final EntityDamageByEntityEvent event) {
        if (this.registryUnpublished || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!isDirectMelee(event.getCause()) || !(event.getFinalDamage() > 0.0)) return;
        if (!(event.getEntity() instanceof Player wearer) || !(event.getDamager() instanceof Player attacker)) return;
        if (attacker.getUniqueId().equals(wearer.getUniqueId()) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        // No roll and no use event here: the history is bookkeeping, not a proc.
        if (this.armorPieces.wornHighest(wearer, CEnchantments.AEGIS, wearer.getEquipment().getArmorContents()) < 1) return;

        if (Bukkit.isOwnedByCurrentRegion(attacker) && this.support.isFriendly(attacker, wearer)) return;

        final UUID id = wearer.getUniqueId();
        final Map<UUID, Deque<Long>> hits = this.aegisHits.computeIfAbsent(id, key -> new ConcurrentHashMap<>());

        TuningConfig.aegis().record(hits, attacker.getUniqueId(), System.nanoTime());
    }

    /**
     * Creeper Armor, damage. Stage: HIGHEST on {@link EntityDamageEvent}, which also covers block
     * explosions. The pieces add up (capped at 100 pp) and the result is applied once: the BASE damage
     * is searched so that the FINAL damage after armor and absorption is cut by exactly that share. A
     * full cut cancels the hit. At the top level the wearer also heals, at most once per cooldown.
     *
     * <p>Blast provenance is read before the cause: a synthetic blast is CE's own handoff and can
     * arrive under a cause other than the vanilla explosion causes, so it is reduced like any other
     * blast. Every other synthetic hit is still skipped.</p>
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplosionDamage(final EntityDamageEvent event) {
        final DamageCause cause = event.getCause();
        final boolean blast = SyntheticHit.isBlast();

        if (this.registryUnpublished || EventUtils.isIgnoredEvent(event)) return;
        if (!blast && SyntheticHit.isBleedTick()) return;
        if (!blast && cause != DamageCause.ENTITY_EXPLOSION && cause != DamageCause.BLOCK_EXPLOSION) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final double finalDamage = event.getFinalDamage();

        if (!(finalDamage > 0.0)) return;

        final int[] levels = this.armorPieces.pieceLevels(wearer, CEnchantments.CREEPER_ARMOR, wearer.getEquipment().getArmorContents());

        if (levels.length == 0) return;

        final CreeperArmorSettings settings = TuningConfig.creeperArmor();
        final double pp = settings.totalPp(levels);

        if (pp > 0.0) {
            final double target = CreeperArmorSettings.reducedFinal(finalDamage, pp);

            if (target <= 0.0) {
                event.setCancelled(true);
            } else {
                event.setDamage(CreeperArmorSettings.baseForFinal(event.getDamage(), target, candidate -> {
                    event.setDamage(candidate);

                    return event.getFinalDamage();
                }));
            }
        }

        final AttributeInstance maxHealth = wearer.getAttribute(Attribute.MAX_HEALTH);

        if (maxHealth == null) return;

        final long now = System.nanoTime();
        final double heal = settings.healAmount(highest(levels), this.creeperHeals.get(wearer.getUniqueId()), now, wearer.getHealth(), maxHealth.getValue());

        if (heal <= 0.0) return;

        wearer.setHealth(Math.min(maxHealth.getValue(), wearer.getHealth() + BlightState.reduced(wearer, heal)));
        this.creeperHeals.put(wearer.getUniqueId(), now);
    }

    /**
     * Creeper Armor, folded splash. Called at MONITOR by
     * {@link dev.sypherxn.customenchantments.paper.listeners.DefensiveArmorListener}, which is
     * registered after the bow listener, because the fold has not happened yet at HIGHEST and the
     * splash is only published for this exact event once the bow handler has applied it.
     *
     * <p>Only the folded component is reduced. The event also carries the arrow damage the player
     * was meant to take, so scaling or replacing the whole event would eat the arrow; removing the
     * component's share leaves that arrow exactly as the bow wrote it.</p>
     */
    public void reduceFoldedBlast(final EntityDamageByEntityEvent event) {
        if (this.registryUnpublished || this.supportStopped) return;

        final double blastHp = BowBlastContext.blastComponent(event);

        if (!(blastHp > 0.0)) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final int[] levels = this.armorPieces.pieceLevels(wearer, CEnchantments.CREEPER_ARMOR, wearer.getEquipment().getArmorContents());

        if (levels.length == 0) return;

        // The component is part of the event's base damage, so the share comes off the base.
        final double removed = blastHp - CreeperArmorSettings.reducedFinal(blastHp, TuningConfig.creeperArmor().totalPp(levels));

        if (!(removed > 0.0)) return;

        event.setDamage(event.getDamage() - removed);

        // Level III heals on a landed blast, exactly as the standalone explosion path does.
        final AttributeInstance maxHealth = wearer.getAttribute(Attribute.MAX_HEALTH);

        if (maxHealth == null) return;

        final long now = System.nanoTime();
        final double heal = TuningConfig.creeperArmor().healAmount(highest(levels), this.creeperHeals.get(wearer.getUniqueId()), now, wearer.getHealth(), maxHealth.getValue());

        if (heal <= 0.0) return;

        wearer.setHealth(Math.min(maxHealth.getValue(), wearer.getHealth() + BlightState.reduced(wearer, heal)));
        this.creeperHeals.put(wearer.getUniqueId(), now);
    }

    /**
     * Creeper Armor, knockback: at the top level the wearer takes no explosion knockback.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosionKnockback(final EntityKnockbackEvent event) {
        if (this.registryUnpublished) return;
        if (event.getCause() != EntityKnockbackEvent.Cause.EXPLOSION) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final int level = highest(this.armorPieces.pieceLevels(wearer, CEnchantments.CREEPER_ARMOR, wearer.getEquipment().getArmorContents()));

        if (TuningConfig.creeperArmor().cancelsKnockback(level)) event.setCancelled(true);
    }

    /**
     * Hardened: every wear point on a worn armor piece rolls its own skip chance from that piece's level.
     * Only armor is considered: the damaged item must be armor for slot X and must be the stack the player
     * wears in slot X. The live slot stack is compared by identity, or by content when the getter hands
     * back a copy, so equipping the same kind of piece cannot dodge the roll. Anything else (tools, weapons
     * and every other held item) is Reforged's business.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorWear(final PlayerItemDamageEvent event) {
        if (this.registryUnpublished || event.getDamage() <= 0 || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        final Player wearer = event.getPlayer();
        final ItemStack item = event.getItem();

        if (item.isEmpty() || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final EquipmentSlot slot = item.getType().getEquipmentSlot();

        if (!slot.isArmor()) return;

        // The getter is allowed to copy, so identity alone would miss the worn stack. An identical
        // stack in another slot is still rejected: the slot is the item type's own slot.
        final ItemStack worn = wearer.getEquipment().getItem(slot);

        if (worn == null || worn.isEmpty() || (worn != item && !worn.isSimilar(item))) return;

        final CEnchantment hardened = CEnchantments.HARDENED.getEnchantment();

        if (hardened == null || !hardened.isActivated()) return;

        final Map<CEnchantment, Integer> enchants = this.enchantmentBookSettings.getEnchantments(worn);
        final int level = enchants.getOrDefault(hardened, 0);

        if (level < 1 || !EnchantUtils.isEventActive(CEnchantments.HARDENED, wearer, worn, enchants)) return;

        // The proc test switch makes every wear point skip; eligibility above still gates.
        final int surviving = ProcTest.isEnabled(wearer.getUniqueId())
                ? 0
                : TuningConfig.hardened().survivingPoints(event.getDamage(), level, ThreadLocalRandom.current()::nextDouble);

        if (surviving >= event.getDamage()) return;

        if (surviving <= 0) event.setCancelled(true);
        else event.setDamage(surviving);
    }

    /**
     * Ragdoll. Stage: MONITOR, so only a hit that really landed pushes. Direct melee only: the cause
     * must be an entity attack or sweep (not projectile, thorns or explosion) and the damager must be
     * the living entity that caused it. Allies, self hits and a damager owned by another region are
     * skipped. The push is added to the wearer's velocity one tick later, after vanilla knockback; a
     * death, world change, reload or rejoin in between drops it with the session it belongs to.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRagdollHit(final EntityDamageByEntityEvent event) {
        if (this.registryUnpublished || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!isDirectMelee(event.getCause()) || !(event.getFinalDamage() > 0.0)) return;
        if (!(event.getEntity() instanceof Player wearer) || !(event.getDamager() instanceof LivingEntity damager)) return;
        if (damager.getUniqueId().equals(wearer.getUniqueId())) return;

        final Entity causing = event.getDamageSource().getCausingEntity();

        if (causing == null || !causing.getUniqueId().equals(damager.getUniqueId())) return;
        if (!Bukkit.isOwnedByCurrentRegion(wearer) || !Bukkit.isOwnedByCurrentRegion(damager)) return;
        if (this.support.isFriendly(damager, wearer)) return;

        final int level = highest(this.armorPieces.pieceLevels(wearer, CEnchantments.RAGDOLL, wearer.getEquipment().getArmorContents()));

        if (level < 1) return;

        final UUID id = wearer.getUniqueId();
        final RagdollSettings ragdoll = TuningConfig.ragdoll();
        final RagdollSettings.Push push = ragdoll.push(level, wearer.getX() - damager.getX(), wearer.getZ() - damager.getZ());

        if (push.isNone() || !ragdoll.claim(this.ragdollCooldowns, id, System.nanoTime())) return;

        final Object session = this.ragdollSessions.computeIfAbsent(id, key -> new Object());

        wearer.getScheduler().runDelayed(this.plugin, task -> {
            if (wearer.isDead() || !wearer.isValid()) return;
            if (this.ragdollSessions.get(id) != session) return;

            wearer.setVelocity(wearer.getVelocity().add(new Vector(push.x(), push.y(), push.z())));
        }, null, 1L);
    }

    /**
     * Metaphysical. Only the boots slot counts. Slowness added by another source is cancelled with the
     * level's chance; every other effect, and a slow that is not resisted, is left exactly as it is.
     * CE's own Snare, Pummel and aura slows arrive as plugin effects and are resisted.
     * Not "another source": the wearer's own potion, milk, commands and expiry, the permanent armor
     * effects CE puts on the wearer (marked in {@link #updateEffects}, or infinite plugin effects from
     * the older refresh paths), and removals.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSlowApplied(final EntityPotionEffectEvent event) {
        final PotionEffect effect = event.getNewEffect();

        if (effect == null || !PotionEffectType.SLOWNESS.equals(effect.getType())) return;
        if (this.registryUnpublished) return;
        if (!(event.getEntity() instanceof Player wearer) || !Bukkit.isOwnedByCurrentRegion(wearer)) return;

        final int level = highest(this.armorPieces.pieceLevels(wearer, CEnchantments.METAPHYSICAL, wearer.getEquipment().getBoots()));

        if (level < 1) return;

        final boolean selfInflicted = MetaphysicalSettings.isSelfInflicted()
                || (event.getCause() == EntityPotionEffectEvent.Cause.PLUGIN && effect.getDuration() == PotionEffect.INFINITE_DURATION);

        // The proc test flag only forces the roll; resists() still rejects self-inflicted
        // effects, removals and the wearer's own potion, milk or command.
        if (TuningConfig.metaphysical().resists(true, event.getAction().name(), event.getCause().name(), selfInflicted, level, ThreadLocalRandom.current().nextDouble(), ProcTest.isEnabled(wearer.getUniqueId()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onArmorQuit(final PlayerQuitEvent event) {
        final Player player = event.getPlayer();
        final UUID id = player.getUniqueId();

        // The quitting client is gone, so its session and every record it holds are
        // discarded: no show is needed or possible. A record for a target that is merely
        // offline while its viewer is online is kept instead - that rule lives in
        // FeignVisibility#release and is not touched here.
        this.feignDeath.discardViewer(player, id);

        this.supportRuns.stopSupportRuns(id);
        stopRuns(id);
        this.wornRuns.removeWade(player);
        clearCombatState(id);
        // Plague Carrier and Feign Death cooldowns, and Plague's re-arm flag, survive the
        // reconnect: clearing them let a player drop and rejoin to bypass both cooldowns and
        // the required recovery. Summons and visibility changes still end above.
    }

    /**
     * Ends everything the wearer's own fight built: Aegis's attacker history, the Creeper
     * Armor heal window, the Ragdoll cooldown and the session its queued push belongs to.
     * Called from the same four lifecycle points everywhere - quit, death, world change and
     * reload - so no state can outlive the fight it belongs to.
     */
    private void clearCombatState(final UUID id, final boolean clearDebuffs) {
        if (clearDebuffs) this.debuffCooldown.clear(id);
        this.aegisHits.remove(id);
        this.creeperHeals.remove(id);
        this.ragdollCooldowns.remove(id);
        this.stormcallerCooldowns.remove(id);
        this.ragdollSessions.remove(id);
        this.bloodLustCooldowns.remove(id);
        this.chestplateDefense.clearCooldowns(id);
        this.wornRuns.resetDamageCheck(id);
        this.chestplateDefense.clearPendingBulwark(id);
        this.rocketCooldowns.remove(id);
        this.supportRuns.stopRocketEscapeHeal(id);
        this.fallImmunityUntil.remove(id);
    }

    private void clearCombatState(final UUID id) {
        clearCombatState(id, true);
    }

    /**
     * A world change ends the fight and every armor run with it: the attacker history names
     * players left behind, the Ragdoll push in flight belongs to the old world, a Feign Death
     * vanish must not follow the wearer into the destination, a Spirits or Plague summon
     * belongs to the world that was left, and the tickers' region is gone. The always-on
     * tickers are re-armed on the new owning region afterwards, so Destruction and
     * Plague Carrier keep working without waiting for the next hit.
     */
    @EventHandler
    public void onArmorWorldChange(final PlayerChangedWorldEvent event) {
        clearCombatState(event.getPlayer().getUniqueId());

        final Player player = event.getPlayer();

        this.supportRuns.stopSupportRuns(player.getUniqueId());
        stopRuns(player.getUniqueId());

        rearmWornRuns(player);
    }

    /**
     * A respawn re-applies Wade and the always-on runs once the player is really
     * back on the owning region. The delay avoids reading a player that the
     * respawn event still reports as dead.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onArmorRespawn(final PlayerRespawnEvent event) {
        final Player player = event.getPlayer();

        try {
            player.getScheduler().runDelayed(this.plugin, task -> this.wornRuns.startWornRuns(player), null, 1L);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    /**
     * Starts the always-on runs once the player is owned by the destination region. The
     * world-change event is not guaranteed to run on that region, so the same owner hop the
     * join path uses is taken when it is not.
     */
    private void rearmWornRuns(final Player player) {
        if (this.supportStopped || !player.isConnected()) return;

        if (Bukkit.isOwnedByCurrentRegion(player)) {
            this.wornRuns.startWornRuns(player);

            return;
        }

        try {
            player.getScheduler().run(this.plugin, task -> this.wornRuns.startWornRuns(player), null);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSupportDamage(final EntityDamageEvent event) {
        if (this.registryUnpublished || this.supportStopped || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getFinalDamage() > 0.0) || !(event.getEntity() instanceof Player wearer)) return;
        if (!Bukkit.isOwnedByCurrentRegion(wearer) || wearer.isDead()) return;

        // A use event or an ally provider can begin and finish a reload while this handler
        // runs. The epoch is captured now and re-checked after each of them, so a proc
        // decided against the replaced registry is dropped instead of surviving.
        final long epoch = this.reloadEpoch.get();

        this.supportRuns.onSupportDamage(wearer, attacker(event), epoch);
    }

    private static Entity attacker(final EntityDamageEvent event) {
        final Entity causing = event.getDamageSource().getCausingEntity();
        if (causing != null) return causing;
        return event instanceof EntityDamageByEntityEvent byEntity ? byEntity.getDamager() : null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSupportDeath(final PlayerDeathEvent event) {
        final Player wearer = event.getEntity();
        this.supportRuns.stopSupportRuns(wearer.getUniqueId());
        if (this.registryUnpublished || this.supportStopped || EventUtils.isIgnoredEvent(event)) return;
        this.supportRuns.onSupportDeath(event, wearer);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpiritTarget(final EntityTargetEvent event) {
        this.supportRuns.onSpiritTarget(event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSpiritDamage(final EntityDamageEvent event) {
        this.supportRuns.onSpiritDamage(event, ArmorEnchantments::attacker);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpiritDeath(final EntityDeathEvent event) {
        this.supportRuns.onSpiritDeath(event);
    }

    // ---------------------------------------------------------------------------------------------
    // Destruction, Plague Carrier and Feign Death.
    // ---------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onArmorJoin(final PlayerJoinEvent event) {
        final Player player = event.getPlayer();

        // A rejoin is a new client session: nothing hidden from a previous session carries over.
        this.feignDeath.joinViewer(player);

        if (Bukkit.isOwnedByCurrentRegion(player)) {
            this.feignDeath.hideActiveVanishFrom(player);
            this.wornRuns.startWornRuns(player);

            return;
        }

        try {
            player.getScheduler().run(this.plugin, task -> {
                this.feignDeath.hideActiveVanishFrom(player);
                this.wornRuns.startWornRuns(player);
            }, null);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    /**
     * Reconciles the always-on runs after a reload.
     *
     * <p>{@link dev.sypherxn.customenchantments.paper.api.CustomManager#load()} calls this
     * only after it republished the registry and every manager, so reconciliation can never
     * run against a half-rebuilt registry. Each run carries the settings snapshot it was
     * built with, so only the runs a reload actually replaced are retired; a run started
     * after the reload carries the current record and is left alone. Each player's work is
     * queued on that player's own scheduler, so it runs on the thread that owns those runs.</p>
     */
    public void reconcileAfterReload() {
        if (this.supportStopped) return;

        for (final Player player : Bukkit.getOnlinePlayers()) {
            try {
                player.getScheduler().run(this.plugin, task -> reconcileWornRuns(player), null);
            } catch (final IllegalPluginAccessException ignored) {
                // The player is already leaving or the scheduler is shutting down.
            }
        }
    }

    private void reconcileWornRuns(final Player player) {
        if (this.supportStopped || !player.isConnected()) return;

        final UUID id = player.getUniqueId();

        // A reload replaces the tuning every queued or cached defensive decision was made
        // with, so the per-player combat state is dropped with it. Debuffs already reset in
        // beginReload; a fresh proc after publication must not be cleared by this queued task.
        clearCombatState(id, false);

        // Retire only the runs whose settings snapshot is no longer the current record.
        this.feignDeath.reconcileRun(id);

        this.wornRuns.reconcileRuns(id);

        this.plagueBursts.reconcileRun(id);

        this.wornRuns.startWornRuns(player);
    }

    /**
     * Starts whatever always-on run the worn gear should have and is not already
     * running. Starting one first checks the worn piece.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWornDamage(final EntityDamageEvent event) {
        if (this.supportStopped || !(event.getEntity() instanceof Player wearer)) return;
        if (!Bukkit.isOwnedByCurrentRegion(wearer)) return;

        // Damage is only a recovery path (lifecycle callers start runs immediately), so it
        // is limited to one check per wearer per second; the first hit is always checked.
        if (this.registryUnpublished || !wearer.isValid()) return; // gate closed: keep the window for the real check

        this.wornRuns.recoverOnDamage(wearer);
    }

    /** Snapshot of an entity's Mining Fatigue amplifier and remaining duration in ticks. */
    public record CurseEffect(int amplifier, int durationTicks) { }

    /**
     * Runs Curse's shared-cooldown, stronger-effect no-op skip, chance roll and attacker-only
     * Mining Fatigue application. The wearer is only used for the per-wearer cooldown key.
     */
    public static <E> boolean tryCurseProc(final Player wearer, final LivingEntity attacker,
                                           final CurseSettings curse, final Integer curseLevel,
                                           final DebuffCooldown<E> cooldown, final E cooldownKey,
                                           final BooleanSupplier stale,
                                           final Function<LivingEntity, CurseEffect> preRollEffect,
                                           final BooleanSupplier roll,
                                           final BiConsumer<LivingEntity, Runnable> scheduleOnOwner,
                                           final Function<LivingEntity, CurseEffect> ownerEffect,
                                           final BiConsumer<LivingEntity, CurseEffect> applyEffect) {
        if (curseLevel == null || stale.getAsBoolean()) return false;

        final int curseTicks = curse.durationTicks(curseLevel);
        final int curseAmplifier = curse.amplifier(curseLevel);

        if (!cooldown.tryProc(wearer.getUniqueId(), cooldownKey, curse.debuffWindowTicks(),
                () -> !stale.getAsBoolean()
                        && !curseWouldBeKept(preRollEffect.apply(attacker), curseAmplifier, curseTicks)
                        && roll.getAsBoolean()
                        && !stale.getAsBoolean())) {
            return false;
        }

        scheduleOnOwner.accept(attacker, () -> {
            if (!attacker.isValid() || attacker.isDead()) return;

            final CurseEffect current = ownerEffect.apply(attacker);

            if (CurseSettings.shouldApply(current == null ? -1 : current.amplifier(),
                    current == null ? 0 : current.durationTicks(), curseAmplifier, curseTicks)) {
                applyEffect.accept(attacker, new CurseEffect(curseAmplifier, curseTicks));
            }
        });
        return true;
    }

    private static CurseEffect readMiningFatigue(final LivingEntity target) {
        final PotionEffect current = target.getPotionEffect(PotionEffectType.MINING_FATIGUE);

        return current == null ? null : new CurseEffect(current.getAmplifier(), current.getDuration());
    }

    /**
     * Whether the attacker already has a Mining Fatigue Curse would not improve. {@code null}
     * means either no current effect or an off-region attacker whose effect is checked on its
     * owning region when applied.
     */
    private static boolean curseWouldBeKept(final CurseEffect current, final int amplifier, final int ticks) {
        return current != null && !CurseSettings.shouldApply(current.amplifier(), current.durationTicks(),
                amplifier, ticks);
    }

    /**
     * Runs {@code action} on the entity's owning region thread, now when this is
     * that thread. The fallback uses the native scheduler because the public
     * scheduler refuses new work from a disabled plugin.
     */
    private static void runOnOwner(final Entity entity, final Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            action.run();

            return;
        }

        EntityUtils.scheduleTerminal(entity, scheduled -> action.run(), null);
    }

    /**
     * Smoke Bomb: on an accepted proc at low health, applies the enchant's Slowness II and
     * Blindness I to every living enemy inside a spherical radius around the wearer. All
     * target-state reads, exclusions and the effect itself run on the target's owning region:
     * Armor Stands, the wearer, allies/pets/AllyMob summons, dead/invalid entities, ignored
     * UUIDs, protected areas and targets outside the tuned radius are skipped.
     */
    private void applySmokeBomb(final Player wearer, final ArmorEnchantment armorEnchantment, final int level) {
        final double radius = TuningConfig.smokeBomb().radius();
        final double radiusSquared = radius * radius;
        final UUID wearerId = wearer.getUniqueId();
        final Location origin = wearer.getLocation().clone();
        final List<PotionEffect> applied = new ArrayList<>();

        for (final PotionEffects effect : armorEnchantment.getPotionEffects()) {
            applied.add(new PotionEffect(effect.potionEffect(), effect.duration(),
                    (armorEnchantment.isLevelAddedToAmplifier() ? level : 0) + effect.amplifier()));
        }

        for (final LivingEntity target : this.methods.getNearbyLivingEntities(radius, wearer)) {
            // Every read and mutation of the target happens on the region that owns it.
            runOnOwner(target, () -> {
                if (target instanceof ArmorStand) return;
                if (wearerId.equals(target.getUniqueId())) return;
                if (target.isDead() || !target.isValid()) return;
                if (!origin.getWorld().equals(target.getWorld())) return;
                if (target.getLocation().distanceSquared(origin) > radiusSquared) return;
                if (EventUtils.isIgnoredUUID(target.getUniqueId())) return;
                if (this.allyPolicy.isSupportAlly(wearer, target)) return;
                if (!this.support.isCombatEnabled(target.getLocation())) return;

                for (final PotionEffect effect : applied) target.addPotionEffect(effect);
            });
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Rocket Escape: boots. Hit at low health, off cooldown, launches the wearer straight up.
    // ---------------------------------------------------------------------------------------------

    /**
     * Cheap pre-check, before any use event: low enough health and the cooldown is over. The
     * cooldown is only claimed by {@link #launchRocketEscape}, once the proc was accepted.
     */
    private boolean rocketEscapeReady(final Player wearer, final int level) {
        return TuningConfig.rocketEscape().triggers(wearer.getHealth(), wearer.getMaxHealth())
                && TuningConfig.rocketEscape().ready(this.rocketCooldowns.get(wearer.getUniqueId()), System.nanoTime(), level);
    }

    private void launchRocketEscape(final Player wearer, final int level) {
        final RocketEscapeSettings settings = TuningConfig.rocketEscape();
        final UUID id = wearer.getUniqueId();
        final double power = settings.velocity(level);

        this.rocketCooldowns.put(id, System.nanoTime());
        this.supportRuns.startRocketEscapeHeal(wearer);

        // The hit's own knockback lands after this event, so the launch waits one tick to win.
        // Only the wearer is touched, on the wearer's own region; the attacker is never read.
        new FoliaScheduler(this.plugin, null, wearer) {
            @Override
            public void run() {
                if (!wearer.isValid() || wearer.isDead()) return;

                wearer.setVelocity(wearer.getVelocity().setY(power));
            }
        }.runDelayed(1);

        // The launch must not end in fall damage at the low health that triggered it. The
        // deadline expires on its own, so a quit mid-flight cannot leave immunity behind and
        // no delayed task can remove a newer launch's deadline.
        this.fallImmunityUntil.put(id, System.nanoTime() + settings.fallImmunityNanos());

        wearer.getWorld().spawnParticle(Particle.EXPLOSION, wearer.getLocation(), 1);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlagueTarget(final EntityTargetEvent event) {
        this.plagueBursts.onPlagueTarget(event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlagueDamage(final EntityDamageEvent event) {
        this.plagueBursts.onPlagueDamage(event, ArmorEnchantments::attacker);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlagueDeath(final EntityDeathEvent event) {
        this.plagueBursts.onPlagueDeath(event);
    }

    // ---------------------------------------------------------------------------------------------
    // Feign Death: hide the wearer, never heal or move them.
    // ---------------------------------------------------------------------------------------------

    /**
     * The trigger, called by {@link dev.sypherxn.customenchantments.paper.listeners.FeignDeathListener}
     * at HIGHEST and, for a hit that was not yet lethal, again at MONITOR.
     *
     * @return true only if the damage has not reached the threshold and the wearer is
     * eligible to roll later; a failed or vetoed roll is final for this hit
     */
    public boolean tryFeignDeath(final EntityDamageEvent event) {
        if (this.registryUnpublished || this.supportStopped || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return false;
        if (!(event.getEntity() instanceof Player wearer)) return false;
        if (!Bukkit.isOwnedByCurrentRegion(wearer) || wearer.isDead()) return false;

        // Same rule as the other single-proc armor enchants: the epoch is captured before the
        // eligibility work, because the use event can run a reload to completion.
        final long epoch = this.reloadEpoch.get();

        return this.feignDeath.tryFeignDeath(event, wearer, epoch);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFeignHit(final EntityDamageByEntityEvent event) {
        if (this.supportStopped) return;

        this.feignDeath.onFeignHit(event);
    }

    // ---------------------------------------------------------------------------------------------
    // Shared run cleanup.
    // ---------------------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRunDeath(final PlayerDeathEvent event) {
        final UUID id = event.getEntity().getUniqueId();

        // A death ends the fight: same state cleanup as a quit, a world change and a reload.
        clearCombatState(id);
        this.wornRuns.removeWade(event.getEntity());

        // Ends the three worn tickers immediately instead of leaving them registered until
        // their next pulse notices the dead wearer, plus the Plague burst and the Feign
        // vanish. Support runs are ended by onSupportDeath.
        stopRuns(id);
    }

    private void stopRuns(final UUID id) {
        this.wornRuns.stopRuns(id);

        this.plagueBursts.stopPlague(id, true);

        this.feignDeath.endRun(id);
    }
}
