package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** Shared deterministic harness for the bow tests: scripted rolls, lane traces and arrow lifecycle logs. */
final class BowKit {

    static final double EPS = 1e-8;
    static final SimTuning TUNING = load();
    static final SetupSpace SETUPS = new SetupSpace(TUNING);

    private BowKit() {}

    private static SimTuning load() {
        try {
            return SimTuning.load(Path.of("src/main/resources"));
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static Setup bow(final int power, final Map<String, Integer> enchants) {
        return new Setup(new Weapon(WeaponType.BOW, power, enchants));
    }

    static Setup flameBow(final int power, final int flame, final Map<String, Integer> enchants) {
        return new Setup(new Weapon(WeaponType.BOW, power, 0, flame, enchants));
    }

    static ArmorPiece armor(final Map<String, Integer> enchants) {
        return new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants);
    }

    static ArmorPiece armor(final int protection, final int projectile, final Map<String, Integer> enchants) {
        return new ArmorPiece(ArmorMaterial.DIAMOND, protection, projectile, enchants);
    }

    static FighterState fighter(final Setup setup) {
        return new FighterState(SETUPS.validate(setup), SETUPS.gearEffects(setup));
    }

    static void health(final FighterState fighter, final double health) {
        if (health < fighter.health()) fighter.damage(fighter.health() - health + fighter.absorption());
        else fighter.heal(health - fighter.health());
    }

    static DuelPolicy policy(final AimMode aim, final MainArrowHit mainHit) {
        return new DuelPolicy(DuelPolicy.Stance.STANDING, new BowPolicy(10.0, 25, 20, 5, aim, mainHit), 1200);
    }

    static DuelPolicy policy(final double range, final int interval, final int fullDraw, final AimMode aim) {
        return new DuelPolicy(DuelPolicy.Stance.STANDING,
                new BowPolicy(range, interval, fullDraw, 0, aim, MainArrowHit.ALWAYS_HIT), 1200);
    }

    static Hit hit(final DuelPolicy policy, final FighterState attacker, final FighterState defender, final int tick) {
        return hit(TUNING, policy, attacker, defender, tick);
    }

    static Hit hit(final SimTuning tuning, final DuelPolicy policy, final FighterState attacker,
                   final FighterState defender, final int tick) {
        return new Hit(1L, tick, policy, tuning, new SplittableRandom(1L), attacker, defender);
    }

    /** Shipped tuning with one changed value in one resource file, in a throwaway directory. */
    static SimTuning withConfig(final Path dir, final String file, final String from, final String to)
            throws java.io.IOException {
        final Path resources = Path.of("src/main/resources");
        for (final String name : List.of("Enchantments.yml", "sets.yml", "strength.yml", "config.yml")) {
            final String text = java.nio.file.Files.readString(resources.resolve(name));
            if (name.equals(file)) {
                if (!text.contains(from)) throw new IllegalStateException(file + " has no '" + from + "'");
                java.nio.file.Files.writeString(dir.resolve(name), text.replace(from, to));
            } else {
                java.nio.file.Files.writeString(dir.resolve(name), text);
            }
        }
        return SimTuning.load(dir);
    }

    /** A fully drawn, held, aimed, landing arrow. */
    static BowShot fullShot(final boolean headshot) {
        return new BowShot(1.0, 1.0, 1.25, true, false, 0, 10.0, 4, headshot ? 1.0 : 0.5, headshot, true, false);
    }

    /** Scripted proc/aim rolls; an empty queue falls back to the given value. */
    static final class Probe implements BowResolver.Hooks {
        final ArrayDeque<Integer> integers = new ArrayDeque<>();
        final ArrayDeque<Double> doubles = new ArrayDeque<>();
        final Map<BowResolver.Lane, Double> trace = new EnumMap<>(BowResolver.Lane.class);
        final List<BowResolver.Lane> order = new ArrayList<>();
        final List<String> retaliation = new ArrayList<>();
        final List<Integer> releaseTicks = new ArrayList<>();
        final List<Integer> impactTicks = new ArrayList<>();
        final List<BowShot> released = new ArrayList<>();
        int fallbackInt = 99;
        double fallbackDouble = 0.0;
        int intDraws;
        int doubleDraws;
        final BowResolver resolver = new BowResolver(this, ignored -> {
            intDraws++;
            return integers.isEmpty() ? fallbackInt : integers.remove();
        }, ignored -> {
            doubleDraws++;
            return doubles.isEmpty() ? fallbackDouble : doubles.remove();
        });

        void ints(final int... rolls) { for (final int roll : rolls) integers.add(roll); }

        void doubles(final double... rolls) { for (final double roll : rolls) doubles.add(roll); }

        double at(final BowResolver.Lane lane) { return trace.get(lane); }

        void land(final DuelPolicy policy, final FighterState attacker, final FighterState defender, final int tick,
                  final BowShot shot) {
            land(TUNING, policy, attacker, defender, tick, shot);
        }

        void land(final SimTuning tuning, final DuelPolicy policy, final FighterState attacker,
                  final FighterState defender, final int tick, final BowShot shot) {
            order.clear();
            trace.clear();
            attacker.advanceTo(tick);
            defender.advanceTo(tick);
            resolver.resolveArrowHit(BowKit.hit(tuning, policy, attacker, defender, tick), shot);
        }

        @Override public void bowTrace(final Hit hit, final BowResolver.Lane lane, final double value) {
            trace.put(lane, value);
            order.add(lane);
        }

        final List<FighterState> periodicSources = new ArrayList<>();
        final List<FighterState.Status> periodicStatuses = new ArrayList<>();

        @Override public void periodic(final Hit hit, final FighterState.Status status,
                                       final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
            periodicSources.add(hit.attacker());
            periodicStatuses.add(status);
        }

        @Override public void arrowReleased(final Hit hit, final BowShot shot) {
            releaseTicks.add(hit.tick());
            released.add(shot);
        }

        @Override public void arrowImpacted(final Hit hit, final BowShot shot) {
            impactTicks.add(hit.tick());
        }

        @Override public void retaliation(final Hit hit, final String effect,
                                          final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
            retaliation.add(effect);
        }
    }
}
