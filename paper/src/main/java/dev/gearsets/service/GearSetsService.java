package dev.gearsets.service;

import dev.gearsets.config.GearSet;
import dev.gearsets.config.SetConfig;
import dev.gearsets.logic.PotionPulse;
import dev.gearsets.logic.SetDetector;
import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Owns active-set state for potion pulses and the aura. Combat reads the worn armour directly
 * through {@link #setFor(Player)} so a stale state entry can never supply damage modifiers.
 */
public final class GearSetsService {

    /** Refresh a pulse well before it runs out, so it stays up while the set is worn. */
    static final int PULSE_REFRESH_TICKS = 40;
    /** Short enough that it expires on its own soon after the set is removed. */
    static final int PULSE_DURATION_TICKS = 120;

    private final Plugin plugin;
    private final SetConfig config;
    private final NamespacedKey setKey;
    private final NamespacedKey pieceKey;
    private final ConcurrentHashMap<UUID, ActiveState> active = new ConcurrentHashMap<>();

    public GearSetsService(Plugin plugin, SetConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.setKey = new NamespacedKey("gearsets", "set");
        this.pieceKey = new NamespacedKey("gearsets", "piece");
    }

    public NamespacedKey setKey() {
        return setKey;
    }

    public NamespacedKey pieceKey() {
        return pieceKey;
    }

    public Map<String, GearSet> sets() {
        return config.sets();
    }

    /** Reads both tags from one item; a missing or wrongly typed tag leaves that value null. */
    public SetDetector.Tag tagsOf(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        try {
            final PersistentDataContainerView data = item.getPersistentDataContainer();
            final String set = data.get(setKey, PersistentDataType.STRING);
            final String piece = data.get(pieceKey, PersistentDataType.STRING);
            return set == null && piece == null ? null : new SetDetector.Tag(set, piece);
        } catch (RuntimeException ex) {
            // A tag under either key holding a different PDC type is not a GearSets tag.
            return null;
        }
    }

    /** Direct armour read used by combat and debug; never consults the cached active state. */
    public GearSet setFor(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack helmet = inventory.getHelmet();
        SetDetector.Tag helmetTag = tagsOf(helmet);
        if (!hasRequiredTags(helmetTag)) {
            return null;
        }
        ItemStack chest = inventory.getChestplate();
        SetDetector.Tag chestTag = tagsOf(chest);
        if (!hasRequiredTags(chestTag)) {
            return null;
        }
        ItemStack legs = inventory.getLeggings();
        SetDetector.Tag legsTag = tagsOf(legs);
        if (!hasRequiredTags(legsTag)) {
            return null;
        }
        ItemStack boots = inventory.getBoots();
        SetDetector.Tag bootsTag = tagsOf(boots);
        if (!hasRequiredTags(bootsTag)) {
            return null;
        }
        String id = SetDetector.resolve(helmetTag, chestTag, legsTag, bootsTag);
        GearSet set = id == null ? null : config.sets().get(id);
        if (set == null) {
            return null;
        }
        if (helmet.getType() != set.pieces().get(EquipmentSlot.HEAD).material()
                || chest.getType() != set.pieces().get(EquipmentSlot.CHEST).material()
                || legs.getType() != set.pieces().get(EquipmentSlot.LEGS).material()
                || boots.getType() != set.pieces().get(EquipmentSlot.FEET).material()) {
            return null;
        }
        return set;
    }

    private static boolean hasRequiredTags(SetDetector.Tag tag) {
        return tag != null && tag.set() != null && !tag.set().isBlank()
                && tag.piece() != null && !tag.piece().isBlank();
    }

    /** Re-evaluates the four armour slots; state changes are idempotent. */
    public void update(Player player) {
        if (!isEligible(player)) {
            return;
        }
        GearSet next = setFor(player);
        ActiveState previous = active.get(player.getUniqueId());
        if (previous != null && next != null && previous.set.id().equals(next.id())) {
            return;
        }
        if (previous == null && next == null) {
            return;
        }
        if (next == null) {
            active.remove(player.getUniqueId());
        } else {
            ActiveState state = new ActiveState(next);
            active.put(player.getUniqueId(), state);
            pulsePotions(player, state);
        }
    }

    /** Drops cached state only. Pulse effects expire on their own, so external effects are untouched. */
    public void clear(Player player) {
        active.remove(player.getUniqueId());
    }

    public void shutdown() {
        active.clear();
    }

    public boolean reload() {
        if (!config.reload()) {
            return false;
        }
        Map<UUID, ActiveState> previous = new HashMap<>(active);
        active.clear();

        if (this.plugin == null) {
            return true;
        }

        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
            try {
                player.getScheduler().run(this.plugin,
                        task -> resyncAfterReload(player, previous.get(player.getUniqueId())), null);
            } catch (IllegalPluginAccessException exception) {
                if (this.plugin.isEnabled()) throw exception;
            }
        }
        return true;
    }

    private void resyncAfterReload(Player player, ActiveState old) {
        if (!isEligible(player)) {
            return;
        }
        GearSet next = setFor(player);
        if (next == null) {
            return;
        }
        ActiveState state = new ActiveState(next);
        if (old != null && old.set.id().equals(next.id())) {
            state.ownedPotions.addAll(old.ownedPotions);
        }
        active.put(player.getUniqueId(), state);
        pulsePotions(player, state);
    }

    /**
     * One periodic tick for a single player, run on the player's own region thread:
     * re-evaluate slots, refresh potion pulses and emit due auras.
     */
    public void tick(Player player, int elapsedTicks, BiConsumer<Player, GearSet> spawnAura) {
        if (!isEligible(player)) {
            return;
        }
        update(player);
        ActiveState state = active.get(player.getUniqueId());
        if (state == null) {
            return;
        }
        state.potionTicks += elapsedTicks;
        if (state.potionTicks >= PULSE_REFRESH_TICKS) {
            state.potionTicks = 0;
            pulsePotions(player, state);
        }
        GearSet.Display display = state.set.display();
        if (!display.particlesEnabled() || display.particleCount() <= 0) {
            return;
        }
        state.auraTicks += elapsedTicks;
        if (state.auraTicks >= display.particleIntervalTicks()) {
            state.auraTicks = 0;
            spawnAura.accept(player, state.set);
        }
    }

    private void pulsePotions(Player player, ActiveState state) {
        for (GearSet.SetPotion potion : state.set.effects().potions()) {
            PotionEffectType type = potion.type();
            PotionEffect current = player.getPotionEffect(type);
            boolean owned = state.ownedPotions.contains(type);
            Integer amplitude = current == null ? null : current.getAmplifier();
            Integer remaining = current == null ? null : current.getDuration();
            boolean ours = owned && amplitude != null && amplitude == potion.amplifier()
                    && remaining != null && remaining >= 0 && remaining <= PULSE_DURATION_TICKS;
            if (PotionPulse.shouldRefresh(ours, potion.amplifier(), amplitude, remaining,
                    PULSE_DURATION_TICKS)) {
                boolean applied = player.addPotionEffect(new PotionEffect(type, PULSE_DURATION_TICKS,
                        potion.amplifier(), false, false, true));
                if (applied) {
                    state.ownedPotions.add(type);
                } else {
                    state.ownedPotions.remove(type);
                }
            } else {
                // An equal or stronger external effect took over; stop claiming it as ours.
                state.ownedPotions.remove(type);
            }
        }
    }

    private static boolean isEligible(Player player) {
        return player.isOnline() && !player.isDead() && player.getHealth() > 0.0;
    }

    private static final class ActiveState {
        private final GearSet set;
        private final Set<PotionEffectType> ownedPotions = new HashSet<>();
        private int potionTicks;
        private int auraTicks;

        private ActiveState(GearSet set) {
            this.set = set;
        }
    }
}
