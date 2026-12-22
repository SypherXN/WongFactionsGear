package dev.sypherxn.customenchantments.paper.api.managers;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.api.objects.AllyMob;
import dev.sypherxn.customenchantments.paper.api.objects.AllyMob.AllyType;
import dev.sypherxn.customenchantments.paper.api.utils.ColorUtils;
import com.ryderbelserion.fusion.paper.builders.folia.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class AllyManager {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);
    private final List<AllyMob> allyMobs = new CopyOnWriteArrayList<>();
    private final Map<UUID, List<AllyMob>> allyOwners = new ConcurrentHashMap<>();
    private final Map<AllyType, String> allyTypeNameCache = new HashMap<>();
    
    public void load() {
        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();
        String allyTypePath = "Settings.EnchantmentOptions.Ally-Mobs.";

        for (AllyType type : AllyType.values()) {
            this.allyTypeNameCache.put(type, ColorUtils.color(config.getString(allyTypePath + type.getConfigName(), type.getDefaultName())));
        }
    }
    
    public List<AllyMob> getAllyMobs() {
        return this.allyMobs;
    }
    
    public void addAllyMob(AllyMob allyMob) {
        if (allyMob != null) {
            this.allyMobs.add(allyMob);
            UUID owner = allyMob.getOwner().getUniqueId();
            this.allyOwners.computeIfAbsent(owner, key -> new CopyOnWriteArrayList<>()).add(allyMob);
        }
    }

    public void removeAllyMob(AllyMob allyMob) {
        if (allyMob != null) {
            this.allyMobs.remove(allyMob);
            UUID owner = allyMob.getOwner().getUniqueId();
            List<AllyMob> allies = this.allyOwners.get(owner);

            if (allies != null) {
                allies.remove(allyMob);

                if (allies.isEmpty()) this.allyOwners.remove(owner, allies);
            }
        }
    }

    public void forceRemoveAllies() {
        if (!this.allyMobs.isEmpty()) {
            for (final AllyMob ally : this.allyMobs) {
                final LivingEntity entity = ally.getAlly();

                try {
                    new FoliaScheduler(this.plugin, null, entity) {
                        @Override
                        public void run() {
                            entity.remove();
                        }
                    }.runNextTick();
                } catch (final IllegalPluginAccessException ignored) {
                    // Called from onDisable: the plugin is already disabled, so the
                    // scheduler refuses new work. Remove the ally directly instead of
                    // aborting the rest of the shutdown.
                    if (Bukkit.isOwnedByCurrentRegion(entity)) entity.remove();
                }
            }

            this.allyMobs.clear();
            this.allyOwners.clear();
        }
    }

    public void forceRemoveAllies(final Player owner) {
        for (final AllyMob ally : this.allyOwners.getOrDefault(owner.getUniqueId(), new ArrayList<>())) {
            final LivingEntity entity = ally.getAlly();

            new FoliaScheduler(this.plugin, null, entity) {
                @Override
                public void run() {
                    entity.remove();

                    allyMobs.remove(ally);
                }
            }.runNextTick();
        }

        this.allyOwners.remove(owner.getUniqueId());
    }

    public void setEnemy(final Player owner, final Entity enemy) {
        if (!(enemy instanceof LivingEntity livingEnemy)) return;

        this.allyOwners.getOrDefault(owner.getUniqueId(), List.of()).forEach(ally -> {
            new FoliaScheduler(this.plugin, null, ally.getAlly()) {
                @Override
                public void run() {
                    if (!Bukkit.isOwnedByCurrentRegion(livingEnemy) || !livingEnemy.isValid() || livingEnemy.isDead()) return;
                    ally.attackEnemy(livingEnemy);
                }
            }.runNextTick();
        });
    }
    
    public Map<AllyType, String> getAllyTypeNameCache() {
        return this.allyTypeNameCache;
    }
    
    public boolean isAlly(Player player, Entity livingEntity) {
        final AllyMob ally = getAllyMob(livingEntity);
        return ally != null && isAlly(player, ally);
    }
    
    public boolean isAlly(Player player, AllyMob ally) {
        return ally.getOwner().getUniqueId().equals(player.getUniqueId());
    }
    
    public boolean isAllyMob(Entity livingEntity) {
        return getAllyMob(livingEntity) != null;
    }
    
    public AllyMob getAllyMob(Entity livingEntity) {
        final UUID id = livingEntity.getUniqueId();
        for (AllyMob ally : this.allyMobs) {
            if (ally.getAlly().getUniqueId().equals(id)) return ally;
        }

        return null;
    }
}