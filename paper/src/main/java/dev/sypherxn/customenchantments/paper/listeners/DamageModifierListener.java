package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifierSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.EnchantUtils;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.HitAccumulator;
import dev.sypherxn.customenchantments.paper.api.utils.HitOverrides;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.api.utils.ValorSettings;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.support.SupportUtils;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * Applies the shared weapon-class damage modifiers once per hit, before the
 * existing CE enchant handlers (registered before them at
 * {@link EventPriority#HIGHEST}) so later lethality checks such as System
 * Reboot see the modified damage.
 *
 * <p>Incoming reductions are summed across the victim's worn pieces and applied
 * once. An arrow hit is arrow damage only; the attacker's main hand is read
 * only for direct melee. Outgoing boosts come from the attacker's worn pieces:
 * Marksman for the wearer's own arrows and Deathbringer for any hit the wearer
 * deals. This handler appends the first lanes of the shared per-hit
 * {@link HitAccumulator}, so the sword, axe, bow and GearSets lanes all fold into
 * one total (and one outgoing-bonus budget) that the finalizer writes once.
 * Folia: only the owning region's entities are read, and entity-based
 * integrations are skipped for a remote shooter.</p>
 */
public class DamageModifierListener implements Listener {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final Starter starter = this.plugin.getStarter();

    private final SupportUtils support = this.plugin.getPlatform().getSupport();

    @NotNull
    private final EnchantmentBookSettings enchantmentBookSettings = this.starter.getEnchantmentBookSettings();

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(final EntityDamageByEntityEvent event) {
        if (SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event)) return;

        // The event fires on the victim's region; never read another region's entity.
        if (!Bukkit.isOwnedByCurrentRegion(event.getEntity())) return;

        final Entity damager = event.getDamager();
        final DamageCause cause = event.getCause();
        final boolean arrow = cause == DamageCause.PROJECTILE && damager instanceof AbstractArrow && !(damager instanceof Trident);
        final Entity source = damager instanceof Projectile ? event.getDamageSource().getCausingEntity() : damager;
        final Player attacker = source instanceof Player player ? player : null;
        final Player victim = event.getEntity() instanceof Player player ? player : null;

        final boolean attackerOwned = attacker != null && Bukkit.isOwnedByCurrentRegion(attacker);
        if (Bukkit.isOwnedByCurrentRegion(damager) && EventUtils.isIgnoredUUID(damager.getUniqueId())) return;

        // Entity-based integrations (friendly/team) need the owning region.
        // A cross-region arrow still gets Heavy on the victim's side without
        // querying the remote shooter.
        if (attackerOwned && EventUtils.isIgnoredUUID(attacker.getUniqueId())) return;

        final DamageModifierSettings settings = TuningConfig.damageModifiers();

        double reductionPp = 0.0;

        final EntityEquipment meleeEquipment = victim != null
                && (cause == DamageCause.ENTITY_ATTACK || cause == DamageCause.ENTITY_SWEEP_ATTACK)
                && damager instanceof LivingEntity living && Bukkit.isOwnedByCurrentRegion(living) ? living.getEquipment() : null;
        final DamageModifiers.Reduction victimReduction = victim != null
                ? DamageModifiers.reductionFor(arrow, meleeEquipment != null,
                () -> meleeEquipment.getItemInMainHand().getType().name())
                : DamageModifiers.Reduction.NONE;

        if (attackerOwned && victim != null) {
            // Cheap pre-gate: when neither side could contribute a modifier, nothing below would roll,
            // fire a use event or change the hit, so the friendly/team provider call is skipped. This
            // gate only reads live gear and never runs a callback; every lane below re-reads live gear.
            if (!canContribute(victim, attacker, victimReduction, arrow)) return;
            if (this.support.isFriendly(attacker, victim)) return;
        }

        if (victim != null) {
            final double classPp = switch (victimReduction) {
                case HEAVY -> wornPP(victim, CEnchantments.HEAVY, settings.heavyReductionPerLevelPp());
                case ARMORED -> wornPP(victim, CEnchantments.ARMORED, settings.armoredReductionPerLevelPp());
                case TANK -> wornPP(victim, CEnchantments.TANK, settings.tankReductionPerLevelPp());
                case NONE -> 0.0;
            };

            // Valor stacks with the class reduction above: it counts whatever the hit is, but only
            // while the wearer holds a sword. The class lane's use-event callbacks may have changed
            // the held item, the armor or the wearer's region, so all three are read live here.
            final double valorPp = Bukkit.isOwnedByCurrentRegion(victim) && ValorSettings.isSword(victim.getEquipment().getItemInMainHand().getType().name())
                    ? wornPP(victim, CEnchantments.VALOR, TuningConfig.valor().reductionPerLevelPp())
                    : 0.0;

            reductionPp = DamageModifiers.sumPP(settings.incomingReductionCapPp(), classPp, valorPp);
            final double ignore = HitOverrides.ignoreReduction(event);
            if (ignore > 0.0) reductionPp *= Math.max(0.0, 1.0 - Math.min(ignore, 100.0) / 100.0);
        }

        // Incoming reduction is the first lane: it lowers the raw hit before any outgoing bonus.
        if (reductionPp > 0.0) HitAccumulator.multiply(event, 1.0 - Math.min(reductionPp, 100.0) / 100.0);

        if (attackerOwned) {
            final double marksmanPp = arrow ? wornPP(attacker, CEnchantments.MARKSMAN, settings.marksmanBonusPerLevelPp()) : 0.0;
            final int deathbringerProcs = deathbringerProcs(attacker);

            final double multiplier = DamageModifiers.multiply(
                    DamageModifiers.outgoingMultiplier(DamageModifiers.sumPP(settings.marksmanBonusCapPp(), marksmanPp)),
                    DamageModifiers.deathbringerMultiplier(deathbringerProcs)
            );

            // The requested bonus is the rise over the reduced hit; the shared budget may accept
            // only part of it.
            final double current = HitAccumulator.current(event);
            final double requested = current * multiplier - current;

            if (requested > 0.0) HitAccumulator.addBonus(event, requested);
        }
    }

    /**
     * Whether any lane below could touch the hit: the victim's class reduction or
     * sword Valor, or the attacker's Marksman or Deathbringer. Reads live gear
     * without building a retained armor snapshot or firing any enchant use event.
     */
    private boolean canContribute(final Player victim, final Player attacker, final DamageModifiers.Reduction reduction, final boolean arrow) {
        final CEnchantment classTarget = switch (reduction) {
            case HEAVY -> CEnchantments.HEAVY.getEnchantment();
            case ARMORED -> CEnchantments.ARMORED.getEnchantment();
            case TANK -> CEnchantments.TANK.getEnchantment();
            case NONE -> null;
        };
        final CEnchantment valor = Bukkit.isOwnedByCurrentRegion(victim)
                && ValorSettings.isSword(victim.getEquipment().getItemInMainHand().getType().name())
                ? CEnchantments.VALOR.getEnchantment() : null;

        if ((classTarget != null || valor != null) && wearsAny(victim, classTarget, valor)) return true;

        return wearsAny(attacker, arrow ? CEnchantments.MARKSMAN.getEnchantment() : null, CEnchantments.DEATHBRINGER.getEnchantment());
    }

    private boolean wearsAny(final Player wearer, final CEnchantment first, final CEnchantment second) {
        if (first == null && second == null) return false;

        for (final ItemStack armor : wearer.getEquipment().getArmorContents()) {
            if (armor == null || armor.getType().isAir()) continue;

            final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getImmutableEnchantments(armor);

            if (first != null && enchantments.getOrDefault(first, 0) >= 1) return true;
            if (second != null && enchantments.getOrDefault(second, 0) >= 1) return true;
        }

        return false;
    }

    /**
     * Percentage points the wearer's active pieces of {@code enchant} add up to.
     * Each piece is rolled on its own. Live timing, as in the baseline: the armor
     * array is read once at lane start and each piece is resolved when reached,
     * so a use-event callback from an earlier piece or lane is seen. The warm
     * resolved-map cache keeps that resolution cheap.
     */
    private double wornPP(final Player wearer, final CEnchantments enchant, final double perLevelPp) {
        final CEnchantment target = enchant.getEnchantment();

        if (target == null || !Bukkit.isOwnedByCurrentRegion(wearer)) return 0.0;

        double total = 0.0;

        for (final ItemStack armor : wearer.getEquipment().getArmorContents()) {
            if (armor == null || armor.getType().isAir()) continue;

            final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getImmutableEnchantments(armor);
            final Integer level = enchantments.get(target);

            if (level == null || level < 1) continue;
            // A prior use-event callback may have disabled the enchant or moved the wearer.
            if (!target.isActivated() || !Bukkit.isOwnedByCurrentRegion(wearer)) break;
            if (!EnchantUtils.isEventActive(enchant, wearer, armor, enchantments)) continue;

            total += DamageModifiers.piecePP(perLevelPp, level);
        }

        return total;
    }

    /**
     * Rolls Deathbringer on every worn piece with an exact-percent roll, so a
     * declared 3% really is 3%. Any number of procs is still one multiplier.
     * Read live like {@link #wornPP}.
     */
    private int deathbringerProcs(final Player wearer) {
        final CEnchantment target = CEnchantments.DEATHBRINGER.getEnchantment();

        if (target == null || !Bukkit.isOwnedByCurrentRegion(wearer)) return 0;

        int procs = 0;

        for (final ItemStack armor : wearer.getEquipment().getArmorContents()) {
            if (armor == null || armor.getType().isAir()) continue;

            final Map<CEnchantment, Integer> enchantments = this.enchantmentBookSettings.getImmutableEnchantments(armor);
            final Integer level = enchantments.get(target);

            if (level == null || level < 1) continue;
            if (!target.isActivated() || !Bukkit.isOwnedByCurrentRegion(wearer)) break;
            if (!EnchantUtils.isEventActive(CEnchantments.DEATHBRINGER, wearer, armor, enchantments)) continue;

            procs++;
        }

        return procs;
    }
}
