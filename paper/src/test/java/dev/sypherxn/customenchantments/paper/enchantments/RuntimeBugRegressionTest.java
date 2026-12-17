package dev.sypherxn.customenchantments.paper.enchantments;

import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import dev.sypherxn.customenchantments.paper.support.crops.VanillaCropSupport;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Farmland;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression guards for the Harvester/Green Thumb/Planter, Tree Feller and
 * Sniper/Overdraw runtime fixes. Listener bodies are pinned as source, in the
 * style of the other plugin tests; the crop support is exercised directly with
 * proxy block data so the growth and hydration updates are real.
 */
class RuntimeBugRegressionTest {

    private static final double EPS = 1.0e-9;
    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";
    private static final String HOE = JAVA + "enchantments/HoeEnchantments.java";
    private static final String AXE = JAVA + "enchantments/AxeEnchantments.java";
    private static final String BOW = JAVA + "enchantments/BowEnchantments.java";
    private static final String ENUMS = JAVA + "api/enums/CEnchantments.java";
    private static final String YML = "src/main/resources/Enchantments.yml";

    // ---- Harvester / Green Thumb / Planter ----

    @Test
    void harvesterRequiresAMatureOriginAndHarvestsOnlyNearbyMatureCrops() throws IOException {
        final String hoe = read(HOE);
        final String breakHandler = method(hoe, "public void onBlockBreak(");

        assertTrue(breakHandler.contains("if (!this.cropSupport.isCropGrown(plant.getState(false))) return;"),
                "the broken origin crop must be mature");
        assertFalse(breakHandler.contains("if (this.cropSupport.isCropGrown(plant.getState(false))) return;"),
                "mature origins must not return early");
        assertTrue(breakHandler.indexOf("isCropGrown(plant.getState(false))")
                        < breakHandler.indexOf("EnchantUtils.isEventActive(CEnchantments.HARVESTER"),
                "immature breaks do not roll or activate Harvester");
        assertTrue(breakHandler.contains("getAreaCrops(plant, blockFace)"));

        final String area = method(hoe, "private List<Block> getAreaCrops(");
        assertTrue(area.contains("if (crop.equals(block)) continue;"),
                "the origin crop drops from its own event, not a duplicate nearby break");
        assertTrue(area.contains("this.harvesterCrops.contains(crop.getType())")
                        && area.contains("this.cropSupport.isCropGrown(crop.getState(false))"),
                "every nearby crop is gate-checked by its own maturity");
    }

    @Test
    void greenThumbAndPlanterReachTheCropGrowthHelper() throws IOException {
        final String hoe = read(HOE);
        final String interact = method(hoe, "public void onInteract(");
        assertTrue(interact.contains("!this.cropSupport.isCropGrown(block.getState(false))"));
        assertTrue(interact.indexOf("fullyGrowPlant(block);")
                        < interact.indexOf("this.methods.removeDurability(hoe, player);"),
                "growth happens before Green Thumb durability is spent");
        assertTrue(method(hoe, "private void fullyGrowPlant(")
                .contains("this.cropSupport.growCrop(block.getState());"));

        final String planter = method(hoe, "private boolean plantSeedSuccess(");
        assertTrue(planter.contains("plant.setType(seedType);"));
        assertTrue(planter.indexOf("plant.setType(seedType);")
                        < planter.indexOf("if (hasGreenThumb) fullyGrowPlant(plant);"),
                "Planter's seed mapping path grows through the same fixed helper");
    }

    @Test
    void vanillaCropSupportGrowsAgeableCropsAndHydratesFarmlandWithBlockUpdates() {
        final AtomicBoolean updated = new AtomicBoolean();
        final AtomicReference<Object> applied = new AtomicReference<>();

        final AtomicInteger age = new AtomicInteger(0);
        final Ageable cropData = (Ageable) Proxy.newProxyInstance(
                Ageable.class.getClassLoader(), new Class<?>[]{Ageable.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getAge": return age.get();
                        case "setAge": age.set((Integer) args[0]); return null;
                        case "getMaximumAge": return 7;
                        case "equals": return proxy == args[0];
                        case "hashCode": return System.identityHashCode(proxy);
                        case "toString": return "FakeAgeable";
                        default: return defaultValue(method.getReturnType());
                    }
                });
        final BlockState cropState = blockState(cropData, updated, applied);

        new VanillaCropSupport().growCrop(cropState);

        assertEquals(7, age.get(), "a young crop is grown to full maturity");
        assertSame(cropData, applied.get(), "the grown block data is written back");
        assertTrue(updated.get(), "the crop snapshot is applied to the world");

        updated.set(false);
        applied.set(null);
        final AtomicInteger moisture = new AtomicInteger(0);
        final Farmland soilData = (Farmland) Proxy.newProxyInstance(
                Farmland.class.getClassLoader(), new Class<?>[]{Farmland.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getMoisture": return moisture.get();
                        case "setMoisture": moisture.set((Integer) args[0]); return null;
                        case "getMaximumMoisture": return 7;
                        case "equals": return proxy == args[0];
                        case "hashCode": return System.identityHashCode(proxy);
                        case "toString": return "FakeFarmland";
                        default: return defaultValue(method.getReturnType());
                    }
                });
        final BlockState soilState = blockState(soilData, updated, applied);

        new VanillaCropSupport().hydrateCrop(soilState);

        assertEquals(7, moisture.get(), "hydration sets full moisture on farmland");
        assertSame(soilData, applied.get(), "the hydrated block data is written back");
        assertTrue(updated.get(), "the farmland snapshot is applied to the world");
    }

    // ---- Tree Feller ----

    @Test
    void treeFellerUsesTheConfiguredChanceSystemAndRequiresALogOrigin() throws IOException {
        assertTrue(read(ENUMS).contains("TREEFELLER(\"Tree Feller\", \"Axe\", 5, 1),"),
                "the enum must carry the yml Chance-System values so CustomManager applies them");

        final Matcher chance = Pattern.compile("(?s)Chance-System:\\s*Base: (\\d+)\\s*Increase: (\\d+)")
                .matcher(entry(read(YML), "Tree Feller"));
        assertTrue(chance.find(), "Tree Feller keeps its configured Chance-System");
        assertEquals(5, Integer.parseInt(chance.group(1)));
        assertEquals(1, Integer.parseInt(chance.group(2)));

        final String axe = read(AXE);
        final String handler = method(axe, "public void onTreeFeller(");

        final int logGate = handler.indexOf("if (!Tag.LOGS.isTagged(origin.getType())) return;");
        final int roll = handler.indexOf("EnchantUtils.isEventActive(CEnchantments.TREEFELLER");
        final int tree = handler.indexOf("getTree(origin,");
        assertTrue(logGate >= 0, "breaking a non-log block must not traverse or fell a tree");
        assertTrue(roll > logGate, "the origin-log gate runs before the chance roll");
        assertTrue(tree > roll, "the chance roll runs through the standard event-active path before traversal");
        assertFalse(handler.contains("isMassBlockBreakActive(player, CEnchantments.TREEFELLER"),
                "Tree Feller must not bypass the event-active roll path");
        assertFalse(handler.contains("getTree(event.getBlock()"), "traversal starts from the checked origin");

        final String traversal = method(axe, "private Set<Block> getTree(");
        assertTrue(traversal.contains("neighborType.endsWith(\"LOG\") || neighborType.endsWith(\"LEAVES\")"));
        assertTrue(traversal.contains("if (neighborType.endsWith(\"LOG\")) tree.add(neighbor);"));
        assertTrue(traversal.contains("notInRange(startX, neighbor.getX(), radius)"));
    }

    // ---- Sniper + Overdraw cleanup ----

    @Test
    void sniperOverdrawCleanupDoesNotDiscardALongHeldDrawBeforeTheShotConsumesIt() throws IOException {
        final String bow = read(BOW);
        final String prune = method(bow, "private void pruneBowState(");

        assertFalse(prune.contains("drawTtl"), "draw starts must not expire at the ramp completion time");
        assertFalse(prune.contains("fullDrawSeconds() + overdraw.rampSeconds()"),
                "ramp completion is not a draw-session TTL");
        assertFalse(prune.contains("now - start >="), "age alone must not discard a live held draw");
        assertTrue(prune.contains("this.overdrawDrawStarts.keySet()")
                        && prune.contains("Bukkit.getPlayer(key.player()) == null"),
                "cleanup still removes abandoned offline draws so the map stays bounded");

        final String overdraw = method(bow, "private void applyOverdraw(");
        assertTrue(overdraw.contains("this.overdrawDrawStarts.remove(key)"),
                "the shot consumes the stored draw start");
        assertTrue(overdraw.contains("(nowMillis() - started) / 1000.0"),
                "the shot's held time comes from that retained start");

        for (final String handler : java.util.List.of("public void onQuit(", "public void onWorldChange(",
                "public void onCombatDeath(")) {
            assertTrue(method(bow, handler).contains("clearDrawStarts("), handler + " clears abandoned draws");
        }
        final String clear = method(bow, "private void clearDrawStarts(");
        assertTrue(clear.contains("EquipmentSlot.HAND") && clear.contains("EquipmentSlot.OFF_HAND"),
                "both hands are cleared on lifecycle resets");

        final String shoot = method(bow, "public void onBowShoot(");
        assertTrue(shoot.contains("pruneBowState(nowMillis())"));
        assertTrue(shoot.indexOf("pruneBowState(nowMillis())") < shoot.indexOf("applyOverdraw("),
                "cleanup runs before Overdraw consumes the draw");

        // A draw held well past the ramp cap still receives the capped ramp, not a miss.
        final ForkEnchantSettings.Overdraw settings =
                new ForkEnchantSettings.Overdraw(1.0, 3.0, 25.0, 5.0, 75.0, 20.0);
        for (final double held : new double[]{4.0, 5.0, 60.0, 600.0}) {
            assertEquals(1.0, settings.rampFraction(held), EPS, "held " + held + "s is capped");
            assertEquals(1.75, settings.damageMultiplier(3, held), EPS, "level III damage at cap");
            assertEquals(1.15, settings.speedMultiplier(3, held), EPS, "level III speed at cap");
        }
    }

    // ---- helpers ----

    private static BlockState blockState(final Object data, final AtomicBoolean updated,
                                         final AtomicReference<Object> applied) {
        return (BlockState) Proxy.newProxyInstance(
                BlockState.class.getClassLoader(), new Class<?>[]{BlockState.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getBlockData": return data;
                        case "setBlockData": applied.set(args[0]); return null;
                        case "update":
                            updated.set(true);
                            return method.getReturnType() == boolean.class ? true : null;
                        case "equals": return proxy == args[0];
                        case "hashCode": return System.identityHashCode(proxy);
                        case "toString": return "FakeBlockState";
                        default: return defaultValue(method.getReturnType());
                    }
                });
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

    private static String entry(final String yaml, final String name) {
        final Matcher start = Pattern.compile("(?m)^  " + Pattern.quote(name) + ":\\s*$").matcher(yaml);
        assertTrue(start.find(), "Enchantments.yml must define " + name);
        final int from = start.end();
        final int to = yaml.indexOf("#Do not change this line.", from);
        return to < 0 ? yaml.substring(from) : yaml.substring(from, to);
    }

    private static String method(final String source, final String signature) {
        final int start = source.indexOf(signature);
        assertTrue(start >= 0, "missing method: " + signature);
        final int end = source.indexOf("\n    }\n", start);
        assertTrue(end > start, "unterminated method: " + signature);
        return source.substring(start, end);
    }

    private static String read(final String path) throws IOException {
        final Path direct = Path.of(path);
        return Files.readString(Files.exists(direct) ? direct : Path.of("paper").resolve(path))
                .replace("\r\n", "\n");
    }
}
