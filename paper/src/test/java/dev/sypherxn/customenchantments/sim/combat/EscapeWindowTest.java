package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rocket Escape and Feign Death: the 2.5 s attack pause and the healing the escaper gets meanwhile. */
class EscapeWindowTest {

    private static final SetupSpace SPACE = BowKit.SETUPS;
    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));

    private static Setup withBoots(final Setup base, final Map<String, Integer> enchants) {
        return base.withPiece(ArmorSlot.FEET, new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants));
    }

    private static Setup wearing(final Setup base, final Map<String, Integer> enchants) {
        Setup result = base;
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants));
        }
        return result;
    }

    private static FighterState fighter(final Setup setup) {
        return new FighterState(setup, SPACE.gearEffects(setup));
    }

    // ---- roster and configuration ----

    @Test
    void rocketEscapeIsInTheRosterOnlyForBootsAtLevelsOneToThree() {
        assertTrue(SetupSpace.roster().contains("Rocket Escape"));
        for (int level = 1; level <= 3; level++) SPACE.validate(withBoots(SWORD, Map.of("Rocket Escape", level)));
        assertThrows(IllegalArgumentException.class, () -> SPACE.validate(withBoots(SWORD, Map.of("Rocket Escape", 4))));
        assertThrows(IllegalArgumentException.class, () -> SPACE.validate(withBoots(SWORD, Map.of("Rocket Escape", 0))));
        final Setup helmet = SWORD.withPiece(ArmorSlot.HEAD,
                new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, Map.of("Rocket Escape", 1)));
        assertThrows(IllegalArgumentException.class, () -> SPACE.validate(helmet));
        assertThrows(IllegalArgumentException.class, () -> SPACE.validate(
                new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Rocket Escape", 1)))));
    }

    @Test
    void theSettingsComeFromEnchantmentsYml() {
        final var settings = EscapeWindow.rocketSettings(TUNING);
        assertEquals(30.0, settings.triggerPp(), EPS);
        assertEquals(List.of(30.0, 25.0, 20.0), settings.cooldownSeconds());
        assertEquals(50, EscapeWindow.PAUSE_TICKS);
        assertEquals(0.2, EscapeWindow.HEAL_PER_TICK, EPS);
    }

    // ---- trigger and cooldown ----

    @Test
    void theTriggerIsAtOrBelowThirtyPercentOfMaxHealthAndNeverForTheDead() {
        final var wearer = fighter(withBoots(SWORD, Map.of("Rocket Escape", 1)));
        BowKit.health(wearer, 6.01);
        assertFalse(new EscapeWindow().rocket(TUNING, wearer, 1, 0));
        BowKit.health(wearer, 6.0);
        final var window = new EscapeWindow();
        assertTrue(window.rocket(TUNING, wearer, 1, 0));
        assertTrue(window.paused(0));
        final var dead = fighter(withBoots(SWORD, Map.of("Rocket Escape", 1)));
        dead.damage(1_000.0);
        assertFalse(new EscapeWindow().rocket(TUNING, dead, 1, 0));
        assertFalse(new EscapeWindow().rocket(TUNING, wearer, 0, 0));
    }

    @Test
    void theCooldownIsPerLevelAndStartsAtAcceptance() {
        final int[] cooldownTicks = {600, 500, 400};
        for (int level = 1; level <= 3; level++) {
            final var wearer = fighter(withBoots(SWORD, Map.of("Rocket Escape", level)));
            BowKit.health(wearer, 3.0);
            final var window = new EscapeWindow();
            assertTrue(window.rocket(TUNING, wearer, level, 100));
            assertFalse(window.rocket(TUNING, wearer, level, 100 + cooldownTicks[level - 1] - 1), "level " + level);
            assertTrue(window.rocket(TUNING, wearer, level, 100 + cooldownTicks[level - 1]), "level " + level);
        }
    }

    @Test
    void aMeleeHitAtTheThresholdLaunchesBeforeDamageAndAHealthierWearerDoesNot() {
        final var attacker = fighter(SWORD);
        final var low = fighter(withBoots(SWORD, Map.of("Rocket Escape", 2)));
        BowKit.health(low, 6.0);
        final var healthy = fighter(withBoots(SWORD, Map.of("Rocket Escape", 2)));
        BowKit.health(healthy, 6.5);
        // Hits are zeroed at the monitor stage so both wearers survive and the cooldown can be observed.
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override public double monitor(final Hit hit, final double base, final double captured) { return 0.0; }
        }, hit -> 99);
        resolver.resolve(hit(attacker, low, 40));
        resolver.resolve(hit(attacker, healthy, 40));
        assertEquals(90L, low.escape().pausedUntil());
        assertTrue(low.escape().paused(40) && low.escape().paused(89) && !low.escape().paused(90));
        assertEquals(Long.MIN_VALUE, healthy.escape().pausedUntil());
        // Cooldown: a second hit at 25 s per level II does not restart it.
        resolver.resolve(hit(attacker, low, 60));
        assertEquals(90L, low.escape().pausedUntil());
    }

    @Test
    void arrowsNeverTriggerRocketEscapeBecauseThePluginsArmorLoopSkipsThem() {
        final var probe = new BowKit.Probe();
        final var shooter = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var wearer = BowKit.fighter(withBoots(BowKit.bow(0, Map.of()), Map.of("Rocket Escape", 3)));
        BowKit.health(wearer, 4.0);
        probe.land(BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT), shooter, wearer, 4, BowKit.fullShot(false));
        assertEquals(Long.MIN_VALUE, wearer.escape().pausedUntil());
    }

    // ---- the pause window itself ----

    @Test
    void thePauseCoversFiftyTicksAndAnotherProcExtendsItToTheLaterEnd() {
        final var window = new EscapeWindow();
        window.start(100);
        assertFalse(window.paused(99));
        assertTrue(window.paused(100) && window.paused(149));
        assertFalse(window.paused(150));
        window.start(120);
        assertEquals(170L, window.pausedUntil());
        window.start(110); // an earlier-ending proc never shortens it
        assertEquals(170L, window.pausedUntil());
        window.start(300); // a later, separate window starts fresh
        assertEquals(350L, window.pausedUntil());
    }

    @Test
    void theEscaperHealsFourHpPerSecondForTheWindowCappedAtMaxHealthAndNobodyElseDoes() {
        final var escaper = fighter(SWORD);
        final var bystander = fighter(SWORD);
        escaper.damage(15.0); // 5 HP left
        bystander.damage(15.0);
        escaper.advanceTo(0);
        escaper.escape().start(0);
        for (int tick = 1; tick <= 25; tick++) {
            escaper.advanceTo(tick);
            bystander.advanceTo(tick);
        }
        assertEquals(10.0, escaper.health(), EPS); // 25 ticks x 0.2
        assertEquals(5.0, bystander.health(), EPS);
        for (int tick = 26; tick <= 50; tick++) escaper.advanceTo(tick);
        assertEquals(15.0, escaper.health(), EPS); // 10 HP over the 2.5 s window
        escaper.advanceTo(51);
        assertEquals(15.0, escaper.health(), EPS); // nothing after it ends

        final var nearlyFull = fighter(SWORD);
        nearlyFull.damage(1.0);
        nearlyFull.escape().start(0);
        for (int tick = 1; tick <= 50; tick++) nearlyFull.advanceTo(tick);
        assertEquals(20.0, nearlyFull.health(), EPS); // capped at max health

        final var dead = fighter(SWORD);
        dead.damage(1_000.0);
        dead.escape().start(0);
        for (int tick = 1; tick <= 50; tick++) dead.advanceTo(tick);
        assertFalse(dead.alive());
    }

    // ---- Feign Death ----

    @Test
    void feignDeathStartsThePauseAndHealButKeepsItsOwnHiddenTimer() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(wearing(SWORD, Map.of("Feign Death", 4)));
        BowKit.health(wearer, 5.5);
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {}, hit -> 99, hit -> 0.0);
        resolver.resolve(hit(attacker, wearer, 200));
        assertEquals(5.5, wearer.health(), EPS); // the hit was cancelled
        assertEquals(250L, wearer.escape().pausedUntil());
        assertTrue(resolver.hidden(wearer));
        for (int tick = 201; tick <= 260; tick++) wearer.advanceTo(tick);
        assertFalse(wearer.escape().paused(260)); // the pause is over after 2.5 s
        assertTrue(resolver.hidden(wearer)); // hidden lasts 6 s from the proc and ends as before
        assertEquals(15.5, wearer.health(), EPS); // 50 ticks x 0.2 HP
        wearer.advanceTo(200 + 120);
        assertFalse(resolver.hidden(wearer));
    }

    @Test
    void feignDeathAgainstAnArrowAlsoPausesAndHeals() {
        final var probe = new BowKit.Probe();
        final var shooter = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var wearer = BowKit.fighter(wearing(BowKit.bow(0, Map.of()), Map.of("Feign Death", 4)));
        BowKit.health(wearer, 5.5);
        probe.land(BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT), shooter, wearer, 30, BowKit.fullShot(false));
        assertEquals(5.5, wearer.health(), EPS);
        assertEquals(80L, wearer.escape().pausedUntil());
        for (int tick = 31; tick <= 80; tick++) wearer.advanceTo(tick);
        assertEquals(15.5, wearer.health(), EPS);
        assertEquals(20.0, shooter.health(), EPS);
    }

    // ---- inside a duel ----

    /** Starts one escape window on a chosen fighter at tick 0 of each trial, then plays the real melee lanes. */
    private static final class Escaper implements HitResolver {
        final MeleeResolver melee = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override public void periodic(final Hit hit, final Status status,
                                           final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
                periodicTicks.add(hit.tick());
            }
            @Override public double monitor(final Hit hit, final double base, final double captured) { return 0.0; }
        });
        final List<Integer> attackTicks = new ArrayList<>();
        final List<Integer> periodicTicks = new ArrayList<>();
        final Set<Long> started = new HashSet<>();
        final Map<Long, FighterState> escapers = new java.util.HashMap<>();
        int ticks;

        @Override public void tick(final Hit hit) {
            ticks++;
            melee.tick(hit);
        }

        @Override public void resolve(final Hit hit) {
            attackTicks.add(hit.tick());
            if (started.add(hit.trialSeed())) {
                // Alternate who escapes so both directions are covered; also set the other fighter on fire.
                final boolean attackerEscapes = (started.size() & 1) == 0;
                final FighterState escaper = attackerEscapes ? hit.attacker() : hit.defender();
                final FighterState other = attackerEscapes ? hit.defender() : hit.attacker();
                escapers.put(hit.trialSeed(), escaper);
                escaper.escape().start(hit.tick());
                new MeleeEffects(melee0(), h -> 99).applyFire(escaper, other, 200, hit.tick(), false);
            }
            melee.resolve(hit);
        }

        private MeleeResolver.Hooks melee0() { return new MeleeResolver.Hooks() {}; }
    }

    @Test
    void anEscapePausesAttackWindowsForBothSidesButDotsKeepTicking() {
        final var resolver = new Escaper();
        final var policy = new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 100, 4);
        final var rate = new Matchup(TUNING, policy, resolver).run(SWORD, new Setup(new Weapon(WeaponType.DIAMOND_AXE)), 8, 3L);
        assertEquals(8, rate.draws());
        // Windows 10..40 are skipped; the first attack after the opener is at tick 50.
        final List<Integer> perTrial = resolver.attackTicks;
        assertEquals(8 * 6, perTrial.size());
        for (int trial = 0; trial < 8; trial++) {
            assertEquals(List.of(0, 50, 60, 70, 80, 90), perTrial.subList(trial * 6, trial * 6 + 6));
        }
        // Both fighters tick on every one of the 100 ticks of every trial.
        assertEquals(8 * 100 * 2, resolver.ticks);
        // Fire pulses (once a second) kept landing inside the paused stretch (ticks 10..49).
        assertTrue(resolver.periodicTicks.stream().anyMatch(tick -> tick >= 10 && tick < 50));
    }

    @Test
    void arrowsAlreadyDrawnKeepFlyingWhileNewWindowsAreSkipped() {
        final List<Integer> releases = new ArrayList<>();
        final List<Integer> impacts = new ArrayList<>();
        final var bow = new BowResolver(new BowResolver.Hooks() {
            @Override public void arrowReleased(final Hit hit, final BowShot shot) { releases.add(hit.tick()); }
            @Override public void arrowImpacted(final Hit hit, final BowShot shot) { impacts.add(hit.tick()); }
        });
        final Set<Long> escaped = new HashSet<>();
        final HitResolver wrapper = new HitResolver() {
            @Override public void tick(final Hit hit) {
                if (hit.tick() == 5 && escaped.add(hit.trialSeed())) hit.defender().escape().start(5);
                bow.tick(hit);
            }
            @Override public void resolve(final Hit hit) { bow.resolve(hit); }
        };
        final var policy = new DuelPolicy(Stance.STANDING,
                new BowPolicy(10.0, 25, 20, 5, AimMode.HEAD, MainArrowHit.MISS), 130, 4);
        final Setup plain = new Setup(new Weapon(WeaponType.BOW));
        new Matchup(TUNING, policy, wrapper).run(plain, plain, 1, 4L);
        // The draw begun at tick 0 releases at 25 and lands at 29 inside the pause (5..54); windows 25 and 50
        // draw nothing; the window at 75 draws again and releases at 100, landing at 104.
        assertEquals(List.of(25, 100, 125), releases);
        assertEquals(List.of(29, 104, 129), impacts);
    }

    @Test
    void whenNobodyEscapesEveryWindowStillHasOneAttacker() {
        final List<Integer> ticks = new ArrayList<>();
        final HitResolver plain = new HitResolver() {
            @Override public void resolve(final Hit hit) { ticks.add(hit.tick()); }
        };
        new Matchup(TUNING, new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 100, 4), plain)
                .run(SWORD, new Setup(new Weapon(WeaponType.DIAMOND_AXE)), 3, 1L);
        assertEquals(30, ticks.size());
        assertEquals(List.of(0, 10, 20, 30, 40, 50, 60, 70, 80, 90), ticks.subList(0, 10));
    }

    @Test
    void aRealDuelWithRocketEscapeAndFeignShowsFiveWindowGapsAndStillResolves() {
        final Setup runner = withBoots(wearing(SWORD, Map.of("Feign Death", 4)), Map.of("Rocket Escape", 3));
        final Setup hitter = new Setup(new Weapon(WeaponType.NETHERITE_AXE, 5, Map.of()));
        final List<Integer> ticks = new ArrayList<>();
        final List<Long> trials = new ArrayList<>();
        final MeleeResolver melee = new MeleeResolver();
        final HitResolver recorder = new HitResolver() {
            @Override public void tick(final Hit hit) { melee.tick(hit); }
            @Override public void resolve(final Hit hit) {
                ticks.add(hit.tick());
                trials.add(hit.trialSeed());
                melee.resolve(hit);
            }
        };
        final var match = new Matchup(TUNING, DuelPolicy.DEFAULT, recorder);
        final WinRate rate = match.run(runner, hitter, 200, 5L);
        assertEquals(200, rate.winsA() + rate.winsB() + rate.draws());
        int fiveWindowGaps = 0;
        for (int i = 1; i < ticks.size(); i++) {
            if (!trials.get(i).equals(trials.get(i - 1))) continue;
            final int gap = ticks.get(i) - ticks.get(i - 1);
            assertTrue(gap == 10 || gap >= 50, "gap " + gap);
            if (gap == 50) fiveWindowGaps++;
        }
        assertTrue(fiveWindowGaps > 20, "escapes should pause fights, saw " + fiveWindowGaps);
        assertEquals(rate, new Matchup(TUNING, DuelPolicy.DEFAULT, new CombatResolver()).run(runner, hitter, 200, 5L));
    }

    private static Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        attacker.advanceTo(tick);
        defender.advanceTo(tick);
        return BowKit.hit(DuelPolicy.DEFAULT, attacker, defender, tick);
    }
}
