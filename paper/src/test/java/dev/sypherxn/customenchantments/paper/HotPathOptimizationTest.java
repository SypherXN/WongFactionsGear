package dev.sypherxn.customenchantments.paper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused guards for the misc hot-path optimizations: precomputed deny nodes,
 * cheap early exits, and per-shooter arrow tracking.
 */
class HotPathOptimizationTest {

    private static final String JAVA = "src/main/java/dev/sypherxn/customenchantments/paper/";

    @Test
    void denyPermissionsArePrecomputedAndReused() throws IOException {
        final String enums = read(JAVA + "api/enums/CEnchantments.java");
        final String utils = read(JAVA + "api/utils/EnchantUtils.java");
        final String axe = read(JAVA + "enchantments/AxeEnchantments.java");
        final String mcmmo = read(JAVA + "listeners/McMMOExperienceListener.java");

        assertTrue(enums.contains("private final String denyPermission;"));
        assertTrue(enums.contains("this.denyPermission = \"customenchantments.\" + name + \".deny\";"));
        assertTrue(enums.contains("public String getDenyPermission()"));
        for (final String file : new String[]{utils, axe, mcmmo}) {
            assertFalse(file.contains("\"customenchantments.%s.deny\".formatted("), "no per-proc permission formatting");
        }
        assertTrue(utils.contains("enchant.getDenyPermission()"));
        assertTrue(axe.contains("CEnchantments.ANTI_GANK.getDenyPermission()"));
        assertTrue(mcmmo.contains("enchant.getDenyPermission()"));
    }

    @Test
    void wornDamageIsThrottledAndWadeExitsEarly() throws IOException {
        final String armor = read(JAVA + "enchantments/ArmorEnchantments.java");
        final String runs = read(JAVA + "enchantments/ArmorWornRuns.java");
        final String damage = between(runs, "void recoverOnDamage(", "void startWornRuns(");

        assertTrue(method(armor, "public void onWornDamage(").contains("this.wornRuns.recoverOnDamage(wearer);"),
                "the facade hands the damage recovery path to the worn runs");
        assertTrue(damage.contains("WORN_DAMAGE_CHECK_NANOS") && damage.contains("this.wornDamageChecks.put(id, now);"));
        assertTrue(runs.contains("this.wornDamageChecks.remove(id);"), "reset with combat state (quit/death/world/reload)");
        assertTrue(armor.contains("this.wornRuns.resetDamageCheck(id);"), "the facade resets it with combat state");
        assertFalse(armor.contains("wadeApplied") || runs.contains("wadeApplied"),
                "no in-memory Wade tracking skip: repair must not depend on one instance's state");
        assertTrue(method(runs, "private void updateWade(").contains("setWadeModifier(player, Attribute.WATER_MOVEMENT_EFFICIENCY"));
    }

    @Test
    void rageBreakOnlyFiresWhenTheWearerHasRage() throws IOException {
        final String sword = read(JAVA + "enchantments/SwordEnchantments.java");
        final String damage = between(sword, "public void onPlayerDamage(", "if (!(event.getEntity() instanceof LivingEntity en)) return;");

        assertTrue(damage.contains("if (!cePlayer.hasRage()) return;"));
        assertTrue(damage.indexOf("hasRage()") < damage.indexOf("new RageBreakEvent("),
                "the rage check must happen before constructing/calling the event");
        assertTrue(damage.contains("if (!rageBreakEvent.isCancelled() && cePlayer.hasRage())"),
                "rage is rechecked after a synchronous listener can clear it");
    }

    @Test
    void movementAlwaysQueuesTheDeferredArmorPass() throws IOException {
        final String armor = read(JAVA + "enchantments/ArmorEnchantments.java");
        final String movement = method(armor, "public void onPlayerMovement(");
        final String processor = read(JAVA + "tasks/processors/ArmorProcessor.java");

        assertFalse(movement.contains("hasArmorProcessorPayload"),
                "a movement-time sample must not skip later-equipped payloads");
        assertTrue(movement.contains("armorProcessor.add(event.getPlayer().getUniqueId());"));
        assertTrue(processor.contains("if (!hasProcessorPayload(player)) return;"),
                "the deferred live pass does the payload fast check on the owning thread");
    }

    @Test
    void plagueHealthChecksStayPerTick() throws IOException {
        final String armor = read(JAVA + "enchantments/ArmorWornRuns.java");
        final String start = method(armor, "private void startPlagueTicker(");

        assertFalse(start.contains("% 5"), "brief dips/recoveries must not be skipped between ticks");
        assertTrue(start.contains("age -> tickPlague(wearer, settings, run)"));
    }

    @Test
    void reforgedChecksPayloadBeforeUnwrappingItems() throws IOException {
        final String tools = read(JAVA + "enchantments/ToolEnchantments.java");
        final String wear = between(tools, "public static boolean preventsWear(", "public void onPlayerClick(");

        assertTrue(wear.indexOf("DataKeys.enchantments") < wear.indexOf("DataComponentTypes.UNBREAKABLE"),
                "the payload check runs before component reads");
        assertTrue(wear.indexOf("DataKeys.enchantments") < wear.indexOf("CraftItemStack.unwrap(item)"),
                "no live stack unwrap for an item without an enchant payload");
        assertTrue(wear.contains("enchantments.containsKey(reforged)"),
                "stored level 0 remains eligible like the native path");
        assertTrue(wear.contains("if (!hasPayload) return false;"));
    }

    @Test
    void bowUtilsUsesAConcurrentWebSet() throws IOException {
        final String source = read(JAVA + "api/utils/BowUtils.java");

        assertTrue(source.contains("private final Set<Block> webBlocks = ConcurrentHashMap.newKeySet();"));
        assertFalse(source.contains("CopyOnWriteArrayList"), "Sticky Shot webs use an O(1) concurrent set");
    }

    @Test
    void feignDeathChecksCheapStateAndPayloadBeforeExpensiveWork() throws IOException {
        final String listener = read(JAVA + "listeners/FeignDeathListener.java");
        final String feign = read(JAVA + "enchantments/ArmorFeignDeath.java");
        final String trigger = method(feign, "boolean tryFeignDeath(");

        assertTrue(listener.contains("if (event.getEntity() instanceof Player && this.trigger.test(event))"));
        assertTrue(listener.contains("this.retryByEvent.put(event, Boolean.TRUE);"));
        assertFalse(listener.contains("put(event, this.trigger.test(event))"),
                "ineligible hits are not stored in the retry map");
        assertTrue(method(listener, "clearDamage").contains("this.retryByEvent.remove(event)"),
                "cancelled hits still clear any retry entry");
        assertTrue(trigger.indexOf("settings.ready(") >= 0
                && trigger.indexOf("settings.ready(") < trigger.indexOf("hasFeignDeathPayload("));
        assertTrue(trigger.indexOf("hasFeignDeathPayload(") < trigger.indexOf("HitAccumulator.finalDamage("));
        assertTrue(trigger.indexOf("hasFeignDeathPayload(") < trigger.indexOf("getArmorContents()"));
    }

    @Test
    void hitAccumulatorFinishesEmptyHitsWithoutRemovingAndKillAuraSkipsPlayers() throws IOException {
        final String accumulator = read(JAVA + "api/utils/HitAccumulator.java");
        final String finish = method(accumulator, "public static void finish(");
        final String killAura = read(JAVA + "listeners/KillAuraListener.java");
        final String damage = method(killAura, "public void onDamage(");

        assertTrue(finish.contains("final Map<EntityDamageEvent, HitState> hits = HITS.get();"));
        assertTrue(finish.indexOf("if (hits.isEmpty()) return;") < finish.indexOf("hits.remove(event)"));
        assertTrue(damage.contains("if (entity instanceof Player) return;"));
        assertTrue(damage.indexOf("if (entity instanceof Player) return;") < damage.indexOf("recentDamage.compute("));
    }

    @Test
    void cheapEnchantGatesRunBeforeFriendlyAndFinalDamageChecks() throws IOException {
        final String sword = method(read(JAVA + "enchantments/SwordEnchantments.java"), "public void onDisintegrate(");
        assertTrue(sword.indexOf("disintegrate == null || !enchantments.containsKey(disintegrate)")
                < sword.indexOf("event.getFinalDamage()"), "Disintegrate checks enchant presence before getFinalDamage");
        assertTrue(sword.indexOf("disintegrate == null || !enchantments.containsKey(disintegrate)")
                < sword.indexOf("this.support.isFriendly("), "Disintegrate checks enchant presence before isFriendly");

        final String axe = method(read(JAVA + "enchantments/AxeEnchantments.java"), "public void onDemonForged(");
        assertTrue(axe.indexOf("demonForged == null || !enchantments.containsKey(demonForged)")
                < axe.indexOf("event.getFinalDamage()"), "DemonForged checks enchant presence before getFinalDamage");
        assertTrue(axe.indexOf("demonForged == null || !enchantments.containsKey(demonForged)")
                < axe.indexOf("this.support.isFriendly("), "DemonForged checks enchant presence before isFriendly");

        final String inversion = method(read(JAVA + "listeners/InversionListener.java"), "public void onInversion(");
        assertTrue(inversion.indexOf("event.getDamage() > 0.0")
                < inversion.indexOf("this.support.isFriendly("), "Inversion checks damage > 0 before isFriendly");
        assertTrue(inversion.indexOf("level < 1")
                < inversion.indexOf("this.support.isFriendly("), "Inversion checks enchant level before isFriendly");

        final String modifier = method(read(JAVA + "listeners/DamageModifierListener.java"), "public void onDamage(");
        assertTrue(modifier.indexOf("canContribute(victim, attacker")
                < modifier.indexOf("this.support.isFriendly("), "DamageModifierListener checks candidate enchants before isFriendly");

        final String armor = method(read(JAVA + "enchantments/ArmorEnchantments.java"), "public void onPlayerDamage(");
        assertTrue(armor.indexOf("if (enchants.isEmpty()) continue;")
                < armor.indexOf("this.support.isFriendly("), "ArmorEnchantments skips isFriendly for empty armor enchant maps");
        assertTrue(armor.indexOf("if (!friendlyChecked)")
                < armor.indexOf("this.support.isFriendly("), "ArmorEnchantments checks friendlyChecked before first isFriendly");
        assertTrue(armor.indexOf("if (!enchants.containsKey(leadership)) continue;")
                < armor.lastIndexOf("this.support.isFriendly(damager, player)"), "ArmorEnchantments checks Leadership before fallback isFriendly");
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        final Path direct = root.resolve(relative);

        if (!Files.exists(direct)) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }

    private static String method(final String source, final String signature) {
        final int start = source.indexOf(signature);

        if (start < 0) return "";

        int depth = 0;
        boolean seen = false;

        for (int i = start; i < source.length(); i++) {
            final char c = source.charAt(i);

            if (c == '{') {
                depth++;
                seen = true;
            } else if (c == '}' && seen) {
                depth--;

                if (depth == 0) return source.substring(start, i + 1);
            }
        }

        return source.substring(start);
    }

    private static String between(final String source, final String start, final String end) {
        final int from = source.indexOf(start);
        final int to = source.indexOf(end, from);

        return from < 0 || to < 0 ? "" : source.substring(from, to);
    }
}
