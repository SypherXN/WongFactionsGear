package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeSet;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Random side selection per attack window, with a cap on consecutive attacks by one side. */
class ComboWindowsTest {

    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private static final Setup AXE = new Setup(new Weapon(WeaponType.DIAMOND_AXE));

    private record Attack(long trial, int tick, Setup attacker) {}

    /** Records every attack window and every per-tick call without ever damaging anyone. */
    private static final class Recorder implements HitResolver {
        final List<Attack> attacks = new ArrayList<>();
        final Map<String, Integer> ticksPerFighter = new LinkedHashMap<>();

        @Override public void resolve(final Hit hit) {
            attacks.add(new Attack(hit.trialSeed(), hit.tick(), hit.attacker().setup()));
        }

        @Override public void tick(final Hit hit) {
            ticksPerFighter.merge(hit.tick() + ":" + hit.defender().setup().weapon().type(), 1, Integer::sum);
        }

        /** Consecutive-run lengths of the attacking side within each trial, in order. */
        List<Integer> runLengths() {
            final List<Integer> runs = new ArrayList<>();
            long trial = Long.MIN_VALUE;
            Setup side = null;
            int length = 0;
            for (final Attack attack : attacks) {
                if (attack.trial != trial || !attack.attacker.equals(side)) {
                    if (length > 0) runs.add(length);
                    length = 0;
                    trial = attack.trial;
                    side = attack.attacker;
                }
                length++;
            }
            if (length > 0) runs.add(length);
            return runs;
        }
    }

    private static DuelPolicy melee(final int maxCombo, final int ticks) {
        return new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), ticks, maxCombo);
    }

    private static Recorder play(final DuelPolicy policy, final int trials, final long seed) {
        final var recorder = new Recorder();
        new Matchup(TUNING, policy, recorder).run(SWORD, AXE, trials, seed);
        return recorder;
    }

    // ---- the selector itself ----

    @Test
    void theSelectorNeverExceedsTheCapAndProducesEveryStreakLength() {
        for (int cap = 1; cap <= 4; cap++) {
            final var windows = new AttackWindows(cap);
            final var random = new SplittableRandom(99L + cap);
            final var lengths = new TreeSet<Integer>();
            boolean previous = false;
            int run = 0;
            for (int i = 0; i < 20_000; i++) {
                final boolean lead = windows.leadAttacks(random);
                run = i > 0 && lead == previous ? run + 1 : 1;
                previous = lead;
                assertTrue(run <= cap, "cap " + cap + " exceeded at " + i);
                assertEquals(run, windows.streak());
                if (i > 0) lengths.add(run);
            }
            final var expected = new TreeSet<Integer>();
            for (int length = 1; length <= cap; length++) expected.add(length);
            assertEquals(expected, lengths, "cap " + cap);
        }
    }

    @Test
    void theSelectorForcesTheOtherSideAfterTheCapAndRoughlySplitsEvenly() {
        final var windows = new AttackWindows(4);
        // A random source that always asks for the same side still gets cut off after four windows.
        final List<Boolean> picks = new ArrayList<>();
        for (int i = 0; i < 9; i++) picks.add(windows.leadAttacks(() -> true));
        assertEquals(List.of(true, true, true, true, false, true, true, true, true), picks);

        final var balanced = new AttackWindows(4);
        final var random = new SplittableRandom(5L);
        int lead = 0;
        for (int i = 0; i < 20_000; i++) if (balanced.leadAttacks(random)) lead++;
        assertEquals(0.5, lead / 20_000.0, 0.02);
    }

    @Test
    void aCapOfOneAlternatesStrictly() {
        final var windows = new AttackWindows(1);
        final var random = new SplittableRandom(3L);
        boolean previous = windows.leadAttacks(random);
        for (int i = 0; i < 200; i++) {
            final boolean lead = windows.leadAttacks(random);
            assertNotEquals(previous, lead);
            previous = lead;
        }
    }

    // ---- inside a real duel ----

    @Test
    void onlyOneSideAttacksPerWindowOnTheTenTickCadenceWhileBothTickEveryTick() {
        final Recorder recorder = play(melee(4, 100), 30, 11L);
        assertEquals(300, recorder.attacks.size()); // 10 windows x 30 trials, never 20
        final var seen = new java.util.HashSet<String>();
        for (final Attack attack : recorder.attacks) {
            assertEquals(0, attack.tick % 10);
            assertTrue(seen.add(attack.trial + ":" + attack.tick), "two attacks in one window");
        }
        // The per-tick hooks run for both fighters on all 100 ticks of all 30 trials.
        assertEquals(100 * 2, recorder.ticksPerFighter.size());
        for (final int count : recorder.ticksPerFighter.values()) assertEquals(30, count);
    }

    @Test
    void streaksNeverExceedTheConfiguredMaximumAndLongerOnesAppearWhenAllowed() {
        for (int limit = 1; limit <= 4; limit++) {
            final int cap = limit;
            final List<Integer> runs = play(melee(cap, 400), 60, 21L).runLengths();
            assertEquals(cap, runs.stream().mapToInt(Integer::intValue).max().orElseThrow(), "cap " + cap);
            assertTrue(runs.stream().allMatch(run -> run >= 1 && run <= cap), "cap " + cap);
        }
        final List<Integer> byDefault = play(DuelPolicy.DEFAULT, 40, 5L).runLengths();
        assertEquals(DuelPolicy.DEFAULT_MAX_COMBO, DuelPolicy.DEFAULT.maxCombo());
        assertTrue(byDefault.stream().filter(run -> run >= 2).count() > 5, "combos of two or more occur");
        assertTrue(byDefault.contains(4) || play(melee(4, 400), 60, 5L).runLengths().contains(4));
    }

    @Test
    void aCapOfOneAlternatesTheAttackingSideInEveryDuel() {
        final Recorder recorder = play(melee(1, 400), 20, 8L);
        assertTrue(recorder.runLengths().stream().allMatch(run -> run == 1));
        assertEquals(20 * 40, recorder.attacks.size());
    }

    @Test
    void comboStateStartsFreshInEveryTrial() {
        // One window per trial: if the streak leaked between trials, a cap of one would force
        // the first attacker of each trial to differ from the previous trial's attacker.
        final Recorder recorder = play(melee(1, 10), 200, 13L);
        assertEquals(200, recorder.attacks.size());
        int repeats = 0;
        for (int i = 1; i < recorder.attacks.size(); i++) {
            if (recorder.attacks.get(i).attacker.equals(recorder.attacks.get(i - 1).attacker)) repeats++;
        }
        assertTrue(repeats > 40, "adjacent trials should often open with the same side, got " + repeats);
        final long sword = recorder.attacks.stream().filter(a -> a.attacker.equals(SWORD)).count();
        assertEquals(0.5, sword / 200.0, 0.1);
    }

    @Test
    void resultsAreDeterministicAndSwapSymmetricForEveryCap() {
        for (int cap = 1; cap <= 4; cap++) {
            final var policy = new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, cap);
            final var match = new Matchup(TUNING, policy, new CombatResolver());
            final Setup a = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 3, java.util.Map.of("Rage", 3)));
            final Setup b = new Setup(new Weapon(WeaponType.NETHERITE_AXE, 2, java.util.Map.of("Rekt", 2)));
            final WinRate first = match.run(a, b, 150, 31L);
            assertEquals(first, match.run(a, b, 150, 31L), "cap " + cap);
            assertEquals(first, new Matchup(TUNING, policy, new CombatResolver()).run(a, b, 150, 31L), "cap " + cap);
            final WinRate swapped = match.run(b, a, 150, 31L);
            assertEquals(first.winsA(), swapped.winsB(), "cap " + cap);
            assertEquals(first.winsB(), swapped.winsA(), "cap " + cap);
            assertEquals(first.draws(), swapped.draws(), "cap " + cap);
        }
    }

    @Test
    void theCapChangesOutcomesButNotTheSetupsOrTheTrialCount() {
        final Setup a = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 5, java.util.Map.of("Rage", 6)));
        final Setup b = new Setup(new Weapon(WeaponType.NETHERITE_AXE, 5, java.util.Map.of()));
        final WinRate one = new Matchup(TUNING, melee(1, 1200), new CombatResolver()).run(a, b, 400, 2L);
        final WinRate four = new Matchup(TUNING, melee(4, 1200), new CombatResolver()).run(a, b, 400, 2L);
        assertEquals(400, one.winsA() + one.winsB() + one.draws());
        assertEquals(400, four.winsA() + four.winsB() + four.draws());
        assertNotEquals(one, four);
    }

    // ---- bows ----

    @Test
    void bowWindowsAreAlsoSingleSidedAndRespectTheCap() {
        for (int cap = 1; cap <= 4; cap += 3) {
            final List<Integer> ticks = new ArrayList<>();
            final List<FighterState> shooters = new ArrayList<>();
            final var resolver = new BowResolver(new BowResolver.Hooks() {
                @Override public void arrowReleased(final Hit hit, final BowShot shot) {
                    if (shot.extraArrow()) return;
                    ticks.add(hit.tick());
                    shooters.add(hit.attacker());
                }
            });
            final var policy = new DuelPolicy(Stance.STANDING,
                    new BowPolicy(10.0, 25, 20, 5, AimMode.HEAD, MainArrowHit.MISS), 1000, cap);
            final Setup bow = new Setup(new Weapon(WeaponType.BOW));
            final var rate = new Matchup(TUNING, policy, resolver).run(bow, new Setup(new Weapon(WeaponType.BOW, 1, java.util.Map.of())), 1, 3L);
            assertEquals(1, rate.draws()); // arrows never hit, so every window of the trial is observed
            assertEquals(39, ticks.size()); // windows at 0..975, releases at 25..1000 exclusive -> 39 in the cap
            for (int i = 0; i < ticks.size(); i++) assertEquals(25 * (i + 1), ticks.get(i));
            int run = 1;
            int longest = 1;
            for (int i = 1; i < shooters.size(); i++) {
                run = shooters.get(i) == shooters.get(i - 1) ? run + 1 : 1;
                longest = Math.max(longest, run);
                assertTrue(run <= cap, "bow streak " + run + " over cap " + cap);
            }
            assertEquals(cap == 1 ? 1 : longest, longest);
            if (cap == 1) assertEquals(1, longest);
            else assertTrue(longest >= 2, "a bow combo should occur over 39 releases");
        }
    }

    // ---- policy validation ----

    @Test
    void theCapIsValidatedAndDefaultsToFour() {
        assertEquals(4, DuelPolicy.DEFAULT_MAX_COMBO);
        assertEquals(4, DuelPolicy.MAX_COMBO_LIMIT);
        assertEquals(4, new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 100).maxCombo());
        assertThrows(IllegalArgumentException.class, () -> melee(0, 100));
        assertThrows(IllegalArgumentException.class, () -> melee(5, 100));
        assertThrows(IllegalArgumentException.class, () -> melee(-1, 100));
        assertFalse(melee(2, 100).equals(melee(3, 100)));
    }
}
