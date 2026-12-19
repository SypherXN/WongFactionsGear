package dev.sypherxn.customenchantments.sim.combat;

import dev.durabilitymodifier.Vulnerability;
import dev.sypherxn.customenchantments.paper.api.utils.BlacksmithSettings;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Mutable HP and timed effects owned by exactly one trial. No stance is stored per fighter. */
public final class FighterState {

    /** FIRE_RESISTANCE (worn Obsidianshield or a set potion) only blocks on_fire damage; the burn timer still runs. */
    public enum Status { STRENGTH, RESISTANCE, HEALTH_BOOST, ABSORPTION, REGENERATION, POISON, WITHER, FIRE, BLEED, SLOWNESS, BLINDNESS, WEAKNESS, FIRE_RESISTANCE }

    private record Timed(int level, long expiresAt) {}

    /** The gear worn right now: a piece that wears out, and with it a set bonus, is dropped from here. */
    private Setup setup;
    private SimTuning.GearSet gearEffects;
    private final EnumMap<Setup.ArmorSlot, Integer> wear = new EnumMap<>(Setup.ArmorSlot.class);
    private Vulnerability vulnerability;
    private long blightExpiry;
    private double blightReduction;
    private long cauterizeExpiry;
    private double cauterizeReduction;
    private int shiftBoost;
    private final MeleeEffects.State effects = new MeleeEffects.State();
    private final MeleeSaves.State saves = new MeleeSaves.State();
    private final EscapeWindow escape = new EscapeWindow();
    private final Map<Status, Integer> passive = new EnumMap<>(Status.class);
    private final Map<Status, Timed> timed = new EnumMap<>(Status.class);
    private double health;
    private double absorption;
    private double minHealthFraction = 1.0;
    private double damageTaken;
    private int tick;
    // Explosive's per-shooter cooldown, shared by melee and arrow hits.
    private long explosiveReadyMillis = Long.MIN_VALUE;

    FighterState(final Setup setup, final SimTuning.GearSet gearEffects) {
        this.setup = setup;
        this.gearEffects = gearEffects;
        setPassives(gearEffects.potions());
        MeleeStateEffects.applyWornPassives(this);
        health = maxHealth();
        absorption = maxAbsorption();
    }

    private void setPassives(final List<SimTuning.SetPotion> potions) {
        for (final var potion : potions) {
            final String type = potion.type().toUpperCase(Locale.ROOT);
            for (final Status status : Status.values()) {
                if (type.equals(status.name()) || type.equals("MINECRAFT:" + status.name())) {
                    passive.merge(status, potion.level(), Math::max);
                }
            }
        }
    }

    boolean explosiveReady(final long nowMillis) { return nowMillis >= explosiveReadyMillis; }

    /** Spends Explosive's cooldown; call only for a landed hit that removed health. */
    void claimExplosive(final long nowMillis, final long cooldownMillis) {
        explosiveReadyMillis = nowMillis + cooldownMillis;
    }

    public Setup setup() { return setup; }
    public SimTuning.GearSet gearEffects() { return gearEffects; }
    MeleeEffects.State effects() { return effects; }
    MeleeSaves.State saves() { return saves; }
    EscapeWindow escape() { return escape; }
    public int tick() { return tick; }
    public double health() { return health; }
    public double maxHealth() { return 20.0 + 4.0 * Math.max(shiftBoost, level(Status.HEALTH_BOOST)); }
    public double absorption() { return absorption; }
    public double maxAbsorption() { return 4.0 * level(Status.ABSORPTION); }
    public boolean alive() { return health > 0.0; }
    double healthFraction() { return health / maxHealth(); }
    double minHealthFraction() { return minHealthFraction; }
    double damageTaken() { return damageTaken; }

    // Only damage and max-HP gains can lower the fraction; expiration, gear breakage and healing cannot.
    private void recordHealthFraction() {
        minHealthFraction = Math.min(minHealthFraction, healthFraction());
    }

    /** Durability points a worn piece has lost so far (a broken piece is no longer worn). */
    int wearOf(final Setup.ArmorSlot slot) { return wear.getOrDefault(slot, 0); }

    /** Hell Forged repairs one specific worn piece's lost durability. */
    void repairWear(final Setup.ArmorSlot slot, final int points) {
        final int current = wear.getOrDefault(slot, 0);
        if (current <= 0 || points <= 0) return;
        wear.put(slot, Math.max(0, current - points));
    }

    /**
     * Blacksmith's stolen wear: spreads {@code pool} points over the worn pieces' lost durability, one point at a
     * time in slot order (helmet to boots), at most {@code perPiece} on each. A broken piece is no longer worn,
     * so it is never repaired, and nothing is generated.
     */
    void repairArmor(final int pool, final int perPiece) {
        final Setup.ArmorSlot[] slots = Setup.ArmorSlot.values();
        final int[] capacity = new int[slots.length];
        final int[] damage = new int[slots.length];
        for (int i = 0; i < slots.length; i++) {
            final var piece = setup.armor().get(slots[i]);
            if (piece == null) continue;
            capacity[i] = ArmorWear.maxDurability(piece.material(), slots[i]);
            damage[i] = wearOf(slots[i]);
        }
        final int[] repair = BlacksmithSettings.distributeRepair(pool, perPiece, capacity, damage);
        for (int i = 0; i < slots.length; i++) {
            if (repair[i] > 0) wear.put(slots[i], BlacksmithSettings.repairedDamage(damage[i], repair[i]));
        }
    }

    void vulnerable(final double multiplier, final int tier, final long durationMillis) {
        final long now = tick * 50L;
        final var incoming = new Vulnerability(multiplier, tier, now + durationMillis);
        vulnerability = vulnerability == null ? incoming : vulnerability.merge(incoming, now);
    }

    double wearMultiplier() {
        return vulnerability != null && vulnerability.isActive(tick * 50L) ? vulnerability.multiplierFactor() : 1.0;
    }

    void blight(final double reduction, final int ticks) {
        if (reduction <= 0.0) return;
        blightReduction = reduction;
        blightExpiry = (long) tick + ticks;
    }

    /** Hellfire's Cauterize window: a separate timed source, strongest active wins with Blight. */
    void cauterize(final double reduction, final int ticks) {
        if (reduction <= 0.0 || ticks <= 0) return;
        cauterizeReduction = reduction;
        cauterizeExpiry = (long) tick + ticks;
    }

    int shiftBoost() { return shiftBoost; }
    void shiftBoost(final int level) {
        shiftBoost = level;
        health = Math.min(health, maxHealth());
        recordHealthFraction();
    }

    int wornLevel(final String name, final Setup.ArmorSlot slot) {
        final var piece = setup.armor().get(slot);
        return piece == null ? 0 : piece.enchants().getOrDefault(name, 0);
    }

    /**
     * Adds durability damage to a worn piece, capped at its maximum. A piece at its maximum breaks: it leaves the
     * worn setup, so its armor, toughness, enchants and worn passives stop counting, and the gear set bonus ends
     * because a set needs all four pieces. Returns true when this call broke the piece.
     */
    boolean damageArmor(final Setup.ArmorSlot slot, final int points) {
        final Setup.ArmorPiece piece = setup.armor().get(slot);
        if (piece == null || points <= 0) return false;
        final int maximum = ArmorWear.maxDurability(piece.material(), slot);
        final int worn = wear.getOrDefault(slot, 0) + Math.min(maximum - wearOf(slot), points);
        wear.put(slot, worn);
        if (worn < maximum) return false;

        setup = setup.withPiece(slot, null);
        if (shiftBoost > 0 && wornLevel("Ender Shift", Setup.ArmorSlot.HEAD) == 0
                && wornLevel("Ender Shift", Setup.ArmorSlot.FEET) == 0) shiftBoost = 0;
        if (setup.gearSet() != null) {
            setup = setup.withoutSetBonus();
            gearEffects = new SimTuning.GearSet(0.0, 0.0, 0.0, 0.0, List.of());
        }
        passive.clear();
        setPassives(gearEffects.potions());
        MeleeStateEffects.applyWornPassives(this);
        health = Math.min(health, maxHealth());
        absorption = Math.min(absorption, maxAbsorption());
        return true;
    }

    /**
     * Blessed: removes the timed bad potions that matter here (Poison, Wither, Weakness and Slowness). Bleed is
     * not a potion and worn passives are re-applied by the plugin, so neither is touched.
     */
    void clearBadStatuses() {
        for (final Status status : List.of(Status.POISON, Status.WITHER, Status.WEAKNESS, Status.SLOWNESS, Status.BLINDNESS)) {
            effects.potions.remove(status);
            timed.remove(status);
        }
    }

    void addPassive(final Status status, final int level) {
        if (level > 0) passive.merge(status, level, Math::max);
    }

    public int level(final Status status) {
        final var effect = timed.get(status);
        return Math.max(effects.level(status, tick),
                Math.max(passive.getOrDefault(status, 0), effect == null ? 0 : effect.level));
    }

    /**
     * Active immediately, expiring before actions on current tick + duration.
     * Stronger applications replace the timer, equal levels only extend it, and weaker ones are ignored.
     * Levels do not add; refreshed absorption does not refill already-spent HP.
     */
    public void applyStatus(final Status status, final int level, final int durationTicks) {
        Objects.requireNonNull(status, "status");
        if (level <= 0 || durationTicks <= 0) throw new IllegalArgumentException("status level and durationTicks must be positive");
        final int current = level(status);
        if (!alive() || level < current) return;

        final long expires = (long) tick + durationTicks;
        final var previous = timed.get(status);
        final double oldAbsorptionCap = maxAbsorption();
        final long expiry = previous != null && previous.level == level ? Math.max(expires, previous.expiresAt) : expires;
        timed.put(status, new Timed(level, expiry));
        absorption += maxAbsorption() - oldAbsorptionCap;
        if (status == Status.HEALTH_BOOST) recordHealthFraction();
    }

    /** Applies already-mitigated damage, spending absorption first. */
    public void damage(final double amount) {
        if (!alive() || !(amount > 0.0) || !Double.isFinite(amount)) return;
        final double absorbed = Math.min(absorption, amount);
        applyMitigated(absorbed, amount - absorbed);
    }

    /** Spends the event's recorded absorption delta, not armor or absorption added since its last base write. */
    void applyMitigated(final double absorbed, final double healthLoss) {
        if (!alive() || !Double.isFinite(absorbed) || !Double.isFinite(healthLoss)) return;
        final double beforeHealth = health;
        final double beforeAbsorption = absorption;
        absorption = Math.max(0.0, absorption - Math.max(0.0, absorbed));
        health = Math.max(0.0, health - Math.max(0.0, healthLoss));
        damageTaken += (beforeHealth - health) + (beforeAbsorption - absorption);
        if (health < beforeHealth) recordHealthFraction();
    }

    public void heal(final double amount) {
        if (!alive() || !(amount > 0.0) || !Double.isFinite(amount)) return;
        double reduction = 0.0;
        if (tick < blightExpiry) reduction = Math.max(reduction, blightReduction);
        if (tick < cauterizeExpiry) reduction = Math.max(reduction, cauterizeReduction);
        restore(amount * (1.0 - reduction));
    }

    /** A direct health assignment such as Death God/Undying does not go through Blight. */
    void restore(final double amount) {
        health = Math.min(maxHealth(), health + amount);
    }

    void advanceTo(final int nextTick) {
        tick = nextTick;
        timed.values().removeIf(effect -> effect.expiresAt <= tick);
        health = Math.min(health, maxHealth());
        absorption = Math.min(absorption, maxAbsorption());
        escape.heal(this, nextTick);
    }
}
