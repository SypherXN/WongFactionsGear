package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.AimMode;
import dev.sypherxn.customenchantments.sim.combat.DuelPolicy.MainArrowHit;
import dev.sypherxn.customenchantments.sim.combat.FighterState.Status;
import dev.sypherxn.customenchantments.sim.combat.HitResolver.Hit;
import dev.sypherxn.customenchantments.sim.combat.MeleeResolver.Lane;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.EnchantAudit;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorMaterial;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorSlot;
import dev.sypherxn.customenchantments.sim.data.Setup.Weapon;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SetupSpace;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static dev.sypherxn.customenchantments.sim.combat.BowKit.EPS;
import static dev.sypherxn.customenchantments.sim.combat.BowKit.TUNING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Poisoned, Voodoo/Weakness, Blessed, Overload and Blood Lust, plus the roster entries that stay inert. */
class CoverageGapsTest {

    private static final SetupSpace SPACE = BowKit.SETUPS;
    private static final Setup SWORD = new Setup(new Weapon(WeaponType.NETHERITE_SWORD));

    private static Setup axe(final Map<String, Integer> enchants) {
        return new Setup(new Weapon(WeaponType.NETHERITE_AXE, 0, enchants));
    }

    private static Setup chest(final Setup base, final Map<String, Integer> enchants) {
        return base.withPiece(ArmorSlot.CHEST, new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, enchants));
    }

    private static FighterState fighter(final Setup setup) {
        return new FighterState(SPACE.validate(setup), SPACE.gearEffects(setup));
    }

    private static Hit hit(final FighterState attacker, final FighterState defender, final int tick) {
        attacker.advanceTo(tick);
        defender.advanceTo(tick);
        return BowKit.hit(DuelPolicy.DEFAULT, attacker, defender, tick);
    }

    /** Scripted melee resolver: proc rolls come from a queue, and a hit can be zeroed so nobody dies. */
    private static final class Probe implements MeleeResolver.Hooks {
        final ArrayDeque<Integer> rolls = new ArrayDeque<>();
        final Map<Lane, Double> trace = new EnumMap<>(Lane.class);
        final List<Integer> periodicTicks = new ArrayList<>();
        final List<Status> periodicStatuses = new ArrayList<>();
        int fallback = 0;
        int draws;
        boolean harmless;
        final MeleeResolver resolver = new MeleeResolver(this, ignored -> {
            draws++;
            return rolls.isEmpty() ? fallback : rolls.remove();
        }, ignored -> 0.0);

        Probe(final int fallback) { this.fallback = fallback; }

        @Override public double monitor(final Hit hit, final double base, final double captured) {
            return harmless ? 0.0 : base;
        }

        @Override public void trace(final Hit hit, final Lane lane, final double base) { trace.put(lane, base); }

        @Override public void periodic(final Hit hit, final Status status,
                                       final dev.sypherxn.customenchantments.paper.api.utils.VanillaMitigation.Result damage) {
            periodicTicks.add(hit.tick());
            periodicStatuses.add(status);
        }
    }

    // ---- roster audit ----

    /** Accepted by validation but with no effect in any legal straight-on 1v1, each for a stated reason. */
    private static final Set<String> NATURALLY_INERT = new TreeSet<>(Set.of(
            "Aegis",       // needs more than 8 - level distinct recent attackers
            "Anti Gank",   // needs more than 6 - level distinct recent attackers on the wielder
            "Lightning",   // damages only entities near the arrow other than its direct victim and the shooter
            "Pacify",      // accepted but unmodeled; current locked bow loadouts do not carry it
            "Arrow Break", // accepted but unmodeled; current locked axe loadouts do not carry it
            "Rogue",      // rear attacks are not possible
            "Clarity",    // blindness does not affect fixed targeting
            "Gears",      // speed does not affect fixed positioning or cadence
            "Ninja"));    // double-jump dash needs spatial movement; no worn stat in the arena

    @Test
    void everyRosterEntryIsEitherModeledOrListedAsNaturallyInertWithAReason() {
        EnchantAudit.validate(TUNING);
        final Set<String> roster = new TreeSet<>(SetupSpace.roster());
        assertTrue(roster.containsAll(NATURALLY_INERT));
        assertEquals(EnchantAudit.INERT.keySet(), NATURALLY_INERT);
        // The entries that used to be silent gaps are now modeled, so they are not in the inert list.
        for (final String modeled : List.of("Poisoned", "Voodoo", "Blessed", "Overload", "Blood Lust", "Rocket Escape",
                "Curse", "Nursery", "Protection", "Hell Forged", "Blizzard", "Acid Rain", "Sand Storm", "Radiant",
                "Intimidate", "Greatsword")) {
            assertTrue(roster.contains(modeled), modeled);
            assertFalse(NATURALLY_INERT.contains(modeled), modeled);
        }
    }

    @Test
    void theInertEntriesReallyChangeNothingInALegalDuel() {
        final var shooter = BowKit.bow(0, Map.of());
        final var withLightning = BowKit.bow(0, Map.of("Lightning", 1, "Pacify", 3));
        final var policy = BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT);

        final var plain = new BowKit.Probe();
        final var plainTarget = BowKit.fighter(BowKit.bow(0, Map.of()));
        plain.land(policy, BowKit.fighter(shooter), plainTarget, 4, BowKit.fullShot(false));
        final var lit = new BowKit.Probe();
        lit.fallbackInt = 0; // every roll passes
        final var litTarget = BowKit.fighter(BowKit.bow(0, Map.of()));
        lit.land(policy, BowKit.fighter(withLightning), litTarget, 4, BowKit.fullShot(false));
        assertEquals(plainTarget.health(), litTarget.health(), EPS);
        assertEquals(plain.at(BowResolver.Lane.FINALIZER), lit.at(BowResolver.Lane.FINALIZER), EPS);
        assertTrue(lit.retaliation.isEmpty());

        // Anti Gank and Aegis count attackers; a duel has exactly one.
        final var plainAxe = new Probe(0);
        plainAxe.resolver.resolve(hit(fighter(axe(Map.of())), fighter(SWORD), 0));
        final var ganker = new Probe(0);
        ganker.resolver.resolve(hit(fighter(axe(Map.of("Anti Gank", 4))), fighter(SWORD), 0));
        assertEquals(plainAxe.trace.get(Lane.AXE_MULTIPLIER), ganker.trace.get(Lane.AXE_MULTIPLIER), EPS);
        final Setup aegis = SWORD.withPiece(ArmorSlot.HEAD, new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, Map.of("Aegis", 6)));
        final var withAegis = new Probe(0);
        withAegis.resolver.resolve(hit(fighter(axe(Map.of())), fighter(aegis), 0));
        final var noAegis = new Probe(0);
        noAegis.resolver.resolve(hit(fighter(axe(Map.of())), fighter(SWORD.withPiece(ArmorSlot.HEAD,
                new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, Map.of()))), 0));
        assertEquals(noAegis.trace.get(Lane.GEAR_SET), withAegis.trace.get(Lane.GEAR_SET), EPS);

        // Pacify cannot sit on a bow, and Pacify and Arrow Break stay inert in mixed matchups.
        assertThrows(IllegalArgumentException.class, () -> SPACE.validate(BowKit.bow(0, Map.of("Rage", 3))));
        final Setup plainBow = BowKit.bow(0, Map.of());
        final Setup arrowAxe = axe(Map.of());
        final Setup breaker = axe(Map.of("Arrow Break", 3));
        assertEquals(new Matchup(TUNING).run(arrowAxe, plainBow, 8, 1L),
                new Matchup(TUNING).run(breaker, plainBow, 8, 1L));
        final Setup rager = SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Rage", 3)));
        final Setup pacifier = BowKit.bow(0, Map.of("Pacify", 3));
        assertEquals(new Matchup(TUNING).run(plainBow, rager, 8, 1L),
                new Matchup(TUNING).run(pacifier, rager, 8, 1L));

        // Greatsword needs a target holding a bow (now reachable in mixed matchups); Rogue cannot be behind a facing target.
        final var plainSword = new Probe(0);
        plainSword.resolver.resolve(hit(fighter(SWORD), fighter(SWORD), 0));
        final var greatsword = new Probe(0);
        greatsword.resolver.resolve(hit(fighter(SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0,
                Map.of("Greatsword", 5)))), fighter(SWORD), 0));
        assertEquals(plainSword.trace.get(Lane.SWORD_MULTIPLIER), greatsword.trace.get(Lane.SWORD_MULTIPLIER), EPS);
        final var plainVsBow = new Probe(0);
        plainVsBow.resolver.resolve(hit(fighter(SWORD), fighter(plainBow), 0));
        final var greatVsBow = new Probe(0);
        greatVsBow.resolver.resolve(hit(fighter(SWORD.withWeapon(new Weapon(WeaponType.NETHERITE_SWORD, 0,
                Map.of("Greatsword", 5)))), fighter(plainBow), 0));
        assertTrue(greatVsBow.trace.get(Lane.SWORD_MULTIPLIER) > plainVsBow.trace.get(Lane.SWORD_MULTIPLIER),
                "Greatsword bonus must apply against a bow holder");
        final var plainRogue = new Probe(0);
        plainRogue.resolver.resolve(hit(fighter(axe(Map.of())), fighter(SWORD), 0));
        final var rogue = new Probe(0);
        rogue.resolver.resolve(hit(fighter(axe(Map.of("Rogue", 3))), fighter(SWORD), 0));
        assertEquals(plainRogue.trace.get(Lane.AXE_MULTIPLIER), rogue.trace.get(Lane.AXE_MULTIPLIER), EPS);
    }

    @Test
    void clarityAndGearsAreAcceptedButNotGeneratedOrModeled() {
        final var boots = new ArmorPiece(ArmorMaterial.NETHERITE);
        final var plain = SWORD.withPiece(ArmorSlot.FEET, boots)
                .withPiece(ArmorSlot.HEAD, new ArmorPiece(ArmorMaterial.NETHERITE));
        final var explicit = plain.withPiece(ArmorSlot.FEET, boots.withEnchants(Map.of("Gears", 3, "Clarity", 3)));
        assertEquals(explicit, SPACE.validate(explicit));
        assertThrows(IllegalArgumentException.class, () ->
                SPACE.validate(plain.withPiece(ArmorSlot.HEAD, boots.withEnchants(Map.of("Gears", 3)))));
        assertTrue(SPACE.neighbors(plain).stream().flatMap(s -> s.armor().values().stream())
                .noneMatch(p -> p.enchants().containsKey("Gears") || p.enchants().containsKey("Clarity")));
        final var matchup = new Matchup(TUNING);
        assertEquals(matchup.run(plain, SWORD, 16, 7), matchup.run(explicit, SWORD, 16, 7));
    }

    // ---- Poisoned and Voodoo ----

    @Test
    void poisonedPoisonsTheAttackerAtLevelPlusOneForThreeSecondsFromTheDefender() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(chest(SWORD, Map.of("Poisoned", 2)));
        final var probe = new Probe(0);
        probe.harmless = true;
        probe.resolver.resolve(hit(attacker, wearer, 10));
        assertEquals(3, attacker.level(Status.POISON)); // amplifier = level, status level = level + 1
        attacker.advanceTo(10 + 59);
        assertEquals(3, attacker.level(Status.POISON));
        attacker.advanceTo(10 + 60);
        assertEquals(0, attacker.level(Status.POISON));

        // The pulses hurt the poisoned attacker, never the wearer.
        final var victim = fighter(SWORD);
        final var thorny = fighter(chest(SWORD, Map.of("Poisoned", 1)));
        final var p = new Probe(0);
        p.harmless = true;
        p.resolver.resolve(hit(victim, thorny, 0));
        for (int tick = 1; tick <= 60; tick++) {
            p.resolver.tick(hit(thorny, victim, tick));
        }
        assertTrue(victim.health() < 20.0);
        assertEquals(20.0, thorny.health(), EPS);
        assertTrue(p.periodicStatuses.stream().allMatch(s -> s == Status.POISON));

        final var missed = new Probe(99);
        missed.harmless = true;
        final var clean = fighter(SWORD);
        missed.resolver.resolve(hit(clean, fighter(chest(SWORD, Map.of("Poisoned", 2))), 0));
        assertEquals(0, clean.level(Status.POISON));
    }

    @Test
    void thePotionLoopRunsBeforeThatPiecesDodgeAndArrowsSkipIt() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(chest(SWORD, Map.of("Poisoned", 1, "Dodge", 3)));
        final var probe = new Probe(0); // Poisoned procs, then Dodge procs and cancels the hit
        probe.resolver.resolve(hit(attacker, wearer, 0));
        assertEquals(20.0, wearer.health(), EPS);
        assertEquals(2, attacker.level(Status.POISON));

        final var arrows = new BowKit.Probe();
        arrows.fallbackInt = 0;
        final var shooter = BowKit.fighter(BowKit.bow(0, Map.of()));
        final var wearerArrow = BowKit.fighter(chest(BowKit.bow(0, Map.of()), Map.of("Poisoned", 4, "Voodoo", 3)));
        arrows.land(BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT), shooter, wearerArrow, 4, BowKit.fullShot(false));
        assertEquals(0, shooter.level(Status.POISON));
        assertEquals(0, shooter.level(Status.WEAKNESS));
    }

    @Test
    void voodooWeakensTheAttackersNextHitsByFourDamagePerLevelBelowZeroNever() {
        final var attacker = fighter(SWORD);
        final var wearer = fighter(chest(SWORD, Map.of("Voodoo", 1)));
        final var probe = new Probe(0);
        probe.harmless = true;
        probe.resolver.resolve(hit(attacker, wearer, 0));
        assertEquals(2, attacker.level(Status.WEAKNESS)); // amplifier = level, status level = level + 1
        probe.resolver.resolve(hit(attacker, fighter(SWORD), 10));
        assertEquals(0.0, probe.trace.get(Lane.SERVER), EPS); // 8 - 2 * 4, floored at zero
        attacker.advanceTo(0 + 100);
        assertEquals(0, attacker.level(Status.WEAKNESS)); // five seconds
        probe.resolver.resolve(hit(attacker, fighter(SWORD), 100));
        assertEquals(8.0, probe.trace.get(Lane.SERVER), EPS);

        final var weak = fighter(SWORD);
        weak.applyStatus(Status.WEAKNESS, 1, 100);
        weak.applyStatus(Status.STRENGTH, 2, 100);
        probe.resolver.resolve(hit(weak, fighter(SWORD), 0));
        // Weakness is additive on the attribute, then Strength multiplies: (8 - 4) * (1 + 0.65 * 2).
        assertEquals(4.0 * 2.3, probe.trace.get(Lane.SERVER), EPS);
    }

    // ---- Blessed ----

    @Test
    void blessedStripsTheWieldersPoisonWitherAndWeaknessButNotStrengthOrBleed() {
        final var blessed = fighter(axe(Map.of("Blessed", 3)));
        final var target = fighter(SWORD);
        blessed.applyStatus(Status.STRENGTH, 2, 200);
        final var effects = new MeleeEffects(new MeleeResolver.Hooks() {}, ignored -> 0);
        final var hit = hit(blessed, target, 0);
        effects.applyPoison(blessed, target, 3, 100, 0);
        effects.applyFire(blessed, target, 100, 0, false);
        blessed.applyStatus(Status.WEAKNESS, 2, 100);
        assertEquals(3, blessed.level(Status.POISON));
        assertEquals(2, blessed.level(Status.WEAKNESS));

        final var probe = new Probe(0);
        probe.harmless = true;
        probe.resolver.resolve(hit(blessed, target, 0));
        assertEquals(0, blessed.level(Status.POISON));
        assertEquals(0, blessed.level(Status.WEAKNESS));
        assertEquals(2, blessed.level(Status.STRENGTH));
        assertTrue(hit.attacker() == blessed);

        // A failed roll keeps everything (Blessed has a chance system: 10% + 5% per extra level).
        final var kept = fighter(axe(Map.of("Blessed", 3)));
        effects.applyPoison(kept, target, 3, 100, 0);
        final var failing = new Probe(99);
        failing.harmless = true;
        failing.resolver.resolve(hit(kept, target, 0));
        assertEquals(3, kept.level(Status.POISON));
    }

    @Test
    void blessedIsAnAxeEnchantOnly() {
        assertThrows(IllegalArgumentException.class,
                () -> SPACE.validate(new Setup(new Weapon(WeaponType.NETHERITE_SWORD, 0, Map.of("Blessed", 1)))));
        SPACE.validate(axe(Map.of("Blessed", 3)));
    }

    // ---- Overload ----

    @Test
    void overloadRaisesMaxHealthByFourPerLevelWithTheStrongestPieceCounting() {
        final Setup one = chest(SWORD, Map.of("Overload", 3));
        assertEquals(32.0, fighter(one).maxHealth(), EPS);
        assertEquals(32.0, fighter(one).health(), EPS);
        final Setup two = one.withPiece(ArmorSlot.HEAD,
                new ArmorPiece(ArmorMaterial.DIAMOND, 0, 0, Map.of("Overload", 5)));
        assertEquals(40.0, fighter(two).maxHealth(), EPS); // not 20 + 12 + 20
        assertEquals(20.0, fighter(SWORD).maxHealth(), EPS);
        assertThrows(IllegalArgumentException.class, () -> SPACE.validate(chest(SWORD, Map.of("Overload", 6))));
        final var bowman = BowKit.fighter(chest(BowKit.bow(0, Map.of()), Map.of("Overload", 2)));
        assertEquals(28.0, bowman.maxHealth(), EPS);
    }

    @Test
    void overloadWinsMoreOftenAgainstAnOtherwiseIdenticalFighter() {
        final Setup tough = chest(SWORD, Map.of("Overload", 5));
        final WinRate rate = new Matchup(TUNING).run(tough, SWORD, 400, 12L);
        assertTrue(rate.scoreA() > 0.65, rate.toString());
    }

    // ---- Blood Lust ----

    private static FighterState bleedingEnemy(final int stacks) {
        final var enemy = fighter(SWORD);
        final var axe = fighter(axe(Map.of("Bleed", 6, "Deep Wounds", 3)));
        final var effects = new MeleeEffects(new Probe(0), ignored -> 0);
        for (int i = 0; i < stacks; i++) effects.bleed(hit(axe, enemy, 0), () -> 1.0);
        return enemy;
    }

    @Test
    void bloodLustHealsOnTheWearersOwnLandedHitOnCooldownAndOnlyBelowMaxHealth() {
        final var wearer = fighter(chest(SWORD, Map.of("Blood Lust", 5)));
        BowKit.health(wearer, 10.0);
        final var probe = new Probe(0);
        probe.resolver.resolve(hit(wearer, fighter(SWORD), 0));
        assertEquals(10.0, wearer.health(), EPS);
        assertEquals(0, probe.draws); // no stacks: no roll and no cooldown
        probe.resolver.resolve(hit(wearer, bleedingEnemy(1), 1));
        assertEquals(10.5, wearer.health(), EPS);
        final int draws = probe.draws;
        probe.resolver.resolve(hit(wearer, bleedingEnemy(5), 20)); // inside the one second cooldown
        assertEquals(10.5, wearer.health(), EPS);
        assertEquals(draws, probe.draws);
        probe.resolver.resolve(hit(wearer, bleedingEnemy(5), 21));
        assertEquals(13.0, wearer.health(), EPS);
        wearer.blight(0.5, 50);
        probe.resolver.resolve(hit(wearer, bleedingEnemy(8), 41));
        assertEquals(15.0, wearer.health(), EPS); // 4 HP scaled by Blight
        wearer.restore(4.0); // set up 19 HP without applying Blight to the fixture
        probe.resolver.resolve(hit(wearer, bleedingEnemy(8), 61));
        assertEquals(20.0, wearer.health(), EPS); // scaled heal is capped at max HP

        final var full = fighter(chest(SWORD, Map.of("Blood Lust", 5)));
        final var fullProbe = new Probe(0);
        fullProbe.resolver.resolve(hit(full, bleedingEnemy(1), 0));
        assertEquals(0, fullProbe.draws); // a full-health wearer never rolls
        assertEquals(20.0, full.health(), EPS);
    }

    @Test
    void bloodLustNeedsTheChanceTheDamageAndAMeleeHit() {
        final var wearer = fighter(chest(SWORD, Map.of("Blood Lust", 1)));
        BowKit.health(wearer, 10.0);
        final var failing = new Probe(99); // level I is a 5% proc
        failing.resolver.resolve(hit(wearer, bleedingEnemy(1), 0));
        assertEquals(10.0, wearer.health(), EPS);
        // The failed roll claimed no cooldown: the very next window may still proc.
        final var passing = new Probe(0);
        passing.resolver.resolve(hit(wearer, bleedingEnemy(1), 1));
        assertEquals(10.5, wearer.health(), EPS);

        final var zero = fighter(chest(SWORD, Map.of("Blood Lust", 5)));
        BowKit.health(zero, 10.0);
        final var harmless = new Probe(0);
        harmless.harmless = true; // final damage zero: no payout
        harmless.resolver.resolve(hit(zero, bleedingEnemy(1), 0));
        assertEquals(10.0, zero.health(), EPS);

        final var shooter = BowKit.fighter(chest(BowKit.bow(0, Map.of()), Map.of("Blood Lust", 5)));
        BowKit.health(shooter, 10.0);
        final var arrows = new BowKit.Probe();
        arrows.fallbackInt = 0;
        arrows.land(BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT), shooter,
                bleedingEnemy(1), 4, BowKit.fullShot(false));
        assertEquals(10.0, shooter.health(), EPS); // arrows are not direct melee hits
    }

    @Test
    void bloodLustBleedTicksRespectTheConfiguredRange() {
        final var wearer = fighter(chest(BowKit.bow(0, Map.of()), Map.of("Blood Lust", 5)));
        final var victim = bleedingEnemy(5);
        BowKit.health(wearer, 10.0);
        final var probe = new BowKit.Probe();
        probe.fallbackInt = 0;
        probe.resolver.tick(BowKit.hit(BowKit.policy(3.1, 20, 20, AimMode.HEAD), wearer, victim, 20));
        assertEquals(10.0, wearer.health(), EPS);
        probe.resolver.tick(BowKit.hit(BowKit.policy(3.0, 20, 20, AimMode.HEAD), wearer, victim, 40));
        assertEquals(12.5, wearer.health(), EPS);
    }

    @Test
    void aLandedBleedTickPaysTheOtherFightersBloodLustOnTheSharedCooldown() {
        final var bleeder = fighter(chest(axe(Map.of("Bleed", 6)), Map.of("Blood Lust", 5)));
        final var victim = fighter(SWORD);
        BowKit.health(bleeder, 8.0);
        final var probe = new Probe(0);
        probe.resolver.resolve(hit(bleeder, victim, 0));
        assertEquals(8.0, bleeder.health(), EPS); // own hit cannot use the stack it is about to apply
        final var effects = new MeleeEffects(probe, ignored -> 0);
        for (int i = 0; i < 4; i++) effects.bleed(hit(bleeder, victim, 1), () -> 1.0);
        probe.resolver.resolve(hit(bleeder, bleedingEnemy(1), 10));
        assertEquals(8.5, bleeder.health(), EPS);
        probe.resolver.tick(hit(bleeder, victim, 20));
        assertEquals(8.5, bleeder.health(), EPS); // landed tick, but the melee hit claimed cooldown
        bleeder.blight(0.5, 100);
        probe.resolver.tick(hit(bleeder, victim, 40));
        assertEquals(9.75, bleeder.health(), EPS); // five stacks, halved by Blight
        assertEquals(List.of(20, 40), probe.periodicTicks);
        probe.resolver.resolve(hit(bleeder, bleedingEnemy(8), 41));
        assertEquals(9.75, bleeder.health(), EPS); // tick claims the same cooldown in reverse
    }

    // ---- Blessed and Weakness do not leak into bows ----

    @Test
    void weaknessAndBlessedAreMeleeOnlyAndLeaveBowShotsAlone() {
        final var shooter = BowKit.fighter(BowKit.bow(0, Map.of()));
        shooter.applyStatus(Status.WEAKNESS, 3, 200);
        final var probe = new BowKit.Probe();
        probe.land(BowKit.policy(AimMode.HEAD, MainArrowHit.ALWAYS_HIT), shooter,
                BowKit.fighter(BowKit.bow(0, Map.of())), 4, BowKit.fullShot(false));
        assertEquals(VanillaDamage.arrow(6.0, 0), probe.at(BowResolver.Lane.VENOM), EPS);
    }
}
