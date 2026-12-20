package dev.sypherxn.customenchantments.paper.api.utils;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Immutable snapshot of the fork-only enchant effect settings. */
public record ForkEnchantSettings(
        Map<String, Aura> auras, double maxAuraRadius, Crouch crouch, Nursery nursery,
        Summon beeKeeper, Summon infestation, Summon tamer, int hulkDurationTicks,
        BattleCry battleCry, Cursed cursed, double rektMultiplier, TreeFeller treeFeller,
        Boom boom, double pullStrength, MultiArrow multiArrow, int stickyShotDurationTicks,
        VeinMiner veinMiner, int greenThumbDurabilityPoints, Effect famished, double fastTurnBonusDivisor,
        int chargeBaseRadius, int revengeRadius, Blight blight, LastStand lastStand,
        Prospector prospector, Bounty bounty, Magnet magnet, Overdraw overdraw,
        StraightShot straightShot, Tether tether, Trap trap, Quickdraw quickdraw, Bulwark bulwark,
        Undying undying, Tenacity tenacity, Stripper stripper, Wade wade, Ninja ninja, Lightning lightning,
        ScaledEffect blind, ScaledEffect featherweight, Paralyze paralyze, ScaledEffect poison,
        Revenge revenge, Charge charge, Recover recover, Cursed confusion
) {
    public static final ForkEnchantSettings DEFAULTS = load(path -> null, warning -> {});

    /** Keeps the previous 39-arg signature intact for callers that only supply a subset of fields. */
    public ForkEnchantSettings(
            Map<String, Aura> auras, double maxAuraRadius, Crouch crouch, Nursery nursery,
            Summon beeKeeper, Summon infestation, Summon tamer, int hulkDurationTicks,
            BattleCry battleCry, Cursed cursed, double rektMultiplier, TreeFeller treeFeller,
            Boom boom, double pullStrength, MultiArrow multiArrow, int stickyShotDurationTicks,
            VeinMiner veinMiner, int greenThumbDurabilityPoints, Effect famished, double fastTurnBonusDivisor,
            int chargeBaseRadius, int revengeRadius, Blight blight, LastStand lastStand,
            Prospector prospector, Bounty bounty, Magnet magnet, Overdraw overdraw,
            StraightShot straightShot, Tether tether, Trap trap, Quickdraw quickdraw, Bulwark bulwark,
            Undying undying, Tenacity tenacity, Stripper stripper, Wade wade, Ninja ninja, Lightning lightning
    ) {
        this(auras, maxAuraRadius, crouch, nursery, beeKeeper, infestation, tamer, hulkDurationTicks,
                battleCry, cursed, rektMultiplier, treeFeller, boom, pullStrength, multiArrow, stickyShotDurationTicks,
                veinMiner, greenThumbDurabilityPoints, famished, fastTurnBonusDivisor, chargeBaseRadius, revengeRadius,
                blight, lastStand, prospector, bounty, magnet, overdraw, straightShot, tether, trap, quickdraw,
                bulwark, undying, tenacity, stripper, wade, ninja, lightning,
                DEFAULTS.blind(), DEFAULTS.featherweight(), DEFAULTS.paralyze(), DEFAULTS.poison(),
                DEFAULTS.revenge(), DEFAULTS.charge(), DEFAULTS.recover(), DEFAULTS.confusion());
    }

    public record Aura(double radius, int durationTicks, int amplifier, boolean scalesWithLevel) {
        public int amplifierAt(int level) {
            return this.scalesWithLevel ? this.amplifier + (level - 1) : this.amplifier;
        }
    }

    public record Crouch(double baseReductionPp, double reductionPerLevelPp) {
        public double reduction(int level) {
            return (this.baseReductionPp + this.reductionPerLevelPp * level) / 100.0;
        }
    }

    public record Nursery(double healHp, int intervalTicks) {}
    public record Summon(int countPerLevel, int durationSeconds, int cooldownSeconds) {
        public Summon(final int countPerLevel, final int durationSeconds) {
            this(countPerLevel, durationSeconds, 120);
        }
    }
    public record BattleCry(double radius, double strength, double verticalOffset) {}
    public record Cursed(int baseDurationSeconds, int amplifier) {
        public int durationTicks(int level) {
            return (level + this.baseDurationSeconds) * 20;
        }
    }

    public record Effect(int durationTicks, int amplifier) {}
    /** Potion effect whose {@code amplifier} is the level-I base, rising by 1 per level above I (clamped to 0..255). */
    public record ScaledEffect(int durationTicks, int amplifier) {
        public int amplifierAt(int level) {
            final long scaled = (long) this.amplifier + ((long) level - 1L);
            return (int) Math.max(0L, Math.min(255L, scaled));
        }
    }
    public record Revenge(Effect speed, Effect regeneration, Effect haste) {}
    public record Charge(Effect speed, int radiusPerLevel) {
        public Charge(final Effect speed) {
            this(speed, 1);
        }
    }

    /** Paralyze: Mining Fatigue on the victim plus a magic burst around it. */
    public record Paralyze(int durationTicks, int amplifier, double radius, double damageHp) {}
    public record Recover(Effect absorption, Effect regeneration) {}
    public record TreeFeller(int horizontalRadius, int logLimitPerLevel) {}
    public record Boom(double radius, double damageHp, double knockbackStrength, double knockbackUpward) {}
    /** Lightning: the impact burst that skips the arrow's own target. */
    public record Lightning(double radius, double damageHp) {}
    public record MultiArrow(int extraArrowsPerLevel, float spread) {}
    public record VeinMiner(int searchDepthPerLevel, int maxBlocks) {}

    /** Blight: healing reduction on a struck victim, capped at 35%. */
    public record Blight(double baseReductionPp, double reductionPerLevelPp, int baseDurationSeconds,
                         int durationPerLevelSeconds) {
        public static final double MAX_REDUCTION = 0.35;

        public double reduction(final int level) {
            return Math.min(MAX_REDUCTION, (this.baseReductionPp + this.reductionPerLevelPp * (level - 1)) / 100.0);
        }

        public int durationTicks(final int level) {
            return (this.baseDurationSeconds + this.durationPerLevelSeconds * (level - 1)) * 20;
        }
    }

    /** Last Stand: non-RNG chestplate save with a long per-player cooldown. */
    public record LastStand(double triggerPercent, int cooldownSeconds, int absorptionSeconds,
                            int absorptionAmplifier, int resistanceSeconds, int resistanceAmplifier) {
        public boolean triggers(final double healthAfterHit, final double maxHealth) {
            return maxHealth > 0.0 && healthAfterHit <= maxHealth * (this.triggerPercent / 100.0);
        }

        public long cooldownMillis() {
            return Math.max(0L, this.cooldownSeconds * 1000L);
        }
    }

    public record Prospector(int xpMin, int xpMax, int moneyMin, int moneyMax) {}

    public record Bounty(int minPayout, int maxPayout) {}

    public record Magnet(double radius, int intervalTicks, double pullStrength) {}

    /** Overdraw: the part of a fully drawn hold that turns into damage and speed. */
    public record Overdraw(double fullDrawSeconds, double rampSeconds, double damageBonusPerLevelPp,
                           double speedBonusPerLevelPp, double maxDamageBonusPp, double maxSpeedBonusPp) {
        /** 0 before the bow is fully drawn, 1 once the ramp is complete. */
        public double rampFraction(final double heldSeconds) {
            return rampFraction(heldSeconds, this.fullDrawSeconds);
        }

        /** 0 at or before {@code rampStartSeconds}, 1 once the ramp is complete. */
        public double rampFraction(final double heldSeconds, final double rampStartSeconds) {
            if (heldSeconds <= rampStartSeconds) return 0.0;
            if (this.rampSeconds <= 0.0) return 1.0;

            return Math.min(1.0, (heldSeconds - rampStartSeconds) / this.rampSeconds);
        }

        /**
         * Seconds a draw must be held before Overdraw ramps: a draw that reaches
         * Quickdraw's threshold counts as fully drawn at the pull curve's time to
         * that threshold, and a full draw keeps that earlier start.
         */
        public double rampStartSeconds(final Quickdraw quickdraw, final int quickdrawLevel, final double force) {
            return quickdrawLevel > 0 && quickdraw.reaches(quickdrawLevel, (float) force)
                    ? quickdraw.thresholdSeconds(quickdrawLevel, this.fullDrawSeconds)
                    : this.fullDrawSeconds;
        }

        public double damageMultiplier(final int level, final double heldSeconds) {
            return damageMultiplier(level, heldSeconds, this.fullDrawSeconds);
        }

        public double damageMultiplier(final int level, final double heldSeconds, final double rampStartSeconds) {
            final double bonus = Math.min(this.maxDamageBonusPp, this.damageBonusPerLevelPp * level)
                    * rampFraction(heldSeconds, rampStartSeconds);

            return 1.0 + bonus / 100.0;
        }

        public double speedMultiplier(final int level, final double heldSeconds) {
            return speedMultiplier(level, heldSeconds, this.fullDrawSeconds);
        }

        public double speedMultiplier(final int level, final double heldSeconds, final double rampStartSeconds) {
            final double bonus = Math.min(this.maxSpeedBonusPp, this.speedBonusPerLevelPp * level)
                    * rampFraction(heldSeconds, rampStartSeconds);

            return 1.0 + bonus / 100.0;
        }
    }

    /** Straight Shot: gravity off, removed after this many ticks in flight. */
    public record StraightShot(int maxFlightTicks) {}

    /** Tether: sprint lock for players, Slowness for mobs. */
    public record Tether(int baseDurationTicks, int durationPerLevelTicks, int mobSlownessAmplifier,
                         boolean blockReSprint) {
        public int durationTicks(final int level) {
            return Math.max(1, this.baseDurationTicks + this.durationPerLevelTicks * (level - 1));
        }
    }

    /** Trap: a brief player sprint stop and re-sprint lock, with no Slowness. */
    public record Trap(int baseDurationTicks, int durationPerLevelTicks) {
        public int durationTicks(final int level) {
            return Math.max(1, this.baseDurationTicks + this.durationPerLevelTicks * (level - 1));
        }
    }

    /** Share of a full draw at which the vanilla pull curve {@code (t*t + 2t) / 3} reaches {@code force}. */
    public static double drawTimeFraction(final double force) {
        final double clamped = Math.max(0.0, Math.min(1.0, force));

        return Math.sqrt(1.0 + 3.0 * clamped) - 1.0;
    }

    /** Quickdraw: release at the level's threshold for a full-power shot. */
    public record Quickdraw(double baseThresholdPp, double decreasePerLevelPp, double minThresholdPp) {
        public double threshold(final int level) {
            final double pct = Math.max(this.minThresholdPp, this.baseThresholdPp - this.decreasePerLevelPp * (level - 1));

            return Math.max(0.0, Math.min(100.0, pct)) / 100.0;
        }

        /** Whether the draw reaches the threshold, including a real full draw. */
        public boolean reaches(final int level, final float force) {
            return force > 0.0f && force + 1.0e-6f >= threshold(level);
        }

        /** A partial draw at or above the threshold, but not an already full one. */
        public boolean activates(final int level, final float force) {
            return force < 1.0f && reaches(level, force);
        }

        /** Seconds into the draw when this level's threshold is reached. */
        public double thresholdSeconds(final int level, final double fullDrawSeconds) {
            return drawTimeFraction(threshold(level)) * fullDrawSeconds;
        }

        public double velocityMultiplier(final float force) {
            return force <= 0.0f ? 1.0 : 1.0 / force;
        }
    }

    /** Bulwark: one partly absorbed hit, then a short cooldown. */
    public record Bulwark(double baseAbsorbPp, double absorbPerLevelPp, double maxAbsorbPp, int cooldownSeconds) {
        public double absorb(final int level) {
            final double pct = Math.min(this.maxAbsorbPp, this.baseAbsorbPp + this.absorbPerLevelPp * (level - 1));

            return Math.max(0.0, Math.min(100.0, pct)) / 100.0;
        }

        public long cooldownMillis() {
            return Math.max(0L, this.cooldownSeconds * 1000L);
        }
    }

    /** Undying: a lethal hit leaves the wearer at this health, then a long cooldown. */
    public record Undying(double leaveHealthHp, int cooldownSeconds) {
        public boolean saves(final double health, final double finalDamage) {
            return health > 0.0 && finalDamage > 0.0 && finalDamage >= health;
        }

        public double damageAfterSave(final double health) {
            return Math.max(0.0, health - Math.max(0.5, this.leaveHealthHp));
        }

        public long cooldownMillis() {
            return Math.max(0L, this.cooldownSeconds * 1000L);
        }
    }

    /** Tenacity: flat damage reduction when pre-hit health is below the threshold. */
    public record Tenacity(double thresholdPercent, double reductionPerLevelPp, double maxReductionPp) {
        public double reduction(final int level, final double health, final double maxHealth) {
            if (level <= 0 || maxHealth <= 0.0 || this.thresholdPercent <= 0.0) return 0.0;

            if (!(health < maxHealth * (this.thresholdPercent / 100.0))) return 0.0;

            final double cap = Math.min(this.maxReductionPp, this.reductionPerLevelPp * level);

            return Math.max(0.0, Math.min(1.0, cap / 100.0));
        }
    }

    /** Stripper: connected-log cap and optional durability cost. */
    public record Stripper(int baseLimit, int limitPerLevel, int maxLimit, int durabilityCost) {
        public int limit(final int level) {
            return StripperLogic.limit(this.baseLimit, this.limitPerLevel, this.maxLimit, level);
        }
    }

    /** Ninja: a mid-air double-jump dash in the facing direction, with a per-player cooldown. */
    public record Ninja(double blocksPerLevel, double cooldownSeconds) {
        public double distance(final int level) {
            return level <= 0 ? 0.0 : this.blocksPerLevel * level;
        }

        public long cooldownMillis() {
            return Math.max(0L, Math.round(this.cooldownSeconds * 1000.0));
        }

        public boolean onCooldown(final ConcurrentHashMap<UUID, Long> readyAt, final UUID player, final long nowMillis) {
            final Long until = readyAt.get(player);

            return until != null && nowMillis < until;
        }

        /** Claims the player's cooldown window; true only when it had elapsed. */
        public boolean claim(final ConcurrentHashMap<UUID, Long> readyAt, final UUID player, final long nowMillis) {
            final long until = nowMillis + cooldownMillis();
            final boolean[] claimed = {false};

            readyAt.compute(player, (id, previous) -> {
                if (previous != null && nowMillis < previous) return previous;

                claimed[0] = true;

                return until;
            });

            return claimed[0];
        }

        public void prune(final ConcurrentHashMap<UUID, Long> readyAt, final long nowMillis) {
            readyAt.forEach((id, until) -> {
                if (nowMillis >= until) readyAt.remove(id, until);
            });
        }
    }

    /** Wade: attribute amounts for swimming and rough ground while worn. */
    public record Wade(double waterEfficiencyPerLevel, double landEfficiencyPerLevel,
                       double maxWaterEfficiency, double maxLandEfficiency) {
        public double waterEfficiency(final int level) {
            return level <= 0 ? 0.0 : Math.min(this.maxWaterEfficiency, this.waterEfficiencyPerLevel * level);
        }

        public double landEfficiency(final int level) {
            return level <= 0 ? 0.0 : Math.min(this.maxLandEfficiency, this.landEfficiencyPerLevel * level);
        }
    }

    static ForkEnchantSettings load(Function<String, Object> get, Consumer<String> warn) {
        final Values read = new Values(get, warn);
        final Map<String, Aura> auras = Map.of(
                "Acid Rain", read.aura("Acid Rain", 80, 1, false),
                "Blizzard", read.aura("Blizzard", 100, 0, true),
                "Intimidate", read.aura("Intimidate", 60, 0, true),
                "Radiant", read.aura("Radiant", 100, 0, false),
                "Sand Storm", read.aura("Sand Storm", 200, 0, false));
        final double maxAuraRadius = auras.values().stream().mapToDouble(Aura::radius).max().orElseThrow();

        return new ForkEnchantSettings(
                auras, maxAuraRadius,
                new Crouch(read.number("Crouch", "Base-Reduction-PP", 10, 0, 100),
                        read.number("Crouch", "Reduction-Per-Level-PP", 5, 0, 100)),
                new Nursery(read.number("Nursery", "Heal-HP", 1, 0, 100),
                        read.integer("Nursery", "Interval-Ticks", 20, 1, 12000)),
                read.summon("Bee Keeper", 1), read.summon("Infestation", 3), read.summon("Tamer", 1),
                read.integer("Hulk", "Duration-Ticks", -1, 1, 12000),
                new BattleCry(read.radius("Battle Cry"), read.number("Battle Cry", "Knockback-Strength", 1, 0, 10),
                        read.number("Battle Cry", "Vertical-Offset", .5, 0, 10)),
                new Cursed(read.integer("Cursed", "Base-Duration-Seconds", 9, 0, 600), read.amplifier("Cursed", 1)),
                read.multiplier("Rekt"),
                new TreeFeller(read.integer("Tree Feller", "Horizontal-Radius", 5, 1, 10),
                        read.integer("Tree Feller", "Log-Limit-Per-Level", 5, 1, 64)),
                new Boom(read.radius("Boom"), read.number("Boom", "Damage-HP", 5, 0, 100),
                        read.number("Boom", "Knockback-Strength", 1, 0, 10),
                        read.number("Boom", "Knockback-Upward", .5, 0, 10)),
                read.number("Pull", "Pull-Strength", 3, 0, 10),
                new MultiArrow(read.integer("Multi Arrow", "Extra-Arrows-Per-Level", 1, 0, 8),
                        (float) read.number("Multi Arrow", "Spread", .2, 0, 2)),
                read.integer("Sticky Shot", "Web-Duration-Ticks", 100, 1, 12000),
                new VeinMiner(read.integer("Vein Miner", "Search-Depth-Per-Level", 1, 1, 2),
                        read.integer("Vein Miner", "Max-Blocks", 0, 0, 4096)),
                read.integer("Green Thumb", "Durability-Points", 1, 0, 16),
                new Effect(read.integer("Famished", "Duration-Ticks", 200, 1, 12000), read.amplifier("Famished", 1)),
                read.number("Fast Turn", "Bonus-Damage-Divisor", 2, .1, 1000),
                read.integer("Charge", "Base-Radius", 4, 0, 16),
                read.integer("Revenge", "Radius", 10, 1, 16),
                new Blight(read.number("Blight", "Base-Reduction-PP", 35, 0, 100),
                        read.number("Blight", "Reduction-Per-Level-PP", 0, 0, 100),
                        read.integer("Blight", "Base-Duration-Seconds", 3, 0, 60),
                        read.integer("Blight", "Duration-Per-Level-Seconds", 1, 0, 60)),
                new LastStand(read.number("Last Stand", "Trigger-Percent", 20, 0, 100),
                        read.integer("Last Stand", "Cooldown-Seconds", 75, 0, 600),
                        read.integer("Last Stand", "Absorption-Seconds", 5, 1, 120),
                        read.integer("Last Stand", "Absorption-Amplifier", 1, 0, 255),
                        read.integer("Last Stand", "Resistance-Seconds", 4, 1, 120),
                        read.integer("Last Stand", "Resistance-Amplifier", 0, 0, 255)),
                new Prospector(read.integer("Prospector", "Xp-Min", 1, 0, 1000),
                        read.integer("Prospector", "Xp-Max", 3, 0, 1000),
                        read.integer("Prospector", "Money-Min", 1, 0, 100000),
                        read.integer("Prospector", "Money-Max", 3, 0, 100000)),
                new Bounty(read.integer("Bounty", "Min-Payout", 2, 0, 1000000),
                        read.integer("Bounty", "Max-Payout", 8, 0, 1000000)),
                new Magnet(read.number("Magnet", "Radius", 5, .5, 16),
                        read.integer("Magnet", "Interval-Ticks", 20, 1, 1200),
                        read.number("Magnet", "Pull-Strength", .4, 0, 10)),
                new Overdraw(read.number("Overdraw", "Full-Draw-Seconds", 1, .05, 60),
                        read.number("Overdraw", "Ramp-Seconds", 3, .05, 60),
                        read.number("Overdraw", "Damage-Bonus-Per-Level-PP", 25, 0, 100),
                        read.number("Overdraw", "Speed-Bonus-Per-Level-PP", 5, 0, 100),
                        read.number("Overdraw", "Max-Damage-Bonus-PP", 75, 0, 100),
                        read.number("Overdraw", "Max-Speed-Bonus-PP", 20, 0, 100)),
                new StraightShot(read.integer("Straight Shot", "Max-Flight-Ticks", 200, 1, 72000)),
                new Tether(read.integer("Tether", "Base-Duration-Ticks", 20, 1, 1200),
                        read.integer("Tether", "Duration-Per-Level-Ticks", 20, 0, 1200),
                        read.integer("Tether", "Mob-Slowness-Amplifier", 1, 0, 10),
                        read.bool("Tether", "Block-Re-Sprint", true)),
                new Trap(read.integer("Trap", "Base-Duration-Ticks", 20, 1, 1200),
                        read.integer("Trap", "Duration-Per-Level-Ticks", 20, 0, 1200)),
                new Quickdraw(read.number("Quickdraw", "Base-Threshold-PP", 70, 1, 100),
                        read.number("Quickdraw", "Decrease-Per-Level-PP", 10, 0, 100),
                        read.number("Quickdraw", "Min-Threshold-PP", 30, 1, 100)),
                new Bulwark(read.number("Bulwark", "Base-Absorb-PP", 30, 0, 100),
                        read.number("Bulwark", "Absorb-Per-Level-PP", 10, 0, 100),
                        read.number("Bulwark", "Max-Absorb-PP", 75, 0, 100),
                        read.integer("Bulwark", "Cooldown-Seconds", 9, 0, 600)),
                new Undying(read.number("Undying", "Leave-Health-HP", 1, .5, 20),
                        read.integer("Undying", "Cooldown-Seconds", 30, 0, 3600)),
                new Tenacity(read.number("Tenacity", "Threshold-Percent", 50, 1, 100),
                        read.number("Tenacity", "Reduction-Per-Level-PP", 10, 0, 100),
                        read.number("Tenacity", "Max-Reduction-PP", 35, 0, 100)),
                new Stripper(read.integer("Stripper", "Base-Limit", 4, 1, 64),
                        read.integer("Stripper", "Limit-Per-Level", 2, 0, 64),
                        read.integer("Stripper", "Max-Limit", 16, 1, 64),
                        read.integer("Stripper", "Durability-Cost", 1, 0, 64)),
                new Wade(read.number("Wade", "Water-Efficiency-Per-Level", .15, 0, 1),
                        read.number("Wade", "Land-Efficiency-Per-Level", .05, 0, 1),
                        read.number("Wade", "Max-Water-Efficiency", .75, 0, 1),
                        read.number("Wade", "Max-Land-Efficiency", .25, 0, 1)),
                new Ninja(read.number("Ninja", "Blocks-Per-Level", 2.0, 0.0, 16.0),
                        read.integer("Ninja", "Cooldown-Seconds", 7, 0, 600)),
                new Lightning(read.number("Lightning", "Radius", 2, .5, 10),
                        read.number("Lightning", "Damage-HP", 5, 0, 100)),
                new ScaledEffect(read.integer("Blind", "Duration-Ticks", 60, 1, 12000),
                        read.amplifier("Blind", 0)),
                new ScaledEffect(read.integer("Featherweight", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Featherweight", 0)),
                new Paralyze(read.integer("Paralyze", "Duration-Ticks", 60, 1, 12000),
                        read.amplifier("Paralyze", 2),
                        read.number("Paralyze", "Radius", 2, .5, 16),
                        read.number("Paralyze", "Damage-HP", 5, 0, 100)),
                new ScaledEffect(read.integer("Poison", "Duration-Ticks", 100, 1, 12000),
                        read.amplifier("Poison", 1)),
                new Revenge(
                        new Effect(read.integer("Revenge", "Speed-Duration-Ticks", 100, 1, 12000),
                                read.integer("Revenge", "Speed-Amplifier", 1, 0, 255)),
                        new Effect(read.integer("Revenge", "Regeneration-Duration-Ticks", 100, 1, 12000),
                                read.integer("Revenge", "Regeneration-Amplifier", 0, 0, 255)),
                        new Effect(read.integer("Revenge", "Haste-Duration-Ticks", 100, 1, 12000),
                                read.integer("Revenge", "Haste-Amplifier", 1, 0, 255))),
                new Charge(new Effect(read.integer("Charge", "Speed-Duration-Ticks", 200, 1, 12000),
                        read.integer("Charge", "Speed-Amplifier", 1, 0, 255)),
                        read.integer("Charge", "Radius-Per-Level", 1, 0, 8)),
                new Recover(
                        new Effect(read.integer("Recover", "Absorption-Duration-Ticks", 160, 1, 12000),
                                read.integer("Recover", "Absorption-Amplifier", 2, 0, 255)),
                        new Effect(read.integer("Recover", "Regeneration-Duration-Ticks", 100, 1, 12000),
                                read.integer("Recover", "Regeneration-Amplifier", 1, 0, 255))),
                new Cursed(read.integer("Confusion", "Base-Duration-Seconds", 9, 0, 600),
                        read.amplifier("Confusion", 0)));
    }

    private record Values(Function<String, Object> get, Consumer<String> warn) {
        private Aura aura(String enchant, int duration, int amplifier, boolean scales) {
            return new Aura(radius(enchant), integer(enchant, "Duration-Ticks", duration, 1, 12000),
                    enchant.equals("Radiant") ? amplifier : amplifier(enchant, amplifier), scales);
        }

        private Summon summon(String enchant, int count) {
            return new Summon(integer(enchant, "Count-Per-Level", count, 1, 8),
                    integer(enchant, "Duration-Seconds", 60, 1, 600),
                    integer(enchant, "Cooldown-Seconds", 120, 0, 3600));
        }

        private double radius(String enchant) {
            return number(enchant, "Radius", 3, .5, 10);
        }

        private int amplifier(String enchant, int fallback) {
            return integer(enchant, "Amplifier", fallback, 0, 255);
        }

        private double multiplier(String enchant) {
            return number(enchant, "Damage-Multiplier", 2, 0, 10);
        }

        private double number(String enchant, String key, double fallback, double min, double max) {
            return read(enchant, key, fallback, min, max, false);
        }

        private boolean bool(String enchant, String key, boolean fallback) {
            final String path = "Enchantments." + enchant + ".Tuning." + key;
            final Object value = this.get.apply(path);
            if (value == null) return fallback;
            if (value instanceof Boolean flag) return flag;

            this.warn.accept("Invalid " + path + " value '" + value + "'; using " + fallback + ".");

            return fallback;
        }

        private int integer(String enchant, String key, int fallback, int min, int max) {
            return (int) read(enchant, key, fallback, min, max, true);
        }

        private double read(String enchant, String key, double fallback, double min, double max, boolean integral) {
            final String path = "Enchantments." + enchant + ".Tuning." + key;
            final Object value = this.get.apply(path);
            if (value == null) return fallback;

            if (value instanceof Number number) {
                final double result = number.doubleValue();
                if (result == fallback || (result >= min && result <= max && (!integral || result == Math.rint(result)))) {
                    return result == 0.0 ? 0.0 : result; // Normalize signed zero.
                }
            }

            this.warn.accept("Invalid " + path + " value '" + value + "'; using " + fallback + ".");
            return fallback;
        }
    }
}
