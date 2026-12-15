package dev.sypherxn.customenchantments.paper.api.utils;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import com.ryderbelserion.fusion.core.api.enums.Level;
import com.ryderbelserion.fusion.paper.FusionPaper;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.NullMarked;
import java.util.Optional;

@NullMarked
public class AttributeUtils {

    private static final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private static final CustomPlatform platform = plugin.getPlatform();

    private static final FusionPaper fusion = platform.getFusion();

    /** Reads and writes the max-health attribute; call on the entity's owning region. */
    public static void setHealth(final LivingEntity entity, final int health) {
        Optional.ofNullable(entity.getAttribute(Attribute.MAX_HEALTH)).ifPresentOrElse(attribute -> {
            if (health > 0) {
                attribute.setBaseValue(health);

                return;
            }

            attribute.setBaseValue(attribute.getBaseValue());
        }, () -> fusion.log(Level.WARNING, "Could not find the MAX_HEALTH attribute on the Entity %s(%s) with type %s", entity.getName(), entity.getUniqueId(), entity.getType()));
    }
}
