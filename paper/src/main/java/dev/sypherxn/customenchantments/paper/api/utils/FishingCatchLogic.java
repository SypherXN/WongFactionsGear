package dev.sypherxn.customenchantments.paper.api.utils;

import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Trophy-then-Hook catch decision, kept apart from the listener so the proc order,
 * the single roll per enchant and the lazy stack guard can be tested directly. The
 * listener supplies the rolls, the Trophy pick and the Trophy replacement; this class
 * decides when each is allowed to run.
 */
public final class FishingCatchLogic {

    private FishingCatchLogic() {}

    /**
     * Trophy rolls first; only a fired Trophy with a valid material replaces the catch
     * and returns before Hook. Otherwise the caught stack is read once, and Hook rolls
     * only when that stack can still grow.
     */
    public static void resolveCatch(final FishingSettings settings, final Item caught,
                                    final BooleanSupplier trophyRoll, final Supplier<Material> trophyPick,
                                    final Consumer<Material> replaceCatch, final BooleanSupplier hookRoll) {
        if (trophyRoll.getAsBoolean()) {
            final Material trophy = trophyPick.get();

            if (trophy != null) {
                replaceCatch.accept(trophy);

                return;
            }
        }

        final ItemStack stack = caught.getItemStack();

        // Only a stackable catch can double; an unstackable or already full stack must not spend the proc.
        if (stack.getMaxStackSize() <= stack.getAmount()) return;

        if (hookRoll.getAsBoolean()) {
            stack.setAmount(settings.hookAmount(stack.getAmount(), stack.getMaxStackSize()));
            caught.setItemStack(stack);
        }
    }
}
