package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.io.ScenarioIO;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end regression: cadence, stance, seeded mirrors, category guard and determinism. */
class SimRegressionTest {

    private static final int MIRROR_TRIALS = 1000;
    private static final long MIRROR_SEED = 20260101L;
    private static final SetupSpace SPACE = new SetupSpace(TUNING);

    private static Path examples() {
        final Path root = Path.of("paper", "sim-examples");
        return Files.isDirectory(root) ? root : Path.of("sim-examples");
    }

    private static Setup sample(final String name) throws Exception {
        return ScenarioIO.readSetup(examples().resolve(name + ".yml"), TUNING);
    }

    private static Matchup matchup(final DuelPolicy policy) {
        return new Matchup(TUNING, policy, new CombatResolver());
    }

    private static Setup sword(final Map<String, Integer> enchants) {
        return new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, enchants));
    }

    // ---- cadence ----

    @Test
    void meleeStaysOnTheTenTickCadenceForBothFightersWhateverTheBowSettings() {
        for (final int bowInterval : new int[]{1, 7, 25, 100}) {
            final var policy = new DuelPolicy(Stance.STANDING,
                    new BowPolicy(10.0, bowInterval, 20, 0, AimMode.UNIFORM, MainArrowHit.ALWAYS_HIT), 60);
            final Map<WeaponType, List<Integer>> ticks = new EnumMap<>(WeaponType.class);
            final var recorder = new MeleeResolver(new MeleeResolver.Hooks() {
                @Override public double monitor(final Hit hit, final double base, final double captured) {
                    ticks.computeIfAbsent(hit.attacker().setup().weapon().type(), k -> new ArrayList<>()).add(hit.tick());
                    return 0.0; // nobody dies, so the whole window is observed
                }
            });
            final var rate = new Matchup(TUNING, policy, recorder).run(sword(Map.of()),
                    new Setup(new Weapon(WeaponType.NETHERITE_AXE)), 1, 5L);
            assertEquals(new WinRate(0, 0, 1), rate);
            // Exactly one side attacks in each ten-tick window; together they cover every window once.
            final var all = new ArrayList<Integer>();
            ticks.values().forEach(all::addAll);
            java.util.Collections.sort(all);
            assertEquals(List.of(0, 10, 20, 30, 40, 50), all, "interval " + bowInterval);
        }
    }

    @Test
    void theBowCadenceFollowsItsOwnIntervalAndNeverTheMeleeOne() {
        final var releases = new ArrayList<Integer>();
        final var probe = new BowResolver(new BowResolver.Hooks() {
            @Override public void arrowReleased(final Hit hit, final BowShot shot) { releases.add(hit.tick()); }
        });
        final var policy = new DuelPolicy(Stance.STANDING,
                new BowPolicy(10.0, 30, 20, 10, AimMode.HEAD, MainArrowHit.MISS), 100);
        new Matchup(TUNING, policy, probe).run(BowKit.bow(0, Map.of()), BowKit.bow(1, Map.of()), 1, 9L);
        assertEquals(List.of(30, 60, 90), releases); // one drawn arrow per shared window
        assertEquals(10, DuelPolicy.MELEE_INTERVAL_TICKS);
    }

    // ---- stance ----

    @Test
    void crouchOnlyActsWhenTheDuelIsCrouchingAndStandingNeverRollsIt() {
        final Setup wearer = sword(Map.of()).withPiece(ArmorSlot.HEAD,
                new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, Map.of("Crouch", 3)));
        final var attacker = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));

        final var standing = armorLane(attacker, wearer, Stance.STANDING);
        final var crouching = armorLane(attacker, wearer, Stance.CROUCHING);
        assertEquals(List.of("Crouch"), standing.inactive);
        assertEquals(0, standing.draws);
        assertTrue(crouching.inactive.isEmpty());
        assertEquals(1, crouching.draws);
        assertEquals(standing.armor * 0.75, crouching.armor, 1e-9); // Crouch III: 1 - (10 + 15)%
        assertNotEquals(standing.armor, crouching.armor);
    }

    private record ArmorOutcome(double armor, int draws, List<String> inactive) {}

    private static ArmorOutcome armorLane(final Setup attacker, final Setup wearer, final Stance stance) {
        final double[] armor = new double[1];
        final int[] draws = new int[1];
        final List<String> inactive = new ArrayList<>();
        final var resolver = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override public void trace(final Hit hit, final Lane lane, final double base) {
                if (lane == Lane.ARMOR) armor[0] = base;
            }
            @Override public void inactive(final Hit hit, final String enchant) { inactive.add(enchant); }
        }, hit -> { draws[0]++; return 0; });
        final var one = new FighterState(SPACE.validate(attacker), SPACE.gearEffects(attacker));
        final var two = new FighterState(SPACE.validate(wearer), SPACE.gearEffects(wearer));
        resolver.resolve(new Hit(1L, 0, new DuelPolicy(stance, DuelPolicy.DEFAULT.bow(), 1200), TUNING,
                new SplittableRandom(1L), one, two));
        return new ArmorOutcome(armor[0], draws[0], inactive);
    }

    @Test
    void closenessTracksIntraHitLowsClippedDamageAndBothDrawKinds() {
        final Setup a = sword(Map.of());
        final Setup b = new Setup(new Weapon(WeaponType.NETHERITE_AXE));
        final var policy = new DuelPolicy(Stance.STANDING, DuelPolicy.DEFAULT.bow(), 11);
        final var timeout = new Matchup(TUNING, policy, new HitResolver() {
            @Override public void resolve(final Hit hit) {}

            @Override public void tick(final Hit hit) {
                if (hit.tick() != 0 || !hit.defender().setup().equals(b)) return;
                hit.defender().applyStatus(FighterState.Status.ABSORPTION, 1, 1);
                hit.defender().damage(14);
                hit.defender().heal(8);
            }
        });
        final var r = timeout.runDetailed(a, b, 4, 8L);
        assertEquals(new WinRate(0, 0, 4), r.rate());
        assertEquals(4, r.timeouts());
        assertEquals(0, r.doubleKos());
        assertEquals(new Matchup.Stats(4, 0.5, 0.5, 0.5), r.a().minOpponentHp());
        assertEquals(new Matchup.Stats(4, 14, 14, 14), r.a().damageDealt());
        assertEquals(new Matchup.Stats(4, 0.9, 0.9, 0.9), r.b().timeoutHp());
        assertEquals(0, r.a().killTicks().count());
        final var swapped = timeout.withThreads(4).runDetailed(b, a, 4, 8L);
        assertEquals(r.a(), swapped.b());
        assertEquals(r.b(), swapped.a());

        final var doubleKo = new Matchup(TUNING, policy, hit -> {
            if (hit.tick() != 10) return;
            hit.attacker().damage(99);
            hit.defender().damage(99);
        }).runDetailed(a, b, 1, 8L);
        assertEquals(new WinRate(0, 0, 1), doubleKo.rate());
        assertEquals(0, doubleKo.timeouts());
        assertEquals(1, doubleKo.doubleKos());
        assertEquals(new Matchup.Stats(1, 0, 0, 0), doubleKo.a().minOpponentHp());
        assertEquals(new Matchup.Stats(1, 20, 20, 20), doubleKo.a().damageDealt());
        assertEquals(new Matchup.Stats(1, 10, 10, 10), doubleKo.a().killTicks());
        assertEquals(doubleKo.a(), doubleKo.b());
        assertEquals(0, doubleKo.a().timeoutHp().count());

        final var knockout = new Matchup(TUNING, policy, hit -> {
            final FighterState victim = hit.attacker().setup().equals(b) ? hit.attacker() : hit.defender();
            victim.damage(99);
        }).runDetailed(a, b, 1, 8L);
        assertEquals(new WinRate(1, 0, 0), knockout.rate());
        assertEquals(new Matchup.Stats(1, 0, 0, 0), knockout.a().killTicks());
        assertEquals(0, knockout.b().killTicks().count());
    }

    // ---- seeded mirrors ----

    @Test
    void thousandTrialMirrorsAreBalancedDeterministicAndFast() throws Exception {
        final long start = System.nanoTime();
        for (final String name : List.of("sword-phantom", "axe-yeti", "bow-sniper", "bow-tank")) {
            final Setup setup = sample(name);
            final var match = matchup(DuelPolicy.DEFAULT);
            final WinRate rate = match.run(setup, setup, MIRROR_TRIALS, MIRROR_SEED);
            assertEquals(MIRROR_TRIALS, rate.winsA() + rate.winsB() + rate.draws(), name);
            assertEquals(0.5, rate.scoreA(), 0.05, name + " " + rate);
            assertEquals(1.0, rate.scoreA() + rate.scoreB(), 1e-12, name);
            assertEquals(rate, match.run(setup, setup, MIRROR_TRIALS, MIRROR_SEED), name + " is not deterministic");
        }
        final double seconds = (System.nanoTime() - start) / 1e9;
        assertTrue(seconds < 10.0, "mirrors took " + seconds + "s");
    }

    @Test
    void unenchantedMirrorsOfBothCategoriesAreBalanced() {
        for (final Setup setup : List.of(sword(Map.of()), BowKit.bow(0, Map.of()))) {
            final WinRate rate = matchup(DuelPolicy.DEFAULT).run(setup, setup, MIRROR_TRIALS, 77L);
            assertEquals(0.5, rate.scoreA(), 0.05, setup.weapon().type() + " " + rate);
        }
    }

    // ---- mixed melee vs bow ----

    @Test
    void mixedMatchupsRunDeterministicallyInBothOrders() throws Exception {
        final Setup bow = sample("bow-sniper");
        for (final Setup melee : List.of(sample("sword-phantom"), sample("axe-yeti"))) {
            final WinRate forward = matchup(DuelPolicy.DEFAULT).run(melee, bow, 40, 1L);
            assertEquals(40, forward.winsA() + forward.winsB() + forward.draws());
            assertEquals(forward, matchup(DuelPolicy.DEFAULT).run(melee, bow, 40, 1L));
            final WinRate swapped = matchup(DuelPolicy.DEFAULT).run(bow, melee, 40, 1L);
            assertEquals(forward.winsA(), swapped.winsB());
            assertEquals(forward.winsB(), swapped.winsA());
            assertEquals(forward.draws(), swapped.draws());
        }
    }

    // ---- determinism ----

    @Test
    void sameSeedGivesTheSameResultAcrossFreshMatchupsAndSwappedSides() throws Exception {
        final Setup a = sample("sword-phantom");
        final Setup b = sample("axe-yeti");
        final WinRate first = matchup(DuelPolicy.DEFAULT).run(a, b, 200, 4242L);
        assertEquals(first, matchup(DuelPolicy.DEFAULT).run(a, b, 200, 4242L));
        final WinRate swapped = matchup(DuelPolicy.DEFAULT).run(b, a, 200, 4242L);
        assertEquals(first.winsA(), swapped.winsB());
        assertEquals(first.winsB(), swapped.winsA());
        assertEquals(first.draws(), swapped.draws());

        final Setup x = sample("bow-poison");
        final Setup y = sample("bow-blast");
        final WinRate bowFirst = matchup(DuelPolicy.DEFAULT).run(x, y, 200, 4242L);
        assertEquals(bowFirst, matchup(DuelPolicy.DEFAULT).run(x, y, 200, 4242L));
        final WinRate bowSwapped = matchup(DuelPolicy.DEFAULT).run(y, x, 200, 4242L);
        assertEquals(bowFirst.winsA(), bowSwapped.winsB());
    }

    @Test
    void aSharedResolverInstanceGivesTheSameResultsAsFreshOnes() throws Exception {
        final var shared = new CombatResolver();
        final var match = new Matchup(TUNING, DuelPolicy.DEFAULT, shared);
        final Setup bowA = sample("bow-sniper");
        final Setup bowB = sample("bow-tank");
        final Setup meleeA = sample("sword-phantom");
        final Setup meleeB = sample("axe-yeti");
        final WinRate bow = match.run(bowA, bowB, 100, 3L);
        final WinRate melee = match.run(meleeA, meleeB, 100, 3L);
        assertEquals(bow, match.run(bowA, bowB, 100, 3L));
        assertEquals(melee, match.run(meleeA, meleeB, 100, 3L));
        assertEquals(bow, matchup(DuelPolicy.DEFAULT).run(bowA, bowB, 100, 3L));
        assertEquals(melee, matchup(DuelPolicy.DEFAULT).run(meleeA, meleeB, 100, 3L));
    }
}
