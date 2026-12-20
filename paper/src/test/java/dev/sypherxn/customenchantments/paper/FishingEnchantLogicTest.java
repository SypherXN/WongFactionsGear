package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.utils.FishingCatchLogic;
import dev.sypherxn.customenchantments.paper.api.utils.FishingSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Auto Reel, Bait, Hook and Trophy, the Fishing Rod enchants: pure settings math,
 * the shipped registry data and a narrow source guard on the listener. No Bukkit
 * server is loaded.
 */
class FishingEnchantLogicTest {

    private static final String MAIN = "src/main/java/dev/sypherxn/customenchantments/paper/";
    private static final String LISTENER = MAIN + "enchantments/FishingEnchantments.java";

    // ---- Settings math ----

    @Test
    void defaultsMatchTheShippedTuning() {
        final FishingSettings settings = FishingSettings.DEFAULTS;

        assertEquals(4, settings.reelDelayTicks());
        assertEquals(List.of(10.0, 20.0, 30.0, 40.0, 50.0), settings.baitWaitReductionPp());
        assertEquals(1, settings.hookExtraCopies());
        assertEquals(List.of("NAUTILUS_SHELL", "NAME_TAG", "SADDLE", "PRISMARINE_CRYSTALS", "DIAMOND", "HEART_OF_THE_SEA"),
                settings.trophyItems());
        assertEquals(List.of(25.0, 25.0, 15.0, 15.0, 15.0, 5.0), settings.trophyWeights());
    }

    @Test
    void baitCutsTheWaitByTheLevelShareAndNeverBelowOneTick() {
        final FishingSettings settings = FishingSettings.DEFAULTS;

        assertEquals(540, settings.baitWait(600, 1));
        assertEquals(300, settings.baitWait(600, 5), "level V halves the wait");
        assertEquals(50, settings.baitWait(100, 5));
        assertEquals(600, settings.baitWait(600, 0), "no level changes nothing");
        assertEquals(300, settings.baitWait(600, 99), "a level past V reads the top entry");
        assertEquals(1, settings.baitWait(1, 5), "never below one tick");
        assertEquals(0, settings.baitWait(0, 5), "an unset wait stays unset");
        assertTrue(settings.baitWait(100, 3) <= settings.baitWait(600, 3), "the minimum cannot pass the maximum");
    }

    @Test
    void hookDoublesTheStackCappedAtItsMaxAndNeverShrinksIt() {
        final FishingSettings settings = FishingSettings.DEFAULTS;

        assertEquals(2, settings.hookAmount(1, 64));
        assertEquals(6, settings.hookAmount(3, 64));
        assertEquals(64, settings.hookAmount(40, 64), "capped at the stack size");
        assertEquals(1, settings.hookAmount(1, 1), "an unstackable catch cannot double");
        assertEquals(5, settings.hookAmount(5, 1), "an already larger stack is never cut");
        assertEquals(0, settings.hookAmount(0, 64));

        final FishingSettings off = new FishingSettings(4, settings.baitWaitReductionPp(), 0,
                settings.trophyItems(), settings.trophyWeights());

        assertEquals(1, off.hookAmount(1, 64), "zero extra copies turns Hook off");

        final FishingSettings triple = new FishingSettings(4, settings.baitWaitReductionPp(), 2,
                settings.trophyItems(), settings.trophyWeights());

        assertEquals(3, triple.hookAmount(1, 64));
    }

    @Test
    void trophyIndexFollowsTheWeightsAndClampsTheRoll() {
        final FishingSettings settings = FishingSettings.DEFAULTS; // total weight 100

        assertEquals(0, settings.trophyIndex(0.0));
        assertEquals(0, settings.trophyIndex(0.2499));
        assertEquals(1, settings.trophyIndex(0.25));
        assertEquals(2, settings.trophyIndex(0.50));
        assertEquals(3, settings.trophyIndex(0.65));
        assertEquals(4, settings.trophyIndex(0.80));
        assertEquals(5, settings.trophyIndex(0.95), "the rarest item owns the last 5%");
        assertEquals(5, settings.trophyIndex(0.9999999));
        assertEquals(0, settings.trophyIndex(-1.0), "a roll below 0 clamps to the first item");
        assertEquals(5, settings.trophyIndex(5.0), "a roll at or above 1 clamps to the last item");
    }

    @Test
    void invalidSettingsAreRejected() {
        final FishingSettings d = FishingSettings.DEFAULTS;

        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(0, d.baitWaitReductionPp(), 1, d.trophyItems(), d.trophyWeights()));
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(41, d.baitWaitReductionPp(), 1, d.trophyItems(), d.trophyWeights()));
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, List.of(10.0, 20.0), 1, d.trophyItems(), d.trophyWeights()));
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, List.of(10.0, 20.0, 30.0, 40.0, 96.0), 1, d.trophyItems(), d.trophyWeights()));
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, d.baitWaitReductionPp(), 4, d.trophyItems(), d.trophyWeights()));
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, d.baitWaitReductionPp(), 1, List.of(), List.of()), "an empty table");
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, d.baitWaitReductionPp(), 1, List.of("DIAMOND"), List.of(1.0, 2.0)),
                "items and weights must line up");
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, d.baitWaitReductionPp(), 1, List.of("DIAMOND"), List.of(0.0)),
                "a zero weight is never drawn and is rejected");
        assertThrows(IllegalArgumentException.class,
                () -> new FishingSettings(4, d.baitWaitReductionPp(), 1, List.of(" "), List.of(1.0)), "a blank name");
    }

    @Test
    void trophyNamesAreNormalizedToUpperCase() {
        final FishingSettings settings = new FishingSettings(4, FishingSettings.DEFAULTS.baitWaitReductionPp(), 1,
                List.of(" diamond ", "Name_Tag"), List.of(1.0, 1.0));

        assertEquals(List.of("DIAMOND", "NAME_TAG"), settings.trophyItems());
    }

    // ---- Shipped registry data ----

    @Test
    void enumAndYamlAgreeOnTypeTierChanceAndLevels() throws IOException {
        final String enums = read(MAIN + "api/enums/CEnchantments.java");
        final Map<String, Object> enchants = enchantments();

        for (final Object[] row : new Object[][] {
                {"AUTO_REEL", "Auto Reel", "Elite", 1, null},
                {"BAIT", "Bait", "Simple", 5, null},
                {"HOOK", "Hook", "Ultimate", 5, new int[] {10, 5}},
                {"TROPHY", "Trophy", "Legendary", 5, new int[] {3, 2}}}) {
            final String name = (String) row[1];
            final Map<?, ?> entry = (Map<?, ?>) enchants.get(name);

            assertTrue(entry != null, name + " is in Enchantments.yml");
            assertEquals("Fishing-Rod", entry.get("Enchantment-Type"), name);
            assertEquals(row[2], entry.get("Rarity"), name);
            assertEquals(List.of(row[2]), entry.get("Categories"), name);
            assertEquals(row[3], entry.get("MaxPower"), name);
            assertEquals(Boolean.TRUE, entry.get("Enabled"), name);

            final int[] chance = (int[]) row[4];

            if (chance == null) {
                assertFalse(entry.containsKey("Chance-System"), name + " is always-on");
                assertTrue(enums.contains(row[0] + "(\"" + name + "\", \"Fishing-Rod\")"), name);
            } else {
                final Map<?, ?> system = (Map<?, ?>) entry.get("Chance-System");

                assertEquals(chance[0], system.get("Base"), name);
                assertEquals(chance[1], system.get("Increase"), name);
                assertTrue(enums.contains(row[0] + "(\"" + name + "\", \"Fishing-Rod\", " + chance[0] + ", " + chance[1] + ")"), name);
            }
        }
    }

    @Test
    void theFishingRodTypeIsAVisiblePageOfFishingRodsOnly() throws IOException {
        final Map<?, ?> types = (Map<?, ?>) new Yaml().<Map<?, ?>>load(read("src/main/resources/Enchantment-Types.yml")).get("Types");
        final Map<?, ?> rod = (Map<?, ?>) types.get("Fishing-Rod");

        assertTrue(rod != null, "Types.Fishing-Rod exists");
        assertEquals(List.of("FISHING_ROD"), rod.get("Enchantable-Items"));
        assertFalse(Boolean.FALSE.equals(rod.get("Menu")), "the page shows in the info menu");
        assertEquals("FISHING_ROD", ((Map<?, ?>) rod.get("Display-Item")).get("Item"));

        // Rods are not weapons, tools or damageable gear in the shared sets other enchants use.
        for (final String shared : List.of("Weapons", "Weapons-and-Tools", "Tool", "Damaged-Items", "Armor")) {
            final Map<?, ?> type = (Map<?, ?>) types.get(shared);

            assertFalse(((List<?>) type.get("Enchantable-Items")).contains("FISHING_ROD"), shared);
        }
    }

    @Test
    void tuningShipsAtTheRecordDefaultsAndEveryKeyIsReadByTuningConfig() throws IOException {
        final Map<String, Object> enchants = enchantments();
        final FishingSettings d = FishingSettings.DEFAULTS;
        final String tuning = read(MAIN + "api/utils/TuningConfig.java");

        assertEquals(Map.of("Wait-Reduction-PP", List.of(10.0, 20.0, 30.0, 40.0, 50.0)), tuning(enchants, "Bait"));
        assertEquals(Map.of("Reel-Delay-Ticks", 4), tuning(enchants, "Auto Reel"));
        assertEquals(Map.of("Extra-Copies", 1), tuning(enchants, "Hook"));
        assertEquals(d.trophyItems(), tuning(enchants, "Trophy").get("Items"));
        assertEquals(d.trophyWeights(), tuning(enchants, "Trophy").get("Weights"));

        for (final String key : List.of("AutoReel.Reel-Delay-Ticks", "Bait.Wait-Reduction-PP", "Hook.Extra-Copies",
                "Trophy.Items", "Trophy.Weights")) {
            assertTrue(tuning.contains("\"" + key + "\""), "TuningConfig must read " + key);
        }

        assertEquals("Auto Reel", TuningConfig.sectionKeys().get("AutoReel"));
        assertEquals("Trophy", TuningConfig.sectionKeys().get("Trophy"));
    }

    @Test
    void tinkerPricesFollowTheTierLadder() throws IOException {
        final String tinker = read("src/main/resources/Tinker.yml").replace("\r\n", "\n");

        assertTrue(tinker.contains("    Bait:\n      Items: '20, 1'\n"), "Simple 20");
        assertTrue(tinker.contains("    Auto Reel:\n      Items: '40, 1'\n"), "Elite 40");
        assertTrue(tinker.contains("    Hook:\n      Items: '80, 1'\n"), "Ultimate 80");
        assertTrue(tinker.contains("    Trophy:\n      Items: '160, 1'\n"), "Legendary 160");
    }

    // ---- Catch resolution (Trophy before Hook) ----

    @Test
    void trophyRollsFirstAndAValidPickReplacesTheCatchWithoutHook() {
        final List<String> calls = new ArrayList<>();
        final FakeStack stack = new FakeStack(calls, 1, 1); // even an unstackable catch is replaced first
        final Item caught = caught(calls, stack);
        final int[] rolls = new int[2];

        FishingCatchLogic.resolveCatch(FishingSettings.DEFAULTS, caught,
                () -> {
                    calls.add("trophy-roll");
                    rolls[0]++;
                    return true;
                },
                () -> {
                    calls.add("trophy-pick");
                    return Material.DIAMOND;
                },
                trophy -> calls.add("trophy-replace:" + trophy),
                () -> {
                    calls.add("hook-roll");
                    rolls[1]++;
                    return true;
                });

        assertEquals(1, rolls[0], "one Trophy roll");
        assertEquals(0, rolls[1], "a fired Trophy never rolls Hook");
        assertFalse(calls.contains("read-stack"), "the catch stack is not read when Trophy replaces it: " + calls);
        assertEquals(List.of("trophy-roll", "trophy-pick", "trophy-replace:DIAMOND"), calls);
    }

    @Test
    void invalidTrophyPickFallsThroughToTheStackGuardAndOneHookRoll() {
        final List<String> calls = new ArrayList<>();
        final FakeStack stack = new FakeStack(calls, 3, 64);
        final Item caught = caught(calls, stack);
        final int[] rolls = new int[2];

        FishingCatchLogic.resolveCatch(FishingSettings.DEFAULTS, caught,
                () -> {
                    calls.add("trophy-roll");
                    rolls[0]++;
                    return true;
                },
                () -> {
                    calls.add("trophy-pick");
                    return null;
                },
                trophy -> fail("an invalid Trophy pick must not replace the catch"),
                () -> {
                    calls.add("hook-roll");
                    rolls[1]++;
                    return true;
                });

        assertEquals(1, rolls[0], "one Trophy roll");
        assertEquals(1, rolls[1], "Hook rolls once after the bad pick");
        assertEquals(6, stack.amount);
        assertTrue(calls.indexOf("trophy-roll") < calls.indexOf("trophy-pick"));
        assertTrue(calls.indexOf("trophy-pick") < calls.indexOf("read-stack"),
                "the catch stack is read after the Trophy attempt: " + calls);
        assertTrue(calls.indexOf("read-stack") < calls.indexOf("hook-roll"),
                "the catch stack is read before Hook rolls: " + calls);
        assertEquals(1L, calls.stream().filter("read-stack"::equals).count(), "the catch stack is read once");
        assertTrue(calls.indexOf("hook-roll") < calls.indexOf("set-stack"), "the doubled stack is written back");
    }

    @Test
    void hookIsNotRolledForAnUnstackableOrFullCatch() {
        for (final int[] size : new int[][] {{1, 1}, {64, 64}}) {
            final List<String> calls = new ArrayList<>();
            final FakeStack stack = new FakeStack(calls, size[0], size[1]);
            final Item caught = caught(calls, stack);
            final int[] rolls = new int[2];

            FishingCatchLogic.resolveCatch(FishingSettings.DEFAULTS, caught,
                    () -> {
                        calls.add("trophy-roll");
                        rolls[0]++;
                        return false;
                    },
                    () -> fail("Trophy was not active"),
                    trophy -> fail("Trophy was not active"),
                    () -> {
                        calls.add("hook-roll");
                        rolls[1]++;
                        return true;
                    });

            assertEquals(1, rolls[0], "Trophy still rolls once");
            assertEquals(0, rolls[1], "Hook must not be rolled for " + size[0] + "/" + size[1]);
            assertEquals(size[0], stack.amount);
            assertEquals(List.of("trophy-roll", "read-stack"), calls, "the guard runs before the Hook roll");
        }
    }

    @Test
    void aFailedHookRollLeavesTheCatchUntouched() {
        final List<String> calls = new ArrayList<>();
        final FakeStack stack = new FakeStack(calls, 1, 64);
        final Item caught = caught(calls, stack);
        final int[] rolls = new int[2];

        FishingCatchLogic.resolveCatch(FishingSettings.DEFAULTS, caught,
                () -> {
                    calls.add("trophy-roll");
                    rolls[0]++;
                    return false;
                },
                () -> fail("Trophy was not active"),
                trophy -> fail("Trophy was not active"),
                () -> {
                    calls.add("hook-roll");
                    rolls[1]++;
                    return false;
                });

        assertEquals(1, rolls[0]);
        assertEquals(1, rolls[1]);
        assertEquals(1, stack.amount);
        assertFalse(calls.contains("set-stack"), "a failed Hook roll does not rewrite the catch");
    }

    // ---- Listener source guard ----

    @Test
    void theListenerRollsEachEnchantOnItsOwnFishingState() throws IOException {
        final String source = read(LISTENER);

        assertTrue(source.contains("case FISHING -> onCast(event, player);"));
        assertTrue(source.contains("case BITE -> onBite(event, player);"));
        assertTrue(source.contains("case CAUGHT_FISH -> onCatch(event, player);"));
        assertTrue(source.contains("@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)"));
        assertTrue(source.contains("Bukkit.isOwnedByCurrentRegion(player)"), "Folia: the event player must be owned");
        assertTrue(source.contains("player.getScheduler().runDelayed("), "the delayed reel uses the entity scheduler");
        assertFalse(source.contains("Bukkit.getScheduler()"), "Folia: no global scheduler");
        assertTrue(source.contains("hook.retrieve(slot)"), "Auto Reel reels the same hand's rod");
        assertTrue(source.contains("hook.getState() != FishHook.HookState.BOBBING"), "a hook that is not bobbing is left alone");
    }

    @Test
    void theListenerIsRegisteredAndTheEnchantsAreOutsideTheSim() throws IOException {
        assertTrue(read(MAIN + "CustomEnchantments.java").contains("new FishingEnchantments()"));

        final String audit = read("src/sim/java/dev/sypherxn/customenchantments/sim/data/EnchantAudit.java");

        assertTrue(audit.contains("\"Auto Reel\", \"Bait\", \"Hook\", \"Trophy\""), "documented as unsimulated");
    }

    // ---- Helpers ----

    private static Item caught(final List<String> calls, final ItemStack stack) {
        return (Item) Proxy.newProxyInstance(Item.class.getClassLoader(), new Class<?>[] {Item.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getItemStack" -> {
                        calls.add("read-stack");
                        yield stack;
                    }
                    case "setItemStack" -> {
                        calls.add("set-stack");
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "caught";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /** A caught stack with a fixed max; only the methods the catch logic uses are real. */
    private static final class FakeStack extends ItemStack {

        private final List<String> calls;
        private final int max;
        private int amount;

        FakeStack(final List<String> calls, final int amount, final int max) {
            this.calls = calls;
            this.amount = amount;
            this.max = max;
        }

        @Override
        public int getAmount() {
            return this.amount;
        }

        @Override
        public int getMaxStackSize() {
            return this.max;
        }

        @Override
        public void setAmount(final int amount) {
            this.calls.add("stack.setAmount(" + amount + ")");
            this.amount = amount;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> enchantments() throws IOException {
        final Map<String, Object> root = new Yaml().load(read("src/main/resources/Enchantments.yml"));

        return (Map<String, Object>) root.get("Enchantments");
    }

    private static Map<?, ?> tuning(final Map<String, Object> enchants, final String name) {
        return (Map<?, ?>) ((Map<?, ?>) enchants.get(name)).get("Tuning");
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
