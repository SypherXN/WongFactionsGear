package com.badbones69.customenchantments.paper.enchantments;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prospector and Detonate together: Detonate cancels the mined event and breaks its
 * blocks through {@code Methods#playerBreakBlock}, so the Prospector listener never sees
 * those synthetic events. The blast loop must run the one shared roll once per block it
 * really broke - the origin included - while the manual break keeps its single roll.
 * Source is read as text, in the style of ToolEnchantLogicTest; no Bukkit server is loaded.
 */
class ProspectorDetonateTest {

    private static final String PICKS = "src/main/java/com/badbones69/customenchantments/paper/enchantments/PickaxeEnchantments.java";

    @Test
    void blastPaysOneProspectorRollPerBlockItActuallyBreaks() throws IOException {
        final String blast = between(read(PICKS), "public void onBlastBreak(", "private boolean breakBlastBlock(");

        // The origin is one entry of the same set the veto check sees, so it is broken and rolled exactly once.
        assertTrue(blast.contains("massBlockBreakCheck(player, blockList)"), "the whole set is vetoable");
        assertTrue(blast.contains("for (Block block : blockList)"), "one loop over the unique blocks");
        assertTrue(blast.contains("event.setCancelled(true)"), "the mined event is cancelled, so it never rolls twice");
        assertEquals(1, occurrences(blast, "breakBlastBlock(player, block, currentItem, blockList, fuse)"), "one break attempt per block");
        assertEquals(1, occurrences(blast, "rollProspector("), "one Prospector roll per block");

        // A break vetoed by protection or another plugin returns before the roll, so it never pays.
        assertInOrder(blast,
                "final Material type = block.getType()",
                "if (breakBlastBlock(player, block, currentItem, blockList, fuse)) continue;",
                "rollProspector(player, type, currentItem, enchantments");

        // Eligibility reads the material that was there; the break clears it before the roll runs.
        assertInOrder(blast, "final Material type = block.getType()", "contains(type)");
        assertFalse(blast.contains("rollProspector(player, block.getType()"), "the block is already air when the roll runs");
    }

    @Test
    void theManualBreakKeepsItsSingleRollAndAddsXp() throws IOException {
        final String handler = between(read(PICKS),
                "@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)\n    public void onProspector(",
                "private void rollProspector(");

        assertEquals(1, occurrences(handler, "rollProspector("), "one roll per mined block");
        assertTrue(handler.contains("ignoreCancelled = true"), "a cancelled manual break never rolls");

        assertInOrder(handler,
                "EventUtils.isIgnoredEvent(event)",
                "Bukkit.isOwnedByCurrentRegion(player)",
                "rollProspector(",
                "event.setExpToDrop(event.getExpToDrop() + xp)");

        assertFalse(handler.contains("ThreadLocalRandom"), "the odds live in the shared roll, not a second copy");
    }

    @Test
    void theSharedRollKeepsTheConfiguredOddsAndPaysBothRewards() throws IOException {
        final String picks = read(PICKS);
        final String roll = between(picks, "private void rollProspector(", "private void dropProspectorXp(");

        assertInOrder(roll,
                "SyntheticHit.isBleedTick()",
                "isProspectorBlock(type)",
                "EnchantUtils.isEventActive(CEnchantments.PROSPECTOR",
                "TuningConfig.fork().prospector()",
                "ThreadLocalRandom.current().nextInt",
                "if (xp > 0) xpPayout.accept(xp)",
                "tryGiveCurrency(player, Currency.VAULT, money)");

        assertEquals(1, occurrences(picks, "isEventActive(CEnchantments.PROSPECTOR"), "one chance roll exists for the enchant");
        assertEquals(1, occurrences(picks, "TuningConfig.fork().prospector()"), "one payout setting exists for the enchant");
    }

    @Test
    void onlyAnUnvetoedBreakCountsAsABlastBreak() throws IOException {
        // The blast loop pays only when playerBreakBlock() returns false. That return is the contract: true
        // means the region was not owned or the synthetic event was vetoed; false comes after the XP drop
        // and the block is cleared, so the block really was broken.
        final String methods = read("src/main/java/com/badbones69/customenchantments/paper/Methods.java");
        final String breakBlock = between(methods, "public boolean playerBreakBlock(", "private void dropXP(");

        assertInOrder(breakBlock,
                "if (!Bukkit.isOwnedByCurrentRegion(block.getLocation())) return true;",
                "EventUtils.addIgnoredEvent(blockBreak)",
                "if (blockBreak.isCancelled()) return true;",
                "dropXP(block, blockBreak.getExpToDrop())",
                "block.setType(Material.AIR)",
                "return false;");
    }

    @Test
    void veinMinerDoesNotRollProspector() throws IOException {
        final String vein = between(read(PICKS), "public void onVeinMinerBreak(", "private boolean massBlockBreakCheck(");

        assertFalse(vein.contains("Prospector"), "Vein Miner is unchanged");
    }

    private static void assertInOrder(final String source, final String... snippets) {
        int offset = 0;

        for (final String snippet : snippets) {
            final int found = source.indexOf(snippet, offset);
            assertTrue(found >= 0, snippet);
            offset = found + snippet.length();
        }
    }

    private static int occurrences(final String source, final String snippet) {
        int count = 0;

        for (int at = source.indexOf(snippet); at >= 0; at = source.indexOf(snippet, at + snippet.length())) {
            count++;
        }

        return count;
    }

    private static String between(final String source, final String start, final String end) {
        final int from = source.indexOf(start);
        assertTrue(from >= 0, start);

        final int to = source.indexOf(end, from + start.length());
        assertTrue(to >= 0, end);

        return source.substring(from, to);
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
