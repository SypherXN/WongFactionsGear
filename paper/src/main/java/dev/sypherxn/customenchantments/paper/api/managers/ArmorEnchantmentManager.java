package dev.sypherxn.customenchantments.paper.api.managers;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.ArmorEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.PotionEffects;
import org.bukkit.potion.PotionEffectType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ArmorEnchantmentManager {

    private final List<ArmorEnchantment> armorEnchantments = new ArrayList<>();
    
    public void load() {
        this.armorEnchantments.clear();

        if (CEnchantments.FROZEN.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.FROZEN, new PotionEffects(PotionEffectType.SLOWNESS, 3 * 20, 1), true));

        if (CEnchantments.POISONED.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.POISONED, new PotionEffects(PotionEffectType.POISON, 3 * 20, 0), true));

        if (CEnchantments.SMOKEBOMB.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.SMOKEBOMB, Arrays.asList(new PotionEffects(PotionEffectType.SLOWNESS, 3 * 20, 1), new PotionEffects(PotionEffectType.BLINDNESS, 3 * 20, 0)), false));

        if (CEnchantments.VOODOO.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.VOODOO, new PotionEffects(PotionEffectType.WEAKNESS, 5 * 20, 0), true));
    }
    
    public List<ArmorEnchantment> getArmorEnchantments() {
        return this.armorEnchantments;
    }
}