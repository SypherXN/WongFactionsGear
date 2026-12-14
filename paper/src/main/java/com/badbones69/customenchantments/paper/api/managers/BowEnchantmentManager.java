package com.badbones69.customenchantments.paper.api.managers;

import com.badbones69.customenchantments.paper.api.enums.CEnchantments;
import com.badbones69.customenchantments.paper.api.objects.BowEnchantment;
import com.badbones69.customenchantments.paper.api.objects.PotionEffects;
import org.bukkit.potion.PotionEffectType;
import java.util.ArrayList;
import java.util.List;

public class BowEnchantmentManager {

    /**
     * Venom's burst: HP added to the arrow's base damage per level, before any
     * defence or multiplier sees the hit. The two-second Poison alone cannot
     * out-damage Poison Shot's five seconds, because the victim's damage
     * cooldown caps how many poison ticks actually land; this pays the rest on
     * the shorter, higher-tier proc instead. Level V adds 6.25 HP, which with
     * four poison ticks beats a maximum Poison Shot on an unarmored, isolated
     * hit while staying far under the old flat 12.5 HP.
     */
    private static final double VENOM_BURST_HP_PER_LEVEL = 1.25;

    private final List<BowEnchantment> bowEnchantments = new ArrayList<>();

    public void load() {
        this.bowEnchantments.clear();

        if (CEnchantments.PIERCING.isActivated()) this.bowEnchantments.add(new BowEnchantment(CEnchantments.PIERCING, 2, false));

        if (CEnchantments.SNARE.isActivated()) this.bowEnchantments.add(new BowEnchantment(CEnchantments.SNARE, List.of(new PotionEffects(PotionEffectType.SLOWNESS, 5 * 20, 1)), false));

        if (CEnchantments.VENOM.isActivated()) this.bowEnchantments.add(new BowEnchantment(CEnchantments.VENOM, List.of(new PotionEffects(PotionEffectType.POISON, 2 * 20, -1)), true));

        if (CEnchantments.POISON_SHOT.isActivated()) this.bowEnchantments.add(new BowEnchantment(CEnchantments.POISON_SHOT, List.of(new PotionEffects(PotionEffectType.POISON, 5 * 20, -1)), true));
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
        return level <= 0 ? 0.0 : VENOM_BURST_HP_PER_LEVEL * level;
    }
}