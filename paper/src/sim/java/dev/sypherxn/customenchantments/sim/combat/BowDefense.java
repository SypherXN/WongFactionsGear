package dev.sypherxn.customenchantments.sim.combat;

import dev.sypherxn.customenchantments.paper.api.utils.ArrowDeflectSettings;
import dev.sypherxn.customenchantments.paper.api.utils.CreeperArmorSettings;
import dev.sypherxn.customenchantments.paper.api.utils.DamageModifiers;
import dev.sypherxn.customenchantments.sim.data.Setup;
import dev.sypherxn.customenchantments.sim.data.Setup.ArmorPiece;
import dev.sypherxn.customenchantments.sim.data.Setup.WeaponType;
import dev.sypherxn.customenchantments.sim.data.SimTuning;

/** Arrow-side armor rules shared by the bow resolver and its tests. */
public final class BowDefense {

    private BowDefense() {}

    public static int arrowDeflectLevel(final Setup defender) {
        int highest = 0;
        for (final ArmorPiece piece : defender.armor().values()) {
            highest = Math.max(highest, piece.enchants().getOrDefault("Arrow Deflect", 0));
        }
        return highest;
    }

    public static ArrowDeflectSettings arrowDeflectSettings(final SimTuning tuning) {
        final int millis = (int) Math.round(tuning.enchant("Arrow Deflect").tuning().number("Interval-Per-Level-Millis"));
        return new ArrowDeflectSettings(millis);
    }

    public static long arrowDeflectWindowMillis(final SimTuning tuning, final int level) {
        return arrowDeflectSettings(tuning).intervalMillis(level);
    }

    public static boolean arrowDeflectBlocks(final long armedUntilMillis, final long nowMillis, final int level) {
        return level > 0 && nowMillis < armedUntilMillis;
    }

    public static double heavyReductionPp(final SimTuning tuning, final Setup defender) {
        final double perLevel = tuning.enchant("Heavy").tuning().number("Reduction-Per-Level-PP");
        double total = 0.0;
        for (final ArmorPiece piece : defender.armor().values()) {
            final int level = piece.enchants().getOrDefault("Heavy", 0);
            if (level > 0 && tuning.enchant("Heavy").enabled()) total += DamageModifiers.piecePP(perLevel, level);
        }
        return total;
    }

    public static double valorReductionPp(final SimTuning tuning, final Setup defender) {
        if (defender.weapon().type().kind() != WeaponType.Kind.SWORD) return 0.0;
        final double perLevel = tuning.enchant("Valor").tuning().number("Reduction-Per-Level-PP");
        double total = 0.0;
        for (final ArmorPiece piece : defender.armor().values()) {
            final int level = piece.enchants().getOrDefault("Valor", 0);
            if (level > 0 && tuning.enchant("Valor").enabled()) total += DamageModifiers.piecePP(perLevel, level);
        }
        return total;
    }

    /** Heavy is the arrow class; Valor only applies when the victim actually holds a sword. */
    public static double incomingReductionPp(final SimTuning tuning, final Setup defender) {
        return DamageModifiers.sumPP(tuning.damageModifiers().incomingReductionCapPp(),
                heavyReductionPp(tuning, defender), valorReductionPp(tuning, defender));
    }

    public static double marksmanBonusPp(final SimTuning tuning, final Setup attacker) {
        final var t = tuning.enchant("Marksman").tuning();
        final double perLevel = t.number("Bonus-Per-Level-PP");
        final double cap = t.number("Bonus-Cap-PP");
        double raw = 0.0;
        for (final ArmorPiece piece : attacker.armor().values()) {
            final int level = piece.enchants().getOrDefault("Marksman", 0);
            if (level > 0 && tuning.enchant("Marksman").enabled()) raw += DamageModifiers.piecePP(perLevel, level);
        }
        return DamageModifiers.sumPP(cap, raw);
    }

    public static CreeperArmorSettings creeperArmorSettings(final SimTuning tuning) {
        final var t = tuning.enchant("Creeper Armor").tuning();
        return new CreeperArmorSettings(t.numbers("Reduction-PP"), t.number("Heal"), t.number("Heal-Cooldown-Seconds"));
    }

    public static int creeperArmorHighestLevel(final Setup defender) {
        int highest = 0;
        for (final ArmorPiece piece : defender.armor().values()) {
            highest = Math.max(highest, piece.enchants().getOrDefault("Creeper Armor", 0));
        }
        return highest;
    }

    public static double creeperArmorTotalPp(final SimTuning tuning, final Setup defender) {
        final var settings = creeperArmorSettings(tuning);
        final int[] levels = defender.armor().values().stream()
                .mapToInt(piece -> piece.enchants().getOrDefault("Creeper Armor", 0)).toArray();
        return settings.totalPp(levels);
    }

    public static double reduceFoldedBlast(final SimTuning tuning, final Setup defender, final double blastHp) {
        if (!(blastHp > 0.0)) return 0.0;
        return CreeperArmorSettings.reducedFinal(blastHp, creeperArmorTotalPp(tuning, defender));
    }
}
