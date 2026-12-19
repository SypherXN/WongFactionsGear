package dev.sypherxn.customenchantments.sim.combat;

import dev.gearsets.logic.DamageMath;
import dev.sypherxn.customenchantments.paper.api.bleed.BleedSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BloodLustSettings;
import dev.sypherxn.customenchantments.paper.api.utils.CurseSettings;
import dev.sypherxn.customenchantments.paper.api.utils.AngelicSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DemonForgedSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DisintegrateSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EagleEyeSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import dev.sypherxn.customenchantments.paper.api.utils.HardenedSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.DeepWoundsSettings;
import dev.sypherxn.customenchantments.paper.api.utils.EnderWalkerSettings;
import dev.sypherxn.customenchantments.paper.api.utils.LifestealSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VampireSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.paper.api.utils.WitherSettings;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType.Kind;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.DoubleSupplier;
import java.util.function.ToIntFunction;

/** Melee effects never resolve a second hit: scheduled pulses go straight to vanilla mitigation. */
final class MeleeEffects {

    private static final int TICKS_PER_SECOND = 20;
    private static final long NANOS_PER_TICK = 50_000_000L;
    // Fixed in SwordEnchantments and ArmorEnchantments, not read from enchant YAML.
    private static final int VIPER_TICKS = 5 * TICKS_PER_SECOND;
    private static final int MOLTEN_TICKS_PER_LEVEL = 2 * TICKS_PER_SECOND;
    // Vanilla fire_aspect enchantment data, level-linear four seconds per level.
    private static final int FIRE_ASPECT_TICKS_PER_LEVEL = 4 * TICKS_PER_SECOND;
    // Vanilla PoisonMobEffect / WitherMobEffect shift the period by the amplifier.
    private static final int POISONED_TICKS = 3 * TICKS_PER_SECOND;
    private static final int VOODOO_TICKS = 5 * TICKS_PER_SECOND;
    private static final int POISON_PERIOD = 25;
    private static final int WITHER_PERIOD = 40;

    private record Potion(FighterState source, int level, int appliedAt, long expiresAt) {}
    private record Bleed(FighterState source, int stacks, long next, long expiresAt, BleedSettings settings) {}
    private record PendingHeal(long due, double amount) {}

    /** Owned by a FighterState, so even mutual source references die with the trial. */
    static final class State {
        final Map<Status, Potion> potions = new EnumMap<>(Status.class);
        Bleed bleed;
        PendingHeal vampire;
        // Lifesteal level accepted by the hit being resolved; 0 when none. Consumed or cleared per hit.
        int lifestealLevel;
        Long lastEnderHeal;
        long bloodLustClaimTick = Long.MIN_VALUE;
        long doubleStrikeClaimTick = Long.MIN_VALUE;
        long stormcallerClaimTick = Long.MIN_VALUE;
        long paralyzeClaimTick = Long.MIN_VALUE;
        long angelicUntil = -1;
        long angelicNext;
        double angelicHeal;
        long implantsLast;
        long plagueClaim = -1;
        boolean plagueSpent;
        int lastCurseRefresh = -1;
        boolean curseArmed = true;
        boolean curseApplied;

        int level(final Status status, final int tick) {
            if (status == Status.BLEED) return bleed != null && tick < bleed.expiresAt ? bleed.stacks : 0;
            final Potion potion = potions.get(status);
            return potion != null && tick < potion.expiresAt ? potion.level : 0;
        }
    }

    private final MeleeResolver.Hooks hooks;
    private final ToIntFunction<Hit> roll;

    MeleeEffects(final MeleeResolver.Hooks hooks, final ToIntFunction<Hit> roll) {
        this.hooks = hooks;
        this.roll = roll;
    }

    private boolean procs(final Hit hit, final String name, final int level) {
        return MeleeLanes.procs(hit, name, level, roll);
    }

    void swordHeals(final Hit hit) {
        final FighterState attacker = hit.attacker();
        final var enchants = attacker.setup().weapon().enchants();
        final int lifesteal = enchants.getOrDefault("Lifesteal", 0);
        final State state = attacker.effects();
        // The proc is accepted here; the heal waits for the hit's actual health loss (see lifesteal()).
        state.lifestealLevel = procs(hit, "Lifesteal", lifesteal) ? lifesteal : 0;

        final int vampire = enchants.getOrDefault("Vampire", 0);
        if (state.vampire == null && procs(hit, "Vampire", vampire)) {
            final var tuning = hit.tuning().enchant("Vampire").tuning();
            final var settings = new VampireSettings(tuning.numbers("Heal"), tuning.number("Delay-Seconds"));
            state.vampire = new PendingHeal(hit.tick() + settings.delayTicks(), settings.heal(vampire));
        }
    }

    /**
     * Lifesteal's heal for the hit just applied: a share of the health it actually removed (after armor,
     * protection and absorption, at most the victim's health before the hit). {@code healthBefore} is the
     * defender's health before the mitigated damage was applied. Always consumes the pending proc.
     */
    void lifesteal(final Hit hit, final double healthLoss, final double healthBefore) {
        final FighterState attacker = hit.attacker();
        final State state = attacker.effects();
        final int level = state.lifestealLevel;
        state.lifestealLevel = 0;
        if (level < 1 || !(healthLoss > 0.0)) return;

        final var tuning = hit.tuning().enchant("Lifesteal").tuning();
        final var settings = new LifestealSettings(tuning.numbers("Damage-Share"));
        final double health = attacker.health();
        final double healed = settings.healedHealth(level, health, attacker.maxHealth(), Math.min(healthLoss, healthBefore));
        attacker.heal(healed - health);
    }

    /** A cancelled hit never lands, so its accepted Lifesteal proc is dropped. */
    void dropLifesteal(final Hit hit) {
        hit.attacker().effects().lifestealLevel = 0;
    }

    void viper(final Hit hit) {
        final int level = hit.attacker().setup().weapon().enchants().getOrDefault("Poison", 0);
        if (procs(hit, "Poison", level)) {
            potion(hit.defender(), hit.attacker(), Status.POISON, level + 1, VIPER_TICKS, hit.tick(), false);
        }
        final int blight = hit.attacker().setup().weapon().enchants().getOrDefault("Blight", 0);
        if (procs(hit, "Blight", blight)) {
            final var t = hit.tuning().enchant("Blight").tuning();
            final var settings = new ForkEnchantSettings.Blight(t.number("Base-Reduction-PP"),
                    t.number("Reduction-Per-Level-PP"), t.integer("Base-Duration-Seconds", 0, 600),
                    t.integer("Duration-Per-Level-Seconds", 0, 600));
            hit.defender().blight(settings.reduction(blight), settings.durationTicks(blight));
        }
    }

    /**
     * Poisoned and Voodoo come from the plugin's per-piece ArmorEnchantment loop, which runs before the same
     * piece's Dodge and Crouch: a proc applies a potion to the attacker with amplifier = level (so status level
     * {@code level + 1}), Poison for 3 s and Weakness for 5 s. Melee only; arrows skip that loop.
     */
    void reactive(final Hit hit, final Map<String, Integer> enchants) {
        final FighterState attacker = hit.attacker();
        final FighterState defender = hit.defender();
        final int poisoned = enchants.getOrDefault("Poisoned", 0);
        if (procs(hit, "Poisoned", poisoned)) {
            potion(attacker, defender, Status.POISON, poisoned + 1, POISONED_TICKS, hit.tick(), false);
        }
        final int voodoo = enchants.getOrDefault("Voodoo", 0);
        if (procs(hit, "Voodoo", voodoo)) {
            potion(attacker, defender, Status.WEAKNESS, voodoo + 1, VOODOO_TICKS, hit.tick(), false);
        }
    }

    /**
     * Blood Lust heals per victim stack. Landed melee hits and in-range enemy Bleed ticks share one cooldown.
     */
    private void bloodLust(final Hit hit, final int stacks, final boolean bleedTick) {
        if (stacks <= 0) return;
        final FighterState wearer = hit.attacker();
        final var chest = wearer.setup().armor().get(ArmorSlot.CHEST);
        if (chest == null) return;
        final int level = chest.enchants().getOrDefault("Blood Lust", 0);
        if (level < 1 || !wearer.alive() || wearer.health() >= wearer.maxHealth()) return;
        final var t = hit.tuning().enchant("Blood Lust").tuning();
        final BloodLustSettings settings = BloodLustSettings.validated(t.number("Heal"),
                t.number("Cooldown-Seconds"), t.integer("Radius", 0, 16), t.number("Chance-Multiplier"), null);
        final double heal = settings.healForStacks(stacks);
        if (!(heal > 0.0)) return;
        if (bleedTick) {
            final double range = wearer.setup().bow() ? hit.policy().bow().rangeBlocks() : MeleeResolver.RANGE_BLOCKS;
            if (range > settings.radius()) return;
        }
        final State state = wearer.effects();
        final long cooldownTicks = (settings.cooldownMillis() + 49L) / 50L;
        if (state.bloodLustClaimTick != Long.MIN_VALUE && hit.tick() - state.bloodLustClaimTick < cooldownTicks) return;
        if (!MeleeLanes.procs(hit, "Blood Lust", level, settings.chanceMultiplier(), roll)) return;
        state.bloodLustClaimTick = hit.tick();
        wearer.heal(heal);
    }

    /** The wearer's own landed melee hit: final damage above zero. */
    void bloodLustHit(final Hit hit, final Result damage, final int stacks) {
        if (damage.healthLoss() > 0.0) bloodLust(hit, stacks, false);
    }

    /**
     * Vanilla wear after a landed hit: every worn piece takes {@code max(1, floor(base / 4))} points, scaled by the
     * shipped DurabilityModifier (x0.15, floor 1.0), then thinned by the piece's Unbreaking. Fire, poison, wither and
     * bleed bypass armor and never wear it.
     */
    void armorWear(final Hit hit, final double base, final Result damage) {
        final FighterState defender = hit.defender();
        if (!hit.policy().durability() || !(damage.absorbed() + damage.healthLoss() > 0.0) || !defender.alive()) return;
        final int points = ArmorWear.vanillaPoints(base);
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var piece = defender.setup().armor().get(slot);
            if (piece == null) continue;
            final int landed = landedWear(hit, defender, piece, points);
            if (landed > 0) defender.damageArmor(slot, landed);
        }
    }

    /** One piece's requested wear after durability scaling, Unbreaking and Hardened, in that draw order. */
    private int landedWear(final Hit hit, final FighterState wearer, final Setup.ArmorPiece piece, final int points) {
        int landed = ArmorWear.afterUnbreaking(ArmorWear.scaled(points, wearer.wearMultiplier(), hit.random()),
                piece.unbreaking(), hit.random());
        final int hardened = piece.enchants().getOrDefault("Hardened", 0);
        if (landed > 0 && procs(hit, "Hardened", hardened)) {
            final var settings = new HardenedSettings(hit.tuning().enchant("Hardened").tuning().numbers("Skip-PP"));
            landed = settings.survivingPoints(landed, hardened, hit.random()::nextDouble);
        }
        return landed;
    }

    /**
     * Blacksmith, after a landed hit and after the ordinary wear and Armor Impact. The hit's damage is untouched.
     * Every worn defender piece is asked for {@code requested} extra wear and takes it through the same scaling,
     * Unbreaking and Hardened as ordinary wear. Only the wear that really landed (capped at the piece's remaining
     * durability, so a breaking point counts but nothing past it) goes to the attacker's own damaged armor, spread
     * evenly helmet to boots and at most {@code requested} on any one piece. The enemy wear stands even when the
     * attacker has nothing to repair.
     */
    void blacksmith(final Hit hit, final int requested) {
        final FighterState defender = hit.defender();
        if (!hit.policy().durability() || requested <= 0) return;
        int stolen = 0;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var piece = defender.setup().armor().get(slot);
            if (piece == null) continue;
            final int landed = landedWear(hit, defender, piece, requested);
            if (landed <= 0) continue;
            final int before = defender.wearOf(slot);
            defender.damageArmor(slot, landed);
            // Credit never exceeds the request, even when a vulnerability scaled the wear above it.
            stolen += Math.min(requested, Math.min(landed, ArmorWear.maxDurability(piece.material(), slot) - before));
        }
        hit.attacker().repairArmor(stolen, requested);
    }

    /** Monitor procs use the landed hit's pre-armor base or the arrow's fixed travel distance. */
    void armorVulnerability(final Hit hit, final double base, final Result damage) {
        if (!hit.policy().durability() || !(damage.healthLoss() > 0.0) || !hit.defender().alive()) return;
        final var weapon = hit.attacker().setup().weapon();
        final String name = switch (weapon.type().kind()) {
            case SWORD -> "Disintegrate";
            case AXE -> "Demon Forged";
            case BOW -> "Eagle Eye";
        };
        if (!procs(hit, name, weapon.enchants().getOrDefault(name, 0))) return;
        final var t = hit.tuning().enchant(name).tuning();
        final long duration = Math.round(t.number("Duration-Seconds") * 1000.0);
        if (weapon.type().kind() == Kind.BOW) {
            final var settings = new EagleEyeSettings(t.number("Band-Width-Blocks"), t.number("Multiplier-Per-Tier"), duration);
            final int tier = settings.wearPoints(hit.policy().bow().rangeBlocks());
            hit.defender().vulnerable(settings.multiplierFactor(tier), tier, duration);
        } else if (weapon.type().kind() == Kind.AXE) {
            final var settings = new DemonForgedSettings(t.number("Damage-Per-Point"), t.integer("Cap-Per-Piece", 1, 100),
                    t.number("Multiplier-Per-Tier"), duration);
            final int tier = settings.points(base);
            if (tier > 0) hit.defender().vulnerable(settings.multiplierFactor(tier), tier, duration);
        } else {
            final var settings = new DisintegrateSettings(t.number("Damage-Per-Point"), t.integer("Cap-Per-Piece", 1, 100),
                    t.number("Multiplier-Per-Tier"), duration);
            final int tier = settings.points(base);
            if (tier > 0) hit.defender().vulnerable(settings.multiplierFactor(tier), tier, duration);
        }
    }

    /** Angelic is one combined attempt per landed hostile hit, even when several pieces have it. */
    void supportHit(final Hit hit, final Result damage) {
        final FighterState wearer = hit.defender();
        final State state = wearer.effects();
        if (!(damage.healthLoss() > 0.0) || !wearer.alive() || hit.tick() <= state.angelicUntil) return;
        final var enchant = hit.tuning().enchant("Angelic");
        if (!enchant.enabled()) return;
        double none = 1.0;
        for (final var piece : wearer.setup().armor().values()) {
            final int level = piece.enchants().getOrDefault("Angelic", 0);
            if (level > 0) none *= 1.0 - AngelicSettings.procChancePp(enchant.chanceBase(), enchant.chanceIncrease(), level) / 100.0;
        }
        if (none == 1.0 || hit.random().nextDouble() >= 1.0 - none) return;
        final var tuning = enchant.tuning();
        final var settings = new AngelicSettings(tuning.number("Heal-Per-Second"), tuning.number("Duration-Seconds"));
        state.angelicHeal = settings.healPerSecond();
        state.angelicNext = hit.tick() + AngelicSettings.PULSE_TICKS;
        state.angelicUntil = hit.tick() + settings.durationTicks();
    }

    /**
     * mcMMO Axes Armor Impact: after a landed direct axe hit, each worn piece independently has a chance to lose
     * {@code 6.5 * rank * (0.6 + 0.4 / (unbreaking + 1))} durability, capped at its maximum. Rank 0 disables it.
     */
    void armorImpact(final Hit hit, final Result damage) {
        final FighterState defender = hit.defender();
        final var policy = hit.policy();
        if (!policy.durability() || policy.armorImpactRank() < 1 || policy.armorImpactChance() < 1 || !defender.alive()
                || hit.attacker().setup().weapon().type().kind() != Kind.AXE
                || !(damage.absorbed() + damage.healthLoss() > 0.0)) return;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            final var piece = defender.setup().armor().get(slot);
            if (piece == null || roll.applyAsInt(hit) >= policy.armorImpactChance()) continue;
            defender.damageArmor(slot, ArmorWear.impactDamage(policy.armorImpactRank(), piece.unbreaking(),
                    ArmorWear.maxDurability(piece.material(), slot)));
        }
    }

    void armor(final Hit hit, final Map<String, Integer> enchants) {
        final FighterState defender = hit.defender();
        final FighterState attacker = hit.attacker();
        if (procs(hit, "Wither", enchants.getOrDefault("Wither", 0))) {
            final var tuning = hit.tuning().enchant("Wither").tuning();
            final var wither = new WitherSettings(tuning.integer("Amplifier", 0, 10), tuning.number("Duration-Seconds"));
            potion(attacker, defender, Status.WITHER, wither.amplifier() + 1, wither.durationTicks(), hit.tick(), false);
        }
        final int enlightened = enchants.getOrDefault("Enlightened", 0);
        if (procs(hit, "Enlightened", enlightened)) defender.heal(enlightened);
        final int molten = enchants.getOrDefault("Molten", 0);
        if (procs(hit, "Molten", molten)) {
            potion(attacker, defender, Status.FIRE, 1, molten * MOLTEN_TICKS_PER_LEVEL, hit.tick(), true);
        }
    }

    void bleed(final Hit hit, final DoubleSupplier finalDamage) {
        final var weapon = hit.attacker().setup().weapon();
        if (weapon.type().kind() != Kind.AXE || !hit.defender().alive()) return;
        final int level = weapon.enchants().getOrDefault("Bleed", 0);
        if (level < 1) return;
        final var enchant = hit.tuning().enchant("Bleed");
        if (!enchant.enabled()) return;
        final double finalHpLoss = finalDamage.getAsDouble();
        if (!(finalHpLoss > 0.0) || !Double.isFinite(finalHpLoss)) return;
        final int deep = weapon.enchants().getOrDefault("Deep Wounds", 0);
        final var t = enchant.tuning();
        final var settings = BleedSettings.validated(t.number("Cadence-Seconds"), t.number("Damage-Per-Stack-Per-Tick"),
                t.integer("Stack-Cap", 1, 20), t.number("Duration-Seconds"), t.number("Slow-Per-Stack-PP"),
                t.number("Slow-Cap-PP"), null);
        int stackCap = settings.stackCap();
        double multiplier = 1.0;
        if (deep > 0) {
            final var deepWounds = new DeepWoundsSettings(hit.tuning().enchant("Deep Wounds").tuning().numbers("Factors"));
            final int chance = enchant.chanceBase() + enchant.chanceIncrease() * (level - 1);
            multiplier = deepWounds.chanceMultiplier(chance, deep);
            stackCap = deepWounds.boostedStackCap(stackCap, deep);
        }
        if (!MeleeLanes.procs(hit, "Bleed", level, multiplier, roll)) return;

        final State state = hit.defender().effects();
        final Bleed prior = state.bleed;
        final boolean live = prior != null && hit.tick() < prior.expiresAt;
        final int stacks = live ? Math.max(prior.stacks, Math.min(stackCap, prior.stacks + 1)) : 1;
        final long next = live ? prior.next : (long) hit.tick() + settings.cadenceTicks();
        state.bleed = new Bleed(hit.attacker(), stacks, next, (long) hit.tick() + settings.durationTicks(), settings);
    }

    void fireAspect(final Hit hit, final Result damage) {
        final var weapon = hit.attacker().setup().weapon();
        if (weapon.type().kind() == Kind.SWORD && weapon.fireAspect() > 0 && hit.defender().alive()
                && damage.absorbed() + damage.healthLoss() > 0.0) {
            potion(hit.defender(), hit.attacker(), Status.FIRE, 1,
                    weapon.fireAspect() * FIRE_ASPECT_TICKS_PER_LEVEL, hit.tick(), false);
        }
    }

    void applyPoison(final FighterState target, final FighterState source, final int statusLevel,
                     final int durationTicks, final int tick) {
        potion(target, source, Status.POISON, statusLevel, durationTicks, tick, false);
    }

    void applyRegeneration(final FighterState target, final FighterState source, final int statusLevel,
                           final int durationTicks, final int tick) {
        potion(target, source, Status.REGENERATION, statusLevel, durationTicks, tick, false);
    }

    void applyFire(final FighterState target, final FighterState source, final int durationTicks,
                   final int tick, final boolean replace) {
        potion(target, source, Status.FIRE, 1, durationTicks, tick, replace);
    }

    int remainingTicks(final FighterState target, final Status status, final int tick) {
        final Potion potion = target.effects().potions.get(status);
        return potion == null || tick >= potion.expiresAt ? 0 : (int) (potion.expiresAt - tick);
    }

    void extendStatus(final FighterState target, final Status status, final int remainingTicks, final int tick) {
        if (remainingTicks <= 0) return;
        final var active = target.effects().potions;
        final Potion potion = active.get(status);
        if (potion == null || tick >= potion.expiresAt) return;
        final int current = (int) (potion.expiresAt - tick);
        if (remainingTicks <= current) return;
        active.put(status, new Potion(potion.source, potion.level, potion.appliedAt, (long) tick + remainingTicks));
    }

    private static void potion(final FighterState target, final FighterState source, final Status kind, final int level,
                               final int duration, final int tick, final boolean replace) {
        final var active = target.effects().potions;
        final Potion prior = active.get(kind);
        final long expires = (long) tick + duration;
        if (replace || prior == null || tick >= prior.expiresAt || level > prior.level
                || (level == prior.level && expires > prior.expiresAt)) {
            active.put(kind, new Potion(source, level, tick, expires));
        }
    }

    /**
     * Curse (chestplate): at or below the level's health cut, fill missing Strength I, Slowness I and
     * Resistance I (II at V), rearming only once health is hysteresis points above the cut. Runs for
     * both fighters every tick (see {@link WornCombatTicks}) and again on hit resolution so a
     * bow-only duel refreshes on the same 20-tick cadence instead of only on arrow-impact ticks.
     */
    static void curse(final Hit hit, final FighterState fighter, final boolean refresh) {
        final var chest = fighter.setup().armor().get(ArmorSlot.CHEST);
        if (chest == null || !fighter.alive()) return;
        final int level = chest.enchants().getOrDefault("Curse", 0);
        if (level < 1 || !hit.tuning().enchant("Curse").enabled()) return;
        final State state = fighter.effects();
        final var t = hit.tuning().enchant("Curse").tuning();
        final var settings = new CurseSettings(t.numbers("Trigger-PP"), t.number("Hysteresis-PP"));
        if (!settings.below(level, fighter.health(), fighter.maxHealth())) {
            if (state.curseApplied) {
                state.curseArmed = false;
                state.curseApplied = false;
            }
            if (settings.rearmed(level, fighter.health(), fighter.maxHealth())) state.curseArmed = true;
        }
        if (!refresh || hit.tick() % CurseSettings.REFRESH_TICKS != 0 || hit.tick() == state.lastCurseRefresh) return;
        state.lastCurseRefresh = hit.tick();
        if (!state.curseArmed || !settings.below(level, fighter.health(), fighter.maxHealth())) return;

        final boolean strength = curseEffect(fighter, Status.STRENGTH, 1);
        final boolean slowness = curseEffect(fighter, Status.SLOWNESS, 1); // status only, no movement simulation
        final boolean resistance = curseEffect(fighter, Status.RESISTANCE, CurseSettings.resistanceAmplifier(level) + 1);
        if (CurseSettings.anyApplied(strength, slowness, resistance)) state.curseApplied = true;
    }

    private static boolean curseEffect(final FighterState fighter, final Status effect, final int level) {
        if (!CurseSettings.mayApply(fighter.level(effect) > 0)) return false;
        fighter.applyStatus(effect, level, CurseSettings.EFFECT_TICKS);
        return true;
    }

    void tick(final Hit hit) {
        final FighterState target = hit.defender();
        final State state = target.effects();
        if (state.vampire != null && hit.tick() >= state.vampire.due) {
            target.heal(state.vampire.amount);
            state.vampire = null;
        }
        if (state.angelicUntil >= hit.tick() && hit.tick() == state.angelicNext) {
            target.heal(state.angelicHeal);
            state.angelicNext += AngelicSettings.PULSE_TICKS;
        }
        WornCombatTicks.tick(hit, this, roll);
        regenTick(hit);

        // ponytail: fixed pulse order, no vanilla hurt timer; model one per fighter if collision parity is needed.
        nativeTick(hit, Status.FIRE, TICKS_PER_SECOND);
        nativeTick(hit, Status.POISON, POISON_PERIOD);
        nativeTick(hit, Status.WITHER, WITHER_PERIOD);
        final Bleed bleed = state.bleed;
        if (bleed == null || !target.alive()) return;
        if (hit.tick() >= bleed.next && hit.tick() <= bleed.expiresAt) {
            applyTick(hit, bleed.source, Status.BLEED, bleed.settings.tickDamage(bleed.stacks), bleed.stacks);
            state.bleed = new Bleed(bleed.source, bleed.stacks, (long) hit.tick() + bleed.settings.cadenceTicks(),
                    bleed.expiresAt, bleed.settings);
        }
        // The live timer allows a damage pulse exactly at expiry, then drops every stack.
        if (hit.tick() >= bleed.expiresAt) state.bleed = null;
    }

    private void regenTick(final Hit hit) {
        final FighterState target = hit.defender();
        final var active = target.effects().potions;
        final Potion potion = active.get(Status.REGENERATION);
        if (potion == null || !target.alive() || hit.tick() <= potion.appliedAt) return;
        final long remaining = potion.expiresAt - hit.tick() + 1;
        final int cadence = Math.max(1, 50 >> Math.min(30, potion.level - 1));
        if (remaining > 0 && remaining % cadence == 0) target.heal(1.0);
        if (hit.tick() >= potion.expiresAt) active.remove(Status.REGENERATION);
    }

    private void nativeTick(final Hit hit, final Status status, final int basePeriod) {
        final FighterState target = hit.defender();
        final var active = target.effects().potions;
        final Potion potion = active.get(status);
        if (potion == null || !target.alive() || hit.tick() <= potion.appliedAt) return;
        final long remaining = potion.expiresAt - hit.tick() + 1;
        final int cadence = Math.max(1, basePeriod >> Math.min(30, potion.level - 1));
        // Vanilla uses remaining duration before decrement, not time since application.
        if (remaining > 0 && remaining % cadence == 0 && (status != Status.POISON || target.health() > 1.0)) {
            applyTick(hit, potion.source, status, 1.0, 0);
        }
        if (hit.tick() >= potion.expiresAt) active.remove(status);
    }

    private void applyTick(final Hit hit, final FighterState source, final Status status, final double base,
                           final int bleedStacks) {
        if (!(base > 0.0)) return;
        final FighterState victim = hit.defender();
        final Hit attributed = source == hit.attacker() ? hit : new Hit(hit.trialSeed(), hit.tick(), hit.policy(),
                hit.tuning(), hit.random(), source, victim);
        if ((status == Status.POISON || status == Status.WITHER) && enderWalker(attributed)) {
            hooks.periodic(attributed, status, new Result(0.0, 0.0));
            return;
        }
        // Vanilla: a damage source tagged is_fire (on_fire) is refused while Fire Resistance is active. The burn timer
        // keeps running, so damage resumes if the effect ends first (for example Obsidianshield's piece breaking).
        if (status == Status.FIRE && victim.level(Status.FIRE_RESISTANCE) > 0) {
            hooks.periodic(attributed, status, new Result(0.0, 0.0));
            return;
        }
        final double beforeHp = victim.health();
        final double beforeAbsorption = victim.absorption();
        // The live GearSets listener still processes attributed synthetic Bleed, without any CE procs.
        final Result result = status == Status.BLEED
                ? CombatMath.mitigateMelee(attributed, DamageModifiers.roundDamage(base,
                        DamageMath.adjust(base, source.gearEffects().damageDealtPp(), victim.gearEffects().damageTakenPp())))
                // Vanilla magic, wither and on_fire bypass armor, not Protection, Resistance or absorption.
                : VanillaDamage.mitigate(base, 0.0, 0.0, victim.setup().protection(), 0,
                        false, victim.level(Status.RESISTANCE), beforeAbsorption);
        victim.applyMitigated(result.absorbed(), result.healthLoss());
        final Result landed = new Result(beforeAbsorption - victim.absorption(), beforeHp - victim.health());
        hooks.periodic(attributed, status, landed);
        // A landed Bleed tick pays the other fighter's Blood Lust (BleedTickLandedEvent), after the damage.
        if (status == Status.BLEED && landed.absorbed() + landed.healthLoss() > 0.0) bloodLust(hit, bleedStacks, true);
    }

    private boolean enderWalker(final Hit hit) {
        final FighterState victim = hit.defender();
        final var boots = victim.setup().armor().get(ArmorSlot.FEET);
        if (boots == null) return false;
        final int level = boots.enchants().getOrDefault("Ender Walker", 0);
        if (!procs(hit, "Ender Walker", level)) return false;
        final var t = hit.tuning().enchant("Ender Walker").tuning();
        final var settings = EnderWalkerSettings.validated(t.number("Heal"), t.number("Cooldown-Seconds"), null);
        final State state = victim.effects();
        final long now = hit.tick() * NANOS_PER_TICK;
        final double heal = settings.healAmount(level, state.lastEnderHeal, now, victim.health(), victim.maxHealth());
        if (heal > 0.0) {
            victim.heal(heal);
            state.lastEnderHeal = now;
        }
        return true;
    }
}
