package dev.sypherxn.customenchantments.paper.enchantments;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The allocation pass on Vein Miner and Tiller must not change which blocks either search
 * reaches. Both files are Bukkit listeners with no server in tests, so the source is read as
 * text in the style of {@link ProspectorDetonateTest}: the checks pin the traversal shape the
 * optimised code has to keep (frontier stop, neighbour order, hydration geometry).
 */
class VeinMinerTillerTraversalTest {

    private static final String PICKS = "src/main/java/dev/sypherxn/customenchantments/paper/enchantments/PickaxeEnchantments.java";
    private static final String HOE = "src/main/java/dev/sypherxn/customenchantments/paper/enchantments/HoeEnchantments.java";

    @Test
    void veinMinerStopsWhenAFrontierLevelFindsNoOre() throws IOException {
        final String search = between(read(PICKS), "private HashSet<Block> getOreBlocks(", "private HashSet<Block> getSurroundingBlocks(");

        // A level that adds nothing means the vein cannot grow again; the depth budget may be larger.
        assertInOrder(search,
                "while (depth < amount && (maxBlocks == 0 || blocks.size() < maxBlocks) && !newestBlocks.isEmpty())",
                "HashSet<Block> tempBlocks = new HashSet<>()",
                "blocks.addAll(tempBlocks)",
                "newestBlocks = tempBlocks",
                "++depth");
        assertFalse(search.contains("continue"), "an empty level ends the search, it is not skipped over");
    }

    @Test
    void configuredBlockCapStillFillsInTheSameTraversalOrder() throws IOException {
        final String search = between(read(PICKS), "private HashSet<Block> getOreBlocks(", "private HashSet<Block> getSurroundingBlocks(");

        // The cap is checked while collecting the level, so it truncates the same blocks as before.
        assertInOrder(search,
                "if (maxBlocks != 0 && blocks.size() + tempBlocks.size() == maxBlocks)",
                "blocks.addAll(tempBlocks)",
                "return blocks;");
    }

    @Test
    void theSixNeighboursAreAddedInTheOriginalOrderWithoutLocationClones() throws IOException {
        final String neighbours = between(read(PICKS), "private HashSet<Block> getSurroundingBlocks(", "private boolean isOre(");

        assertEquals(6, occurrences(neighbours, "ToolAreaSupport.loadedBlock("), "six axial neighbours");
        assertInOrder(neighbours,
                "ToolAreaSupport.loadedBlock(block, x, y + 1, z)",  // +Y
                "ToolAreaSupport.loadedBlock(block, x, y - 1, z)",  // -Y
                "ToolAreaSupport.loadedBlock(block, x + 1, y, z)",  // +X
                "ToolAreaSupport.loadedBlock(block, x - 1, y, z)",  // -X
                "ToolAreaSupport.loadedBlock(block, x, y, z + 1)",  // +Z
                "ToolAreaSupport.loadedBlock(block, x, y, z - 1)"); // -Z
        assertFalse(neighbours.contains("getRelative("), "an unchecked neighbour read could cross a region");
        assertFalse(neighbours.contains("clone("), "no Location clone per neighbour");
        assertFalse(neighbours.contains("getLocation()"), "the helper takes the block it already has");
    }

    @Test
    void tillerHydratesFromALazyRadiusFourScanOnTheSoilsOwnY() throws IOException {
        final String hoe = read(HOE);
        final String interact = between(hoe, "public void onInteract(", "@EventHandler(priority = EventPriority.MONITOR)");

        assertInOrder(interact,
                "for (Block soil : getSoil(player, block))",
                "soil.getType() != Material.SOUL_SAND && isWaterNearby(soil, TuningConfig.classic().tiller().hydrationRadius())",
                "this.cropSupport.hydrateCrop(soil.getState())");
        assertFalse(interact.contains("getAreaBlocks(soil, 4)"), "the 81-block set is no longer built per soil");

        final String scan = between(hoe, "private boolean isWaterNearby(", "private Set<Block> getAreaBlocks(Block block, int radius)");
        assertInOrder(scan,
                "for (int x = -radius; x <= radius; x++)",
                "for (int z = -radius; z <= radius; z++)",
                "soil.getRelative(x, 0, z).getType() == Material.WATER",
                "return true");
        assertFalse(scan.contains("hydrateCrop"), "the scan only reports water; the caller hydrates once");

        // Radius 4 over x and z at the soil's own y is the UP branch, which the removed query used.
        assertInOrder(hoe, "private Set<Block> getAreaBlocks(Block block, int radius)",
                "getAreaBlocks(block, BlockFace.UP, radius)");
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
