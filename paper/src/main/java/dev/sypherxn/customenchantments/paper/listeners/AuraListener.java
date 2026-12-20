package dev.sypherxn.customenchantments.paper.listeners;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.CEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.pdc.DataKeys;
import dev.sypherxn.customenchantments.paper.api.events.AuraActiveEvent;
import dev.sypherxn.customenchantments.paper.api.objects.CEnchantment;
import dev.sypherxn.customenchantments.paper.api.utils.ForkEnchantSettings;
import dev.sypherxn.customenchantments.paper.api.utils.TuningConfig;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.enchantments.ArmorEnchantments;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class AuraListener implements Listener {

    record WornAura(String name, int level) {}

    @FunctionalInterface
    interface AuraDispatcher {
        void dispatch(Player sender, Player target, String auraName, int level);
    }

    private static volatile @Nullable Map<String, CEnchantments> auraByName;

    private final @NotNull CustomEnchantments plugin;
    private final @NotNull EnchantmentBookSettings enchantmentBookSettings;
    private final ConcurrentHashMap<UUID, List<WornAura>> wornAuras = new ConcurrentHashMap<>();
    private volatile boolean stopped;

    public AuraListener(@NotNull final CustomEnchantments plugin) {
        this.plugin = plugin;
        this.enchantmentBookSettings = plugin.getStarter().getEnchantmentBookSettings();
    }

    private static Map<String, CEnchantments> auraByNameMap() {
        Map<String, CEnchantments> cached = auraByName;
        if (cached == null) {
            final CEnchantments[] auras = {
                    CEnchantments.BLIZZARD,
                    CEnchantments.ACIDRAIN,
                    CEnchantments.SANDSTORM,
                    CEnchantments.RADIANT,
                    CEnchantments.INTIMIDATE
            };
            final Map<String, CEnchantments> map = new HashMap<>(auras.length);
            for (final CEnchantments aura : auras) {
                map.put(aura.getName(), aura);
            }
            cached = Map.copyOf(map);
            auraByName = cached;
        }
        return cached;
    }

    static List<WornAura> collectWornAuras(@Nullable final ItemStack[] armorContents,
                                           final Predicate<String> isAuraName,
                                           final Function<ItemStack, Map<String, Integer>> storedEnchantLookup) {
        if (armorContents == null || armorContents.length == 0) return List.of();

        List<WornAura> collected = null;
        for (final ItemStack item : armorContents) {
            if (item == null || item.isEmpty()) continue;

            final Map<String, Integer> stored = storedEnchantLookup.apply(item);
            if (stored == null || stored.isEmpty()) continue;

            for (final Map.Entry<String, Integer> entry : stored.entrySet()) {
                final String name = entry.getKey();
                if (name == null || !isAuraName.test(name)) continue;

                final Integer level = entry.getValue();
                if (level == null) continue;

                if (collected == null) collected = new ArrayList<>(2);
                collected.add(new WornAura(name, level));
            }
        }

        return collected == null ? List.of() : List.copyOf(collected);
    }

    static void updatePlayerAuras(final Map<UUID, List<WornAura>> wornAuras,
                                  final UUID id,
                                  @Nullable final List<WornAura> auras) {
        if (auras == null || auras.isEmpty()) {
            wornAuras.remove(id);
        } else {
            wornAuras.put(id, List.copyOf(auras));
        }
    }

    public void stop() {
        this.stopped = true;
        this.wornAuras.clear();
    }

    /**
     * Seeds already-online players onto the aura cache on each player's owning region
     * (for example on enable/re-enable when players are already connected).
     */
    public void seedOnlinePlayers() {
        if (this.stopped) return;

        for (final Player player : Bukkit.getOnlinePlayers()) {
            scheduleRefresh(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerMoveEvent(final PlayerMoveEvent event) {
        if (this.stopped || isReloading()) return;

        dispatchMove(
                this.wornAuras,
                event.getPlayer(),
                event.getFrom(),
                event.getTo(),
                TuningConfig::fork,
                AuraListener::isOwnedPair,
                this::isRegisteredAndActive,
                this::callAuraEvent
        );
    }

    static void dispatchMove(final Map<UUID, List<WornAura>> wornAuras,
                             final Player player,
                             final Location from,
                             final Location to,
                             final Supplier<ForkEnchantSettings> settingsSupplier,
                             final BiPredicate<Player, Player> ownershipGuard,
                             final Predicate<String> activeGuard,
                             final AuraDispatcher dispatcher) {
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) return;

        final UUID moverId = player.getUniqueId();
        final List<WornAura> moverAuras = wornAuras.get(moverId);
        if (moverAuras == null && wornAuras.isEmpty()) return;

        if (!ownershipGuard.test(player, player)) return;

        final ForkEnchantSettings settings = settingsSupplier.get();
        final double maxRadius = settings.maxAuraRadius();
        final List<Player> players = getNearbyPlayers(player, maxRadius, ownershipGuard);
        if (players.isEmpty()) return;

        Map<Double, List<Player>> nearbyByRadius = null;

        if (moverAuras != null) {
            for (int i = 0, n = moverAuras.size(); i < n; i++) {
                final WornAura aura = moverAuras.get(i);
                if (!activeGuard.test(aura.name())) continue;

                final ForkEnchantSettings.Aura auraSettings = settings.auras().get(aura.name());
                if (auraSettings == null) continue;

                final double radius = auraSettings.radius();
                final List<Player> targets;
                if (radius == maxRadius) {
                    targets = players;
                } else {
                    if (nearbyByRadius == null) nearbyByRadius = new HashMap<>(4);
                    targets = getOrQueryNearby(player, radius, nearbyByRadius, ownershipGuard);
                }

                for (int j = 0, m = targets.size(); j < m; j++) {
                    final Player other = targets.get(j);
                    if (ownershipGuard.test(player, other)) {
                        dispatcher.dispatch(player, other, aura.name(), aura.level());
                    }
                }
            }
        }

        for (int i = 0, n = players.size(); i < n; i++) {
            final Player other = players.get(i);
            final List<WornAura> otherAuras = wornAuras.get(other.getUniqueId());
            if (otherAuras == null) continue;

            for (int j = 0, m = otherAuras.size(); j < m; j++) {
                final WornAura aura = otherAuras.get(j);
                if (!activeGuard.test(aura.name())) continue;

                final ForkEnchantSettings.Aura auraSettings = settings.auras().get(aura.name());
                if (auraSettings == null) continue;

                final double radius = auraSettings.radius();
                if (radius != maxRadius) {
                    if (nearbyByRadius == null) nearbyByRadius = new HashMap<>(4);
                    if (!getOrQueryNearby(player, radius, nearbyByRadius, ownershipGuard).contains(other)) continue;
                }

                if (ownershipGuard.test(other, player)) {
                    dispatcher.dispatch(other, player, aura.name(), aura.level());
                }
            }
        }
    }

    /**
     * Single authority for armor updates. Paper detects equipment changes (including PDC edits
     * on worn armor) at its normal per-tick equipment sync, so updates may lag an in-place
     * inventory mutation by up to one tick without risking publishing reverted click state.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquip(final EntityEquipmentChangedEvent event) {
        if (this.stopped || !(event.getEntity() instanceof Player player)) return;

        final NamespacedKey key = DataKeys.enchantments.getNamespacedKey();
        for (final Map.Entry<EquipmentSlot, EntityEquipmentChangedEvent.EquipmentChange> entry : event.getEquipmentChanges().entrySet()) {
            final EquipmentSlot slot = entry.getKey();
            if (slot != EquipmentSlot.FEET && slot != EquipmentSlot.LEGS
                    && slot != EquipmentSlot.CHEST && slot != EquipmentSlot.HEAD) continue;

            final EntityEquipmentChangedEvent.EquipmentChange change = entry.getValue();
            final PersistentDataContainerView newView = change.newItem().getPersistentDataContainer();
            final PersistentDataContainerView oldView = change.oldItem().getPersistentDataContainer();

            if (!newView.has(key) && !oldView.has(key)) continue;
            if (Objects.equals(newView.get(key, PersistentDataType.STRING), oldView.get(key, PersistentDataType.STRING))) continue;

            refreshIfConnected(player);
            return;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(final PlayerJoinEvent event) {
        if (!this.stopped) scheduleRefresh(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(final PlayerQuitEvent event) {
        this.wornAuras.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(final PlayerDeathEvent event) {
        this.wornAuras.remove(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(final PlayerRespawnEvent event) {
        if (this.stopped) return;
        try {
            final Player player = event.getPlayer();
            player.getScheduler().runDelayed(this.plugin, task -> refreshIfConnected(player), null, 1L);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(final PlayerChangedWorldEvent event) {
        final Player player = event.getPlayer();
        this.wornAuras.remove(player.getUniqueId());
        if (!this.stopped) scheduleRefresh(player);
    }

    private void scheduleRefresh(final Player player) {
        if (this.stopped || !player.isConnected()) return;

        if (Bukkit.isOwnedByCurrentRegion(player)) {
            refreshIfConnected(player);
            return;
        }

        try {
            player.getScheduler().run(this.plugin, task -> refreshIfConnected(player), null);
        } catch (final IllegalPluginAccessException ignored) {
            // The player is already leaving or the scheduler is shutting down.
        }
    }

    private void refreshIfConnected(final Player player) {
        if (this.stopped) return;

        final UUID id = player.getUniqueId();
        if (!player.isConnected() || player.isDead()) {
            this.wornAuras.remove(id);
            return;
        }

        // Cache raw stored canonical aura candidates independently of reload/registry state;
        // active registration is resolved only at dispatch time.
        final Map<String, CEnchantments> byName = auraByNameMap();
        final List<WornAura> collected = collectWornAuras(
                player.getEquipment().getArmorContents(),
                byName::containsKey,
                this.enchantmentBookSettings::getStoredEnchantments
        );

        if (this.stopped || !player.isConnected() || player.isDead()) return;
        updatePlayerAuras(this.wornAuras, id, collected);
    }

    private boolean isReloading() {
        final ArmorEnchantments armor = this.plugin.getArmorEnchantments();
        return armor != null && armor.isReloading();
    }

    private boolean isRegisteredAndActive(final String auraName) {
        final CEnchantment current = this.enchantmentBookSettings.getRegisteredEnchantment(auraName);
        return current != null && current.isActivated() && current.getName().equals(auraName);
    }

    private static boolean isOwnedPair(final Player sender, final Player target) {
        return Bukkit.isOwnedByCurrentRegion(sender) && Bukkit.isOwnedByCurrentRegion(target);
    }

    private void callAuraEvent(final Player sender, final Player target, final String auraName, final int level) {
        final CEnchantments enchantment = auraByNameMap().get(auraName);
        if (enchantment != null) {
            this.plugin.getServer().getPluginManager().callEvent(new AuraActiveEvent(sender, target, enchantment, level));
        }
    }

    private static List<Player> getOrQueryNearby(final Player player,
                                                 final double radius,
                                                 final Map<Double, List<Player>> cache,
                                                 final BiPredicate<Player, Player> ownershipGuard) {
        List<Player> cached = cache.get(radius);
        if (cached == null) {
            if (!ownershipGuard.test(player, player)) return List.of();
            cached = getNearbyPlayers(player, radius, ownershipGuard);
            cache.put(radius, cached);
        }
        return cached;
    }

    private static List<Player> getNearbyPlayers(final Player player,
                                                 final double radius,
                                                 final BiPredicate<Player, Player> ownershipGuard) {
        final List<Entity> entities = player.getNearbyEntities(radius, radius, radius);
        if (entities.isEmpty()) return List.of();

        final UUID moverId = player.getUniqueId();
        List<Player> nearby = null;
        for (int i = 0, n = entities.size(); i < n; i++) {
            final Entity entity = entities.get(i);
            if (!(entity instanceof Player candidate)) continue;
            if (candidate.getUniqueId().equals(moverId)) continue;
            if (!ownershipGuard.test(player, candidate)) continue;

            if (nearby == null) nearby = new ArrayList<>(4);
            nearby.add(candidate);
        }

        return nearby == null ? List.of() : nearby;
    }
}
