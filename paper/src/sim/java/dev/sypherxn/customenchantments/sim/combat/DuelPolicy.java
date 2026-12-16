package dev.sypherxn.customenchantments.sim.combat;

import java.util.Objects;

/** One policy for both fighters in a straight-on duel. */
public record DuelPolicy(Stance stance, BowPolicy bow, int timeLimitTicks, int maxCombo, boolean durability,
                         int armorImpactRank, int armorImpactChance) {

    /** mcMMO's Axes Armor Impact has twenty ranks; the live server's rank is not in this repository. */
    public static final int MAX_ARMOR_IMPACT_RANK = 20;
    public static final int DEFAULT_ARMOR_IMPACT_RANK = 20;
    /** Per armor piece, per landed axe hit (mcMMO at full attack strength). */
    public static final int DEFAULT_ARMOR_IMPACT_CHANCE = 25;

    /** Most consecutive attack windows one side may win before the other side must get the next one. */
    public static final int DEFAULT_MAX_COMBO = 4;
    public static final int MAX_COMBO_LIMIT = 4;

    public enum Stance { STANDING, CROUCHING }
    public enum AimMode { UNIFORM, HEAD, BODY }
    public enum MainArrowHit { ALWAYS_HIT, MISS }

    /**
     * Shared bow policy. {@code attackIntervalTicks} is the single shot-cadence seam:
     * it is the release cycle used by the bow resolver, not the melee 10-tick cadence.
     * {@code fullDrawTicks} is the charge time and {@code holdTicks} the default extra hold.
     */
    public record BowPolicy(double rangeBlocks, int attackIntervalTicks, int fullDrawTicks, int holdTicks,
                            AimMode aim, MainArrowHit mainArrowHit) {
        public BowPolicy(final double rangeBlocks, final int attackIntervalTicks) {
            this(rangeBlocks, attackIntervalTicks, 20, 5, AimMode.UNIFORM, MainArrowHit.ALWAYS_HIT);
        }

        public BowPolicy {
            if (!(rangeBlocks > 0.0) || !Double.isFinite(rangeBlocks)) {
                throw new IllegalArgumentException("bow.rangeBlocks must be positive and finite");
            }
            if (attackIntervalTicks < 1) throw new IllegalArgumentException("bow.attackIntervalTicks must be positive");
            if (fullDrawTicks < 1) throw new IllegalArgumentException("bow.fullDrawTicks must be positive");
            if (holdTicks < 0) throw new IllegalArgumentException("bow.holdTicks must not be negative");
            Objects.requireNonNull(aim, "bow.aim");
            Objects.requireNonNull(mainArrowHit, "bow.mainArrowHit");
        }
    }

    /** Default release cycle 25 ticks = full draw 20 + short hold 5. */
    public static final DuelPolicy DEFAULT = new DuelPolicy(Stance.CROUCHING,
            new BowPolicy(10.0, 25, 20, 5, AimMode.UNIFORM, MainArrowHit.ALWAYS_HIT), 1200, DEFAULT_MAX_COMBO,
            true, DEFAULT_ARMOR_IMPACT_RANK, DEFAULT_ARMOR_IMPACT_CHANCE);
    public static final int MELEE_INTERVAL_TICKS = 10;

    /** Uses {@link #DEFAULT_MAX_COMBO} and the default durability model. */
    public DuelPolicy(final Stance stance, final BowPolicy bow, final int timeLimitTicks) {
        this(stance, bow, timeLimitTicks, DEFAULT_MAX_COMBO);
    }

    /** Default durability model: vanilla wear on, Armor Impact rank 20 at 25% per piece. */
    public DuelPolicy(final Stance stance, final BowPolicy bow, final int timeLimitTicks, final int maxCombo) {
        this(stance, bow, timeLimitTicks, maxCombo, true, DEFAULT_ARMOR_IMPACT_RANK, DEFAULT_ARMOR_IMPACT_CHANCE);
    }

    public DuelPolicy {
        Objects.requireNonNull(stance, "stance");
        Objects.requireNonNull(bow, "bow");
        if (timeLimitTicks < 1) throw new IllegalArgumentException("timeLimitTicks must be positive");
        if (maxCombo < 1 || maxCombo > MAX_COMBO_LIMIT) {
            throw new IllegalArgumentException("maxCombo must be in [1, " + MAX_COMBO_LIMIT + "]");
        }
        if (armorImpactRank < 0 || armorImpactRank > MAX_ARMOR_IMPACT_RANK) {
            throw new IllegalArgumentException("armorImpactRank must be in [0, " + MAX_ARMOR_IMPACT_RANK + "]");
        }
        if (armorImpactChance < 0 || armorImpactChance > 100) {
            throw new IllegalArgumentException("armorImpactChance must be in [0, 100]");
        }
    }

    /** Only geometry/stance eligibility; the resolver must still check equipment and procs. */
    public boolean enchantEligible(final String enchant) {
        return !"Rogue".equals(enchant) && (!"Crouch".equals(enchant) || stance == Stance.CROUCHING);
    }
}
