package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.HitState;
import dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import dev.sypherxn.customenchantments.sim.data.SimTuning;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeleeDotsHealsTest {

    private static final double EPS = 1e-8;
    private static final Setup SWORD = weapon(WeaponType.NETHERITE_SWORD, Map.of());
    private static SimTuning tuning;
    private static SetupSpace setups;

    @BeforeAll
    static void loadTuning() throws Exception {
        tuning = SimTuning.load(Path.of("src/main/resources"));
        setups = new SetupSpace(tuning);
    }

    @Test
    void deepWoundsBoostsOneInclusiveBleedRollAndKeepsTheExistingCadenceOnRefresh() {
        final var plain = fighter(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 1)));
        final var boosted = fighter(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 1, "Deep Wounds", 3)));
        final var victim = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
        final var probe = new Probe();
        probe.monitorBase = 1.0;
        probe.swing(plain, victim, 0, 9); // base threshold 8
        assertEquals(0, victim.level(Status.BLEED));
        probe.swing(boosted, victim, 0, 15); // VIII * 1.75 rounds to 14
        assertEquals(0, victim.level(Status.BLEED));

        int now = 0;
        for (final int tick : new int[]{0, 10, 30, 40, 60, 70}) {
            probe.advance(boosted, victim, now + 1, tick);
            probe.swing(boosted, victim, tick, 14);
            now = tick;
        }
        assertEquals(6, victim.level(Status.BLEED)); // Deep Wounds III raises the cap from 5 to 8
        final int swings = probe.hits;
        probe.advance(boosted, victim, 71, 169);
        assertEquals(6, victim.level(Status.BLEED));
        probe.advance(boosted, victim, 170, 171);
        assertEquals(0, victim.level(Status.BLEED));
        assertEquals(List.of(20, 40, 60, 80, 100, 120, 140, 160), probe.ticks(Status.BLEED));
        assertEquals(8, probe.draws); // one Bleed roll per swing, not per stack, never on ticks
        assertEquals(swings, probe.hits);
        for (final Pulse pulse : probe.pulses) assertEquals(boosted.setup(), pulse.source);
        assertEquals(CombatMath.mitigateMelee(hit(boosted, victim, 20), 1.0).healthLoss(),
                probe.pulses.getFirst().damage.healthLoss(), EPS); // two stacks, passed through armor
        assertEquals(CombatMath.mitigateMelee(hit(boosted, victim, 80), 3.0).healthLoss(),
                probe.pulses.getLast().damage.healthLoss(), EPS);
    }

    @Test
    void bleedCapReachesEightAtDeepWoundsThreeAndLowerCapNeverShrinksStacks() {
        final var boosted = fighter(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 1, "Deep Wounds", 3)));
        final var plain = fighter(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 1)));
        final var victim = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
        final var probe = new Probe();
        probe.monitorBase = 1.0;

        for (int i = 0; i < 8; i++) probe.swing(boosted, victim, i * 10, 0);
        assertEquals(8, victim.level(Status.BLEED), "Deep Wounds III grows past the base cap of 5 to 8");

        probe.swing(plain, victim, 80, 0);
        assertEquals(8, victim.level(Status.BLEED), "a lower-cap attacker must not reduce existing stacks");

        final var plainVictim = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
        for (int i = 0; i < 8; i++) probe.swing(plain, plainVictim, i * 10, 0);
        assertEquals(5, plainVictim.level(Status.BLEED), "without Deep Wounds the cap stays at the base 5");
    }

    @Test
    void devourUsesLiveBleedAndAnAlignedExpiryPaysItsFinalPulse() {
        final var axe = fighter(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 1, "Devour", 4)));
        final var victim = fighter(SWORD);
        final var probe = new Probe();
        probe.monitorBase = 1.0;
        probe.swing(axe, victim, 0, 8);
        assertEquals(10.0, probe.at(Lane.DEVOUR), EPS); // the MONITOR application cannot boost its own hit
        probe.advance(axe, victim, 1, 10);
        probe.swing(axe, victim, 10, 99);
        assertEquals(10.5, probe.at(Lane.DEVOUR), EPS); // Devour IV vs 1 Bleed stack = +5% (level + 1)
        probe.advance(axe, victim, 11, 100);
        assertEquals(List.of(20, 40, 60, 80, 100), probe.ticks(Status.BLEED));
        assertEquals(0, victim.level(Status.BLEED));
        probe.swing(axe, victim, 100, 99);
        assertEquals(10.0, probe.at(Lane.DEVOUR), EPS);
    }

    @Test
    void attributedBleedKeepsGearSetModifiersWithoutReenteringHitProcs() {
        final var source = fighter(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 1)).withGearSet("phantom"));
        final var victim = fighter(SWORD.withGearSet("yeti"));
        final var probe = new Probe();
        probe.monitorBase = 1.0;
        probe.swing(source, victim, 0, 0);
        probe.advance(source, victim, 1, 20);
        final double roundedBase = 0.58; // 0.5 * Phantom 1.25 * Yeti 0.925, rounded by the set lane finalizer.
        assertEquals(CombatMath.mitigateMelee(hit(source, victim, 20), roundedBase).healthLoss(),
                probe.pulses.getFirst().damage.healthLoss(), EPS);
        assertEquals(1, probe.draws);
        assertEquals(1, probe.hits);
    }

    @Test
    void viperTicksAtVanillaRemainingDurationBoundariesAndDoesNotKillAtOneHp() {
        for (int level = 1; level <= 3; level++) {
            final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Poison", level)));
            final var victim = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
            victim.applyStatus(Status.HEALTH_BOOST, 10, 200);
            victim.heal(100.0);
            final var probe = new Probe();
            probe.monitorBase = 0.0; // Viper belongs to HIGHEST, not the positive-damage MONITOR gate.
            probe.swing(attacker, victim, 0, 0);
            assertEquals(level + 1, victim.level(Status.POISON));
            probe.advance(attacker, victim, 1, 101);
            assertEquals(List.of(8, 16, 33).get(level - 1), probe.ticks(Status.POISON).size());
            assertEquals(level == 3 ? 2 : 5, probe.ticks(Status.POISON).getFirst());
            assertTrue(probe.pulses.stream().allMatch(pulse -> pulse.damage.healthLoss() == 1.0));
            assertEquals(0, victim.level(Status.POISON));
        }

        final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Poison", 3)));
        final var victim = fighter(SWORD);
        victim.damage(18.5);
        final var probe = new Probe();
        probe.monitorBase = 0.0;
        probe.swing(attacker, victim, 0, 0);
        probe.advance(attacker, victim, 1, 100);
        assertEquals(0.5, victim.health()); // vanilla guard tests pre-tick HP > 1, not the resulting HP.
        assertEquals(List.of(2), probe.ticks(Status.POISON));
    }

    @Test
    void poisonFallsBackWhenAbsentOrPartialAndHonorsOverrides(@TempDir final Path temp) throws Exception {
        final Path shipped = Path.of("src/main/resources");
        for (final String file : List.of("config.yml", "Enchantments.yml", "strength.yml", "sets.yml")) {
            Files.copy(shipped.resolve(file), temp.resolve(file));
        }

        // Absent Poison.Tuning (legacy) falls back to shared ForkEnchantSettings.DEFAULTS.poison().
        final var enchantFile = temp.resolve("Enchantments.yml").toFile();
        final var yaml = YamlConfiguration.loadConfiguration(enchantFile);
        yaml.set("Enchantments.Poison.Tuning", null);
        yaml.save(enchantFile);
        final SimTuning absent = SimTuning.load(temp);
        assertPoisonBehavior(absent, 1, 2, 100);

        // Partial Poison.Tuning overrides only the specified key; missing key uses default.
        yaml.set("Enchantments.Poison.Tuning.Duration-Ticks", 40);
        yaml.save(enchantFile);
        final SimTuning partial = SimTuning.load(temp);
        assertPoisonBehavior(partial, 1, 2, 40);

        // Explicit custom override reaches both duration and status level.
        yaml.set("Enchantments.Poison.Tuning.Duration-Ticks", 60);
        yaml.set("Enchantments.Poison.Tuning.Amplifier", 2);
        yaml.save(enchantFile);
        final SimTuning overridden = SimTuning.load(temp);
        assertPoisonBehavior(overridden, 1, 3, 60);

        // Explicit invalid value stays strict and throws.
        yaml.set("Enchantments.Poison.Tuning.Duration-Ticks", 1.5);
        yaml.save(enchantFile);
        final SimTuning invalid = SimTuning.load(temp);
        assertThrows(IllegalArgumentException.class, () -> assertPoisonBehavior(invalid, 1, 3, 60));
    }

    private void assertPoisonBehavior(final SimTuning custom, final int enchantLevel,
                                      final int expectedStatusLevel, final int expectedDurationTicks) {
        final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Poison", enchantLevel)));
        final var victim = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
        victim.applyStatus(Status.HEALTH_BOOST, 10, 200);
        victim.heal(100.0);
        final var probe = new Probe(custom);
        probe.monitorBase = 0.0;
        probe.swing(attacker, victim, 0, 0);
        assertEquals(expectedStatusLevel, victim.level(Status.POISON));
        probe.advance(attacker, victim, 1, expectedDurationTicks - 1);
        assertEquals(expectedStatusLevel, victim.level(Status.POISON));
        probe.advance(attacker, victim, expectedDurationTicks, expectedDurationTicks);
        assertEquals(0, victim.level(Status.POISON));
    }

    @Test
    void witherMoltenAndFireAspectUseTheirOwnNativeTickCounts() {
        final var attacker = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
        final var defender = fighter(SWORD.withPiece(ArmorSlot.FEET, armor(Map.of("Wither", 1, "Molten", 2))));
        final var retaliation = new Probe();
        retaliation.monitorBase = 0.0;
        retaliation.swing(attacker, defender, 0, 10, 11);
        assertEquals(3, attacker.level(Status.WITHER));
        retaliation.advance(attacker, defender, 1, 81);
        assertEquals(List.of(1, 11, 21, 31), retaliation.ticks(Status.WITHER));
        assertEquals(List.of(1, 21, 41, 61), retaliation.ticks(Status.FIRE));
        assertEquals(12.0, attacker.health()); // armor doesn't mitigate either native pulse.
        assertTrue(retaliation.pulses.stream().allMatch(pulse -> pulse.source.equals(defender.setup())));

        final Setup flame = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, 2, Map.of()));
        assertTrue(setups.neighbors(flame).stream().allMatch(next -> next.weapon().fireAspect() == 0
                || next.weapon().type().kind() == WeaponType.Kind.SWORD));
        assertThrows(IllegalArgumentException.class, () -> setups.validate(
                SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_AXE, 0, 2, Map.of()))));
        final var target = fighter(SWORD.withPiece(ArmorSlot.CHEST, armor(Map.of())));
        final var fire = new Probe();
        final var wielder = fighter(flame);
        fire.swing(wielder, target, 0);
        fire.advance(wielder, target, 1, 161);
        assertEquals(List.of(1, 21, 41, 61, 81, 101, 121, 141), fire.ticks(Status.FIRE));
        assertTrue(fire.pulses.stream().allMatch(pulse -> pulse.source.equals(flame)));
    }

    @Test
    void nativeMagicBypassesArmorButUsesProtectionResistanceAndAbsorption() {
        final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Poison", 3)));
        final var target = fighter(SWORD.withPiece(ArmorSlot.CHEST, new ArmorPiece(ArmorMaterial.NETHERITE, 4, 0, Map.of())));
        target.applyStatus(Status.RESISTANCE, 1, 100);
        target.applyStatus(Status.ABSORPTION, 1, 100);
        final var probe = new Probe();
        probe.monitorBase = 0.0;
        probe.swing(attacker, target, 0, 0);
        probe.advance(attacker, target, 1, 2);
        assertEquals(20.0, target.health(), EPS);
        assertEquals(4.0 - 0.84 * 0.8, target.absorption(), EPS);
        assertEquals(0.84 * 0.8, probe.pulses.getFirst().damage.absorbed(), EPS);
    }

    @Test
    void enderWalkerSharesItsCappedHealCooldownAcrossWitherAndPoison() {
        for (int level = 3; level <= 5; level++) {
            final var wearer = fighter(SWORD.withPiece(ArmorSlot.FEET, armor(Map.of("Ender Walker", level))));
            final var enemy = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Poison", 3))
                    .withPiece(ArmorSlot.HEAD, armor(Map.of("Wither", 1))));
            final var probe = new Probe();
            probe.monitorBase = 0.0;
            wearer.damage(0.3);
            probe.swing(wearer, enemy, 0, 0);
            probe.swing(enemy, wearer, 0, 0);
            probe.advance(enemy, wearer, 1, 1); // Wither: immediate first tick.
            assertEquals(level >= 4 ? 20.0 : 19.7, wearer.health(), EPS);
            wearer.damage(wearer.health() - 19.0);
            probe.advance(enemy, wearer, 2, 20);
            assertEquals(19.0, wearer.health(), EPS); // Poison does not heal on the Wither cooldown.
            probe.advance(enemy, wearer, 21, 21);
            assertEquals(level >= 4 ? 19.5 : 19.0, wearer.health(), EPS);
            assertFalse(probe.ticks(Status.POISON).isEmpty());
            assertFalse(probe.ticks(Status.WITHER).isEmpty());
            assertTrue(probe.pulses.stream().allMatch(pulse -> pulse.damage.healthLoss() == 0.0));
            assertEquals(2, probe.draws);
        }
    }

    @Test
    void zeroLossLifestealAndEnlightenedHealImmediatelyAndVampireSkipsPendingRolls() {
        final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", 5, "Vampire", 3)));
        final var defender = fighter(SWORD.withPiece(ArmorSlot.FEET, armor(Map.of("Enlightened", 5)))
                .withPiece(ArmorSlot.HEAD, armor(Map.of("Enlightened", 2))));
        attacker.damage(2.0);
        defender.damage(6.0);
        attacker.applyStatus(Status.ABSORPTION, 1, 160);
        defender.applyStatus(Status.ABSORPTION, 1, 160);
        final var probe = new Probe();
        probe.monitorBase = 0.0;
        probe.swing(attacker, defender, 0, 35, 15, 30, 15);
        assertEquals(18.0, attacker.health()); // Lifesteal procced but the hit dealt no health damage: no heal.
        assertEquals(20.0, defender.health()); // both Enlightened pieces contributed 5 + 2 HP, capped at 20.
        assertEquals(4.0, attacker.absorption());
        assertEquals(4.0, defender.absorption());
        attacker.heal(2.0); // restore the setup so the Vampire cap assertions below are unchanged

        probe.advance(attacker, defender, 1, 10);
        probe.swing(attacker, defender, 10, 99, 99, 99); // Lifesteal and Enlightened roll, pending Vampire does not.
        // (no damage is dealt, so Lifesteal could not have healed even had it procced)
        attacker.damage(5.0);
        assertEquals(19.0, attacker.health());
        probe.advance(attacker, defender, 11, 59);
        assertEquals(19.0, attacker.health());
        probe.advance(attacker, defender, 60, 60);
        assertEquals(20.0, attacker.health()); // delayed III heal capped at max health

        probe.swing(attacker, defender, 60, 99, 15, 99, 99);
        attacker.damage(8.0);
        probe.advance(attacker, defender, 61, 120);
        assertEquals(15.0, attacker.health()); // a new pending heal after the first one cleared; III heals exactly 3
        assertEquals(11, probe.draws);
    }

    @Test
    void lifestealHealsTheConfiguredShareOfActualHealthLossPerLevel() {
        final double[] shares = {0.20, 0.30, 0.40, 0.50, 0.60};
        for (int level = 1; level <= 5; level++) {
            final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", level)));
            final var defender = fighter(SWORD);
            attacker.damage(15.0);
            final var probe = new Probe();
            probe.monitorBase = 8.0;
            final double loss = CombatMath.mitigateMelee(hit(attacker, defender, 0), 8.0).healthLoss();
            assertTrue(loss > 1.0);
            probe.swing(attacker, defender, 0, 0);
            assertEquals(20.0 - loss, defender.health(), EPS);
            assertEquals(5.0 + shares[level - 1] * loss, attacker.health(), EPS, "Lifesteal " + level);
        }
    }

    @Test
    void lifestealIsCappedByMaxHealthAndByTheVictimsRemainingHealth() {
        final var wielder = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", 5)));
        final var defender = fighter(SWORD);
        wielder.damage(1.0);
        final var probe = new Probe();
        probe.monitorBase = 8.0;
        probe.swing(wielder, defender, 0, 0);
        assertEquals(20.0, wielder.health(), EPS); // 60% of the loss would overheal

        final var lethal = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", 5)));
        final var dying = fighter(SWORD);
        lethal.damage(15.0);
        dying.damage(18.0); // 2 HP left
        probe.monitorBase = 20.0;
        probe.swing(lethal, dying, 0, 0);
        assertFalse(dying.alive());
        assertEquals(5.0 + 0.6 * 2.0, lethal.health(), EPS); // only the health the victim had left counts
    }

    @Test
    void lifestealHealsNothingOnACancelledHitButIsStillConsumed() {
        final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", 5)));
        final var defender = fighter(SWORD);
        attacker.damage(10.0);
        final var cancelling = new Probe() {
            @Override public boolean cancel(final Hit hit, final Lane checkpoint, final HitState state) {
                return checkpoint == Lane.FEIGN_DEATH; // after the proc was accepted
            }
        };
        cancelling.monitorBase = 8.0;
        cancelling.swing(attacker, defender, 0, 0);
        assertEquals(10.0, attacker.health(), EPS);
        assertEquals(20.0, defender.health(), EPS);

        // The dropped proc does not leak into the next landed hit that did not roll Lifesteal.
        final var probe = new Probe();
        probe.monitorBase = 8.0;
        probe.swing(attacker, defender, 10, 99);
        assertEquals(10.0, attacker.health(), EPS);
    }

    @Test
    void lifestealHealIsReducedByBlightOnTheAttacker() {
        final var attacker = fighter(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", 5)));
        final var defender = fighter(SWORD);
        attacker.damage(15.0);
        attacker.blight(0.5, 200);
        final var probe = new Probe();
        probe.monitorBase = 8.0;
        final double loss = CombatMath.mitigateMelee(hit(attacker, defender, 0), 8.0).healthLoss();
        probe.swing(attacker, defender, 0, 0);
        assertEquals(5.0 + 0.5 * 0.6 * loss, attacker.health(), EPS);
    }

    @Test
    void periodicDamageCanWinBeforeTheNextMeleeSwingAndKeepsItsSource() {
        final Setup flame = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, 1, Map.of()));
        final var pulses = new ArrayList<Pulse>();
        final var melee = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override public double monitor(final Hit hit, final double base, final double capture) {
                assertEquals(0, hit.tick()); // no later melee action after the killing fire tick
                return hit.attacker().setup().equals(flame) ? 19.5 : 0.0;
            }

            @Override public void periodic(final Hit hit, final Status status, final Result damage) {
                pulses.add(new Pulse(hit.tick(), status, hit.attacker().setup(), damage));
                assertEquals(0.0, hit.defender().health());
            }
        });
        // Ten ticks hold exactly one attack window (tick 0), which goes to a randomly chosen side.
        final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING, DuelPolicy.DEFAULT.bow(), 10);
        final Matchup match = new Matchup(tuning, policy, melee);
        final WinRate flameFirst = match.run(flame, SWORD, 20, 7L);
        final WinRate flameSecond = match.run(SWORD, flame, 20, 7L);
        assertEquals(0, flameFirst.winsB());
        assertEquals(0, flameSecond.winsA());
        assertTrue(flameFirst.winsA() > 0 && flameFirst.draws() > 0); // the plain sword may take the window instead
        assertEquals(flameFirst.winsA(), flameSecond.winsB());
        assertEquals(flameFirst.winsA() * 2, pulses.size());
        for (final Pulse pulse : pulses) assertEquals(new Pulse(1, Status.FIRE, flame, new Result(0.0, 0.5)), pulse);
    }

    @Test
    void seededBleedAndLifestealMatchupHasRepeatableHealthAndCleanTrialState() {
        final Setup axe = protectedSet(weapon(WeaponType.NETHERITE_AXE, Map.of("Bleed", 6, "Deep Wounds", 3)));
        final Setup sword = protectedSet(weapon(WeaponType.NETHERITE_SWORD, Map.of("Lifesteal", 5)));
        final var trace = new ArrayList<String>();
        final var seen = new HashSet<Long>();
        final var melee = new MeleeResolver(new MeleeResolver.Hooks() {
            @Override public void trace(final Hit hit, final Lane lane, final double base) {
                if (lane != Lane.SERVER) return;
                if (seen.add(hit.trialSeed())) {
                    assertEquals(0, hit.tick());
                    assertEquals(20.0, hit.defender().health());
                    assertEquals(20.0, hit.attacker().health());
                    assertEquals(0, hit.defender().level(Status.BLEED));
                    assertEquals(0, hit.attacker().level(Status.BLEED));
                }
                trace.add("H:" + hit.trialSeed() + ":" + hit.tick() + ":" + hit.attacker().health() + ":" + hit.defender().health());
            }

            @Override public void periodic(final Hit hit, final Status status, final Result damage) {
                trace.add("P:" + hit.trialSeed() + ":" + hit.tick() + ":" + status + ":" + hit.defender().health());
            }
        });
        final var match = new Matchup(tuning, new DuelPolicy(DuelPolicy.Stance.STANDING, DuelPolicy.DEFAULT.bow(), 240), melee);
        final WinRate first = match.run(axe, sword, 12, 918532L);
        assertEquals(12, seen.size());
        assertTrue(trace.stream().anyMatch(line -> line.startsWith("P:") && line.contains("BLEED")));
        final List<String> expected = List.copyOf(trace);
        trace.clear();
        seen.clear();
        assertEquals(first, match.run(axe, sword, 12, 918532L));
        assertEquals(expected, trace);
    }

    private static Setup weapon(final WeaponType type, final Map<String, Integer> enchants) {
        return new Setup(new Weapon(type, 0, enchants));
    }

    private static ArmorPiece armor(final Map<String, Integer> enchants) {
        return new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants);
    }

    private static Setup protectedSet(final Setup setup) {
        Setup result = setup.withGearSet("yijki");
        for (final ArmorSlot slot : ArmorSlot.values()) {
            result = result.withPiece(slot, new ArmorPiece(ArmorMaterial.GEAR_SET, 4, 0, Map.of()));
        }
        return result;
    }

    private static FighterState fighter(final Setup setup) {
        return new FighterState(setups.validate(setup), setups.gearEffects(setup));
    }

    private static Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        // These tests script every proc roll; durability has its own tests, so keep it out of the roll stream.
        final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, 4, false, 20, 25);
        return new Hit(1L, tick, policy, tuning, new SplittableRandom(1L), attacker, defender);
    }

    private record Pulse(int tick, Status status, Setup source, Result damage) {}

    private static class Probe implements MeleeResolver.Hooks {
        final SimTuning probeTuning;
        final ArrayDeque<Integer> rolls = new ArrayDeque<>();
        final List<Pulse> pulses = new ArrayList<>();
        final Map<Lane, Double> last = new EnumMap<>(Lane.class);
        Double monitorBase;
        int draws;
        int hits;
        final MeleeResolver resolver = new MeleeResolver(this, ignored -> {
            draws++;
            assertFalse(rolls.isEmpty(), "Unexpected proc roll");
            return rolls.remove();
        });

        Probe() {
            this(tuning);
        }

        Probe(final SimTuning probeTuning) {
            this.probeTuning = probeTuning;
        }

        private Hit makeHit(final FighterState a, final FighterState b, final int tick) {
            final var policy = new DuelPolicy(DuelPolicy.Stance.STANDING, DuelPolicy.DEFAULT.bow(), 1200, 4, false, 20, 25);
            return new Hit(1L, tick, policy, this.probeTuning, new SplittableRandom(1L), a, b);
        }

        void swing(final FighterState a, final FighterState b, final int tick, final int... expectedRolls) {
            for (final int roll : expectedRolls) rolls.add(roll);
            a.advanceTo(tick);
            b.advanceTo(tick);
            resolver.resolve(makeHit(a, b, tick));
            assertTrue(rolls.isEmpty(), "Missing expected proc roll");
        }

        void advance(final FighterState a, final FighterState b, final int from, final int through) {
            for (int tick = from; tick <= through && a.alive() && b.alive(); tick++) {
                a.advanceTo(tick);
                b.advanceTo(tick);
                resolver.tick(makeHit(a, b, tick));
                resolver.tick(makeHit(b, a, tick));
            }
        }

        double at(final Lane lane) { return last.get(lane); }
        List<Integer> ticks(final Status effect) {
            return pulses.stream().filter(pulse -> pulse.status == effect).map(Pulse::tick).toList();
        }

        @Override
        public double monitor(final Hit hit, final double base, final double captured) {
            hits++;
            return monitorBase == null ? base : monitorBase;
        }

        @Override public void trace(final Hit hit, final Lane lane, final double base) { last.put(lane, base); }

        @Override
        public void periodic(final Hit hit, final Status status, final Result damage) {
            pulses.add(new Pulse(hit.tick(), status, hit.attacker().setup(), damage));
        }
    }
}
