package dev.sypherxn.customenchantments.paper.api.managers;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.BowEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.PotionEffects;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import org.bukkit.potion.PotionEffectType;
import java.util.ArrayList;
import java.util.List;

public class BowEnchantmentManager {

    private final List<BowEnchantment> bowEnchantments = new ArrayList<>();

    public void load() {
        this.bowEnchantments.clear();
        final var classic = TuningConfig.classic();

        if (CEnchantments.PIERCING.isActivated()) this.bowEnchantments.add(new BowEnchantment(CEnchantments.PIERCING, classic.piercing().damageMultiplier(), false));

        if (CEnchantments.SNARE.isActivated()) {
            final var snare = classic.snare();
            this.bowEnchantments.add(new BowEnchantment(CEnchantments.SNARE, List.of(new PotionEffects(PotionEffectType.SLOWNESS, snare.durationTicks(), snare.amplifier())), false));
        }

        if (CEnchantments.VENOM.isActivated()) {
            final var venom = classic.venom();
            this.bowEnchantments.add(new BowEnchantment(CEnchantments.VENOM, List.of(new PotionEffects(PotionEffectType.POISON, venom.durationTicks(), venom.baseAmplifier() - 1)), true));
        }

        if (CEnchantments.POISON_SHOT.isActivated()) {
            final var poisonShot = classic.poisonShot();
            this.bowEnchantments.add(new BowEnchantment(CEnchantments.POISON_SHOT, List.of(new PotionEffects(PotionEffectType.POISON, poisonShot.durationTicks(), poisonShot.baseAmplifier() - 1)), true));
        }
    }
    
    public List<BowEnchantment> getBowEnchantments() {
        return this.bowEnchantments;
    }

    /**
     * Venom's registration, or null while Venom is disabled. Venom is the one
     * bow potion that does not go through the generic roll in
     * {@code onArrowDamage}: its burst and its poison share one roll made
     * before the hit's damage is shaped, so its potion data is looked up here.
     */
    public BowEnchantment getVenom() {
        for (final BowEnchantment bowEnchantment : this.bowEnchantments) {
            if (bowEnchantment.getEnchantment() == CEnchantments.VENOM) return bowEnchantment;
        }

        return null;
    }

    /** The burst Venom adds to the arrow hit at {@code level}; zero is neutral. */
    public static double venomBurstHp(final int level) {
        return level <= 0 ? 0.0 : TuningConfig.classic().venom().burstHpPerLevel() * level;
    }
}