package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.DestructionSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EnderShiftSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.ImplantsSettings;
import dev.sypherxn.customenchantments.paper.api.utils.PlagueCarrierSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;

import static dev.sypherxn.customenchantments.paper.enchantments.ArmorPieces.highest;

final class ArmorWornRuns {

    private static final long WORN_DAMAGE_CHECK_NANOS = 1_000_000_000L;

    private final Plugin plugin;
    private final ArmorPieces armorPieces;
    private final SupportUtils support;
    private final ArmorAllyPolicy allyPolicy;
    private final ArmorPlagueBursts plagueBursts;
    private final BooleanSupplier stopped;
    private final BooleanSupplier reloading;
    private final LongSupplier reloadEpoch;
    private final LongPredicate staleProc;
    private final BiConsumer<Entity, Runnable> runOnOwner;
    private final Consumer<Player> handBackWornHealthBoost;

    private final NamespacedKey wadeWaterKey = new NamespacedKey("customenchantments", "wade_water");
    private final NamespacedKey wadeLandKey = new NamespacedKey("customenchantments", "wade_land");
    private final ConcurrentHashMap<UUID, TickingRun> destructionRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, TickingRun> plagueTicking = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, TickingRun> implantsRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, TickingRun> enderShiftRuns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> wornDamageChecks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> plagueCooldowns = new ConcurrentHashMap<>();
    // Timestamped recovery latch; reconnecting must not clear it or the cooldown.
    private final ConcurrentHashMap<UUID, Long> plagueSpent = new ConcurrentHashMap<>();

    private static final class TickingRun {
        private Object settings;
        private volatile ScheduledTask task;
        private long age;
        private long lastRefresh = -1_000L;
        private int level;
        private Runnable finished = () -> {};

        // The first Implants restore is one full interval after putting on the helmet.
        private long lastFire;

        private boolean shifted;
        private boolean speedOwned;
        private boolean boostOwned;
        private boolean regenOwned;
        private int speedAmplifier;
        private int boostAmplifier;
        private int regenAmplifier;
        private int effectTicks;
    }

    ArmorWornRuns(final Plugin plugin, final ArmorPieces armorPieces, final SupportUtils support,
                  final ArmorAllyPolicy allyPolicy, final ArmorPlagueBursts plagueBursts,
                  final BooleanSupplier stopped, final BooleanSupplier reloading, final LongSupplier reloadEpoch,
                  final LongPredicate staleProc, final BiConsumer<Entity, Runnable> runOnOwner,
                  final Consumer<Player> handBackWornHealthBoost) {
        this.plugin = plugin;
        this.armorPieces = armorPieces;
        this.support = support;
        this.allyPolicy = allyPolicy;
        this.plagueBursts = plagueBursts;
        this.stopped = stopped;
        this.reloading = reloading;
        this.reloadEpoch = reloadEpoch;
        this.staleProc = staleProc;
        this.runOnOwner = runOnOwner;
        this.handBackWornHealthBoost = handBackWornHealthBoost;
    }

    void recoverOnDamage(final Player wearer) {
        // Called on the wearer's owner. Lifecycle starts bypass this throttle.
        final UUID id = wearer.getUniqueId();
        final long now = System.nanoTime();
        final Long last = this.wornDamageChecks.get(id);

        if (last != null && now - last < WORN_DAMAGE_CHECK_NANOS) return;

        this.wornDamageChecks.put(id, now);
        startWornRuns(wearer);
    }

    void startWornRuns(final Player player) {
        if (this.stopped.getAsBoolean() || this.reloading.getAsBoolean() || player.isDead() || !player.isValid()) return;

        final UUID id = player.getUniqueId();

        // Plain gear needs no parse; active runs are not restarted.
        if (!this.destructionRuns.containsKey(id) && ArmorPieces.hasEnchantData(player.getEquipment().getHelmet())) startDestruction(player);
        if (!this.plagueTicking.containsKey(id) && ArmorPieces.hasEnchantData(player.getEquipment().getLeggings())) startPlagueTicker(player);
        if (!this.implantsRuns.containsKey(id) && ArmorPieces.hasEnchantData(player.getEquipment().getHelmet())) startImplants(player);
        if (!this.enderShiftRuns.containsKey(id)
                && (ArmorPieces.hasEnchantData(player.getEquipment().getHelmet()) || ArmorPieces.hasEnchantData(player.getEquipment().getBoots()))) startEnderShift(player);

        updateWade(player);
    }

    private void updateWade(final Player player) {
        final ItemStack boots = player.getEquipment().getBoots();
        final int level = this.armorPieces.wornLevel(CEnchantments.WADE, boots);
        final var settings = TuningConfig.fork().wade();

        setWadeModifier(player, Attribute.WATER_MOVEMENT_EFFICIENCY, this.wadeWaterKey, settings.waterEfficiency(level));
        setWadeModifier(player, Attribute.MOVEMENT_EFFICIENCY, this.wadeLandKey, settings.landEfficiency(level));
    }

    private void setWadeModifier(final Player player, final Attribute attribute, final NamespacedKey key, final double amount) {
        final AttributeInstance instance = player.getAttribute(attribute);

        if (instance == null) return;

        final AttributeModifier current = instance.getModifier(key);

        if (amount <= 0.0) {
            if (current != null) instance.removeModifier(key);

            return;
        }

        if (current != null && current.getAmount() == amount
                && current.getOperation() == AttributeModifier.Operation.ADD_NUMBER) return;

        if (current != null) instance.removeModifier(key);

        instance.addTransientModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER));
    }

    /** Removes both Wade keys. The keys are exclusively plugin-owned. */
    void removeWade(final Player player) {
        final AttributeInstance water = player.getAttribute(Attribute.WATER_MOVEMENT_EFFICIENCY);
        final AttributeInstance land = player.getAttribute(Attribute.MOVEMENT_EFFICIENCY);

        if (water != null && water.getModifier(this.wadeWaterKey) != null) water.removeModifier(this.wadeWaterKey);
        if (land != null && land.getModifier(this.wadeLandKey) != null) land.removeModifier(this.wadeLandKey);
    }

    private void scheduleRun(final Player wearer, final UUID id, final ConcurrentHashMap<UUID, TickingRun> active,
                             final TickingRun run, final BooleanSupplier current, final LongConsumer pulse) {
        try {
            if (this.stopped.getAsBoolean() || active.get(id) != run) return;

            run.task = wearer.getScheduler().runAtFixedRate(this.plugin, task -> {
                if (this.stopped.getAsBoolean() || active.get(id) != run || !current.getAsBoolean()
                        || wearer.isDead() || !wearer.isValid()) {
                    finishRun(active, id, run);
                    return;
                }

                // Publication pauses living runs without advancing age.
                if (this.reloading.getAsBoolean()) return;

                pulse.accept(++run.age);
            }, () -> finishRun(active, id, run), 1L, 1L);
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
        } finally {
            if (this.stopped.getAsBoolean() || run.task == null) finishRun(active, id, run);
            if (active.get(id) != run && run.task != null) run.task.cancel();
        }
    }

    private void finishRun(final ConcurrentHashMap<UUID, TickingRun> active, final UUID id, final TickingRun run) {
        if (!active.remove(id, run)) return;

        if (run.task != null) run.task.cancel();

        run.finished.run();
    }

    void reconcileRuns(final UUID id) {
        final TickingRun destruction = this.destructionRuns.get(id);

        if (destruction != null && destruction.settings != TuningConfig.destruction()) finishRun(this.destructionRuns, id, destruction);

        final TickingRun plague = this.plagueTicking.get(id);

        if (plague != null && plague.settings != TuningConfig.plagueCarrier()) finishRun(this.plagueTicking, id, plague);

        final TickingRun implants = this.implantsRuns.get(id);

        if (implants != null && implants.settings != TuningConfig.implants()) finishRun(this.implantsRuns, id, implants);

        final TickingRun enderShift = this.enderShiftRuns.get(id);

        if (enderShift != null && enderShift.settings != TuningConfig.enderShift()) finishRun(this.enderShiftRuns, id, enderShift);
    }

    void stopRuns(final UUID id) {
        final TickingRun destruction = this.destructionRuns.get(id);

        if (destruction != null) finishRun(this.destructionRuns, id, destruction);

        final TickingRun plague = this.plagueTicking.get(id);

        if (plague != null) finishRun(this.plagueTicking, id, plague);

        final TickingRun implants = this.implantsRuns.get(id);

        if (implants != null) finishRun(this.implantsRuns, id, implants);

        final TickingRun enderShift = this.enderShiftRuns.get(id);

        if (enderShift != null) finishRun(this.enderShiftRuns, id, enderShift);
    }

    void stopAllRuns() {
        this.destructionRuns.forEach((id, run) -> finishRun(this.destructionRuns, id, run));
        this.plagueTicking.forEach((id, run) -> finishRun(this.plagueTicking, id, run));
        this.implantsRuns.forEach((id, run) -> finishRun(this.implantsRuns, id, run));
        this.enderShiftRuns.forEach((id, run) -> finishRun(this.enderShiftRuns, id, run));
    }

    void resetDamageCheck(final UUID id) {
        this.wornDamageChecks.remove(id);
    }

    void clearDamageChecks() {
        this.wornDamageChecks.clear();
    }

    void clearPlagueCooldowns() {
        this.plagueCooldowns.clear();
    }

    void clearPlagueSpent() {
        this.plagueSpent.clear();
    }

    private void startImplants(final Player wearer) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final long epoch = this.reloadEpoch.getAsLong();

        if (this.armorPieces.wornLevel(CEnchantments.IMPLANTS, wearer.getEquipment().getHelmet()) < 1) return;

        final ImplantsSettings settings = TuningConfig.implants();
        final TickingRun run = new TickingRun();

        run.settings = settings;

        if (this.implantsRuns.putIfAbsent(wearer.getUniqueId(), run) != null) return;

        if (this.staleProc.test(epoch)) {
            finishRun(this.implantsRuns, wearer.getUniqueId(), run);

            return;
        }

        scheduleRun(wearer, wearer.getUniqueId(), this.implantsRuns, run,
                () -> settings == TuningConfig.implants(), age -> tickImplants(wearer, settings, run));
    }

    private void tickImplants(final Player wearer, final ImplantsSettings settings, final TickingRun run) {
        if (run.age % ImplantsSettings.POLL_TICKS != 0) return;

        final ItemStack helmet = wearer.getEquipment().getHelmet();
        final int level = this.armorPieces.wornLevel(CEnchantments.IMPLANTS, helmet);

        if (level < 1) {
            finishRun(this.implantsRuns, wearer.getUniqueId(), run);

            return;
        }

        if (run.age - run.lastFire < settings.intervalTicks(level)) return;

        final double maxHealth = wearer.getMaxHealth();
        final double health = wearer.getHealth();
        final int food = wearer.getFoodLevel();

        // Nothing to restore: no proc, no use event, and the interval keeps running.
        if (!settings.needs(health, maxHealth, food)) return;

        final long epoch = this.reloadEpoch.getAsLong();

        if (highest(this.armorPieces.pieceLevels(wearer, CEnchantments.IMPLANTS, helmet)) < 1) return;

        if (this.staleProc.test(epoch)) return;

        run.lastFire = run.age;

        final double healed = settings.healed(health, maxHealth);

        if (healed != health) wearer.setHealth(health + BlightState.reduced(wearer, healed - health));

        final int fed = settings.fed(food);

        if (fed != food) wearer.setFoodLevel(fed);
    }

    private void startEnderShift(final Player wearer) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final long epoch = this.reloadEpoch.getAsLong();

        if (this.armorPieces.wornHighest(wearer, CEnchantments.ENDER_SHIFT, wearer.getEquipment().getHelmet(), wearer.getEquipment().getBoots()) < 1) return;

        final EnderShiftSettings settings = TuningConfig.enderShift();
        final TickingRun run = new TickingRun();

        run.settings = settings;
        run.finished = () -> endEnderShift(wearer, run);

        if (this.enderShiftRuns.putIfAbsent(wearer.getUniqueId(), run) != null) return;

        if (this.staleProc.test(epoch)) {
            finishRun(this.enderShiftRuns, wearer.getUniqueId(), run);

            return;
        }

        scheduleRun(wearer, wearer.getUniqueId(), this.enderShiftRuns, run,
                () -> settings == TuningConfig.enderShift(), age -> tickEnderShift(wearer, settings, run));
    }

    private void tickEnderShift(final Player wearer, final EnderShiftSettings settings, final TickingRun run) {
        if (run.age % EnderShiftSettings.REFRESH_TICKS != 0) return;

        final long epoch = this.reloadEpoch.getAsLong();
        final ItemStack helmet = wearer.getEquipment().getHelmet();
        final ItemStack boots = wearer.getEquipment().getBoots();
        final int level = this.armorPieces.wornHighest(wearer, CEnchantments.ENDER_SHIFT, helmet, boots);

        if (level < 1) {
            finishRun(this.enderShiftRuns, wearer.getUniqueId(), run);

            return;
        }

        if (!settings.nextActive(run.shifted, wearer.getHealth(), wearer.getMaxHealth())) {
            if (run.shifted) endEnderShift(wearer, run);

            return;
        }

        if (!run.shifted) {
            // Only activation fires the use event.
            if (highest(this.armorPieces.pieceLevels(wearer, CEnchantments.ENDER_SHIFT, helmet, boots)) < 1) return;
            if (this.staleProc.test(epoch)) return;

            run.shifted = true;
        }

        run.effectTicks = settings.effectTicks();

        run.speedOwned = shiftEffect(wearer, PotionEffectType.SPEED, settings.speedAmplifier(level), run.effectTicks,
                run.speedOwned, run.speedAmplifier);
        run.speedAmplifier = settings.speedAmplifier(level);
        run.boostOwned = shiftEffect(wearer, PotionEffectType.HEALTH_BOOST, settings.healthBoostAmplifier(), run.effectTicks,
                run.boostOwned, run.boostAmplifier);
        run.boostAmplifier = settings.healthBoostAmplifier();
        run.regenOwned = shiftEffect(wearer, PotionEffectType.REGENERATION, settings.regenerationAmplifier(level), run.effectTicks,
                run.regenOwned, run.regenAmplifier);
        run.regenAmplifier = settings.regenerationAmplifier(level);
    }

    /** Fills a gap or refreshes only the effect this run added and still owns. */
    private boolean shiftEffect(final Player wearer, final PotionEffectType type, final int amplifier, final int ticks,
                                final boolean owned, final int ownedAmplifier) {
        final PotionEffect present = wearer.getPotionEffect(type);

        if (present != null && !(owned && ownsEffect(present, ownedAmplifier, ticks))) return false;

        return wearer.addPotionEffect(new PotionEffect(type, ticks, amplifier, false, false, true));
    }

    private static boolean ownsEffect(final PotionEffect effect, final int amplifier, final int ticks) {
        return effect.getAmplifier() == amplifier && effect.getDuration() != -1 && effect.getDuration() <= ticks;
    }

    private void endEnderShift(final Player wearer, final TickingRun run) {
        final boolean speed = run.speedOwned;
        final boolean boost = run.boostOwned;
        final boolean regen = run.regenOwned;
        final int speedAmplifier = run.speedAmplifier;
        final int boostAmplifier = run.boostAmplifier;
        final int regenAmplifier = run.regenAmplifier;
        final int ticks = run.effectTicks;

        run.shifted = false;
        run.speedOwned = false;
        run.boostOwned = false;
        run.regenOwned = false;

        if (!speed && !boost && !regen) return;

        this.runOnOwner.accept(wearer, () -> {
            final PotionEffect currentSpeed = wearer.getPotionEffect(PotionEffectType.SPEED);

            if (speed && currentSpeed != null && ownsEffect(currentSpeed, speedAmplifier, ticks)) {
                wearer.removePotionEffect(PotionEffectType.SPEED);
            }

            final PotionEffect currentRegen = wearer.getPotionEffect(PotionEffectType.REGENERATION);

            if (regen && currentRegen != null && ownsEffect(currentRegen, regenAmplifier, ticks)) {
                wearer.removePotionEffect(PotionEffectType.REGENERATION);
            }

            final PotionEffect currentBoost = wearer.getPotionEffect(PotionEffectType.HEALTH_BOOST);

            if (boost && currentBoost != null && ownsEffect(currentBoost, boostAmplifier, ticks)) {
                wearer.removePotionEffect(PotionEffectType.HEALTH_BOOST);

                this.handBackWornHealthBoost.accept(wearer);
            }
        });
    }

    private void startDestruction(final Player wearer) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final long epoch = this.reloadEpoch.getAsLong();

        if (this.armorPieces.wornLevel(CEnchantments.DESTRUCTION, wearer.getEquipment().getHelmet()) < 1) return;

        final DestructionSettings settings = TuningConfig.destruction();
        final TickingRun run = new TickingRun();

        run.settings = settings;

        if (this.destructionRuns.putIfAbsent(wearer.getUniqueId(), run) != null) return;

        if (this.staleProc.test(epoch)) {
            finishRun(this.destructionRuns, wearer.getUniqueId(), run);

            return;
        }

        scheduleRun(wearer, wearer.getUniqueId(), this.destructionRuns, run,
                () -> settings == TuningConfig.destruction(), age -> tickDestruction(wearer, settings, run));
    }

    private void tickDestruction(final Player wearer, final DestructionSettings settings, final TickingRun run) {
        final long epoch = this.reloadEpoch.getAsLong();

        if (run.age % settings.cadenceTicks() != 0) return;

        final ItemStack helmet = wearer.getEquipment().getHelmet();

        if (this.armorPieces.wornLevel(CEnchantments.DESTRUCTION, helmet) < 1) {
            finishRun(this.destructionRuns, wearer.getUniqueId(), run);

            return;
        }

        final int level = highest(this.armorPieces.pieceLevels(wearer, CEnchantments.DESTRUCTION, helmet));

        if (level < 1) return;

        if (this.staleProc.test(epoch)) return;

        final LivingEntity target = pickDestructionTarget(wearer, settings);

        if (target == null) return;

        // A cancelled hit or one that lost no health/absorption must not slow its victim.
        final boolean landed = SyntheticHit.damage(wearer, target, settings.damageHp());

        if (landed && settings.applySlowness()) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, settings.slownessTicks(), settings.slownessAmplifier()));
        }
    }

    private LivingEntity pickDestructionTarget(final Player wearer, final DestructionSettings settings) {
        final Location center = wearer.getLocation();
        final UUID id = wearer.getUniqueId();
        final List<LivingEntity> targets = new ArrayList<>();

        for (final LivingEntity candidate : center.getWorld().getNearbyLivingEntities(center, settings.radiusBlocks())) {
            if (!Bukkit.isOwnedByCurrentRegion(candidate)) continue;
            if (!this.support.isCombatEnabled(candidate.getLocation())) continue;

            final boolean self = id.equals(candidate.getUniqueId());
            final boolean dead = candidate.isDead() || !candidate.isValid();
            final boolean ignored = EventUtils.isIgnoredUUID(candidate.getUniqueId());
            final boolean ally = !self && !dead && this.allyPolicy.isSupportAlly(wearer, candidate);
            final double distanceSquared = self ? -1.0 : candidate.getLocation().distanceSquared(center);

            if (!settings.mayHit(self, ally, dead, true, ignored, distanceSquared)) continue;

            targets.add(candidate);
        }

        if (targets.isEmpty()) return null;

        return targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
    }

    private void startPlagueTicker(final Player wearer) {
        if (this.stopped.getAsBoolean() || wearer.isDead() || !wearer.isValid()) return;

        final long epoch = this.reloadEpoch.getAsLong();

        if (this.armorPieces.wornLevel(CEnchantments.PLAGUE_CARRIER, wearer.getEquipment().getLeggings()) < 1) return;

        final PlagueCarrierSettings settings = TuningConfig.plagueCarrier();
        final TickingRun run = new TickingRun();

        run.settings = settings;

        if (this.plagueTicking.putIfAbsent(wearer.getUniqueId(), run) != null) return;

        if (this.staleProc.test(epoch)) {
            finishRun(this.plagueTicking, wearer.getUniqueId(), run);

            return;
        }

        scheduleRun(wearer, wearer.getUniqueId(), this.plagueTicking, run,
                () -> settings == TuningConfig.plagueCarrier(), age -> tickPlague(wearer, settings, run));
    }

    private void tickPlague(final Player wearer, final PlagueCarrierSettings settings, final TickingRun run) {
        final long epoch = this.reloadEpoch.getAsLong();

        final ItemStack leggings = wearer.getEquipment().getLeggings();

        // End immediately on payload removal; decode the level only on the refresh cadence.
        final boolean present = leggings != null && !leggings.isEmpty()
                && leggings.getPersistentDataContainer().has(DataKeys.enchantments.getNamespacedKey(), PersistentDataType.STRING);

        if (run.lastRefresh < 0 || run.age - run.lastRefresh >= PlagueCarrierSettings.REFRESH_TICKS) {
            run.lastRefresh = run.age;

            if (present) {
                run.level = this.armorPieces.wornLevel(CEnchantments.PLAGUE_CARRIER, leggings);
            } else {
                run.level = 0;
            }
        }

        if (!present || run.level < 1) {
            finishRun(this.plagueTicking, wearer.getUniqueId(), run);

            return;
        }

        final int level = run.level;

        final UUID id = wearer.getUniqueId();
        final double maxHealth = wearer.getMaxHealth();
        final double health = wearer.getHealth();

        final long now = System.nanoTime();
        final Long spentAt = this.plagueSpent.get(id);

        if (spentAt != null) {
            if (!settings.rearmed(health, maxHealth) && !PlagueCarrierSettings.expired(spentAt, now)) return;

            this.plagueSpent.remove(id, spentAt);
        }

        if (!settings.triggers(health, maxHealth)) return;
        if (!settings.ready(this.plagueCooldowns, id, now)) return;

        // An eligible trigger fires one cancellable use event, before spending.
        if (EnchantUtils.denied(wearer, CEnchantments.PLAGUE_CARRIER)) return;
        if (!EnchantUtils.normalEnchantEvent(CEnchantments.PLAGUE_CARRIER, wearer, leggings)) return;

        if (this.staleProc.test(epoch)) return;

        if (!settings.claim(this.plagueCooldowns, id, now)) return;

        this.plagueSpent.entrySet().removeIf(entry -> PlagueCarrierSettings.expired(entry.getValue(), now));
        this.plagueSpent.put(id, now);

        this.plagueBursts.firePlague(wearer, level, settings);
    }
}
