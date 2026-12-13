package dev.durabilitymodifier;

import org.bukkit.NamespacedKey;

/** PersistentDataContainer keys stamped on items. */
public final class ItemTags {

    public static final NamespacedKey MULTIPLIER = new NamespacedKey("durabilitymodifier", "multiplier");
    public static final NamespacedKey MAX_LOSS = new NamespacedKey("durabilitymodifier", "max_loss");

    private ItemTags() {
    }
}
