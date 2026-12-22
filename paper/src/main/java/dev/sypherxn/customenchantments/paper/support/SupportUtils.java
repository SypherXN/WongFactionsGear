package dev.sypherxn.customenchantments.paper.support;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.constants.Support;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.support.api.interfaces.VanishSupport;
import dev.sypherxn.customenchantments.paper.support.crops.VanillaCropSupport;
import dev.sypherxn.customenchantments.paper.support.api.enums.PluginType;
import dev.sypherxn.customenchantments.paper.support.api.interfaces.CropSupport;
import dev.sypherxn.customenchantments.paper.support.api.interfaces.TerritorySupport;
import dev.sypherxn.customenchantments.paper.support.claim.lands.LandsImpl;
import dev.sypherxn.customenchantments.paper.support.claim.plotsquared.PlotSquaredImpl;
import dev.sypherxn.customenchantments.paper.support.claim.towny.TownyImpl;
import dev.sypherxn.customenchantments.paper.support.factions.uuid.FactionsUUIDImpl;
import dev.sypherxn.customenchantments.paper.support.parties.mcmmo.McMMOImpl;
import dev.sypherxn.customenchantments.paper.support.protection.griefprevention.GriefPreventionImpl;
import dev.sypherxn.customenchantments.paper.support.protection.worldguard.WorldGuardImpl;
import dev.sypherxn.customenchantments.paper.support.skyblock.superor.SuperiorSkyBlockImpl;
import dev.sypherxn.customenchantments.paper.support.vanish.GenericVanishSupport;
import dev.sypherxn.customenchantments.paper.support.vanish.plugins.EssentialsSupport;
import com.ryderbelserion.fusion.core.api.FusionKey;
import com.ryderbelserion.fusion.core.api.registry.mods.ModRegistry;
import com.ryderbelserion.fusion.paper.FusionPaper;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.NullMarked;
import org.spongepowered.configurate.CommentedConfigurationNode;
import java.util.Collection;
import java.util.List;

public class SupportUtils {

    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private final CustomPlatform platform = this.plugin.getPlatform();

    private final FusionPaper fusion = this.platform.getFusion();

    private final ModRegistry modRegistry = this.fusion.getModRegistry();

    private final Server server = this.plugin.getServer();

    private final ServicesManager servicesManager = this.server.getServicesManager();

    private volatile VanishSupport vanishSupport = new GenericVanishSupport();
    private volatile CropSupport cropSupport;

    public void init() {
        final ComponentLogger logger = this.plugin.getComponentLogger();
        final boolean isVerbose = this.fusion.isVerbose();

        unregisterTerritorySupport();

        List.of(
                // protection plugins
                new GriefPreventionImpl(),
                new WorldGuardImpl(),

                // party plugins
                new McMMOImpl(),

                // faction plugins
                new FactionsUUIDImpl(),

                // plot plugins
                new PlotSquaredImpl(),

                // claim plugins
                new TownyImpl(),
                new LandsImpl(),

                // skyblock plugins
                new SuperiorSkyBlockImpl()
        ).forEach(plugin -> {
            final FusionKey key = plugin.getKey();
            final String name = key.getValue();

            this.modRegistry.addMod(key, plugin);

            if (isVerbose) {
                if (plugin.isEnabled()) {
                    logger.info(this.fusion.asComponent(Audience.empty(), "<bold><gold>" + name + " <green>FOUND"));
                } else {
                    logger.info(this.fusion.asComponent(Audience.empty(), "<bold><gold>" + name + " <red>NOT FOUND"));
                }
            }
        });

        final CommentedConfigurationNode configuration = FileKeys.SUPPORT.getConfigurationNode();

        // Never leave the provider null: an unknown value or an Essentials that is not
        // ready falls back to the generic invisibility check.
        VanishSupport vanish = null;

        if ("essentials".equals(configuration.node("vanish-support", "plugin").getString("none").toLowerCase())) {
            final FusionKey key = Support.essentials;

            if (this.fusion.isModReady(key)) {
                try {
                    vanish = new EssentialsSupport(key);
                } catch (final RuntimeException | LinkageError exception) {
                    logger.warn("Essentials vanish support could not be loaded, using the generic provider.", exception);
                }
            }
        }

        this.vanishSupport = vanish != null ? vanish : new GenericVanishSupport();

        this.cropSupport = new VanillaCropSupport();
    }

    /**
     * Mod.init() runs on every addMod call and builds fresh support instances, so a reload
     * would stack another provider on top of the previous ones. Drop ours first.
     */
    private void unregisterTerritorySupport() {
        for (final RegisteredServiceProvider<TerritorySupport> registration : List.copyOf(this.servicesManager.getRegistrations(TerritorySupport.class))) {
            if (registration.getPlugin() != this.plugin) continue;

            this.servicesManager.unregister(TerritorySupport.class, registration.getProvider());
        }
    }

    public final VanishSupport getVanishSupport() {
        return this.vanishSupport;
    }

    public final CropSupport getCropSupport() {
        return this.cropSupport;
    }

    @NullMarked
    public boolean isFriendly(final Entity player, final Entity target) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (!provider.isFriendly(player, target)) continue;

            return true;
        }

        return false;
    }

    @NullMarked
    public boolean isTerritory(final String region, final Location location) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (provider.getPluginType() != PluginType.WORLDGUARD) continue;

            if (!provider.isTerritory(region, location)) continue;

            return true;
        }

        return false;
    }

    @NullMarked
    public boolean isTerritory(final Player player, final Location location) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (!provider.isTerritory(player, location)) continue;

            return true;
        }

        return false;
    }

    @NullMarked
    public boolean isTerritory(final Player player) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (!provider.isTerritory(player)) continue;

            return true;
        }

        return false;
    }

    @NullMarked
    public boolean isOwner(final Player player) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (!provider.isOwner(player)) continue;

            return true;
        }

        return false;
    }

    @NullMarked
    public boolean isMember(final Player player) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (!provider.isMember(player)) continue;

            return true;
        }

        return false;
    }

    @NullMarked
    public boolean isCombatEnabled(final Location location) {
        final Collection<RegisteredServiceProvider<TerritorySupport>> registry = this.servicesManager.getRegistrations(TerritorySupport.class);

        for (final RegisteredServiceProvider<TerritorySupport> instance : registry) {
            final TerritorySupport provider = instance.getProvider();

            if (provider.isCombatEnabled(location)) continue;

            return false;
        }

        return true;
    }

    @NullMarked
    public boolean isCombatEnabled(final Player player) {
        return isCombatEnabled(player.getLocation());
    }
}