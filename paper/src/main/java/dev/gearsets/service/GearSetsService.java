package dev.gearsets.service;

import dev.gearsets.config.GearSet;
import dev.gearsets.config.SetConfig;
import dev.gearsets.logic.PotionPulse;
import dev.gearsets.logic.SetDetector;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

    private static final List<EquipmentSlot> SLOTS =
            List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    private final SetConfig config;
    private final NamespacedKey setKey;
    private final NamespacedKey pieceKey;
    private final Map<UUID, ActiveState> active = new HashMap<>();

    public GearSetsService(Plugin plugin, SetConfig config) {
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
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }
        try {
            String set = meta.getPersistentDataContainer().get(setKey, PersistentDataType.STRING);
            String piece = meta.getPersistentDataContainer().get(pieceKey, PersistentDataType.STRING);
            return set == null && piece == null ? null : new SetDetector.Tag(set, piece);
        } catch (RuntimeException ex) {
            // A tag under either key holding a different PDC type is not a GearSets tag.
            return null;
        }
    }

    /** Direct armour read used by combat and debug; never consults the cached active state. */
    public GearSet setFor(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] worn = {
                inventory.getHelmet(), inventory.getChestplate(),
                inventory.getLeggings(), inventory.getBoots()
        };
        SetDetector.Tag[] tags = new SetDetector.Tag[4];
        for (int i = 0; i < worn.length; i++) {
            tags[i] = tagsOf(worn[i]);
        }
        String id = SetDetector.resolve(tags[0], tags[1], tags[2], tags[3]);
        GearSet set = id == null ? null : config.sets().get(id);
        if (set == null) {
            return null;
        }
        for (int i = 0; i < worn.length; i++) {
            if (worn[i].getType() != set.pieces().get(SLOTS.get(i)).material()) {
                return null;
            }
        }
        return set;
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
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) {
            GearSet next = isEligible(player) ? setFor(player) : null;
            if (next == null) {
                continue;
            }
            ActiveState state = new ActiveState(next);
            ActiveState old = previous.get(player.getUniqueId());
            if (old != null && old.set.id().equals(next.id())) {
                state.ownedPotions.addAll(old.ownedPotions);
            }
            active.put(player.getUniqueId(), state);
            pulsePotions(player, state);
        }
        return true;
    }

    /**
     * One periodic task: re-evaluate slots, refresh potion pulses and emit due auras.
     */
    public void tick(int elapsedTicks, BiConsumer<Player, GearSet> spawnAura) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!isEligible(player)) {
                continue;
            }
            update(player);
            ActiveState state = active.get(player.getUniqueId());
            if (state == null) {
                continue;
            }
            state.potionTicks += elapsedTicks;
            if (state.potionTicks >= PULSE_REFRESH_TICKS) {
                state.potionTicks = 0;
                pulsePotions(player, state);
            }
            GearSet.Display display = state.set.display();
            if (!display.particlesEnabled() || display.particleCount() <= 0) {
                continue;
            }
            state.auraTicks += elapsedTicks;
            if (state.auraTicks >= display.particleIntervalTicks()) {
                state.auraTicks = 0;
                spawnAura.accept(player, state.set);
            }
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
