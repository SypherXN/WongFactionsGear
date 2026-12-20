package dev.sypherxn.customenchantments.paper.listeners;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Source-level guard (no server fixture): every lane must read live gear, so a
 * synchronous use-event callback that swaps armor or the held item is seen by
 * the next lane, exactly as at baseline 24a53cd.
 */
class DamageModifierListenerTest {

    private static final Path SOURCE = Path.of("src/main/java/dev/sypherxn/customenchantments/paper/listeners/DamageModifierListener.java");

    private static String body(final String source, final String start, final String end) {
        final int from = source.indexOf(start);
        assertTrue(from >= 0, start);
        final int to = source.indexOf(end, from + start.length());
        return source.substring(from, to < 0 ? source.length() : to);
    }

    @Test
    void lanesReadLiveGearInsteadOfSharingASnapshot() throws IOException {
        final String source = Files.readString(SOURCE);

        assertFalse(source.contains("WornArmor"), "no per-event armor snapshot");
        assertFalse(source.contains("record Piece"), "no per-event armor snapshot");

        final String worn = body(source, "private double wornPP(", "private int deathbringerProcs(");
        final String deathbringer = body(source, "private int deathbringerProcs(", "\n}");

        for (final String lane : new String[]{worn, deathbringer}) {
            assertTrue(lane.contains("getArmorContents()"), "each lane reads the armor array itself");
            assertTrue(lane.contains("getImmutableEnchantments(armor)"), "each piece resolves when reached");
            assertTrue(lane.indexOf("getImmutableEnchantments(armor)") < lane.indexOf("isEventActive("),
                    "resolution happens at the piece, before its roll");
        }
    }

    @Test
    void valorReadsTheHeldItemAfterTheClassLane() throws IOException {
        final String source = Files.readString(SOURCE);
        final String damage = body(source, "public void onDamage(", "private boolean canContribute(");

        assertTrue(damage.indexOf("wornPP(victim, CEnchantments.HEAVY") < damage.indexOf("ValorSettings.isSword("),
                "the held item is read after the class lane's callbacks");
        assertTrue(damage.indexOf("isFriendly(") > damage.indexOf("canContribute(victim, attacker"),
                "the gate only skips; it never feeds a snapshot to a lane");
    }
}
