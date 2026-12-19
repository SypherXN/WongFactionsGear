package dev.sypherxn.customenchantments.sim.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

/** Explicit dispositions for bundled enchants that cannot affect or are not modeled in a straight-on duel. */
public final class EnchantAudit {
    private EnchantAudit() {}

    public static final Map<String, String> INERT = Map.of(
            "Aegis", "needs more than 8 - level distinct recent melee attackers; the duel has one",
            "Anti Gank", "needs more than 6 - level distinct recent attackers; the duel has one",
            "Lightning", "excludes the shooter and direct arrow victim; missed-arrow block impacts are outside the model",
            "Pacify", "accepted but unmodeled: current locked bow loadouts do not carry it; no bow lane freezes Rage gain",
            "Arrow Break", "accepted but unmodeled: current locked axe loadouts do not carry it; held-axe arrow cancellation is not modeled",
            "Rogue", "requires a rear attack; both fighters face each other",
            "Clarity", "accepted for explicit loadouts; blindness does not affect fixed targeting or cadence",
            "Gears", "accepted for explicit loadouts; speed does not affect fixed positioning or cadence",
            "Ninja", "double-jump dash needs spatial movement; it has no worn stat contribution in the arena");

    public static final Map<String, String> NOTES = Map.ofEntries(
            Map.entry("Tank", "only reduces melee hits from axes, not arrows"),
            Map.entry("Armored", "only reduces melee hits from swords, not arrows"),
            Map.entry("Marksman", "bow damage only; capped stacking by worn piece"),
            Map.entry("Deathbringer", "combines per-piece rolls into one multiplier for melee or arrows"),
            Map.entry("Creeper Armor", "blast defense; plain arrows alone cannot trigger it"),
            Map.entry("Implants", "health recovery modeled; no food bar"),
            Map.entry("Ender Shift", "Health Boost and Regeneration modeled; Speed does not change the fixed arena"),
            Map.entry("Destruction", "synthetic damage can hit the sole enemy within fixed range"),
            Map.entry("Plague Carrier", "low-health poison modeled; creeper spawn, fuse and blast need the entity/terrain model"),
            Map.entry("Boom", "after a landed melee or arrow hit, a separate explosion hits the surviving target; no bystanders, knockback or drops, so the plugin's status-only bow enchants on blast bystanders and its block-impact blast are not simulated"),
            Map.entry("Nursery", "movement trigger modeled as its configured interval tick; self heal with shared cooldown"),
            Map.entry("Protection", "movement trigger modeled as a once-per-second tick; self Regeneration I only (no allies)"),
            Map.entry("Hell Forged", "movement trigger modeled as a once-per-second tick repairing the first eligible worn armor piece; weapons do not wear"),
            Map.entry("Blizzard", "movement aura modeled as its 3 s pulse; Slowness only, which does not change the fixed cadence"),
            Map.entry("Acid Rain", "movement aura modeled as its 3 s pulse; poisons the enemy within its configured radius"),
            Map.entry("Sand Storm", "movement aura modeled as its 3 s pulse; Blindness only, which does not change fixed targeting or cadence"),
            Map.entry("Radiant", "movement aura modeled as its 3 s pulse; ignites the enemy within its configured radius"),
            Map.entry("Intimidate", "movement aura modeled as its 3 s pulse; Weakness reduces the enemy's melee damage"));

    public static final Map<String, String> EXCLUDED;
    static {
        final Map<String, String> reasons = new LinkedHashMap<>();
        add(reasons, "no blocks, gathering, farming or mining rewards in the arena",
                "Tree Feller", "Auto Smelt", "Experience", "Telepathy", "Haste", "Magnet", "Vein Miner", "Detonate",
                "Excavator", "Green Thumb", "Harvester", "Tiller", "Planter", "Skilling", "Fuse", "Auto Sell",
                "Prospector", "Obsidian Destroyer", "Stripper");
        add(reasons, "no item or XP transfers, kill rewards or stacked PvE targets",
                "Decapitation", "Headless", "Inquisitive", "Skill Swipe", "Bounty", "Kill Aura", "Training");
        add(reasons, "no darkness, swimming or drowning", "Glowing", "Aquatic", "Oxygenate");
        add(reasons, "no movement, jump, flight or knockback simulation", "Springs", "Anti Gravity", "Wings",
                "Obliterate", "Pull", "Shockwave", "Farcast", "Ragdoll", "Battle Cry", "Wade");
        add(reasons, "visibility and movement-speed debuffs do not affect fixed targeting or cadence",
                "Ice Aspect", "Blind", "Pummel", "Confusion", "Cursed", "Frozen", "Snare", "Insomnia", "Smoke Bomb",
                "Metaphysical");
        add(reasons, "sprint locks stop sprinting only; the fixed duel has no movement or sprint model",
                "Trap", "Tether");
        add(reasons, "Haste does not affect fixed attack timing", "Featherweight");
        add(reasons, "Mining Fatigue on the attacker slows digging and attack speed, which the fixed-cadence duel does not model", "Curse");
        add(reasons, "no food, saturation or exhaustion simulation", "Ravenous", "Nutrition", "Famished");
        add(reasons, "requires an ally, ally count or ally death", "Healing", "Teleportation", "Commander", "Leadership",
                "Revenge", "Spirit Link", "Lifebloom");
        add(reasons, "summoned creatures, their positions and their actions are outside the two-fighter model",
                "Tamer", "Guardians", "Infestation", "Undead Ruse", "Bee Keeper", "Spirits");
        add(reasons, "fires after a kill or death; the duel has already ended", "Self Destruct", "Recover", "Charge");
        add(reasons, "splash excludes the main victim and needs another target", "Cleave");
        add(reasons, "affects only spawner-spawned mobs", "Shackle");
        add(reasons, "held weapons and tools do not wear in this armor-only durability model", "Reforged");
        add(reasons, "no blocks or cobweb movement", "Sticky Shot");
        add(reasons, "no vertical gravity or long-lived missed-arrow flight", "Straight Shot");
        add(reasons, "fishing is not combat: no fishing rod, hook, bite or catch loot in the duel arena",
                "Auto Reel", "Bait", "Hook", "Trophy");
        EXCLUDED = Map.copyOf(reasons);
    }

    private static void add(final Map<String, String> map, final String reason, final String... names) {
        for (final String name : names) {
            if (map.putIfAbsent(name, reason) != null) throw new IllegalStateException("duplicate enchant audit: " + name);
        }
    }

    /** Fails closed if an enchant is added, removed or listed both on and off the simulator roster. */
    public static void validate(final SimTuning tuning) {
        final var expected = new TreeSet<>(tuning.enchantNames());
        final var accounted = new TreeSet<>(SetupSpace.roster());
        if (!accounted.containsAll(INERT.keySet()) || !accounted.containsAll(NOTES.keySet())
                || EXCLUDED.keySet().stream().anyMatch(accounted::contains)) {
            throw new IllegalStateException("inconsistent enchant audit dispositions");
        }
        accounted.addAll(EXCLUDED.keySet());
        if (!expected.equals(accounted)) {
            final var missing = new TreeSet<>(expected);
            missing.removeAll(accounted);
            accounted.removeAll(expected);
            throw new IllegalStateException("enchant audit: unaccounted " + missing + "; absent from YAML " + accounted);
        }
    }
}
