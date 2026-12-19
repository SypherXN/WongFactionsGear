package dev.sypherxn.customenchantments.sim.combat;

import dev.strengthmodifier.StrengthDamage;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Hooks;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeStateEffectsTest {

    private static final double EPS = 1e-8;
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void loadTuning() throws Exception {
        tuning = SimTuning.load(Path.of("src/main/resources"));
        setups = new SetupSpace(tuning);
    }

    @Test
    void doubleStrikeCapturesPreRageBaseAndHonorsTheOneSecondCooldown() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Rage", 6, "Double Strike", 3));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of());
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = tough(defenderSetup);
        final double start = defender.health();
        final Probe probe = new Probe();

        probe.swing(attacker, defender, 0, 0);
        assertEquals(8.0, probe.at(0, Lane.FINALIZER), EPS);
        assertEquals(8.0, probe.capturedBases.get(0), EPS);
        assertEquals(4.0, probe.at(1, Lane.SERVER), EPS); // Half the captured pre-Rage base.
        assertEquals(6.4, probe.at(1, Lane.FINALIZER), EPS); // Second hit takes Rage's next step (1.6x).
        assertEquals(8.0, probe.at(0, Lane.MONITOR), EPS);
        assertEquals(6.4, probe.at(1, Lane.MONITOR), EPS);
        assertEquals(start - 8.0 - 6.4, defender.health(), EPS);
        assertEquals(1, probe.draws); // The second hit consumes no extra Double Strike roll.

        probe.swing(attacker, defender, 10); // Cooldown suppresses the proc roll.
        assertEquals(1, probe.hitTraces.size());
        assertEquals(17.6, probe.at(Lane.FINALIZER), EPS); // 8 * Rage 2.2.
        assertEquals(17.6, probe.at(Lane.MONITOR), EPS);
        assertEquals(start - 8.0 - 6.4 - 17.6, defender.health(), EPS);
        assertEquals(1, probe.draws);

        probe.swing(attacker, defender, 20, 0); // Exactly 20 ticks after the claim.
        assertEquals(22.4, probe.at(0, Lane.FINALIZER), EPS); // 8 * Rage 2.8.
        assertEquals(8.0, probe.capturedBases.get(0), EPS); // Still captured before Rage's multiplier.
        assertEquals(4.0, probe.at(1, Lane.SERVER), EPS);
        assertEquals(13.6, probe.at(1, Lane.MONITOR), EPS); // 4 * Rage 3.4.
        assertEquals(start - 8.0 - 6.4 - 17.6 - 22.4 - 13.6, defender.health(), EPS);
        assertEquals(2, probe.draws);
    }

    @Test
    void doubleStrikeUsesPostSharedBaseAndDoesNotClaimCooldownWhenCancelled() {
        final var armored = armor(ArmorMaterial.DIAMOND, Map.of("Armored", 4));
        final Setup defenderSetup = new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of()),
                Map.of(ArmorSlot.HEAD, armored, ArmorSlot.CHEST, armored, ArmorSlot.LEGS, armored, ArmorSlot.FEET, armored), null);
        final Probe shared = new Probe(0);
        shared.swing(fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3))), fighter(defenderSetup), 0);
        assertEquals(5.632, shared.capturedBases.get(0), EPS); // 8 * (1 - 29.6 pp), before Rage and sword bonuses.
        assertEquals(5.63, shared.at(0, Lane.FINALIZER), EPS);
        assertEquals(5.63, shared.at(0, Lane.MONITOR), EPS);
        assertEquals(5.632 * 0.5, shared.at(1, Lane.SERVER), EPS); // Half the captured pre-Rage base.
        assertEquals(5.632 * 0.5 * 0.704, shared.capturedBases.get(1), EPS);
        assertEquals(1.98, shared.at(1, Lane.MONITOR), EPS); // The shared layer applies again, rounded once.
        assertEquals(1, shared.draws);

        final Setup dodger = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                armor(ArmorMaterial.DIAMOND, Map.of("Dodge", 1)));
        final FighterState attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3)));
        final FighterState defender = tough(dodger);
        final double before = defender.health();
        final Probe cancelled = new Probe(0, 0); // Double Strike proc, then Dodge cancels at HIGHEST.
        cancelled.swing(attacker, defender, 0);
        assertEquals(before, defender.health(), EPS);
        assertEquals(1, cancelled.hitTraces.size());
        assertEquals(2, cancelled.draws);
        cancelled.resetTrace();
        cancelled.swing(attacker, defender, 10, 0, 99, 99); // The pending hit never spent the cooldown.
        assertEquals(8.0, cancelled.at(0, Lane.MONITOR), EPS);
        assertEquals(4.0, cancelled.at(1, Lane.SERVER), EPS); // Half the captured 8.0 base.
        assertEquals(4.0, cancelled.at(1, Lane.MONITOR), EPS);
        final double landed = VanillaDamage.mitigate(8.0, defender.setup().armorPoints(),
                defender.setup().toughness(), 0, 0, false, 0, 0).healthLoss()
                + VanillaDamage.mitigate(4.0, defender.setup().armorPoints(),
                defender.setup().toughness(), 0, 0, false, 0, 0).healthLoss();
        assertEquals(before - landed, defender.health(), EPS);
        assertEquals(5, cancelled.draws);
    }

    @Test
    void doubleStrikeResolvesASeparateHalfBaseHitThroughTheFullPipeline() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Fast Turn", 1, "Double Strike", 3));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of()));
        final Probe probe = new Probe(5, 0, 5); // Fast Turn, Double Strike; the second hit rolls Fast Turn again.
        probe.swing(attacker, defender, 0);
        final double fast = 8.0 * (1.0 + 1.0 / 2.0); // Fast Turn Bonus-Damage-Divisor 2 -> x1.5 = 12.0
        assertEquals(fast, probe.at(0, Lane.FAST_TURN), EPS);
        assertEquals(12.0, probe.at(0, Lane.FINALIZER), EPS);
        assertEquals(12.0, probe.at(0, Lane.MONITOR), EPS);
        assertEquals(4.0, probe.at(1, Lane.SERVER), EPS); // Half the captured pre-bonus base.
        assertEquals(6.0, probe.at(1, Lane.FAST_TURN), EPS); // The separate hit scales by Fast Turn again.
        assertEquals(6.0, probe.at(1, Lane.FINALIZER), EPS);
        assertEquals(6.0, probe.at(1, Lane.MONITOR), EPS);
        assertEquals(20.0 - 12.0 - 6.0, defender.health(), EPS);
        assertEquals(3, probe.draws); // No extra Double Strike roll from the second hit.
        assertTrue(probe.retaliations.isEmpty());
    }

    @Test
    void berserkUsesLevelDurationAndLaterHitsUseSakuraThenStrengthTrim() {
        for (int level = 1; level <= 3; level++) {
            final Setup attackerSetup = weapon(WeaponType.NETHERITE_AXE, Map.of("Berserk", level));
            final FighterState attacker = fighter(attackerSetup);
            final FighterState defender = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of()));
            final Probe probe = new Probe();
            probe.monitorBase = 0.0;

            probe.swing(attacker, defender, 0, 0); // Proc, but this hit was already computed without it.
            assertEquals(level, attacker.level(Status.STRENGTH));
            assertEquals(10.0, probe.at(Lane.SERVER), EPS);
            assertEquals(10.0, probe.at(Lane.STRENGTH), EPS);

            probe.swing(attacker, defender, 10, 99);
            final double buffed = 10.0 * (1.0 + 0.65 * level);
            assertEquals(level, attacker.level(Status.STRENGTH));
            assertEquals(buffed, probe.at(Lane.SERVER), EPS);
            assertEquals(StrengthDamage.strengthDamage(buffed, level, tuning.strengthDamagePerLevel()),
                    probe.at(Lane.STRENGTH), EPS);

            final int expiresAt = (5 + level) * 20;
            probe.swing(attacker, defender, expiresAt - 10, 99);
            assertEquals(buffed, probe.at(Lane.SERVER), EPS);
            probe.swing(attacker, defender, expiresAt, 99);
            assertEquals(0, attacker.level(Status.STRENGTH));
            assertEquals(10.0, probe.at(Lane.SERVER), EPS);
            assertEquals(10.0, probe.at(Lane.STRENGTH), EPS);
            assertEquals(4, probe.draws);
        }
    }

    @Test
    void wornHulkDrunkAndCyborgPassivesAreStrongestWinsAndFeedStrengthTrim() {
        final Setup stacked = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Drunk", 3)))
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of("Hulk", 2)))
                .withPiece(ArmorSlot.FEET, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)));
        final FighterState stackedFighter = fighter(stacked);
        assertEquals(3, stackedFighter.level(Status.STRENGTH)); // Drunk III beats Hulk II and Cyborg I.
        assertEquals(2, stackedFighter.level(Status.RESISTANCE));
        assertEquals(3, stackedFighter.level(Status.SLOWNESS));

        final Setup repeated = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)))
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)));
        assertEquals(2, fighter(repeated).level(Status.STRENGTH)); // Cyborg II once, not 2+2.

        final Setup cyborg = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Cyborg", 1)));
        assertEquals(2, fighter(cyborg).level(Status.STRENGTH)); // CustomManager offset 0: amplifier 1.
        final Setup drunk = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Drunk", 1)));
        assertEquals(1, fighter(drunk).level(Status.STRENGTH));
        assertEquals(1, fighter(drunk).level(Status.SLOWNESS));
        assertEquals(0, fighter(drunk).level(Status.RESISTANCE));

        final Setup hulkAxe = weapon(WeaponType.NETHERITE_AXE, Map.of())
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of("Hulk", 2)));
        final Probe probe = new Probe();
        probe.monitorBase = 0.0;
        probe.swing(fighter(hulkAxe), fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of())), 0);
        final double raw = 10.0 * (1.0 + 0.65 * 2);
        assertEquals(raw, probe.at(Lane.SERVER), EPS);
        assertEquals(StrengthDamage.strengthDamage(raw, 2, tuning.strengthDamagePerLevel()), probe.at(Lane.STRENGTH), EPS);
        assertEquals(0, probe.draws);
    }

    @Test
    void paralyzeDealsFiveHpThroughArmorLeavesNoSlownessAndHasSixSecondCooldown() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Paralyze", 3));
        final Setup armoredDefender = weapon(WeaponType.NETHERITE_SWORD, Map.of())
                .withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of()))
                .withPiece(ArmorSlot.CHEST, armor(ArmorMaterial.DIAMOND, Map.of()))
                .withPiece(ArmorSlot.LEGS, armor(ArmorMaterial.DIAMOND, Map.of()))
                .withPiece(ArmorSlot.FEET, armor(ArmorMaterial.DIAMOND, Map.of()));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(armoredDefender);
        final Probe probe = new Probe();
        probe.monitorBase = 0.0;

        probe.swing(attacker, defender, 0, 0);
        assertEquals(15.0, defender.health(), EPS); // 5 generic/magic damage ignores the armor points.
        assertEquals(0, defender.level(Status.SLOWNESS), "Paralyze no longer applies Slowness");
        assertEquals("Paralyze", probe.retaliations.getFirst().effect);
        assertEquals(attackerSetup, probe.retaliations.getFirst().source);
        assertEquals(5.0, probe.retaliations.getFirst().damage.healthLoss(), EPS);
        assertEquals(1, probe.draws);

        probe.swing(attacker, defender, 10);
        assertEquals(15.0, defender.health(), EPS);
        assertEquals(1, probe.draws); // Cooldown check precedes the roll.
        defender.advanceTo(60);
        assertEquals(0, defender.level(Status.SLOWNESS));
        probe.swing(attacker, defender, 119);
        assertEquals(15.0, defender.health(), EPS);
        assertEquals(1, probe.draws);
        probe.swing(attacker, defender, 120, 0); // 60 effect ticks * 100ms = 120 simulated ticks.
        assertEquals(10.0, defender.health(), EPS);
        assertEquals(2, probe.draws);

        final Probe retry = new Probe();
        retry.monitorBase = 0.0;
        final FighterState retryAttacker = fighter(attackerSetup);
        final FighterState retryDefender = fighter(armoredDefender);
        retry.swing(retryAttacker, retryDefender, 0, 99); // Failed roll starts no cooldown.
        assertEquals(20.0, retryDefender.health(), EPS);
        retry.swing(retryAttacker, retryDefender, 10, 0);
        assertEquals(15.0, retryDefender.health(), EPS);
        assertEquals(2, retry.draws);
    }

    @Test
    void cactusStormcallerAndThornsDamageWithExpectedAttribution() {
        final Setup sword = weapon(WeaponType.NETHERITE_SWORD, Map.of());
        final Setup cactusDefender = sword.withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Cactus", 2)));
        final Probe cactus = new Probe();
        cactus.monitorBase = 0.0;
        final FighterState cactusWearer = fighter(cactusDefender);
        final FighterState cactusVictim = fighter(sword);
        cactus.swing(cactusVictim, cactusWearer, 0, 12); // Inclusive legacy roll at Cactus II threshold 12 (13%).
        assertEquals(18.0, cactusVictim.health(), EPS);
        assertEquals("Cactus", cactus.retaliations.getFirst().effect);
        assertEquals(cactusDefender, cactus.retaliations.getFirst().source);
        assertEquals(2.0, cactus.retaliations.getFirst().damage.healthLoss(), EPS);
        final Probe cactusMiss = new Probe();
        cactusMiss.monitorBase = 0.0;
        final FighterState cactusMissVictim = fighter(sword);
        cactusMiss.swing(cactusMissVictim, fighter(cactusDefender), 0, 13);
        assertEquals(20.0, cactusMissVictim.health(), EPS);
        assertTrue(cactusMiss.retaliations.isEmpty());

        final Setup stormDefender = sword.withPiece(ArmorSlot.HEAD, armor(ArmorMaterial.DIAMOND, Map.of("Stormcaller", 1)));
        final Probe storm = new Probe();
        storm.monitorBase = 0.0;
        final FighterState stormVictim = fighter(sword);
        storm.swing(stormVictim, fighter(stormDefender), 0, 10);
        assertEquals(15.0, stormVictim.health(), EPS);
        assertEquals("Stormcaller", storm.retaliations.getFirst().effect);
        assertEquals(stormDefender, storm.retaliations.getFirst().source);
        assertEquals(5.0, storm.retaliations.getFirst().damage.healthLoss(), EPS);
        final Probe stormMiss = new Probe();
        stormMiss.monitorBase = 0.0;
        final FighterState stormMissVictim = fighter(sword);
        stormMiss.swing(stormMissVictim, fighter(stormDefender), 0, 11);
        assertEquals(20.0, stormMissVictim.health(), EPS);
        assertTrue(stormMiss.retaliations.isEmpty());

        final ArmorPiece thornsPiece = new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, 3, Map.of());
        final Setup thornsDefender = sword.withPiece(ArmorSlot.CHEST, thornsPiece);
        final Probe min = new Probe(44, 0); // Thorns III is 45%; rolls 44,0 hit for 1.
        final FighterState minAttacker = fighter(sword);
        final FighterState minVictim = fighter(thornsDefender);
        min.swing(minAttacker, minVictim, 0);
        assertEquals(19.0, minAttacker.health(), EPS);
        assertEquals("Thorns", min.retaliations.getFirst().effect);
        assertEquals(thornsDefender, min.retaliations.getFirst().source);
        assertEquals(1.0, min.retaliations.getFirst().damage.healthLoss(), EPS);
        assertTrue(minVictim.health() < 20.0);

        final Probe max = new Probe(0, 3);
        final FighterState maxAttacker = fighter(sword);
        max.swing(maxAttacker, fighter(thornsDefender), 0);
        assertEquals(16.0, maxAttacker.health(), EPS); // 1-4 damage, max roll gives 4.
        final Probe failed = new Probe(45); // Chance roll only; 45 fails and consumes no damage roll.
        final FighterState failedAttacker = fighter(sword);
        failed.swing(failedAttacker, fighter(thornsDefender), 0);
        assertEquals(20.0, failedAttacker.health(), EPS);
        assertTrue(failed.retaliations.isEmpty());
    }

    @Test
    void zeroCooldownDoubleStrikeStillDoesNotChainFromTheSecondHit(@TempDir final Path dir) throws Exception {
        for (final String name : List.of("Enchantments.yml", "config.yml", "strength.yml", "sets.yml")) {
            Files.copy(Path.of("src/main/resources").resolve(name), dir.resolve(name));
        }
        final String yaml = Files.readString(dir.resolve("Enchantments.yml"));
        final int start = yaml.indexOf("  Double Strike:");
        final int end = yaml.indexOf("#Do not change this line.", start);
        assertTrue(start >= 0 && end > start);
        final String block = yaml.substring(start, end).replace("Cooldown-Seconds: 1.0", "Cooldown-Seconds: 0.0");
        assertTrue(block.contains("Cooldown-Seconds: 0.0"));
        Files.writeString(dir.resolve("Enchantments.yml"), yaml.substring(0, start) + block + yaml.substring(end));

        final SimTuning zero = SimTuning.load(dir);
        final SetupSpace zeroSetups = new SetupSpace(zero);
        final FighterState attacker = fighter(zeroSetups, weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3)));
        final FighterState defender = fighter(zeroSetups, weapon(WeaponType.NETHERITE_SWORD, Map.of()));
        final Probe probe = new Probe(0);
        probe.resolver.resolve(new Hit(1L, 0, DuelPolicy.DEFAULT, zero, new SplittableRandom(1L), attacker, defender));
        assertTrue(probe.rolls.isEmpty());
        assertEquals(1, probe.draws); // Only the first hit rolls Double Strike.
        assertEquals(2, probe.hitTraces.size()); // The second hit cannot queue a third.
        assertEquals(4.0, probe.at(1, Lane.SERVER), EPS);
        assertEquals(8.0, defender.health(), EPS); // 20 - 8 - 4.
    }

    @Test
    void doubleStrikeSecondHitRunsOnHitProcsAndRetaliationsWithoutRecursing() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD,
                Map.of("Double Strike", 3, "Paralyze", 3, "Lifesteal", 5));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 3, Map.of("Cactus", 3, "Stormcaller", 5)));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        final List<String> labels = new ArrayList<>();
        final List<Setup> sources = new ArrayList<>();
        final List<Double> monitorBases = new ArrayList<>();
        final List<Double> serverBases = new ArrayList<>();
        final int[] draws = {0};
        final Hooks hooks = new Hooks() {
            @Override public void retaliation(final Hit hit, final String effect, final Result damage) {
                labels.add(effect);
                sources.add(hit.attacker().setup());
            }
            @Override public void trace(final Hit hit, final Lane lane, final double base) {
                if (lane == Lane.MONITOR) monitorBases.add(base);
                if (lane == Lane.SERVER) serverBases.add(base);
            }
        };
        final ToIntFunction<Hit> roll = hit -> {
            draws[0]++;
            return 0;
        };
        new MeleeResolver(hooks, roll).resolve(hit(attacker, defender, 0));

        assertEquals(List.of("Paralyze", "Cactus", "Stormcaller", "Thorns",
                "Cactus", "Thorns"), labels);
        assertEquals(List.of(attackerSetup, defenderSetup, defenderSetup, defenderSetup,
                defenderSetup, defenderSetup), sources);
        // First hit: Lifesteal, Paralyze, Double Strike; Cactus, Stormcaller; Thorns chance + damage.
        // Second hit: Lifesteal; Cactus, Thorns chance + damage (Paralyze on cooldown, Double Strike skipped,
        // Stormcaller on its per-wearer cooldown so it draws no roll).
        assertEquals(11, draws[0]);
        assertEquals(List.of(8.0, 4.0), monitorBases);
        assertEquals(List.of(8.0, 4.0), serverBases); // The second hit starts from half the captured 8.0 base.
        // 1 (Thorns) + 3 (Cactus) + 5 (Stormcaller), twice, leaves 2 HP; Lifesteal V heals 60% of each hit's
        // actual health loss (the retaliations land before the heal), 5.594... HP in total.
        assertEquals(12.59418181818182, attacker.health(), 1e-9);
        assertTrue(defender.alive());
    }

    @Test
    void stormcallerIsOnAPerWearerFiveSecondCooldownSpentOnlyByAStrike() {
        final Setup sword = weapon(WeaponType.NETHERITE_SWORD, Map.of());
        final Setup stormDefender = sword.withPiece(ArmorSlot.HEAD,
                armor(ArmorMaterial.DIAMOND, Map.of("Stormcaller", 1)));
        final FighterState wearer = fighter(stormDefender);
        final FighterState victim = fighter(sword);
        final Probe miss = new Probe();
        miss.monitorBase = 0.0;
        miss.swing(victim, wearer, 0, 99); // failed roll spends nothing
        assertTrue(miss.retaliations.isEmpty());
        final Probe first = new Probe();
        first.monitorBase = 0.0;
        first.swing(victim, wearer, 1, 0);
        assertEquals(1, first.retaliations.size());
        final Probe cooling = new Probe();
        cooling.monitorBase = 0.0;
        cooling.swing(victim, wearer, 50); // 2.5 s later: still cooling down, no roll drawn
        assertTrue(cooling.retaliations.isEmpty());
        final Probe ready = new Probe();
        ready.monitorBase = 0.0;
        ready.swing(victim, wearer, 101, 0); // 5 s after the strike
        assertEquals("Stormcaller", ready.retaliations.getFirst().effect);
    }

    @Test
    void failedRollsLeaveStateAndCooldownsUntouchedAndAForcedProcRunsTheExpectedTrace() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD,
                Map.of("Double Strike", 3, "Paralyze", 3, "Lifesteal", 5));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 3, Map.of("Cactus", 3, "Stormcaller", 5)));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        final int[] failures = {0};
        final Hooks noProcHooks = new Hooks() {
            @Override public double monitor(final Hit hit, final double base, final double captured) { return 0.0; }
        };
        new MeleeResolver(noProcHooks, hit -> {
            failures[0]++;
            return 99;
        }).resolve(hit(attacker, defender, 0));
        assertEquals(5, failures[0]);
        assertEquals(20.0, attacker.health());
        assertEquals(20.0, defender.health());
        assertEquals(0, attacker.level(Status.STRENGTH));
        assertEquals(0, defender.level(Status.SLOWNESS));
        assertEquals(0, attacker.level(Status.SLOWNESS));

        // The failed hit claimed no Double Strike or Paralyze cooldown, so the next hit can still proc both.
        final Probe forced = new Probe(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        forced.swing(attacker, defender, 0);
        assertEquals(11, forced.draws);
        assertEquals(List.of("Paralyze", "Cactus", "Stormcaller", "Thorns",
                "Cactus", "Thorns"),
                forced.retaliations.stream().map(Retaliation::effect).toList());
        assertEquals(8.0, forced.at(0, Lane.MONITOR), EPS);
        assertEquals(4.0, forced.at(1, Lane.MONITOR), EPS);
        assertEquals(0, defender.level(Status.SLOWNESS));
        assertEquals(0, attacker.level(Status.STRENGTH));
        assertEquals(12.59418181818182, attacker.health(), 1e-9);
    }

    @Test
    void forcedZeroRngProducesTheExpectedStateTraceAndParalyzeLeavesNoSlowness() {
        final Setup attackerSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of("Double Strike", 3, "Paralyze", 3));
        final Setup defenderSetup = weapon(WeaponType.NETHERITE_SWORD, Map.of()).withPiece(ArmorSlot.CHEST,
                new ArmorPiece(ArmorMaterial.NETHERITE, 0, 0, 3, Map.of("Cactus", 1, "Stormcaller", 1)));
        final FighterState attacker = fighter(attackerSetup);
        final FighterState defender = fighter(defenderSetup);
        final Probe probe = new Probe(0, 0, 0, 0, 0, 0, 0, 0, 0);
        probe.swing(attacker, defender, 0);
        assertEquals(List.of("Paralyze", "Cactus", "Stormcaller", "Thorns",
                "Cactus", "Thorns"),
                probe.retaliations.stream().map(Retaliation::effect).toList());
        assertEquals(9, probe.draws);
        assertEquals(8.0, probe.at(0, Lane.MONITOR), EPS);
        assertEquals(4.0, probe.at(1, Lane.MONITOR), EPS);
        assertEquals(0, defender.level(Status.SLOWNESS));
        assertEquals(11.0, attacker.health(), EPS); // 7 lost on the first hit and 2 on the second (no Stormcaller bolt); no Lifesteal.
        defender.advanceTo(59);
        assertEquals(0, defender.level(Status.SLOWNESS));
        defender.advanceTo(60);
        assertEquals(0, defender.level(Status.SLOWNESS));
    }

    private static Setup weapon(final WeaponType type, final Map<String, Integer> enchants) {
        return new Setup(new Weapon(type, 0, enchants));
    }

    private static ArmorPiece armor(final ArmorMaterial material, final Map<String, Integer> enchants) {
        return new ArmorPiece(material, 0, 0, 0, enchants);
    }

    private static FighterState fighter(final Setup setup) {
        final Setup validated = setups.validate(setup);
        return new FighterState(validated, setups.gearEffects(validated));
    }

    private static FighterState fighter(final SetupSpace space, final Setup setup) {
        final Setup validated = space.validate(setup);
        return new FighterState(validated, space.gearEffects(validated));
    }

    private static FighterState tough(final Setup setup) {
        final FighterState fighter = fighter(setup);
        fighter.applyStatus(Status.HEALTH_BOOST, 20, 1000);
        fighter.heal(1000.0);
        return fighter;
    }

    private static Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        return new Hit(1L, tick, DuelPolicy.DEFAULT, tuning, new SplittableRandom(1L), attacker, defender);
    }

    private record Retaliation(String effect, Setup source, Result damage) {}

    private static final class Probe implements Hooks {
        final ArrayDeque<Integer> rolls = new ArrayDeque<>();
        final List<Retaliation> retaliations = new ArrayList<>();
        final Map<Lane, Double> trace = new EnumMap<>(Lane.class);
        final List<Lane> order = new ArrayList<>();
        final List<Map<Lane, Double>> hitTraces = new ArrayList<>();
        final List<Double> capturedBases = new ArrayList<>();
        int draws;
        Double monitorBase;
        double lastCaptured = Double.NaN;
        final MeleeResolver resolver = new MeleeResolver(this, ignored -> {
            draws++;
            assertFalse(rolls.isEmpty(), "Unexpected proc roll after " + order);
            return rolls.remove();
        });

        Probe(final int... initial) {
            for (final int roll : initial) rolls.add(roll);
        }

        void swing(final FighterState attacker, final FighterState defender, final int tick, final int... extra) {
            for (final int roll : extra) rolls.add(roll);
            attacker.advanceTo(tick);
            defender.advanceTo(tick);
            order.clear();
            trace.clear();
            hitTraces.clear();
            capturedBases.clear();
            lastCaptured = Double.NaN;
            resolver.resolve(hit(attacker, defender, tick));
            assertTrue(rolls.isEmpty(), "Missing proc rolls: " + rolls);
        }

        double at(final Lane lane) { return trace.get(lane); }

        double at(final int hit, final Lane lane) { return hitTraces.get(hit).get(lane); }

        void resetTrace() {
            order.clear();
            trace.clear();
            hitTraces.clear();
            capturedBases.clear();
            retaliations.clear();
            lastCaptured = Double.NaN;
        }

        @Override
        public double monitor(final Hit hit, final double base, final double captured) {
            lastCaptured = captured;
            capturedBases.add(captured);
            return monitorBase == null ? base : monitorBase;
        }

        @Override
        public void trace(final Hit hit, final Lane lane, final double base) {
            order.add(lane);
            if (lane == Lane.SERVER || hitTraces.isEmpty()) hitTraces.add(new EnumMap<>(Lane.class));
            hitTraces.get(hitTraces.size() - 1).put(lane, base);
            trace.put(lane, base);
        }

        @Override
        public void retaliation(final Hit hit, final String effect, final Result damage) {
            retaliations.add(new Retaliation(effect, hit.attacker().setup(), damage));
        }
    }
}
