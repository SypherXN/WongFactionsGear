package dev.sypherxn.customenchantments.paper.listeners;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One Scrambler roll per player: the task and consumed book are one atomic record,
 * a stale task can never finish or pay out, and quit/disable refund the book. The
 * listener wiring is checked as source text, in the style of the other listener guards.
 * No Bukkit server is loaded.
 */
class ScramblerRollsTest {

    private final UUID player = new UUID(0, 1);
    private final UUID other = new UUID(0, 2);
    private final List<Object> cancelled = new ArrayList<>();
    private final ScramblerRolls<Object, String> rolls = new ScramblerRolls<>(this.cancelled::add);

    @Test
    void startingANewRollDisplacesThePreviousOneAndReturnsItsBookOnce() {
        final Object first = new Object();
        final Object second = new Object();

        assertNull(this.rolls.start(this.player, first, "first-book"), "nothing displaced yet");
        assertTrue(this.rolls.isCurrent(this.player, first));

        final ScramblerRolls.Roll<Object, String> displaced = this.rolls.start(this.player, second, "second-book");

        assertNotNull(displaced, "start returns the displaced record");
        assertEquals(first, displaced.task());
        assertEquals("first-book", displaced.payload(), "the displaced payload is returned for refund");
        assertEquals(List.of(first), this.cancelled, "the previous roll task is cancelled exactly once");
        assertFalse(this.rolls.isCurrent(this.player, first), "the stale roll is no longer current");
        assertTrue(this.rolls.isCurrent(this.player, second));
        assertFalse(this.rolls.finish(this.player, first), "a stale roll cannot finish and pay out");
        assertTrue(this.rolls.finish(this.player, second));
        assertEquals(List.of(first), this.cancelled, "a rejected stale finish cancels nothing new");
        assertFalse(this.rolls.finish(this.player, second), "a finished roll cannot pay out twice");
    }

    @Test
    void cancellingClaimsTaskAndBookTogetherIntoTheRecord() {
        final Object first = new Object();

        this.rolls.start(this.player, first, "book");
        assertTrue(this.rolls.isActive(this.player));

        final ScramblerRolls.Roll<Object, String> cancelledRoll = this.rolls.cancelIfActive(this.player);

        assertNotNull(cancelledRoll);
        assertEquals(first, cancelledRoll.task(), "the record carries the cancelled task");
        assertEquals("book", cancelledRoll.payload(), "the record carries the consumed book");
        assertEquals(List.of(first), this.cancelled);
        assertNull(this.rolls.cancelIfActive(this.player), "a cancelled roll cannot be claimed twice");
        assertFalse(this.rolls.finish(this.player, first), "a cancelled roll cannot pay out");
        assertTrue(this.rolls.activePlayers().isEmpty());
    }

    @Test
    void quittingCancelsTheRollAndBlocksALatePayout() {
        final Object roll = new Object();

        this.rolls.start(this.player, roll, "book");
        final ScramblerRolls.Roll<Object, String> cancelledRoll = this.rolls.cancelIfActive(this.player);

        assertNotNull(cancelledRoll);
        assertEquals(List.of(roll), this.cancelled);
        assertFalse(this.rolls.isCurrent(this.player, roll));
        assertFalse(this.rolls.finish(this.player, roll), "a quit roll cannot grant its book later");

        this.rolls.cancel(this.player);
        assertEquals(List.of(roll), this.cancelled, "cancel is safe when nothing is running");
    }

    @Test
    void rollsForDifferentPlayersDoNotReplaceEachOther() {
        final Object mine = new Object();
        final Object theirs = new Object();

        this.rolls.start(this.player, mine, "mine");
        this.rolls.start(this.other, theirs, "theirs");
        this.rolls.cancel(this.player);

        assertEquals(List.of(mine), this.cancelled);
        assertTrue(this.rolls.isCurrent(this.other, theirs));
        assertTrue(this.rolls.finish(this.other, theirs));
    }

    @Test
    void theListenerStartsFinishesAndQuitsThroughTheOneRollPerPlayerGuard() throws IOException {
        final String source = read("src/main/java/dev/sypherxn/customenchantments/paper/listeners/ScramblerListener.java");
        final int start = source.indexOf("private void startScrambler(");
        final int schedule = source.indexOf(".runAtFixedRate(1, 1);", start);
        final int registration = source.indexOf("this.roll.start(playerId, task, refundCopy);", schedule);
        final int leave = source.indexOf("public void onPlayerLeave(");
        final int quitCancel = source.indexOf("cancelAndRefund(player, player.getUniqueId());", leave);

        assertTrue(source.contains("private final ScramblerRolls<ScheduledTask, ItemStack> roll = new ScramblerRolls<>(ScheduledTask::cancel);"),
                "rolls are tracked by the one-per-player task+book record");
        assertTrue(source.contains("private static final List<Integer> SLOW_SPIN = slowSpin();"),
                "slow-spin positions are cached instead of rebuilt every tick");
        assertFalse(source.contains("rollBooks"), "the separate book map is gone");
        assertTrue(start > 0 && schedule > start, "the schedule call is inside startScrambler");
        assertFalse(source.substring(start, schedule).contains("cancelAndRefund(player, playerId);"),
                "no separate racy pre-check/cancel path before start");
        assertFalse(source.substring(start, schedule).contains("this.roll.isActive(playerId)"),
                "start itself atomically displaces any active roll");
        assertTrue(registration > schedule, "the new task and refund book are registered after scheduling");
        final int displaced = source.indexOf("final ScramblerRolls.Roll<ScheduledTask, ItemStack> displaced = this.roll.start(playerId, task, refundCopy);", start);
        final int displacedPayload = source.indexOf("final ItemStack previousBook = displaced.payload();", displaced);

        assertTrue(displaced > schedule && displacedPayload > displaced,
                "the displaced record's payload is refunded after start returns it");
        assertTrue(source.substring(displacedPayload, source.indexOf("private void refundBook(", displacedPayload))
                        .contains("if (previousBook != null) refundBook(player, previousBook);"),
                "displaced payload refund happens once");

        final int run = source.indexOf("public void run()", start);
        final int current = source.indexOf("ScramblerListener.this.roll.isCurrent(playerId, getTask())", run);
        final int spin = source.indexOf("moveItems(inventory, book);", run);

        assertTrue(current > run && current < spin, "a stale task stops before moving items or granting");

        final int done = source.indexOf("if (this.time == 60)", run);
        final int finish = source.indexOf("ScramblerListener.this.roll.finish(playerId, getTask())", done);
        final int addItem = source.indexOf("methods.addItemToInventory(player, clone);", done);

        assertTrue(done > run && finish > done && finish < addItem,
                "only the current roll finishing may grant the book");
        assertTrue(source.indexOf("cancel();", done) < finish, "the finished task is cancelled before payout");
        assertTrue(source.contains("refundBook(player, refundCopy);"), "overtime/failure refunds the consumed book");
        assertTrue(source.contains("SLOW_SPIN.contains(this.time)"), "tick loop uses the cached slow-spin list");
        assertFalse(source.contains("roll.put(player"), "no unchecked put can leave an old task running");
        assertFalse(source.contains("roll.remove(player)"), "removal is guarded by task identity");
        assertTrue(leave > 0 && quitCancel > leave, "quitting cancels the player's roll and refunds the book");

        final int intake = source.indexOf("public void onReRoll(");
        final int activeCheck = source.indexOf("this.roll.isActive(player.getUniqueId())", intake);
        final int consumeCursor = source.indexOf("player.setItemOnCursor(new ItemStack(Material.AIR));", intake);

        assertTrue(activeCheck > intake && activeCheck < consumeCursor,
                "an active roll refuses the re-roll before consuming the book or cursor scrambler");
        assertTrue(source.substring(activeCheck, consumeCursor).contains("event.setCancelled(true);\n            return;"));

        assertTrue(source.contains("if (task == null) {\n            refundBook(player, refundCopy);"),
                "a null scheduled task refunds the consumed book");
        assertTrue(source.contains("catch (final RuntimeException | Error failure) {\n            refundBook(player, refundCopy);"),
                "a scheduling throw refunds the consumed book");
        assertTrue(source.contains("final ScramblerRolls.Roll<ScheduledTask, ItemStack> cancelled = this.roll.cancelIfActive(playerId)"),
                "cancel/refund claims the task and book record atomically");
        assertTrue(source.contains("public void refundActiveRolls()"), "disable refund seam exists");
        assertTrue(source.contains("for (final UUID playerId : this.roll.activePlayers())"),
                "disable refund iterates the roll guard's active records");
    }

    @Test
    void disableRefundsRollsBeforeSchedulerCancelAndSurvivesTeardownErrors() throws IOException {
        final String plugin = read("src/main/java/dev/sypherxn/customenchantments/paper/CustomEnchantments.java");
        final int start = plugin.indexOf("private void disableCustomEnchantments()");
        final int end = plugin.indexOf("public Starter getStarter()", start);
        final String method = plugin.substring(start, end);

        assertTrue(start > 0 && end > start);
        assertTrue(method.contains("refundActiveRolls()"));
        assertTrue(method.indexOf("refundActiveRolls()") < method.indexOf("cancelTasks(this)"),
                "active rolls are refunded before scheduler tasks are cancelled");
        assertTrue(method.contains("Failed to refund active Scrambler rolls during disable"));
        assertTrue(method.contains("try {\n                    manager.cancelBackupTask();\n                    manager.unloadAllCEPlayers();\n                } catch (final RuntimeException exception)"),
                "player-data save failure cannot skip the rest of disable");
        assertTrue(method.contains("Failed to save player data during disable"));
    }

    private static String read(final String path) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(path))) root = root.resolve("paper");

        return Files.readString(root.resolve(path)).replace("\r\n", "\n");
    }
}
