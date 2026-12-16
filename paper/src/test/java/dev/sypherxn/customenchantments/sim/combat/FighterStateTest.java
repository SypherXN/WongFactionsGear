package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;

import static dev.sypherxn.customenchantments.sim.combat.FighterState.Status.ABSORPTION;
import static dev.sypherxn.customenchantments.sim.combat.FighterState.Status.HEALTH_BOOST;
import static dev.sypherxn.customenchantments.sim.combat.FighterState.Status.RESISTANCE;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FighterStateTest {

    @Test
    void expiresBeforeActionsAtTheBoundaryAndNeverCarriesEffectsToTheNextTrial() throws Exception {
        final var tuning = SimTuning.load(Path.of("src/main/resources"));
        final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING, new DuelPolicy.BowPolicy(10.0, 1), 5);
        final var setup = new Setup(new Weapon(WeaponType.BOW));
        final var trials = new HashSet<Long>();
        // One randomly chosen side attacks each window, so follow the same fighter through its whole trial.
        final var tracked = new HashMap<Long, FighterState>();
        final var match = new Matchup(tuning, policy, hit -> {
            if (hit.tick() == 0) tracked.put(hit.trialSeed(), hit.attacker());
            final var fighter = tracked.get(hit.trialSeed());
            assertEquals(hit.tick(), fighter.tick());
            switch (hit.tick()) {
                case 0 -> {
                    trials.add(hit.trialSeed());
                    assertEquals(0, fighter.level(RESISTANCE));
                    assertEquals(0.0, fighter.absorption());
                    assertEquals(20.0, fighter.health());
                    fighter.applyStatus(RESISTANCE, 2, 2);
                    fighter.applyStatus(ABSORPTION, 2, 2);
                    fighter.applyStatus(HEALTH_BOOST, 1, 3);
                    fighter.damage(3.0);
                    fighter.heal(1_000.0);
                    assertEquals(8.0, fighter.maxAbsorption());
                    assertEquals(5.0, fighter.absorption());
                    assertEquals(24.0, fighter.health());
                }
                case 1 -> {
                    fighter.applyStatus(RESISTANCE, 1, 100); // weaker effect cannot replace it
                    assertEquals(2, fighter.level(RESISTANCE));
                    fighter.applyStatus(RESISTANCE, 2, 2); // same level extends to tick 3
                    fighter.applyStatus(ABSORPTION, 2, 1); // equal expiration, no refill
                    assertEquals(5.0, fighter.absorption());
                }
                case 2 -> {
                    assertEquals(2, fighter.level(RESISTANCE));
                    assertEquals(0.0, fighter.absorption());
                    assertEquals(0.0, fighter.maxAbsorption());
                    assertEquals(24.0, fighter.health());
                }
                case 3 -> {
                    assertEquals(0, fighter.level(RESISTANCE));
                    assertEquals(20.0, fighter.health());
                    fighter.applyStatus(RESISTANCE, 1, 100); // intentionally still active at timeout
                }
                case 4 -> assertEquals(1, fighter.level(RESISTANCE));
                default -> throw new AssertionError("Unexpected tick " + hit.tick());
            }
        });
        assertEquals(3, match.run(setup, setup, 3, 5L).draws());
        assertEquals(3, trials.size());
    }
}
