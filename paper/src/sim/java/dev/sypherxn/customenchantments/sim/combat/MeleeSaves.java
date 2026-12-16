package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.AngelicSettings;
import dev.sypherxn.customenchantments.paper.api.utils.BlockSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.paper.api.utils.FeignDeathSettings;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings.Bulwark;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings.LastStand;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings.Undying;
import dev.sypherxn.customenchantments.paper.api.utils.InversionSettings;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType.Kind;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import dev.sypherxn.customenchantments.sim.data.SimTuning.Values;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;

/** Save checkpoints and trial-local cooldowns; a new FighterState has no prior claims. */
final class MeleeSaves {

    private static final int TICKS_PER_SECOND = 20;
    private static final ArmorSlot[] ARMOR_SLOTS = ArmorSlot.values();
    private static final Result ZERO = new Result(0.0, 0.0);

    private enum Cooldown { INVERSION, BULWARK, FEIGN, LAST_STAND, UNDYING }

    private static final class State {
        final Map<Cooldown, Long> readyAt = new EnumMap<>(Cooldown.class);
        long hiddenUntil;
        int feignLevel;
        int feignHits;

        boolean ready(final Cooldown cd, final int tick) { return tick >= readyAt.getOrDefault(cd, 0L); }

        void claim(final Cooldown cd, final int tick, final long durationTicks) {
            readyAt.put(cd, tick + durationTicks);
        }
    }

    private final Map<FighterState, State> states = Collections.synchronizedMap(new WeakHashMap<>());

    boolean hidden(final FighterState fighter) {
        final State state = states.get(fighter);
        return state != null && fighter.alive() && fighter.tick() < state.hiddenUntil;
    }

    private State state(final FighterState fighter) {
        return states.computeIfAbsent(fighter, ignored -> new State());
    }

    Attempt begin(final Hit hit, final ToIntFunction<Hit> roll, final ToDoubleFunction<Hit> combinedRoll) {
        return new Attempt(hit, roll, combinedRoll);
    }

    record Outcome(double base, Result damage, boolean cancelled) {}

    final class Attempt {
        private final Hit hit;
        private final FighterState defender;
        private final ToIntFunction<Hit> roll;
        private final ToDoubleFunction<Hit> combinedRoll;
        private double reflection;
        private long bulwarkTicks = -1;
        private boolean retryFeign;
        private Flush flush;

        private Attempt(final Hit hit, final ToIntFunction<Hit> roll, final ToDoubleFunction<Hit> combinedRoll) {
            this.hit = hit;
            this.defender = hit.defender();
            this.roll = roll;
            this.combinedRoll = combinedRoll;
        }

        private Values tuning(final String name) { return hit.tuning().enchant(name).tuning(); }
        private boolean procs(final String name, final int level) { return MeleeLanes.procs(hit, name, level, roll); }
        private int chest(final String name) { return chestLevel(hit.tuning(), defender, name); }
        private State state() { return MeleeSaves.this.state(defender); }

        void refreshCurse() {
            MeleeEffects.curse(hit, hit.attacker(), true);
            MeleeEffects.curse(hit, defender, true);
        }

        double bulwark(final double base) {
            final int level = chest("Bulwark");
            if (level == 0 || !state().ready(Cooldown.BULWARK, hit.tick())) return base;
            final double finalDamage = CombatMath.mitigateMelee(hit, base).healthLoss();
            if (!(finalDamage > 0.0)) return base;
            final var t = tuning("Bulwark");
            final var settings = new Bulwark(t.number("Base-Absorb-PP"), t.number("Absorb-Per-Level-PP"),
                    t.number("Max-Absorb-PP"), t.integer("Cooldown-Seconds", 0, 600));
            final double cut = settings.absorb(level);
            if (cut <= 0.0 || !procs("Bulwark", level)) return base;

            bulwarkTicks = ticks(settings.cooldownSeconds());
            return CombatMath.baseForFinal(hit, base, finalDamage * (1.0 - cut));
        }

        boolean negate(final double base) {
            if (!(base > 0.0) || defender.setup().weapon().type().kind() != Kind.SWORD) return false;
            final var levels = defender.setup().weapon().enchants();
            final int block = levels.getOrDefault("Block", 0);
            if (procs("Block", block)) {
                final var t = tuning("Block");
                reflection = new BlockSettings(t.number("Level-I"), t.number("Level-II"), t.number("Level-III"))
                        .reflectAmount(block, base);
                return true;
            }

            final int inversion = levels.getOrDefault("Inversion", 0);
            if (inversion == 0 || !(CombatMath.mitigateMelee(hit, base).healthLoss() > 0.0)
                    || !state().ready(Cooldown.INVERSION, hit.tick()) || !procs("Inversion", inversion)) return false;
            final var t = tuning("Inversion");
            final var settings = new InversionSettings(t.numbers("Heal"), t.number("Cooldown-Seconds"));
            state().claim(Cooldown.INVERSION, hit.tick(), (settings.cooldownMillis() + 49L) / 50L);
            defender.heal(settings.heal(inversion));
            return true;
        }

        void resolveReflection() {
            if (!(reflection > 0.0) || !hit.attacker().alive()) return;
            // Synthetic reflection goes through vanilla defenses, never back through the CE hit lanes.
            final Hit reversed = new Hit(hit.trialSeed(), hit.tick(), hit.policy(), hit.tuning(), hit.random(),
                    defender, hit.attacker());
            final Result damage = CombatMath.mitigateMelee(reversed, reflection);
            hit.attacker().applyMitigated(damage.absorbed(), damage.healthLoss());
        }

        /** The legacy test is inclusive on 0–99: shipped 5/7/9 thresholds give 6/8/10% per piece. */
        boolean dodge(final int level) { return procs("Dodge", level); }

        boolean deathGod(final int level, final double base) {
            if (level == 0 || CombatMath.mitigateMelee(hit, base).healthLoss() < defender.health()
                    || !procs("Death God", level)) return false;
            defender.restore(defender.maxHealth());
            return true;
        }

        boolean feign(final double base, final boolean highest) {
            final var enchant = hit.tuning().enchant("Feign Death");
            if (!enchant.enabled()) return false;
            final var armor = defender.setup().armor();
            int strongest = 0;
            for (final var piece : armor.values()) strongest = Math.max(strongest, piece.enchants().getOrDefault("Feign Death", 0));
            if (strongest == 0) return false;

            final State state = state();
            if (hit.tick() < state.hiddenUntil || !state.ready(Cooldown.FEIGN, hit.tick())) return false;
            final var t = enchant.tuning();
            final var settings = new FeignDeathSettings(t.number("Health-PP"), t.number("Duration-Seconds"),
                    t.number("Cooldown-Seconds"));
            final double finalDamage = mitigate(base).healthLoss();
            if (!settings.triggers(defender.health() - finalDamage, defender.maxHealth())) {
                retryFeign = highest;
                return false;
            }
            if (!(finalDamage > 0.0)) return false;

            final double[] chances = new double[armor.size()];
            int count = 0;
            for (int i = ARMOR_SLOTS.length - 1; i >= 0; i--) {
                final var piece = armor.get(ARMOR_SLOTS[i]);
                if (piece == null) continue;
                final int level = piece.enchants().getOrDefault("Feign Death", 0);
                if (level > 0) chances[count++] = AngelicSettings.procChancePp(enchant.chanceBase(), enchant.chanceIncrease(), level);
            }
            if (combinedRoll.applyAsDouble(hit) >= AngelicSettings.combinedChance(Arrays.copyOf(chances, count))) return false;

            // The threshold is projected HP. Cancelling preserves the actual pre-hit HP.
            state.claim(Cooldown.FEIGN, hit.tick(), ticks(settings.cooldownSeconds()));
            state.hiddenUntil = hit.tick() + settings.durationTicks();
            state.feignLevel = strongest;
            state.feignHits = 0;
            // The 6 s hidden state keeps its own timer and hit counter; the fight pause and heal last
            // EscapeWindow.PAUSE_TICKS (2.5 s) from the proc, so hidden usually outlives the pause.
            defender.escape().start(hit.tick());
            return true;
        }

        void lastStand(final double base) {
            final int level = chest("Last Stand");
            if (level == 0 || !state().ready(Cooldown.LAST_STAND, hit.tick())) return;
            final double finalDamage = CombatMath.mitigateMelee(hit, base).healthLoss();
            if (!(finalDamage > 0.0)) return;
            final var t = tuning("Last Stand");
            final var settings = new LastStand(t.number("Trigger-Percent"), t.integer("Cooldown-Seconds", 0, 600),
                    t.integer("Absorption-Seconds", 1, 120), t.integer("Absorption-Amplifier", 0, 255),
                    t.integer("Resistance-Seconds", 1, 120), t.integer("Resistance-Amplifier", 0, 255));
            if (!settings.triggers(defender.health() - finalDamage, defender.maxHealth()) || !procs("Last Stand", level)) return;

            state().claim(Cooldown.LAST_STAND, hit.tick(), ticks(settings.cooldownSeconds()));
            flush = new Flush(base, deltas(defender, base, hit.attacker().setup().bow()), hit.attacker().setup().bow());
            defender.applyStatus(Status.ABSORPTION, settings.absorptionAmplifier() + 1,
                    settings.absorptionSeconds() * TICKS_PER_SECOND);
            defender.applyStatus(Status.RESISTANCE, settings.resistanceAmplifier() + 1,
                    settings.resistanceSeconds() * TICKS_PER_SECOND);
        }

        double roundingBase(final double original) { return flush == null ? original : flush.base; }

        private Result mitigate(final double base) {
            if (!(base > 0.0)) return ZERO;
            return flush == null ? CombatMath.mitigateMelee(hit, base) : flush.mitigate(defender, base);
        }

        double finalHpLoss(final double base) { return mitigate(base).healthLoss(); }

        Outcome monitor(final double base) {
            if (!defender.alive() || !hit.attacker().alive()) return new Outcome(0.0, ZERO, true);
            final Result damage = mitigate(base);
            if (retryFeign && feign(base, false)) return new Outcome(0.0, ZERO, true);

            // This is the live resolution order: Feign retry, Bulwark claim, then Undying.
            if (bulwarkTicks >= 0 && damage.healthLoss() > 0.0) state().claim(Cooldown.BULWARK, hit.tick(), bulwarkTicks);
            final int level = chest("Undying");
            if (level == 0 || !state().ready(Cooldown.UNDYING, hit.tick()) || damage.healthLoss() < defender.health()) {
                return new Outcome(base, damage, false);
            }
            final var t = tuning("Undying");
            final var settings = new Undying(t.number("Leave-Health-HP", 0.5, 20.0), t.integer("Cooldown-Seconds", 0, 3600));
            if (!settings.saves(defender.health(), damage.healthLoss()) || !procs("Undying", level)) {
                return new Outcome(base, damage, false);
            }

            final double after = settings.damageAfterSave(defender.health());
            final double retargeted = DamageModifiers.baseForFinal(base, after, value -> mitigate(value).healthLoss());
            if (after == 0.0 && defender.health() < settings.leaveHealthHp()) {
                defender.restore(settings.leaveHealthHp() - defender.health());
            }
            state().claim(Cooldown.UNDYING, hit.tick(), ticks(settings.cooldownSeconds()));
            return new Outcome(retargeted, mitigate(retargeted), false);
        }

        void resolved(final double finalDamage) {
            final State attacker = states.get(hit.attacker());
            if (finalDamage > 0.0 && attacker != null && hit.tick() < attacker.hiddenUntil
                    && FeignDeathSettings.endsAfter(attacker.feignLevel, ++attacker.feignHits)) {
                attacker.hiddenUntil = 0;
            }
            MeleeEffects.curse(hit, hit.attacker(), false);
            MeleeEffects.curse(hit, defender, false);
        }
    }

    private static long ticks(final double seconds) { return (long) Math.ceil(seconds * TICKS_PER_SECOND); }

    private static int chestLevel(final SimTuning tuning, final FighterState fighter, final String name) {
        final var chest = fighter.setup().armor().get(ArmorSlot.CHEST);
        if (chest == null) return 0;
        final int level = chest.enchants().getOrDefault(name, 0);
        return level > 0 && tuning.enchant(name).enabled() ? level : 0;
    }

    private record Deltas(double afterArmor, double resistance, double protection, double absorbed) {}

    private static Deltas deltas(final FighterState defender, final double base, final boolean arrow) {
        final var target = defender.setup();
        final double armor = target.armorPoints();
        final double toughness = target.toughness();
        final int resistance = defender.level(Status.RESISTANCE);
        final double afterArmor = VanillaDamage.mitigate(base, armor, toughness, 0, 0, arrow, 0, 0.0).healthLoss();
        final double afterResist = VanillaDamage.mitigate(base, armor, toughness, 0, 0, arrow, resistance, 0.0).healthLoss();
        final Result result = VanillaDamage.mitigate(base, armor, toughness, target.protection(),
                target.projectileProtection(), arrow, resistance, defender.absorption());
        return new Deltas(afterArmor, afterResist - afterArmor, result.healthLoss() + result.absorbed() - afterResist,
                result.absorbed());
    }

    private record Flush(double base, Deltas saved, boolean arrow) {
        Result mitigate(final FighterState defender, final double nextBase) {
            // Paper keeps the flushed event deltas. A later setDamage adds the difference between
            // modifier functions evaluated at the new and old bases, both using current effects.
            final Deltas reference = deltas(defender, base, arrow);
            final Deltas next = deltas(defender, nextBase, arrow);
            final double resistance = Math.min(0.0, saved.resistance + (next.resistance - reference.resistance));
            final double protection = Math.min(0.0, saved.protection + (next.protection - reference.protection));
            final double absorbed = Math.max(0.0, saved.absorbed + (next.absorbed - reference.absorbed));
            return new Result(absorbed, Math.max(0.0, next.afterArmor + resistance + protection - absorbed));
        }
    }
}
