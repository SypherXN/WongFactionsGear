package dev.sypherxn.customenchantments.paper.enchantments;

import dev.durabilitymodifier.DurabilityModule;
import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.economy.Currency;
import dev.sypherxn.customenchantments.paper.api.economy.CurrencyAPI;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.Messages;
import dev.sypherxn.customenchantments.paper.api.events.RageBreakEvent;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.builders.ItemBuilder;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.BowUtils;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.DebuffCooldown;
import dev.sypherxn.customenchantments.paper.api.utils.DisintegrateSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DoubleStrikeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EnrageSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EntityUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.GreatswordSettings;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.IceAspectSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ShackleSupport;
import dev.sypherxn.customenchantments.paper.api.utils.SprintLock;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.api.utils.VampireSettings;
import dev.sypherxn.customenchantments.paper.api.utils.WeaponHit;
import dev.sypherxn.customenchantments.paper.controllers.BossBarController;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.listeners.BountyKillAuraRequests;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

public class SwordEnchantments implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final FusionPaper fusion = this.platform.getFusion();

    private final SupportUtils support = this.platform.getSupport();

    @NotNull
    private final Starter starter = this.plugin.getStarter();

    @NotNull
    private final CustomManager customManager = this.starter.getCustomManager();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    private final BowUtils bowUtils = this.starter.getBowUtils();

    @NotNull
    private final SprintLock sprintLock = this.starter.getSprintLock();

    @NotNull
    private final Methods methods = this.starter.getMethods();

    @NotNull
    private final BossBarController bossBarController = this.plugin.getBossBarController();

    // Double Strike: attacker -> millis of the last accepted proc.
    private final ConcurrentHashMap<UUID, Long> doubleStrikeCooldowns = new ConcurrentHashMap<>();

    // Ice Aspect: attacker -> millis of the last accepted proc.
    private final ConcurrentHashMap<UUID, Long> iceAspectCooldowns = new ConcurrentHashMap<>();
    private final DebuffCooldown<CEnchantments> debuffCooldown = new DebuffCooldown<>(() -> ArmorEnchantments.debuffEpoch(this.plugin));

    // Vampire: wielder -> the token of the heal still owed. One entry per wielder; the delayed task
    // removes its own token, and a death, quit or world change removes it to cancel the heal.
    private final ConcurrentHashMap<UUID, Object> vampirePending = new ConcurrentHashMap<>();

    // Double Strike: a proc waits for MONITOR, so a hit cancelled after HIGHEST never queues the second hit.
    private final Map<EntityDamageByEntityEvent, PendingStrike> pendingDoubleStrike = new ConcurrentHashMap<>();

    // True only around the scheduled Double Strike second hit's damage call, so that hit cannot queue another.
    private static final ThreadLocal<Boolean> DOUBLE_STRIKE_SECOND_HIT =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    // The record the cooldowns were claimed under; a reload publishes a new one.
    private volatile DoubleStrikeSettings doubleStrikeSettings;

    private volatile IceAspectSettings iceAspectSettings;

    // The accepted second-hit amount, in HP, resolved on the next tick at MONITOR.
    private record PendingStrike(UUID attackerId, double amount) {}

    // Lifesteal: an accepted proc waits for the explicit late MONITOR pass (registered in
    // CustomEnchantments after Feign Death and Undying) so it reads the hit's final health loss.
    private final Map<EntityDamageByEntityEvent, PendingLifesteal> pendingLifesteal = new ConcurrentHashMap<>();

    private record PendingLifesteal(Player attacker, int level) {}

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!Bukkit.isOwnedByCurrentRegion(event.getEntity()) || !Bukkit.isOwnedByCurrentRegion(event.getDamager())) return;
        if (EventUtils.isIgnoredUUID(event.getDamager().getUniqueId())) return;

        // Incoming damage can break Rage even without a resolvable outgoing weapon.
        if (this.customManager.isBreakRageOnDamageOn() && event.getEntity() instanceof Player player
                && !this.support.isFriendly(event.getDamager(), player)) {
            this.customManager.getCEPlayer(player).ifPresent(cePlayer -> {
                if (!cePlayer.hasRage()) return;

                RageBreakEvent rageBreakEvent = new RageBreakEvent(player, event.getDamager(), this.methods.getItemInHand(player));
                this.plugin.getServer().getPluginManager().callEvent(rageBreakEvent);

                if (!rageBreakEvent.isCancelled() && cePlayer.hasRage()) {
                    cePlayer.getRageTask().cancel();
                    cePlayer.setRageMultiplier(0.0);
                    cePlayer.setRageLevel(0);
                    cePlayer.setRage(false);

                    rageInformPlayer(player, Messages.RAGE_DAMAGED, 0f);
                }
            });
        }

        if (!(event.getEntity() instanceof LivingEntity en)) return;
        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null || hit.enchantments().isEmpty()) return;
        final Player damager = hit.attacker();
        if (damager.getUniqueId().equals(en.getUniqueId())) return;
        if (EventUtils.isIgnoredUUID(damager.getUniqueId()) || this.support.isFriendly(damager, en) || en.isDead()) return;

        // Shared damage modifiers apply, but Rage and sword bonuses do not.
        final double baseDamage = HitAccumulator.doubleStrikeBase(event);

        final ItemStack item = hit.weapon();
        final Map<CEnchantment, Integer> enchantments = hit.enchantments();

        if (en instanceof Player player && Bukkit.isOwnedByCurrentRegion(player)
                && EnchantUtils.isEventActive(CEnchantments.SKILLSWIPE, damager, item, enchantments)) {
            final var skillSwipe = TuningConfig.classic().skillSwipe();
            int amount = skillSwipe.baseXp() + skillSwipe.xpPerLevel() * enchantments.get(CEnchantments.SKILLSWIPE.getEnchantment());
            try {
                CurrencyAPI.transferExperiencePoints(player, damager, amount);
            } catch (RuntimeException failure) {
                this.plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "Skill Swipe XP transfer failed from " + player.getUniqueId() + " to " + damager.getUniqueId(), failure);
            }
        }

        if (damager.getHealth() > 0 && EnchantUtils.isEventActive(CEnchantments.LIFESTEAL, damager, item, enchantments)) {
            // The proc is accepted here, but the heal waits for MONITOR: it is a share of the health
            // the landed hit actually removed, which is unknown until every defense has run.
            this.pendingLifesteal.put(event, new PendingLifesteal(damager,
                    enchantments.get(CEnchantments.LIFESTEAL.getEnchantment())));
        }

        if (EnchantUtils.isEventActive(CEnchantments.NUTRITION, damager, item, enchantments)) {
            final var nutrition = TuningConfig.classic().nutrition();
            final float next = damager.getSaturation() + (nutrition.saturationPerLevel() * enchantments.get(CEnchantments.NUTRITION.getEnchantment()));
            damager.setSaturation(Math.min(nutrition.maxSaturation(), next));
        }

        // Vampire: a proc schedules one capped heal a few seconds after the strike. While a heal is
        // already pending the roll is skipped, so extra strikes neither proc nor fire the use event.
        final int vampireLevel = levelOf(enchantments, CEnchantments.VAMPIRE);

        if (vampireLevel > 0 && damager.getHealth() > 0 && !this.vampirePending.containsKey(damager.getUniqueId())
                && EnchantUtils.isEventActive(CEnchantments.VAMPIRE, damager, item, enchantments)) {
            scheduleVampireHeal(damager, vampireLevel);
        }

        if (EnchantUtils.isEventActive(CEnchantments.BLIND, damager, item, enchantments)) {
            final var settings = TuningConfig.fork().blind();
            en.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, settings.durationTicks(),
                    settings.amplifierAt(enchantments.get(CEnchantments.BLIND.getEnchantment()))));
        }

        if (EnchantUtils.isEventActive(CEnchantments.FASTTURN, damager, item, enchantments)) {
            HitAccumulator.multiply(event, 1.0 + 1.0 / TuningConfig.fork().fastTurnBonusDivisor());
        }

        if (EnchantUtils.isEventActive(CEnchantments.FEATHERWEIGHT, damager, item, enchantments)) {
            final var settings = TuningConfig.fork().featherweight();
            damager.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, settings.durationTicks(),
                    settings.amplifierAt(enchantments.get(CEnchantments.FEATHERWEIGHT.getEnchantment()))));
        }

        if (EnchantUtils.isEventActive(CEnchantments.OBLITERATE, damager, item, enchantments)
                && !ShackleSupport.suppressesKnockback(en, damager, item, enchantments)) {
            // A hand-set velocity never fires EntityKnockbackByEntityEvent, so Shackle's
            // rule is asked here directly instead of relying on that event.
            final var obliterate = TuningConfig.classic().obliterate();
            event.getEntity().setVelocity(damager.getLocation().getDirection().multiply(obliterate.horizontalStrength()).setY(obliterate.verticalStrength()));
        }

        final int shortDebuffTicks = 3 * 20;
        final BooleanSupplier debuffTargetReady = () -> !event.isCancelled() && Bukkit.isOwnedByCurrentRegion(damager)
                && Bukkit.isOwnedByCurrentRegion(en) && en.isValid() && !en.isDead() && !EventUtils.isIgnoredUUID(en.getUniqueId());
        final var paralyze = TuningConfig.fork().paralyze();
        // Paralyze keeps the 3s reservation window for its 6s cooldown; only the potion duration is configurable.
        if (isDebuffActive(CEnchantments.PARALYZE, damager, item, enchantments, shortDebuffTicks, debuffTargetReady)) {

            for (LivingEntity entity : this.methods.getNearbyLivingEntities(paralyze.radius(), damager)) {
                EntityDamageEvent damageByEntityEvent = new EntityDamageEvent(entity, EntityDamageEvent.DamageCause.MAGIC, DamageSource.builder(DamageType.INDIRECT_MAGIC).withDirectEntity(damager).build(), paralyze.damageHp());
                this.methods.entityEvent(damager, entity, damageByEntityEvent);
            }

            en.getWorld().strikeLightningEffect(en.getLocation());
            en.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, paralyze.durationTicks(), paralyze.amplifier()));
        }

        final int iceAspectLevel = levelOf(enchantments, CEnchantments.ICE_ASPECT);
        if (iceAspectLevel > 0) {
            final IceAspectSettings iceAspect = TuningConfig.iceAspect();

            if (iceAspect != this.iceAspectSettings) {
                this.iceAspectSettings = iceAspect;
                this.iceAspectCooldowns.clear();
            }

            final UUID attackerId = damager.getUniqueId();
            final long now = System.nanoTime() / 1_000_000L;

            if (!iceAspect.onCooldown(this.iceAspectCooldowns, attackerId, now)
                    && EnchantUtils.isEventActive(CEnchantments.ICE_ASPECT, damager, item, enchantments)
                    && iceAspect.claim(this.iceAspectCooldowns, attackerId, now)) {
                en.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, iceAspect.durationTicks(), iceAspectLevel));
            }
        }

        // Trap keeps the 3s window only for its 6s cooldown; its player lock is 1-2s and never Slowness.
        if (en instanceof Player trapVictim
                && isDebuffActive(CEnchantments.TRAP, damager, item, enchantments, shortDebuffTicks, debuffTargetReady)) {
            final int trapTicks = TuningConfig.fork().trap().durationTicks(levelOf(enchantments, CEnchantments.TRAP));

            trapVictim.setSprinting(false);
            this.sprintLock.lockUntil(trapVictim.getUniqueId(), System.nanoTime() / 1_000_000L + trapTicks * 50L);
        }

        if (EnchantUtils.isEventActive(CEnchantments.POISON, damager, item, enchantments)) {
            final var settings = TuningConfig.fork().poison();
            en.addPotionEffect(new PotionEffect(PotionEffectType.POISON, settings.durationTicks(),
                    settings.amplifierAt(enchantments.get(CEnchantments.POISON.getEnchantment()))));
        }

        if (EnchantUtils.isEventActive(CEnchantments.BLIGHT, damager, item, enchantments)) {
            BlightState.apply(en, enchantments.get(CEnchantments.BLIGHT.getEnchantment()));
        }

        if (EnchantUtils.isEventActive(CEnchantments.FAMISHED, damager, item, enchantments)) {
            final var settings = TuningConfig.fork().famished();
            en.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, settings.durationTicks(), settings.amplifier()));
        }

        // Insomnia accepts direct swings and projectiles, but not sweep damage.
        final var insomnia = TuningConfig.classic().insomnia();
        if (isEligibleInsomniaTarget(en instanceof Player, en.equals(damager), event.getCause())
                && HitAccumulator.finalDamage(event) > 0.0
                && isDebuffActive(CEnchantments.INSOMNIA, damager, item, enchantments, insomnia.durationTicks(), debuffTargetReady)) {
            en.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, insomnia.durationTicks(), insomnia.slownessAmplifier()));
            en.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, insomnia.durationTicks(), insomnia.miningFatigueAmplifier()));
            en.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, insomnia.durationTicks(), insomnia.nauseaAmplifier()));
        }

        applyDuelEnchants(event, damager, en, item, enchantments, baseDamage);
    }

    private boolean isDebuffActive(final CEnchantments enchant, final Player attacker, final ItemStack item,
                                   final Map<CEnchantment, Integer> enchantments, final int effectTicks,
                                   final BooleanSupplier targetReady) {
        return enchantments.containsKey(enchant.getEnchantment()) && targetReady.getAsBoolean()
                && this.debuffCooldown.tryProc(attacker.getUniqueId(), enchant, effectTicks,
                        () -> EnchantUtils.isEventActive(enchant, attacker, item, enchantments) && targetReady.getAsBoolean());
    }

    /** True for another player hit by anything except sweep damage (direct swings and projectiles pass). */
    public static boolean isEligibleInsomniaTarget(final boolean playerVictim, final boolean selfHit,
                                                   final EntityDamageEvent.DamageCause cause) {
        return playerVictim && !selfHit && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
    }

    /** Insomnia debuff length: three seconds, the same as Ice Aspect and Paralyze. */
    public static final int INSOMNIA_TICKS = 3 * 20;

    /** Slowness II and Mining Fatigue II; Nausea is level I. */
    public static final int INSOMNIA_AMPLIFIER = 1;

    private static int levelOf(final Map<CEnchantment, Integer> enchantments, final CEnchantments enchant) {
        final CEnchantment key = enchant.getEnchantment();

        return key == null ? 0 : enchantments.getOrDefault(key, 0);
    }

    /**
     * Assassin, Enrage, Greatsword, Thundering Blow and Double Strike on a weapon
     * hit. Runs after the shared damage layer (registered before this
     * listener at HIGHEST), so the multipliers compose with Armored/Tank and
     * Deathbringer instead of replacing them. Assassin, Enrage and Greatsword are
     * always-on and multiply with each other, and Thundering Blow (chance-based)
     * adds its flat HP after the multipliers so it is never scaled. Every accepted
     * bonus draws on the one cumulative CE bonus budget
     * ({@link HitAccumulator#addBonus}), so no combination of lanes can
     * exceed the configured cap; Assassin's beyond-range penalty lowers the hit and
     * never draws on that budget. Double Strike (chance-based) queues a separate
     * second hit for half of the pre-Rage and pre-sword-bonus damage once the hit
     * has landed (see {@link #onDoubleStrikeResolved}). The caller established that
     * this region owns the attacker.
     */
    private void applyDuelEnchants(
            final EntityDamageByEntityEvent event,
            final Player damager,
            final LivingEntity victim,
            final ItemStack item,
            final Map<CEnchantment, Integer> enchantments,
            final double baseDamage
    ) {
        final int assassinLevel = levelOf(enchantments, CEnchantments.ASSASSIN);
        final int enrageLevel = levelOf(enchantments, CEnchantments.ENRAGE);
        final int thunderingLevel = levelOf(enchantments, CEnchantments.THUNDERING_BLOW);
        final int doubleStrikeLevel = levelOf(enchantments, CEnchantments.DOUBLE_STRIKE);
        final int greatswordLevel = levelOf(enchantments, CEnchantments.GREATSWORD);
        final int executeLevel = levelOf(enchantments, CEnchantments.EXECUTE);

        if (assassinLevel < 1 && enrageLevel < 1 && thunderingLevel < 1 && doubleStrikeLevel < 1 && greatswordLevel < 1
                && executeLevel < 1) return;

        double multiplier = 1.0;

        if (assassinLevel > 0 && damager.getWorld().equals(victim.getWorld())) {
            final double distance = damager.getLocation().distance(victim.getLocation());

            if (EnchantUtils.isEventActive(CEnchantments.ASSASSIN, damager, item, enchantments)) {
                multiplier = DamageModifiers.multiply(multiplier, TuningConfig.assassin().multiplier(assassinLevel, distance));
            }
        }

        if (enrageLevel > 0) {
            final AttributeInstance maxHealth = damager.getAttribute(Attribute.MAX_HEALTH);
            final EnrageSettings enrage = TuningConfig.enrage();

            // Current and max health only (absorption is ignored). A full-health wielder gains
            // nothing, so skip the use event for that hit.
            final double enrageMultiplier = maxHealth == null ? 1.0 : enrage.multiplier(enrageLevel, damager.getHealth(), maxHealth.getValue());

            if (enrageMultiplier > 1.0 && EnchantUtils.isEventActive(CEnchantments.ENRAGE, damager, item, enchantments)) {
                multiplier = DamageModifiers.multiply(multiplier, enrageMultiplier);
            }
        }

        if (greatswordLevel > 0) {
            final EntityEquipment equipment = victim.getEquipment();
            final String held = equipment == null ? "" : equipment.getItemInMainHand().getType().name();

            if (GreatswordSettings.holdsBow(held)
                    && EnchantUtils.isEventActive(CEnchantments.GREATSWORD, damager, item, enchantments)) {
                multiplier = DamageModifiers.multiply(multiplier, TuningConfig.greatsword().multiplier(greatswordLevel, true));
            }
        }

        if (multiplier > 1.0) {
            // One cumulative cap for every lane: only what is left of the budget is accepted here.
            final double current = HitAccumulator.current(event);
            HitAccumulator.addBonus(event, current * multiplier - current);
        } else if (multiplier < 1.0) {
            // Assassin's beyond-range penalty lowers the hit. A penalty is not a bonus,
            // so it is applied directly and never draws on the shared bonus budget.
            HitAccumulator.multiply(event, multiplier);
        }

        if (executeLevel > 0) {
            final AttributeInstance victimMax = victim.getAttribute(Attribute.MAX_HEALTH);
            final double fraction = victimMax == null ? 0.0
                    : TuningConfig.execute().bonusFraction(executeLevel, victim.getHealth(), victimMax.getValue());

            // Only a low target gains anything, so a healthy one skips the use event entirely. The
            // bonus rides the shared outgoing budget and is a share of the hit so far, flat HP excluded.
            if (fraction > 0.0 && EnchantUtils.isEventActive(CEnchantments.EXECUTE, damager, item, enchantments)) {
                HitAccumulator.addBonus(event, HitAccumulator.current(event) * fraction);
            }
        }

        if (thunderingLevel > 0 && EnchantUtils.isEventActive(CEnchantments.THUNDERING_BLOW, damager, item, enchantments)) {
            // Visual only: strikeLightningEffect sets no fire, damages nobody and the effect entity is short-lived.
            victim.getWorld().strikeLightningEffect(victim.getLocation());

            HitAccumulator.addBonus(event, TuningConfig.thunderingBlow().bonusHp(thunderingLevel));
        }

        if (doubleStrikeLevel > 0 && !DOUBLE_STRIKE_SECOND_HIT.get()) {
            final DoubleStrikeSettings doubleStrike = TuningConfig.doubleStrike();

            // A reload publishes a new settings record; cooldowns claimed under the old
            // one are dropped with it.
            if (doubleStrike != this.doubleStrikeSettings) {
                this.doubleStrikeSettings = doubleStrike;
                this.doubleStrikeCooldowns.clear();
            }

            final UUID attackerId = damager.getUniqueId();
            final long now = System.nanoTime() / 1_000_000L;

            // Defer the second hit and its cooldown claim until the hit survives to MONITOR.
            if (!doubleStrike.onCooldown(this.doubleStrikeCooldowns, attackerId, now)
                    && baseDamage > 0.0
                    && EnchantUtils.isEventActive(CEnchantments.DOUBLE_STRIKE, damager, item, enchantments)) {
                this.pendingDoubleStrike.put(event, new PendingStrike(attackerId, baseDamage));
            }
        }
    }

    /**
     * Lifesteal's heal: a share of the health the landed hit actually removed (after armor,
     * protection and absorption, and never more than the victim had left). Registered explicitly
     * at MONITOR after Feign Death and Undying, including cancelled hits, so a pending proc is
     * always consumed and a cancelled hit or one that removed no health heals nothing. The heal
     * passes through Blight and Cauterize via {@link BlightState#reduced}.
     */
    public void onLifestealResolved(final EntityDamageByEntityEvent event) {
        final PendingLifesteal pending = this.pendingLifesteal.remove(event);
        if (pending == null || event.isCancelled() || SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        final double finalDamage = event.getFinalDamage();
        if (!(finalDamage > 0.0)) return;

        final Player attacker = pending.attacker();
        if (!Bukkit.isOwnedByCurrentRegion(attacker) || !Bukkit.isOwnedByCurrentRegion(victim)) return;
        if (!attacker.isOnline() || attacker.isDead()) return;

        final var maxHealth = attacker.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth == null) {
            this.fusion.log(Level.WARNING, "Player %s did not have the MAX_HEALTH attribute when using %s enchantment!", attacker.getName(), "Lifesteal");
            return;
        }

        final double health = attacker.getHealth();
        // At MONITOR the victim's health is not yet reduced, so a lethal hit counts only what was left.
        final double healthDamage = Math.min(finalDamage, victim.getHealth());
        final double healed = TuningConfig.lifesteal().healedHealth(pending.level(), health, maxHealth.getValue(), healthDamage);
        if (healed > health) attacker.setHealth(Math.min(maxHealth.getValue(), health + BlightState.reduced(attacker, healed - health)));
    }

    /**
     * Double Strike's second hit, once the outer hit has really landed. A hit
     * another plugin cancelled, or one that did no damage, queues nothing and spends
     * no cooldown. The entry is removed unconditionally so a pass that finds nothing
     * to do cannot leave it behind.
     *
     * <p>The landed hit claims the attacker's cooldown and schedules the second hit
     * for the next tick on the victim's entity scheduler. It is a real separate
     * damage call for half the captured pre-Rage and pre-sword-bonus damage, so the
     * full pipeline runs again: on-hit enchants can proc and armor, protection and
     * defensive effects apply again. Calling it inside this event is unsafe because
     * the victim's hurt window is about to claim the outer hit, so the next-tick
     * task clears that window first. The second hit skips Double Strike itself (even
     * at a 0s cooldown) via a scoped thread-local flag.</p>
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDoubleStrikeResolved(EntityDamageByEntityEvent event) {
        final PendingStrike strike = this.pendingDoubleStrike.remove(event);

        if (strike == null || event.isCancelled() || !(event.getFinalDamage() > 0.0)) return;

        final DoubleStrikeSettings doubleStrike = TuningConfig.doubleStrike();
        final long now = System.nanoTime() / 1_000_000L;
        if (!doubleStrike.claim(this.doubleStrikeCooldowns, strike.attackerId(), now)) return;

        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        final UUID attackerId = strike.attackerId();
        final double amount = strike.amount() * doubleStrike.secondHitFraction();

        try {
            victim.getScheduler().runDelayed(this.plugin, scheduled -> {
                final Player attacker = Bukkit.getPlayer(attackerId);
                if (attacker == null || !attacker.isOnline()) return;
                if (!Bukkit.isOwnedByCurrentRegion(victim) || !Bukkit.isOwnedByCurrentRegion(attacker)) return;
                if (!victim.isValid() || victim.isDead() || !attacker.isValid() || attacker.isDead()) return;
                if (this.support.isFriendly(attacker, victim)) return;

                victim.setNoDamageTicks(0);
                DOUBLE_STRIKE_SECOND_HIT.set(Boolean.TRUE);

                try {
                    victim.damage(amount, attacker);
                } finally {
                    DOUBLE_STRIKE_SECOND_HIT.remove();
                }
            }, null, 1L);
        } catch (final IllegalPluginAccessException exception) {
            if (this.plugin.isEnabled()) throw exception;
        }
    }

    /**
     * Disintegrate: on a proc, applies a timed DurabilityModifier vulnerability
     * debuff to the player victim, scaling their armor durability multiplier and
     * raising positive max-loss-per-hit caps for the configured duration.
     * Runs at MONITOR so the tier is based on the pre-armor damage of a hit that
     * really landed. Folia: only entities this region owns are read or written.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDisintegrate(EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        if (!(event.getEntity() instanceof Player victim)) return;
        final WeaponHit hit = WeaponHit.fromDamage(event, this.enchantmentBookSettings, this.bowUtils);
        if (hit == null) return;
        final CEnchantment disintegrate = CEnchantments.DISINTEGRATE.getEnchantment();
        final Map<CEnchantment, Integer> enchantments = hit.enchantments();
        if (disintegrate == null || !enchantments.containsKey(disintegrate)) return;
        final Player damager = hit.attacker();
        if (EventUtils.isIgnoredUUID(damager.getUniqueId()) || EventUtils.isIgnoredUUID(event.getDamager().getUniqueId())) return;
        if (damager.getUniqueId().equals(victim.getUniqueId())) return;
        final double finalDamage = event.getFinalDamage();
        if (!(finalDamage > 0.0) || !Double.isFinite(finalDamage)) return;
        if (victim.isDead()) return;
        if (this.support.isFriendly(damager, victim)) return;

        final ItemStack item = hit.weapon();
        if (!EnchantUtils.isEventActive(CEnchantments.DISINTEGRATE, damager, item, enchantments)) return;

        final DisintegrateSettings ds = TuningConfig.disintegrate();
        final int tier = ds.points(event.getDamage());
        final DurabilityModule durability = this.plugin.getDurabilityModule();

        if (tier > 0 && durability != null) {
            durability.applyVulnerability(victim.getUniqueId(), ds.multiplierFactor(tier), tier, ds.durationMillis());
        }
    }

    /**
     * Vampire: heals the wielder once, {@code delay} after the strike that proved it, by the
     * level's amount capped at max health. The heal runs on the wielder's own scheduler. A
     * death, quit or world change drops the pending entry, so the late task finds nothing to do.
     */
    private void scheduleVampireHeal(final Player wielder, final int level) {
        final UUID id = wielder.getUniqueId();
        final VampireSettings vampire = TuningConfig.vampire();
        final double heal = vampire.heal(level);
        final Object token = new Object();

        if (this.vampirePending.putIfAbsent(id, token) != null) return;

        try {
            final var task = wielder.getScheduler().runDelayed(this.plugin, scheduled -> {
                // Only the token this strike claimed may heal; a cleared entry means it was cancelled.
                if (!this.vampirePending.remove(id, token)) return;
                if (!wielder.isValid() || wielder.isDead()) return;

                final AttributeInstance maxHealth = wielder.getAttribute(Attribute.MAX_HEALTH);

                if (maxHealth == null) {
                    this.fusion.log(Level.WARNING, "Player %s did not have the MAX_HEALTH attribute when using %s enchantment!", wielder.getName(), "Vampire");

                    return;
                }

                wielder.setHealth(VampireSettings.healed(wielder.getHealth(), maxHealth.getValue(),
                        BlightState.reduced(wielder, heal)));
            }, () -> this.vampirePending.remove(id, token), vampire.delayTicks());

            if (task == null) this.vampirePending.remove(id, token);
        } catch (final IllegalPluginAccessException exception) {
            this.vampirePending.remove(id, token);

            if (this.plugin.isEnabled()) throw exception;
        }
    }

    /**
     * Blight: every heal that arrives as a health event (regeneration, golden apples,
     * potions) is scaled while the victim's window is open. The plugin's own setHealth
     * heals call {@link BlightState#reduced} directly.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRegainHealth(EntityRegainHealthEvent event) {
        if (SyntheticHit.isBleedTick() || !(event.getEntity() instanceof LivingEntity entity)) return;

        event.setAmount(BlightState.reduced(entity, event.getAmount()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.doubleStrikeCooldowns.remove(event.getPlayer().getUniqueId());
        this.iceAspectCooldowns.remove(event.getPlayer().getUniqueId());
        this.debuffCooldown.clear(event.getPlayer().getUniqueId());
        this.vampirePending.remove(event.getPlayer().getUniqueId());
        BlightState.clear(event.getPlayer().getUniqueId());
    }

    /** A respawn or a world change starts a fresh cooldown window. */
    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        this.doubleStrikeCooldowns.remove(event.getPlayer().getUniqueId());
        this.iceAspectCooldowns.remove(event.getPlayer().getUniqueId());
        this.debuffCooldown.clear(event.getPlayer().getUniqueId());
        this.vampirePending.remove(event.getPlayer().getUniqueId());
        BlightState.clear(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        // A respawn starts a fresh Double Strike window (a reload drops it too).
        this.doubleStrikeCooldowns.remove(event.getEntity().getUniqueId());
        this.iceAspectCooldowns.remove(event.getEntity().getUniqueId());
        this.debuffCooldown.clear(event.getEntity().getUniqueId());

        // A heal Vampire still owes a wielder who died is cancelled.
        this.vampirePending.remove(event.getEntity().getUniqueId());
        BlightState.clear(event.getEntity().getUniqueId());

        Player player = event.getEntity();

        // Revenge belongs to the surviving ally now, so it must run even when nothing earned
        // the kill credit (void, /kill, a mob).
        revengeOnAllyDeath(player);

        if (event.getEntity().getKiller() == null) return;

        Player damager = event.getEntity().getKiller();
        ItemStack item = this.methods.getItemInHand(damager);
        Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

        if (EnchantUtils.isEventActive(CEnchantments.HEADLESS, damager, item, enchantments)) {
            ItemStack head = new ItemBuilder().setMaterial("PLAYER_HEAD").setPlayerName(player.getName()).build();
            event.getDrops().add(head);
        }
    }

    /**
     * Revenge: when the dead player was the holder's ally, the holder gets the effects. The
     * old code gave them to the dead player's nearby allies instead of the sword's owner, and
     * the friendly check was called with the arguments reversed, so the directional providers
     * (Lands, GriefPrevention) never matched.
     *
     * <p>Only UUIDs are collected while the death event is on the dead player's region; the
     * holder's hand, faction state and effects are read and applied on the holder's own
     * region. A holder is visited once per death, and an offline holder is skipped.</p>
     */
    private void revengeOnAllyDeath(final Player dead) {
        final int radius = TuningConfig.fork().revengeRadius();

        if (radius <= 0) return;

        final List<UUID> nearby = new ArrayList<>();
        final UUID deadId = dead.getUniqueId();

        for (final Entity entity : dead.getNearbyEntities(radius, radius, radius)) {
            final Player target = EntityUtils.otherPlayer(entity, deadId);
            if (target != null) nearby.add(target.getUniqueId());
        }

        for (final UUID id : nearby) {
            final Player holder = Bukkit.getPlayer(id);

            if (holder == null) continue;

            runOnOwner(holder, () -> {
                if (!holder.isOnline() || holder.isDead() || !holder.isValid()) return;
                if (!dead.getWorld().equals(holder.getWorld())) return;

                // The dead player has to be the holder's ally, not the other way round.
                if (!this.support.isFriendly(holder, dead)) return;

                final ItemStack item = this.methods.getItemInHand(holder);

                if (item == null || item.isEmpty()) return;

                final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

                if (!enchantments.containsKey(CEnchantments.REVENGE.getEnchantment())) return;
                if (!EnchantUtils.isEventActive(CEnchantments.REVENGE, holder, item, enchantments)) return;

                final var revenge = TuningConfig.fork().revenge();
                holder.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, revenge.speed().durationTicks(), revenge.speed().amplifier()));
                holder.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, revenge.regeneration().durationTicks(), revenge.regeneration().amplifier()));
                holder.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, revenge.haste().durationTicks(), revenge.haste().amplifier()));
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        BlightState.clear(event.getEntity().getUniqueId());

        if (event.getEntity().getKiller() != null) {
            Player damager = event.getEntity().getKiller();
            ItemStack item = this.methods.getItemInHand(damager);
            Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getEnchantments(item);

            if (EnchantUtils.isEventActive(CEnchantments.INQUISITIVE, damager, item, enchantments)) {
                final var inquisitive = TuningConfig.classic().inquisitive();
                event.setDroppedExp(event.getDroppedExp() * (inquisitive.baseMultiplier() + inquisitive.multiplierPerLevel() * enchantments.get(CEnchantments.INQUISITIVE.getEnchantment())));
            }

            // Bounty pays for mob kills only; a player kill never pays.
            if (!(event.getEntity() instanceof Player)) {
                final int extras = !event.isAsynchronous() && Bukkit.isOwnedByCurrentRegion(event.getEntity())
                        && Bukkit.isOwnedByCurrentRegion(damager)
                        ? BountyKillAuraRequests.consumeExtras(damager.getUniqueId(), event.getEntity().getUniqueId(), event.getDamageSource())
                        : 0;
                if (enchantments.containsKey(CEnchantments.BOUNTY.getEnchantment())) {
                    BountyKillAuraRequests.roll(extras, () -> EnchantUtils.isEventActive(CEnchantments.BOUNTY, damager, item, enchantments), () -> {
                        final var bounty = TuningConfig.fork().bounty();
                        final int spread = Math.max(0, bounty.maxPayout() - bounty.minPayout());
                        final int payout = bounty.minPayout() + ThreadLocalRandom.current().nextInt(spread + 1);

                        if (payout > 0) this.starter.getCurrencyAPI().tryGiveCurrency(damager, Currency.VAULT, payout);
                    });
                }
            }

            Material headMat = EntityUtils.getHeadMaterial(event.getEntity());
            if (headMat != null && !EventUtils.containsDrop(event, headMat)) {
                double multiplier = this.customManager.getDecapitationHeadMap().getOrDefault(headMat, 0.0);
                if (multiplier != 0.0 && EnchantUtils.isEventActive(CEnchantments.HEADLESS, damager, item, enchantments, multiplier)) {
                    final ItemBuilder headBuilder = new ItemBuilder().setMaterial(headMat);

                    // Player heads need a profile, or the drop renders as an ownerless head.
                    if (event.getEntity() instanceof Player killed) headBuilder.setPlayerName(killed.getName());

                    event.getDrops().add(headBuilder.build());
                }
			}

            // The entity that is killed is a player.
            if (event.getEntity() instanceof Player && EnchantUtils.isEventActive(CEnchantments.CHARGE, damager, item, enchantments)) {
                final var charge = TuningConfig.fork().charge();
                int radius = TuningConfig.fork().chargeBaseRadius() + charge.radiusPerLevel() * enchantments.get(CEnchantments.CHARGE.getEnchantment());
                final PotionEffect speed = new PotionEffect(PotionEffectType.SPEED, charge.speed().durationTicks(), charge.speed().amplifier());

                runOnOwner(damager, () -> damager.addPotionEffect(speed));

                // The killer is always the source of the friendly check. The old call passed
                // the neighbour first, which made directional providers (Lands and
                // GriefPrevention trust) answer for the wrong player and never match.
                final UUID damagerId = damager.getUniqueId();
                for (final Entity entity : damager.getNearbyEntities(radius, radius, radius)) {
                    final Player ally = EntityUtils.otherPlayer(entity, damagerId);
                    if (ally == null || !this.support.isFriendly(damager, ally)) continue;

                    runOnOwner(ally, () -> ally.addPotionEffect(speed));
                }
            }
        }
    }

    private void rageInformPlayer(Player player, Messages message, Map<String, String> placeholders, float progress) {
        if (message.getMessageNoPrefix().isBlank()) return;

        if (this.customManager.useRageBossBar()) {
            this.bossBarController.updateBossBar(player, message.getMessageNoPrefix(placeholders), progress);
        } else {
            // Action bar instead of chat: rage fires on every hit, so chat would flood.
            player.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(message.getMessageNoPrefix(placeholders)));
        }
    }

    private void rageInformPlayer(Player player, Messages message, float progress) {
        rageInformPlayer(player, message, Map.of(), progress);
    }

    /** Applies a mutation on the entity's own Folia region thread; a local one runs at once. */
    private void runOnOwner(final Entity entity, final Runnable action) {
        if (Bukkit.isOwnedByCurrentRegion(entity)) {
            action.run();

            return;
        }

        new FoliaScheduler(this.plugin, null, entity) {
            @Override
            public void run() {
                action.run();
            }
        }.runNextTick();
    }
}
