package dev.gearsets.logic;

/**
 * Pure set-resolution rules. Kept free of Bukkit types so it can be unit tested.
 */
public final class SetDetector {

    private SetDetector() {
    }

    /** The two persistent-data values carried by a set piece. */
    public record Tag(String set, String piece) {
    }

    /**
     * @return the set id only when all four armour slots carry the same set tag and the piece tag
     * for their own slot (head/chest/legs/feet)
     */
    public static String resolve(Tag head, Tag chest, Tag legs, Tag feet) {
        if (!ownSlot(head, "head") || !ownSlot(chest, "chest")
                || !ownSlot(legs, "legs") || !ownSlot(feet, "feet")) {
            return null;
        }
        String set = head.set();
        if (!set.equals(chest.set()) || !set.equals(legs.set()) || !set.equals(feet.set())) {
            return null;
        }
        return set;
    }

    private static boolean ownSlot(Tag tag, String expected) {
        return tag != null
                && tag.set() != null && !tag.set().isBlank()
                && expected.equals(tag.piece());
    }
}
