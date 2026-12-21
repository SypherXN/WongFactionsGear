package dev.sypherxn.customenchantments.paper.enchantments;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Detonate, Excavator, Harvester and Tiller share one face geometry. The corner offsets are pinned per
 * face against the boxes the three former copies produced: the face's own axis runs from the clicked
 * block away from the player by {@code depth}, the other two axes span {@code radius} each way.
 */
class ToolAreaSupportTest {

    private static final String ROOT = "src/main/java/dev/sypherxn/customenchantments/paper/enchantments/";

    /** {minX, maxX, minY, maxY, minZ, maxZ} of the box the two corners span. */
    private static int[] box(final BlockFace face, final int depth, final int radius) {
        final int[] c = ToolAreaSupport.corners(face, depth, radius);

        return new int[]{Math.min(c[0], c[3]), Math.max(c[0], c[3]),
                Math.min(c[1], c[4]), Math.max(c[1], c[4]),
                Math.min(c[2], c[5]), Math.max(c[2], c[5])};
    }

    private static void assertBox(final BlockFace face, final int depth, final int radius, final int... expected) {
        assertArrayEquals(expected, box(face, depth, radius), face + " depth " + depth + " radius " + radius);
    }

    @Test
    void everyFaceGrowsTheDepthAxisAwayFromTheClickedFaceAndSpansTheRadiusOnTheOthers() {
        // Default 3x3 (radius 1), two extra layers.
        assertBox(BlockFace.SOUTH, 2, 1, -1, 1, -1, 1, -2, 0);
        assertBox(BlockFace.NORTH, 2, 1, -1, 1, -1, 1, 0, 2);
        assertBox(BlockFace.WEST, 2, 1, 0, 2, -1, 1, -1, 1);
        assertBox(BlockFace.EAST, 2, 1, -2, 0, -1, 1, -1, 1);
        assertBox(BlockFace.UP, 2, 1, -1, 1, -2, 0, -1, 1);
        assertBox(BlockFace.DOWN, 2, 1, -1, 1, 0, 2, -1, 1);
    }

    @Test
    void nonDefaultRadiusAndDepthScaleEachAxisIndependently() {
        assertBox(BlockFace.SOUTH, 3, 2, -2, 2, -2, 2, -3, 0);
        assertBox(BlockFace.NORTH, 3, 2, -2, 2, -2, 2, 0, 3);
        assertBox(BlockFace.WEST, 3, 2, 0, 3, -2, 2, -2, 2);
        assertBox(BlockFace.EAST, 3, 2, -3, 0, -2, 2, -2, 2);
        assertBox(BlockFace.UP, 3, 2, -2, 2, -3, 0, -2, 2);
        assertBox(BlockFace.DOWN, 3, 2, -2, 2, 0, 3, -2, 2);
        // A radius-0 area is a single column of the depth.
        assertBox(BlockFace.UP, 2, 0, 0, 0, -2, 0, 0, 0);
    }

    @Test
    void flatFarmingAreaIsOneLayerOnTheClickedPlane() {
        // Harvester and Tiller pass depth 0: the area never leaves the clicked layer.
        assertBox(BlockFace.UP, 0, 1, -1, 1, 0, 0, -1, 1);
        assertBox(BlockFace.DOWN, 0, 1, -1, 1, 0, 0, -1, 1);
        assertBox(BlockFace.NORTH, 0, 1, -1, 1, -1, 1, 0, 0);
        assertBox(BlockFace.SOUTH, 0, 1, -1, 1, -1, 1, 0, 0);
        assertBox(BlockFace.EAST, 0, 1, 0, 0, -1, 1, -1, 1);
        assertBox(BlockFace.WEST, 0, 1, 0, 0, -1, 1, -1, 1);
        // Tiller's hydration-free soil sweep and a wider radius stay flat too.
        assertBox(BlockFace.UP, 0, 4, -4, 4, 0, 0, -4, 4);
    }

    @Test
    void cornersKeepTheOriginalOrderOfTheTwoAddedLocations() {
        // The first corner is the deep end, the second stays on the clicked layer.
        assertArrayEquals(new int[]{-1, 1, -2, 1, -1, 0}, ToolAreaSupport.corners(BlockFace.SOUTH, 2, 1));
        assertArrayEquals(new int[]{2, 1, -1, 0, -1, 1}, ToolAreaSupport.corners(BlockFace.WEST, 2, 1));
        assertArrayEquals(new int[]{-2, 1, 1, 0, -1, -1}, ToolAreaSupport.corners(BlockFace.EAST, 2, 1));
        assertArrayEquals(new int[]{1, 1, 2, -1, -1, 0}, ToolAreaSupport.corners(BlockFace.NORTH, 2, 1));
        assertArrayEquals(new int[]{-1, -2, -1, 1, 0, 1}, ToolAreaSupport.corners(BlockFace.UP, 2, 1));
        assertArrayEquals(new int[]{1, 2, 1, -1, 0, -1}, ToolAreaSupport.corners(BlockFace.DOWN, 2, 1));
    }

    @Test
    void anUnsupportedFaceCollapsesToTheClickedBlock() {
        assertArrayEquals(new int[6], ToolAreaSupport.corners(BlockFace.NORTH_EAST, 3, 2));
        assertArrayEquals(new int[6], ToolAreaSupport.corners(BlockFace.SELF, 3, 2));
    }

    @Test
    void blockCountIsTheRadiusSquareTimesTheDepthLayers() {
        for (final BlockFace face : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
                BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            final int[] b = box(face, 2, 1);
            assertEquals(3 * 3 * 3, (b[1] - b[0] + 1) * (b[3] - b[2] + 1) * (b[5] - b[4] + 1), face.name());
        }
    }

    @Test
    void treeFellerUsesTheSharedVeto() throws IOException {
        final String axe = read("AxeEnchantments.java");
        final String tree = axe.substring(axe.indexOf("public void onTreeFeller("), axe.indexOf("public void onStripper("));
        assertTrue(tree.contains("ToolAreaSupport.isVetoed(this.plugin.getServer().getPluginManager(), player, blockList)"));
    }

    @Test
    void theThreeToolLanesUseTheSharedHelperAndKeepTheirOwnGates() throws IOException {
        final String picks = read("PickaxeEnchantments.java");
        final String shovel = read("ShovelEnchantments.java");
        final String hoe = read("HoeEnchantments.java");

        assertTrue(picks.contains("ToolAreaSupport.blocks(this.methods, initialBlock.getLocation(), face,"));
        assertTrue(shovel.contains("ToolAreaSupport.blocks(this.methods, initialBlock.getLocation(), face,"));
        assertTrue(hoe.contains("ToolAreaSupport.blocks(this.methods, block.getLocation(), blockFace, 0, radius)"),
                "Hoe stays flat");

        for (final String source : new String[]{picks, shovel, hoe}) {
            assertFalse(source.contains("case SOUTH ->"), "the per-lane face switch is gone");
        }

        // Pickaxe (Detonate and Vein Miner) and Shovel veto through the one dispatch; Hoe has no mass veto.
        assertTrue(picks.contains("ToolAreaSupport.isVetoed("));
        assertTrue(shovel.contains("ToolAreaSupport.isVetoed("));
        assertFalse(hoe.contains("MassBlockBreakEvent"), "Harvester and Tiller are not mining vetoes");
        assertFalse(hoe.contains("isVetoed("));
    }

    @Test
    void theClickFaceMapsStayPerLaneWithTheirOwnRemoveTiming() throws IOException {
        final String picks = read("PickaxeEnchantments.java");
        final String shovel = read("ShovelEnchantments.java");
        final String hoe = read("HoeEnchantments.java");

        // Detonate and Excavator read first, run their gates, then remove once the area is chosen.
        for (final String source : new String[]{picks, shovel}) {
            assertTrue(source.contains("this.blocks.get(player.getUniqueId())"));
            assertTrue(source.indexOf("this.blocks.get(player.getUniqueId())")
                    < source.indexOf("this.blocks.remove(player.getUniqueId())"));
        }

        // Harvester removes before its enchant check, so a failed gate still consumes the click.
        assertTrue(hoe.contains("this.blocks.remove(player.getUniqueId())"));
        assertFalse(hoe.contains("this.blocks.get(player.getUniqueId())"));
    }

    @Test
    void loadedBlockChecksOwnershipThenChunkThenFetchesTheBlock() throws Exception {
        final List<String> calls = new ArrayList<>();
        final AtomicBoolean owned = new AtomicBoolean();
        final AtomicBoolean loaded = new AtomicBoolean();
        final AtomicReference<Location> requested = new AtomicReference<>();
        final Block sentinel = (Block) Proxy.newProxyInstance(
                Block.class.getClassLoader(), new Class<?>[]{Block.class},
                (proxy, method, args) -> defaultValue(method.getReturnType()));
        final Server server = (Server) Proxy.newProxyInstance(
                Server.class.getClassLoader(), new Class<?>[]{Server.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("isOwnedByCurrentRegion")) return defaultValue(method.getReturnType());
                    calls.add("owned");
                    requested.set((Location) args[0]);
                    return owned.get();
                });
        final World world = (World) Proxy.newProxyInstance(
                World.class.getClassLoader(), new Class<?>[]{World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isChunkLoaded" -> {
                        calls.add("chunk " + args[0] + "," + args[1]);
                        yield loaded.get();
                    }
                    case "getBlockAt" -> {
                        calls.add("getBlockAt");
                        yield sentinel;
                    }
                    default -> defaultValue(method.getReturnType());
                });
        final Block origin = (Block) Proxy.newProxyInstance(
                Block.class.getClassLoader(), new Class<?>[]{Block.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getWorld" -> world;
                    case "getX" -> 16;
                    case "getY" -> 64;
                    case "getZ" -> -17;
                    default -> defaultValue(method.getReturnType());
                });

        final Server previous = replaceServer(server);
        try {
            owned.set(false);
            loaded.set(true);
            calls.clear();
            assertNull(ToolAreaSupport.loadedBlock(origin, 32, 65, -33));
            assertEquals(List.of("owned"), calls, "an unowned candidate never touches its chunk or block");
            assertEquals(32, requested.get().getBlockX());
            assertEquals(65, requested.get().getBlockY());
            assertEquals(-33, requested.get().getBlockZ());

            owned.set(true);
            loaded.set(false);
            calls.clear();
            assertNull(ToolAreaSupport.loadedBlock(origin, 32, 65, -33));
            assertEquals(List.of("owned", "chunk 2,-3"), calls, "an unloaded candidate is rejected before getBlockAt");

            loaded.set(true);
            calls.clear();
            assertSame(sentinel, ToolAreaSupport.loadedBlock(origin, 32, 65, -33));
            assertEquals(List.of("owned", "chunk 2,-3", "getBlockAt"), calls, "ownership, load, then the block");

            owned.set(false);
            calls.clear();
            assertFalse(ToolAreaSupport.ownedAndLoaded(origin));
            assertEquals(List.of("owned"), calls);

            owned.set(true);
            calls.clear();
            assertTrue(ToolAreaSupport.ownedAndLoaded(origin));
            assertEquals(List.of("owned", "chunk 1,-2"), calls, "the guard never fetches the block");
        } finally {
            replaceServer(previous);
        }
    }

    @Test
    void sharedResolverChecksOwnershipBeforeChunkLoadAndBlockFetch() throws IOException {
        final String support = read("ToolAreaSupport.java");

        final String resolver = between(support, "static Block loadedBlock(", "static boolean ownedAndLoaded(");
        assertInOrder(resolver,
                "final Location location = new Location(origin.getWorld(), x, y, z);",
                "if (!Bukkit.isOwnedByCurrentRegion(location)) return null;",
                "if (!origin.getWorld().isChunkLoaded(x >> 4, z >> 4)) return null;",
                "return origin.getWorld().getBlockAt(location);");
        assertEquals(1, occurrences(resolver, "getBlockAt("), "the candidate is fetched only after both guards");

        final String guard = between(support, "static boolean ownedAndLoaded(final Block block)", "static boolean isVetoed(");
        assertInOrder(guard,
                "final Location location = new Location(block.getWorld(), block.getX(), block.getY(), block.getZ());",
                "if (!Bukkit.isOwnedByCurrentRegion(location)) return false;",
                "return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);");
    }

    @Test
    void treeFellerResolvesNeighboursAndPostVetoTargetsThroughTheSharedGuard() throws IOException {
        final String axe = read("AxeEnchantments.java");

        final String handler = between(axe, "public void onTreeFeller(", "public void onStripper(");
        assertInOrder(handler,
                "if (!Bukkit.isOwnedByCurrentRegion(player) || !ToolAreaSupport.ownedAndLoaded(origin)) return;",
                "if (!Tag.LOGS.isTagged(origin.getType())) return;",
                "getTree(origin,",
                "ToolAreaSupport.isVetoed(this.plugin.getServer().getPluginManager(), player, blockList)",
                "for (Block block : blockList)",
                "if (block == event.getBlock()) continue;",
                "if (!ToolAreaSupport.ownedAndLoaded(block)) continue;",
                "this.methods.playerBreakBlock(player, block, currentItem, true)");

        final String traversal = between(axe, "private Set<Block> getTree(", "private boolean notInRange(");
        assertInOrder(traversal,
                "Block neighbor = ToolAreaSupport.loadedBlock(currentBlock,",
                "if (neighbor == null || neighbor.isEmpty() || checkedBlocks.contains(neighbor)) continue;",
                "notInRange(startX, neighbor.getX(), radius)",
                "String neighborType = neighbor.getType().toString();",
                "if (neighborType.endsWith(\"LOG\")) tree.add(neighbor);",
                "checkedBlocks.add(neighbor);",
                "queue.add(neighbor);");
        assertFalse(traversal.contains("getRelative("), "a raw neighbour fetch could cross a region or load a chunk");
        assertTrue(traversal.indexOf("neighbor == null") < traversal.indexOf("queue.add(neighbor)"),
                "a rejected candidate is never queued for traversal");

        final String stripperResolver = between(axe, "private Block loadedBlock(final Block origin, final StripperLogic.Pos pos)", "private boolean mayStrip(");
        assertTrue(stripperResolver.contains("return ToolAreaSupport.loadedBlock(origin, pos.x(), pos.y(), pos.z());"),
                "Stripper delegates to the shared resolver without changing its guards");
    }

    @Test
    void veinMinerResolvesNeighboursAndPostVetoTargetsThroughTheSharedGuard() throws IOException {
        final String picks = read("PickaxeEnchantments.java");

        final String handler = between(picks, "public void onVeinMinerBreak(", "private boolean massBlockBreakCheck(");
        assertInOrder(handler,
                "Player player = event.getPlayer();",
                "Block currentBlock = event.getBlock();",
                "if (!Bukkit.isOwnedByCurrentRegion(player) || !ToolAreaSupport.ownedAndLoaded(currentBlock)) return;",
                "if (!isOreBlock(currentBlock.getType())",
                "HashSet<Block> blockList = getOreBlocks(currentBlock.getLocation(),",
                "blockList.add(currentBlock);",
                "if (massBlockBreakCheck(player, blockList)) return;",
                "event.setCancelled(true);",
                "for (Block block : blockList)",
                "if (!ToolAreaSupport.ownedAndLoaded(block)) continue;",
                "if (block.isEmpty()) continue;",
                "this.methods.playerBreakBlock(player, block, currentItem, this.customManager.isDropBlocksVeinMiner())",
                "if (damage) this.methods.removeDurability(currentItem, player, enchantments);");
        assertTrue(handler.contains("if (!damage) this.methods.removeDurability(currentItem, player, enchantments);"),
                "Full-Durability charging still happens after the loop");

        final String neighbours = between(picks, "private HashSet<Block> getSurroundingBlocks(", "private boolean isOre(");
        assertEquals(6, occurrences(neighbours, "ToolAreaSupport.loadedBlock("), "every axial neighbour goes through the guard");
        assertEquals(6, occurrences(neighbours, "if (neighbor != null) locations.add(neighbor);"),
                "a rejected boundary is never added to the frontier");
        assertFalse(neighbours.contains("getRelative("), "no unchecked neighbour fetch");
        assertInOrder(neighbours,
                "ToolAreaSupport.loadedBlock(block, x, y + 1, z); // UP",
                "ToolAreaSupport.loadedBlock(block, x, y - 1, z); // DOWN",
                "ToolAreaSupport.loadedBlock(block, x + 1, y, z); // EAST",
                "ToolAreaSupport.loadedBlock(block, x - 1, y, z); // WEST",
                "ToolAreaSupport.loadedBlock(block, x, y, z + 1); // SOUTH",
                "ToolAreaSupport.loadedBlock(block, x, y, z - 1); // NORTH");
    }

    @Test
    void massVetoStillPassesTheMutableBlockSet() throws IOException {
        final String veto = between(read("ToolAreaSupport.java"), "static boolean isVetoed(", "\n    }\n");
        assertInOrder(veto,
                "final MassBlockBreakEvent event = new MassBlockBreakEvent(player, blockList);",
                "pluginManager.callEvent(event);",
                "return event.isCancelled();");
        assertFalse(veto.contains("Set.copyOf") || veto.contains("new HashSet"), "listeners keep the same mutable set");
    }

    private static String read(final String file) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(ROOT + file))) root = root.resolve("paper");

        return Files.readString(root.resolve(ROOT + file)).replace("\r\n", "\n");
    }

    private static String between(final String source, final String start, final String end) {
        final int from = source.indexOf(start);
        assertTrue(from >= 0, start);
        final int to = source.indexOf(end, from + start.length());
        assertTrue(to >= 0, end);
        return source.substring(from, to);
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

        for (int at = source.indexOf(snippet); at >= 0; at = source.indexOf(snippet, at + snippet.length())) count++;

        return count;
    }

    private static Server replaceServer(final Server replacement) throws ReflectiveOperationException {
        final Field server = Bukkit.class.getDeclaredField("server");
        server.setAccessible(true);
        final Server previous = (Server) server.get(null);
        server.set(null, replacement);
        return previous;
    }

    private static Object defaultValue(final Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;
        if (type == float.class) return 0.0f;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return '\0';
        return null;
    }
}
