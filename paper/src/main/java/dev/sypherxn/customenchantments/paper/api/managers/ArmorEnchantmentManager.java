package dev.sypherxn.customenchantments.paper.api.managers;

import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.objects.ArmorEnchantment;
import dev.sypherxn.customenchantments.paper.api.objects.PotionEffects;
import dev.sypherxn.customenchantments.paper.api.utils.ClassicEnchantSettings;
import dev.sypherxn.customenchantments.paper.api.utils.SmokeBombSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import org.bukkit.potion.PotionEffectType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ArmorEnchantmentManager {

    private final List<ArmorEnchantment> armorEnchantments = new ArrayList<>();
    
    public void load() {
        this.armorEnchantments.clear();

        // Runs after TuningConfig.load in CustomManager.loadInternal, so a reload picks up new values.
        final ClassicEnchantSettings classic = TuningConfig.classic();
        final SmokeBombSettings smoke = TuningConfig.smokeBomb();

        if (CEnchantments.FROZEN.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.FROZEN, new PotionEffects(PotionEffectType.SLOWNESS, classic.frozen().durationTicks(), classic.frozen().amplifier()), true));

        if (CEnchantments.POISONED.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.POISONED, new PotionEffects(PotionEffectType.POISON, classic.poisoned().durationTicks(), classic.poisoned().amplifier()), true));

        if (CEnchantments.SMOKEBOMB.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.SMOKEBOMB, Arrays.asList(new PotionEffects(PotionEffectType.SLOWNESS, smoke.slownessDurationTicks(), smoke.slownessAmplifier()), new PotionEffects(PotionEffectType.BLINDNESS, smoke.blindnessDurationTicks(), smoke.blindnessAmplifier())), false));

        if (CEnchantments.VOODOO.isActivated()) this.armorEnchantments.add(new ArmorEnchantment(CEnchantments.VOODOO, new PotionEffects(PotionEffectType.WEAKNESS, classic.voodoo().durationTicks(), classic.voodoo().amplifier()), true));
    }
    
    public List<ArmorEnchantment> getArmorEnchantments() {
        return this.armorEnchantments;
    }
}