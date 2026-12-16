package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.BowPolicy;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.Stance;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchupTest {

    private record Trace(long trialSeed, WeaponType attacker, int result) {}

    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));
    private static final Setup AXE = new Setup(new Weapon(WeaponType.DIAMOND_AXE));
    private static final Setup BOW = new Setup(new Weapon(WeaponType.BOW));
    private static SimTuning tuning;

    @BeforeAll
    static void loadTuning() throws Exception {
        tuning = SimTuning.load(Path.of("src/main/resources"));
    }

    @Test
    void zeroBaseStillUsesAnExplicitChanceSystem(@TempDir final Path config) throws Exception {
        final Path shipped = Path.of("src/main/resources");
        for (final String name : List.of("config.yml", "sets.yml", "strength.yml")) {
            Files.copy(shipped.resolve(name), config.resolve(name));
        }
        final String enchants = Files.readString(shipped.resolve("Enchantments.yml"));
        final int base = enchants.indexOf("\n      Base:", enchants.indexOf("\n  Deathbringer:"));
        Files.writeString(config.resolve("Enchantments.yml"),
                enchants.substring(0, base) + "\n      Base: 0" + enchants.substring(enchants.indexOf('\n', base + 1)));
        final var changed = SimTuning.load(config);
        new Matchup(changed, policy(Stance.STANDING, 1), hit -> {
            assertFalse(hit.procs("Deathbringer", 1, 1.0));
            assertTrue(hit.procs("Deathbringer", 2, 100.0));
        }).run(SWORD, AXE, 1, 2L);
    }

    @Test
    void defaultsAndGeometryAreSharedByBothFighters() {
        assertEquals(Stance.CROUCHING, DuelPolicy.DEFAULT.stance());
        assertEquals(10.0, DuelPolicy.DEFAULT.bow().rangeBlocks());
        assertEquals(1200, DuelPolicy.DEFAULT.timeLimitTicks());
        assertThrows(IllegalArgumentException.class, () -> new BowPolicy(Double.NaN, 20));
        assertThrows(IllegalArgumentException.class, () -> new BowPolicy(0.0, 20));
        assertThrows(IllegalArgumentException.class, () -> new BowPolicy(10.0, 0));
        assertThrows(IllegalArgumentException.class, () -> policy(Stance.STANDING, 0));

        for (final Stance stance : Stance.values()) {
            final var attacks = new ArrayList<Setup>();
            new Matchup(tuning, policy(stance, 1), hit -> {
                assertFalse(hit.policy().enchantEligible("Rogue"));
                assertFalse(hit.procs("Rogue", 1, 100.0));
                assertEquals(stance == Stance.CROUCHING, hit.policy().enchantEligible("Crouch"));
                assertEquals(stance == Stance.CROUCHING, hit.procs("Crouch", 1, 100.0));
                attacks.add(hit.attacker().setup());
            }).run(SWORD, AXE, 1, 2L);
            assertEquals(1, attacks.size()); // one side attacks per window
            assertTrue(List.of(SWORD, AXE).contains(attacks.get(0)));
        }
    }

    @Test
    void trialPrefixRemainsIdenticalAndSwappingSetupsSwapsResultsExactly() {
        final var trace = new ArrayList<Trace>();
        final Matchup match = new Matchup(tuning, policy(Stance.STANDING, 1), hit -> {
            final int result = (hit.trialSeed() & 3) == 0 ? 0 : hit.random().nextBoolean() ? 1 : -1;
            trace.add(new Trace(hit.trialSeed(), hit.attacker().setup().weapon().type(), result));
            if (result > 0) hit.defender().damage(100.0);
            else if (result < 0) hit.attacker().damage(100.0);
        });

        final WinRate shortRun = match.run(SWORD, AXE, 37, 1234L);
        final List<Trace> prefix = List.copyOf(trace);
        trace.clear();
        assertEquals(shortRun, match.run(SWORD, AXE, 37, 1234L));
        assertEquals(prefix, trace);
        trace.clear();
        final WinRate longRun = match.run(SWORD, AXE, 100, 1234L);
        assertEquals(prefix, trace.subList(0, prefix.size()));
        assertTrue(longRun.draws() > 0);
        assertTrue(longRun.winsA() > 0 && longRun.winsB() > 0);
        final List<Trace> longTrace = List.copyOf(trace);
        trace.clear();
        assertEquals(new WinRate(longRun.winsB(), longRun.winsA(), longRun.draws()), match.run(AXE, SWORD, 100, 1234L));
        assertEquals(longTrace, trace);
    }

    @Test
    void mirrorHasNoSideBiasAndTimeoutIsAHalfPointDraw() {
        final WinRate mirror = new Matchup(tuning).run(SWORD, SWORD, 2_000, 9435L);
        assertEquals(0.5, mirror.pWinA(), 0.04);
        assertEquals(0.5, mirror.pWinB(), 0.04);
        assertEquals(0.0, mirror.pDraw());
        assertEquals(1.0, mirror.pWinA() + mirror.pWinB() + mirror.pDraw(), 1e-12);

        final var ticks = new ArrayList<Integer>();
        final var match = new Matchup(tuning, policy(Stance.STANDING, 21), hit -> ticks.add(hit.tick()));
        final var timedOut = match.runDetailed(SWORD, AXE, 3, 10L);
        final WinRate draws = timedOut.rate();
        assertEquals(3, timedOut.timeouts());
        final var doubleKo = new Matchup(tuning, policy(Stance.STANDING, 1), hit -> {
            hit.attacker().damage(100.0);
            hit.defender().damage(100.0);
        }).runDetailed(SWORD, AXE, 3, 10L);
        assertEquals(draws, doubleKo.rate());
        assertEquals(0, doubleKo.timeouts());
        assertEquals(List.of(0, 10, 20), ticks.subList(0, 3)); // one attack per window
        assertEquals(9, ticks.size());
        assertEquals(1.0, draws.pDraw());
        assertEquals(0.5, draws.scoreA());
        assertEquals(0.5, draws.scoreB());
        assertThrows(IllegalArgumentException.class, () -> match.run(SWORD, AXE, 0, 0L));
        assertThrows(IllegalArgumentException.class, () -> new WinRate(0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new WinRate(0, 0, -1));
    }

    @Test
    void basicBowAppliesSetModifiersAndAFirstActionKillSkipsTheReply() {
        final Setup ranger = BOW.withGearSet("ranger");
        final var bowPolicy = new DuelPolicy(Stance.STANDING, new BowPolicy(4.0, 3), 7);
        final var ticks = new ArrayList<Integer>();
        final int[] rangerOpened = {0};
        new Matchup(tuning, bowPolicy, hit -> {
            assertEquals(4.0, hit.policy().bow().rangeBlocks());
            ticks.add(hit.tick());
            if (hit.attacker().setup().equals(ranger) && hit.tick() == 0) {
                rangerOpened[0]++;
                HitResolver.basic(hit);
                assertEquals(12.2, hit.defender().health(), 1e-9);
            }
        }).run(ranger, BOW, 20, 4L);
        assertTrue(rangerOpened[0] > 0 && rangerOpened[0] < 20); // either side may open a window
        assertEquals(60, ticks.size());
        for (int trial = 0; trial < 20; trial++) assertEquals(List.of(0, 3, 6), ticks.subList(trial * 3, trial * 3 + 3));

        ticks.clear();
        final WinRate lethal = new Matchup(tuning, DuelPolicy.DEFAULT, hit -> {
            ticks.add(hit.tick());
            hit.defender().damage(100.0);
            hit.defender().heal(100.0);
            assertEquals(0.0, hit.defender().health());
        }).run(SWORD, AXE, 1, 5L);
        assertEquals(List.of(0), ticks);
        assertEquals(1, lethal.winsA() + lethal.winsB());
        assertEquals(0, lethal.draws());
    }

    @Test
    void basicMeleeUsesStrengthThenBothConfiguredGearSetModifiers() {
        final Setup phantom = SWORD.withGearSet("phantom");
        final Setup yeti = AXE.withGearSet("yeti");
        new Matchup(tuning, policy(Stance.STANDING, 1), hit -> {
            if (!hit.attacker().setup().equals(phantom)) return;
            hit.attacker().applyStatus(FighterState.Status.STRENGTH, 2, 1);
            HitResolver.basic(hit);
            final double base = VanillaDamage.melee(8.0, 0, false, 2, tuning.strengthDamagePerLevel());
            final double dealt = 1.0 + tuning.gearSet("phantom").damageDealtPp() / 100.0;
            final double taken = 1.0 - tuning.gearSet("yeti").damageTakenPp() / 100.0;
            final double rounded = Math.round(base * dealt * taken * 100.0) / 100.0;
            final double hpLost = VanillaDamage.mitigate(rounded, yeti.armorPoints(), yeti.toughness(),
                    0, 0, false, 0, 0.0).healthLoss();
            assertEquals(20.0 - hpLost, hit.defender().health(), 1e-9);
        }).run(phantom, yeti, 1, 6L);
    }

    private static DuelPolicy policy(final Stance stance, final int ticks) {
        return new DuelPolicy(stance, DuelPolicy.DEFAULT.bow(), ticks);
    }
}
