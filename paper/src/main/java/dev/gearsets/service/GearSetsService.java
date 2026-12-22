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
    private final NamespacedKey weaponKey;
    private final ConcurrentHashMap<UUID, ActiveState> active = new ConcurrentHashMap<>();

    public GearSetsService(Plugin plugin, SetConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.setKey = new NamespacedKey("gearsets", "set");
        this.pieceKey = new NamespacedKey("gearsets", "piece");
        this.weaponKey = new NamespacedKey("gearsets", "weapon");
    }

    public NamespacedKey setKey() {
        return setKey;
    }

    public NamespacedKey pieceKey() {
        return pieceKey;
    }

    public NamespacedKey weaponKey() {
        return weaponKey;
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

    /** The two persistent-data values carried by a set weapon. */
    public record WeaponTag(String set, String weapon) {
    }

    /**
     * Reads the set and weapon tags from one item; a missing or wrongly typed tag leaves that
     * value null. Reads the PDC view directly so no ItemMeta copy is made.
     */
    public WeaponTag weaponTagsOf(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        try {
            final PersistentDataContainerView data = item.getPersistentDataContainer();
            final String set = data.get(setKey, PersistentDataType.STRING);
            final String weapon = data.get(weaponKey, PersistentDataType.STRING);
            return set == null && weapon == null ? null : new WeaponTag(set, weapon);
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

    /**
     * The set weapon {@code item} is, but only while {@code activeSet} (the fully worn armour set)
     * is non-null and owns it. Null for unknown ids, other sets' weapons or a wrong material.
     */
    public GearSet.Weapon weaponFor(GearSet activeSet, ItemStack item) {
        if (activeSet == null || activeSet.weapons().isEmpty()) {
            return null;
        }
        WeaponTag tag = weaponTagsOf(item);
        if (tag == null) {
            return null;
        }
        String id = SetDetector.resolveWeapon(activeSet.id(), tag.set(), tag.weapon());
        GearSet.Weapon weapon = id == null ? null : activeSet.weapons().get(id);
        if (weapon == null || item.getType() != weapon.material()) {
            return null;
        }
        return weapon;
    }

    /** Armour-gated weapon read for an arbitrary item; reads worn armour directly. */
    public GearSet.Weapon weaponFor(Player player, ItemStack item) {
        if (!config.hasWeapons() || weaponTagsOf(item) == null) {
            return null;
        }
        return weaponFor(setFor(player), item);
    }

    /** True while any configured set defines weapons; combat paths skip weapon work otherwise. */
    public boolean hasWeapons() {
        return config.hasWeapons();
    }

    /** The matching set weapon in the player's main hand, or null. */
    public GearSet.Weapon heldWeaponFor(Player player) {
        return weaponFor(setFor(player), player.getInventory().getItemInMainHand());
    }

    /** Re-evaluates the four armour slots and the held weapon; state changes are idempotent. */
    public void update(Player player) {
        update(player, player.getInventory().getItemInMainHand());
    }

    /**
     * As {@link #update(Player)} but with an explicit main-hand item, for events that fire before
     * the inventory changes (held-slot change, hand swap).
     */
    public void update(Player player, ItemStack mainHand) {
        if (!isEligible(player)) {
            return;
        }
        GearSet next = setFor(player);
        ActiveState previous = active.get(player.getUniqueId());
        if (previous == null && next == null) {
            return;
        }
        if (next == null) {
            active.remove(player.getUniqueId());
            return;
        }
        GearSet.Weapon weapon = weaponFor(next, mainHand);
        if (previous != null && previous.set.id().equals(next.id())) {
            String had = previous.weapon == null ? null : previous.weapon.id();
            String has = weapon == null ? null : weapon.id();
            if (java.util.Objects.equals(had, has)) {
                return;
            }
            previous.weapon = weapon;
            pulsePotions(player, previous);
            return;
        }
        ActiveState state = new ActiveState(next);
        state.weapon = weapon;
        active.put(player.getUniqueId(), state);
        pulsePotions(player, state);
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
        state.weapon = weaponFor(next, player.getInventory().getItemInMainHand());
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
        Map<PotionEffectType, Integer> armour = new java.util.LinkedHashMap<>();
        for (GearSet.SetPotion potion : state.set.effects().potions()) {
            armour.merge(potion.type(), potion.amplifier(), Math::max);
        }
        Map<PotionEffectType, Integer> held = new java.util.LinkedHashMap<>();
        if (state.weapon != null) {
            for (GearSet.SetPotion potion : state.weapon.effects().potions()) {
                held.merge(potion.type(), potion.amplifier(), Math::max);
            }
        }
        Map<PotionEffectType, Integer> wanted = PotionPulse.highestAmplifiers(armour, held);
        // Release ownership of anything no longer granted (swapped away weapon) so it just expires.
        state.ownedPotions.retainAll(wanted.keySet());
        for (Map.Entry<PotionEffectType, Integer> entry : wanted.entrySet()) {
            PotionEffectType type = entry.getKey();
            GearSet.SetPotion potion = new GearSet.SetPotion(type, entry.getValue());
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
        private GearSet.Weapon weapon;
        private int potionTicks;
        private int auraTicks;

        private ActiveState(GearSet set) {
            this.set = set;
        }
    }
}
