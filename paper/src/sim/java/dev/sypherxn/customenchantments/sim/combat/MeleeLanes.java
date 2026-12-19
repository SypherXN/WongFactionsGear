package dev.sypherxn.customenchantments.sim.combat;

import dev.gearsets.logic.DamageMath;
import dev.sypherxn.customenchantments.paper.api.utils.BarbarianSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.DevourSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnrageSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ExecuteSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import dev.sypherxn.customenchantments.paper.api.utils.GreatswordSettings;
import dev.sypherxn.customenchantments.paper.api.utils.HitState;
import dev.sypherxn.customenchantments.paper.api.utils.InsanitySettings;
import dev.sypherxn.customenchantments.paper.api.utils.ProcMath;
import dev.sypherxn.customenchantments.paper.api.utils.ThunderingBlowSettings;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Hooks;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType.Kind;
import dev.sypherxn.customenchantments.sim.data.SimTuning.Values;

import java.util.function.ToIntFunction;

/** One HIGHEST fold. Equipment order follows Bukkit's feet-to-head armor iteration. */
final class MeleeLanes {

    private static final ArmorSlot[] ARMOR_SLOTS = ArmorSlot.values();

    private final Hit hit;
    private final HitState damage;
    private final Hooks hooks;
    private final ToIntFunction<Hit> roll;
    private final MeleeStateEffects stateEffects;
    private final boolean secondHit;

    MeleeLanes(final Hit hit, final HitState damage, final Hooks hooks, final ToIntFunction<Hit> roll,
               final MeleeStateEffects stateEffects, final boolean secondHit) {
        this.hit = hit;
        this.damage = damage;
        this.hooks = hooks;
        this.roll = roll;
        this.stateEffects = stateEffects;
        this.secondHit = secondHit;
    }

    private Values tuning(final String name) { return hit.tuning().enchant(name).tuning(); }
    private int level(final String name) { return hit.attacker().setup().weapon().enchants().getOrDefault(name, 0); }
    private Kind attackerKind() { return hit.attacker().setup().weapon().type().kind(); }
    private Kind defenderKind() { return hit.defender().setup().weapon().type().kind(); }

    boolean procs(final String name, final int level) {
        return procs(hit, name, level, roll);
    }

    /**
     * Eligible and enabled, with no chance roll even if the YAML still carries a
     * {@code Chance-System} block: for always-on enchants whose Paper enum has no chance system.
     */
    static boolean available(final Hit hit, final String name, final int level) {
        return level >= 1 && hit.policy().enchantEligible(name) && hit.tuning().enchant(name).enabled();
    }

    static boolean procs(final Hit hit, final String name, final int level, final ToIntFunction<Hit> roll) {
        return procs(hit, name, level, 1.0, roll);
    }

    static boolean procs(final Hit hit, final String name, final int level, final double multiplier,
                         final ToIntFunction<Hit> roll) {
        if (level < 1 || !hit.policy().enchantEligible(name)) return false;
        final var enchant = hit.tuning().enchant(name);
        if (!enchant.enabled()) return false;
        if (!enchant.hasChanceSystem()) return true;
        final var rule = ProcMath.ruleFor(name);
        return ProcMath.succeeds(rule, enchant.chanceBase(), enchant.chanceIncrease(), level, multiplier, roll.applyAsInt(hit));
    }

    int rageLevel() {
        final int level = level("Rage");
        return procs("Rage", level) ? level : 0;
    }

    void trace(final Lane lane) { hooks.trace(hit, lane, damage.current()); }

    void incoming() {
        final String name = attackerKind() == Kind.SWORD ? "Armored" : "Tank";
        final double classPp = wornPoints(name);
        final double valorPp = defenderKind() == Kind.SWORD ? wornPoints("Valor") : 0.0;
        final double cap = hit.tuning().damageModifiers().incomingReductionCapPp();
        final double pp = DamageModifiers.sumPP(cap, classPp, valorPp);
        if (pp > 0.0) damage.multiply(1.0 - Math.min(pp, 100.0) / 100.0);
        trace(Lane.INCOMING);
    }

    private double wornPoints(final String name) {
        double result = 0.0;
        for (int i = ARMOR_SLOTS.length - 1; i >= 0; i--) {
            final var piece = hit.defender().setup().armor().get(ARMOR_SLOTS[i]);
            if (piece == null) continue;
            final int level = piece.enchants().getOrDefault(name, 0);
            if (procs(name, level)) {
                result += DamageModifiers.piecePP(tuning(name).number("Reduction-Per-Level-PP"), level);
            }
        }
        return result;
    }

    void deathbringer() {
        int procs = 0;
        for (int i = ARMOR_SLOTS.length - 1; i >= 0; i--) {
            final var piece = hit.attacker().setup().armor().get(ARMOR_SLOTS[i]);
            if (piece != null && procs("Deathbringer", piece.enchants().getOrDefault("Deathbringer", 0))) procs++;
        }
        bonusMultiplier(DamageModifiers.deathbringerMultiplier(procs));
        trace(Lane.DEATHBRINGER);
    }

    private void bonusMultiplier(final double multiplier) {
        if (multiplier > 1.0) {
            final double current = damage.current();
            damage.addBonus(current * multiplier - current);
        }
    }

    double sword(final MeleeEffects effects) {
        final boolean sword = attackerKind() == Kind.SWORD;
        if (sword) effects.swordHeals(hit);
        if (sword && procs("Fast Turn", level("Fast Turn"))) {
            damage.multiply(1.0 + 1.0 / tuning("Fast Turn").number("Bonus-Damage-Divisor", Double.MIN_NORMAL, Double.MAX_VALUE));
        }
        trace(Lane.FAST_TURN);

        if (sword) {
            stateEffects.paralyze(hit);
            // Slowness/Mining Fatigue are recorded/inert; the cadence stays fixed at ten ticks.
            effects.viper(hit);
            double multiplier = 1.0;
            final int assassin = level("Assassin");
            if (assassin > 0 && MeleeResolver.RANGE_BLOCKS <= tuning("Assassin").number("Close-Range-Blocks")
                    && procs("Assassin", assassin)) {
                multiplier *= DamageModifiers.outgoingMultiplier(assassin * tuning("Assassin").number("Bonus-Per-Level-PP"));
            }

            final int enrage = level("Enrage");
            if (enrage > 0 && hit.attacker().health() < hit.attacker().maxHealth()) {
                final var settings = new EnrageSettings(tuning("Enrage").number("PP-Per-Level"));
                final double boost = settings.multiplier(enrage, hit.attacker().health(), hit.attacker().maxHealth());
                if (boost > 1.0 && procs("Enrage", enrage)) multiplier *= boost;
            }

            final int greatsword = level("Greatsword");
            // The live gate requires a bow or crossbow; reachable in a mixed melee-vs-bow duel.
            if (defenderKind() == Kind.BOW && procs("Greatsword", greatsword)) {
                multiplier *= new GreatswordSettings(tuning("Greatsword").number("Bonus-Per-Level-PP")).multiplier(greatsword, true);
            }
            bonusMultiplier(multiplier);
        }
        trace(Lane.SWORD_MULTIPLIER);

        final int execute = level("Execute");
        if (sword && execute > 0) {
            final var t = tuning("Execute");
            final var settings = new ExecuteSettings(t.number("Threshold-PP"), t.number("Bonus-Per-Level-PP"));
            final double bonus = settings.bonusFraction(execute, hit.defender().health(), hit.defender().maxHealth());
            if (bonus > 0.0 && procs("Execute", execute)) damage.addBonus(damage.current() * bonus);
        }
        trace(Lane.EXECUTE);

        final int thundering = level("Thundering Blow");
        if (sword && procs("Thundering Blow", thundering)) {
            damage.addBonus(new ThunderingBlowSettings(tuning("Thundering Blow").number("HP-Per-Level")).bonusHp(thundering));
        }
        trace(Lane.THUNDERING_BLOW);
        return sword ? stateEffects.procDoubleStrike(hit, damage.doubleStrikeBase(), secondHit) : 0.0;
    }

    boolean armor(final MeleeSaves.Attempt saves, final MeleeEffects effects) {
        boolean reportedCrouch = false;
        for (int i = ARMOR_SLOTS.length - 1; i >= 0; i--) {
            final var piece = hit.defender().setup().armor().get(ARMOR_SLOTS[i]);
            if (piece == null) continue;
            final var levels = piece.enchants();
            // Poisoned and Voodoo sit in the plugin's per-piece potion loop, ahead of this piece's Dodge.
            effects.reactive(hit, levels);
            if (saves.dodge(levels.getOrDefault("Dodge", 0))) return false;
            final int crouch = levels.getOrDefault("Crouch", 0);
            if (crouch > 0 && !hit.policy().enchantEligible("Crouch") && !reportedCrouch) {
                hooks.inactive(hit, "Crouch");
                reportedCrouch = true;
            }
            if (procs("Crouch", crouch)) {
                final var t = tuning("Crouch");
                final var settings = new ForkEnchantSettings.Crouch(t.number("Base-Reduction-PP"), t.number("Reduction-Per-Level-PP"));
                damage.multiply(Math.max(0.0, 1.0 - settings.reduction(crouch)));
            }
            if (saves.deathGod(levels.getOrDefault("Death God", 0), damage.current())) return false;
            // Rocket Escape runs on direct melee hits only (arrows skip the plugin's armor loop). It is
            // deterministic: pre-hit health at or below the trigger cut and the level cooldown over.
            final int rocket = levels.getOrDefault("Rocket Escape", 0);
            if (procs("Rocket Escape", rocket)) hit.defender().escape().rocket(hit.tuning(), hit.defender(), rocket, hit.tick());
            effects.armor(hit, levels);
            if (procs("Diminish", levels.getOrDefault("Diminish", 0))) damage.multiply(0.5);
            stateEffects.retaliate(hit, levels);
        }
        trace(Lane.ARMOR);
        return true;
    }

    int axe() {
        final boolean axe = attackerKind() == Kind.AXE;
        if (axe) stateEffects.berserk(hit);
        // Blessed runs right after Berserk in AxeEnchantments: it strips the wielder's bad potions.
        if (axe && procs("Blessed", level("Blessed"))) hit.attacker().clearBadStatuses();
        if (axe && procs("Rekt", level("Rekt"))) damage.multiply(tuning("Rekt").number("Damage-Multiplier"));
        trace(Lane.REKT);

        // Live code decides Devour here, but folds its amount after the other axe bonuses.
        final int devour = level("Devour");
        final int bleedStacks = axe && devour > 0 ? hooks.bleedStacks(hit.defender()) : 0;
        final boolean applyDevour = axe && devour > 0 && bleedStacks > 0 && procs("Devour", devour);

        final int blacksmith = level("Blacksmith");
        // Blacksmith only rolls here: it leaves the hit's damage alone and acts after the landed hit.
        final boolean repair = axe && procs("Blacksmith", blacksmith);
        // Anti Gank has just one attacker to count; Rogue cannot be behind a facing target.
        if (axe && level("Rogue") > 0) hooks.inactive(hit, "Rogue");
        trace(Lane.AXE_MULTIPLIER);

        if (axe) {
            final int barbarian = level("Barbarian");
            final int insanity = level("Insanity");
            if (defenderKind() == Kind.AXE && procs("Barbarian", barbarian)) {
                final var settings = new BarbarianSettings(tuning("Barbarian").number("Bonus-Per-Level-PP"));
                damage.addBonus(damage.current() * (settings.multiplier(barbarian, true) - 1.0));
            } else if (defenderKind() == Kind.SWORD && procs("Insanity", insanity)) {
                final var settings = new InsanitySettings(tuning("Insanity").number("Bonus-Per-Level-PP"));
                damage.addBonus(damage.current() * (settings.multiplier(insanity, true) - 1.0));
            }
        }
        trace(Lane.AXE_MATCHUP);

        if (applyDevour) {
            damage.addBonus(damage.current() * DevourSettings.bonusFraction(devour, bleedStacks));
        }
        trace(Lane.DEVOUR);
        return repair ? blacksmith : 0;
    }

    void gearSet() {
        damage.multiply(DamageMath.dealtMultiplier(hit.attacker().gearEffects().damageDealtPp()));
        damage.multiply(DamageMath.takenMultiplier(hit.defender().gearEffects().damageTakenPp()));
        damage.clampNonNegative();
        trace(Lane.GEAR_SET);
    }
}
