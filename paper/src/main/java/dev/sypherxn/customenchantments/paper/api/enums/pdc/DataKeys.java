package dev.sypherxn.customenchantments.paper.api.enums.pdc;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;

public enum DataKeys {

    dust("Custom_Dust", PersistentDataType.STRING),
    white_scroll_protection("White_Scroll_Protection", PersistentDataType.STRING),
    enchantments("CustomEnchants", PersistentDataType.STRING),
    stored_enchantments("Stored_Enchantments", PersistentDataType.STRING),
    protection_crystal("is_Protections_Crystal", PersistentDataType.BOOLEAN),
    protected_item("isProtected", PersistentDataType.BOOLEAN),
    pending_protected_items("Pending_Protected_Items", PersistentDataType.BYTE_ARRAY),
    scrambler("isScrambler", PersistentDataType.BOOLEAN),
    lost_book("Lost_Book_Type", PersistentDataType.STRING),
    no_firework_damage("no_firework_damage", PersistentDataType.BOOLEAN),
    scroll("Custom_Scroll", PersistentDataType.STRING),
    experience("Experience", PersistentDataType.STRING),
    limit_reducer("Limit_Reducer", PersistentDataType.INTEGER),
    slot_crystal("Slot_Crystal", PersistentDataType.BOOLEAN),
    name_tag("Name_Tag", PersistentDataType.STRING),
    gkit_type("gkit", PersistentDataType.STRING),
    random_number("random_number", PersistentDataType.STRING),

    trade_button("trade_button", PersistentDataType.STRING),
    back_left("back_left", PersistentDataType.STRING),
    back_right("back_right", PersistentDataType.STRING),
    next_page("next_page", PersistentDataType.STRING),
    previous_page("previous_page", PersistentDataType.STRING);

    private final String NamespacedKey;
    private final PersistentDataType type;

    DataKeys(String NamespacedKey, PersistentDataType type) {
        this.NamespacedKey = NamespacedKey;
        this.type = type;
    }

    public NamespacedKey getNamespacedKey() {
        return new NamespacedKey("customenchantments", this.NamespacedKey.toLowerCase(Locale.ROOT));
    }

    public PersistentDataType getType() {
        return this.type;
    }
}
