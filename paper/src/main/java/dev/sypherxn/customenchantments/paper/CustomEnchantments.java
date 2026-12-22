package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.api.builders.types.BaseMenu;
import dev.sypherxn.customenchantments.paper.api.builders.types.blacksmith.BlackSmithMenu;
import dev.sypherxn.customenchantments.paper.api.builders.types.gkitz.KitsMenu;
import dev.sypherxn.customenchantments.paper.api.builders.types.tinkerer.TinkererMenu;
import dev.sypherxn.customenchantments.paper.api.bleed.BleedSystem;
import dev.sypherxn.customenchantments.paper.api.enums.keys.FileKeys;
import dev.sypherxn.customenchantments.paper.commands.*;
import dev.sypherxn.customenchantments.paper.commands.api.CommandManager;
import dev.sypherxn.customenchantments.paper.controllers.BossBarController;
import dev.sypherxn.customenchantments.paper.controllers.LostBookController;
import dev.sypherxn.customenchantments.paper.enchantments.AllyEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.ArmorEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.AxeEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.BootEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.BowEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.HoeEnchantments;
import dev.sypherxn.customenchantments.paper.api.utils.AutoSellSupport;
import dev.sypherxn.customenchantments.paper.api.utils.BlightState;
import dev.sypherxn.customenchantments.paper.api.utils.EventUtils;
import dev.sypherxn.customenchantments.paper.api.utils.HitOverrides;
import dev.sypherxn.customenchantments.paper.api.utils.ProcNotify;
import dev.sypherxn.customenchantments.paper.api.utils.ProcTest;
import dev.sypherxn.customenchantments.paper.api.utils.SyntheticHit;
import dev.sypherxn.customenchantments.paper.enchantments.PickaxeEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.RageEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.FishingEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.ShovelEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.SwordEnchantments;
import dev.sypherxn.customenchantments.paper.enchantments.ToolEnchantments;
import dev.sypherxn.customenchantments.paper.listeners.AuraListener;
import dev.sypherxn.customenchantments.paper.listeners.BlockListener;
import dev.sypherxn.customenchantments.paper.listeners.DamageFinalizerListener;
import dev.sypherxn.customenchantments.paper.listeners.DamageModifierListener;
import dev.sypherxn.customenchantments.paper.listeners.DefensiveArmorListener;
import dev.sypherxn.customenchantments.paper.listeners.DustControlListener;
import dev.sypherxn.customenchantments.paper.listeners.FeignDeathListener;
import dev.sypherxn.customenchantments.paper.listeners.FireworkDamageListener;
import dev.sypherxn.customenchantments.paper.listeners.InversionListener;
import dev.sypherxn.customenchantments.paper.listeners.KillAuraListener;
import dev.sypherxn.customenchantments.paper.listeners.McMMOExperienceListener;
import dev.sypherxn.customenchantments.paper.listeners.MiscListener;
import dev.sypherxn.customenchantments.paper.listeners.ProtectionCrystalListener;
import dev.sypherxn.customenchantments.paper.listeners.ShackleListener;
import dev.sypherxn.customenchantments.paper.listeners.ShopListener;
import dev.sypherxn.customenchantments.paper.listeners.server.WorldSwitchListener;
import com.ryderbelserion.fusion.core.api.enums.Level;
import dev.durabilitymodifier.DurabilityModule;
import dev.gearsets.GearSetsModule;
import dev.strengthmodifier.StrengthModule;
import org.bstats.bukkit.Metrics;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class CustomEnchantments extends JavaPlugin {

    private Starter starter;

    // Plugin Listeners.
    public final PluginManager pluginManager = getServer().getPluginManager();

    private FireworkDamageListener fireworkDamageListener;
    private ArmorEnchantments armorEnchantments;
    private AxeEnchantments axeEnchantments;
    private AuraListener auraListener;

    private final BossBarController bossBarController = new BossBarController(this);

    private CustomPlatform platform;
    private volatile DurabilityModule durabilityModule;
    private GearSetsModule gearSetsModule;
    private StrengthModule strengthModule;
    private Metrics metrics;

    @Override
    public void onEnable() {
        LegacyMigration.run(this);

        // Isolate synchronous child hits, even if no override provider handles them.
        final Listener hitOverrides = new Listener() {};
        this.pluginManager.registerEvent(EntityDamageEvent.class, hitOverrides, EventPriority.LOWEST, (listener, event) -> {
            if (event instanceof EntityDamageEvent hit) HitOverrides.isolateNested(hit);
        }, this, false);

        this.platform = new CustomPlatform();
        this.platform.init();

        this.starter = new Starter();
        this.starter.run();

        this.starter.getCurrencyAPI().loadCurrency();

        final FileConfiguration config = FileKeys.CONFIG.getConfiguration();
        final FileConfiguration tinker = FileKeys.TINKER.getConfiguration();

        boolean isSave = false;

        if (!config.contains("Settings.CESuccessOverride")) {
            config.set("Settings.CESuccessOverride", "-1");

            isSave = true;
        }

        if (!config.contains("Settings.CEFailureOverride")) {
            config.set("Settings.CEFailureOverride", "-1");

            isSave = true;
        }

        if (!config.contains("Settings.Toggle-Metrics")) {
            config.set("Settings.Toggle-Metrics", false);

            isSave = true;
        }

        if (!config.contains("Settings.Refresh-Potion-Effects-On-World-Change")) {
            config.set("Settings.Refresh-Potion-Effects-On-World-Change", false);

            isSave = true;
        }

        if (!tinker.contains("Settings.Tinker-Version")) {
            tinker.set("Settings.Tinker-Version", 1.0);

            isSave = true;
        }

        if (isSave) {
            FileKeys.CONFIG.save();
        }

        if (config.getBoolean("Settings.Toggle-Metrics", false)) this.metrics = new Metrics(this, 4494);

        this.pluginManager.registerEvents(this.fireworkDamageListener = new FireworkDamageListener(), this);
        this.pluginManager.registerEvents(new ShopListener(), this);

        // Load what we need to properly enable the plugin.
        this.starter.getCustomManager().load();

        // BlightState entries also expire lazily, but mobs that despawn, unload or are
        // removed without a death event would otherwise stay in the map forever.
        this.getServer().getGlobalRegionScheduler().runAtFixedRate(this,
                task -> BlightState.pruneExpired(System.currentTimeMillis()), 100L, 100L);

        this.pluginManager.registerEvents(new MiscListener(), this);
        this.pluginManager.registerEvents(new DustControlListener(), this);

        this.pluginManager.registerEvents(new BlackSmithMenu.BlackSmithListener(), this);
        this.pluginManager.registerEvents(new TinkererMenu.TinkererListener(), this);
        this.pluginManager.registerEvents(new BaseMenu.InfoMenuListener(), this);

        // Block goes first so a negated hit never reaches the shared damage layer or the attacker's enchants.
        final BlockListener block = new BlockListener();
        // Register explicitly: the annotated MONITOR callback must not be registered.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, block, EventPriority.HIGHEST, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit && hit.getEntity() instanceof Player) block.onHit(hit);
        }, this, true);

        // Inversion cancels the hit before the attacker's sword handler can apply its procs.
        this.pluginManager.registerEvents(new InversionListener(), this);

        // Strength trim at NORMAL runs before ArmorEnchantments' NORMAL Bulwark handler.
        try {
            this.strengthModule = new StrengthModule(this,
                    event -> SyntheticHit.isBleedTick() || EventUtils.isIgnoredEvent(event));
            this.strengthModule.enable();
        } catch (Throwable ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "Failed to enable StrengthModifier module", ex);
            this.strengthModule = null;
        }

        // Register first at HIGHEST so System Reboot checks lethality against the modified damage.
        this.pluginManager.registerEvents(new DamageModifierListener(), this);

        // Rage is weapon-agnostic: right after the shared layer and before the sword, axe and
        // bow lanes, so melee keeps its old order and arrows run before Overdraw.
        this.pluginManager.registerEvents(new RageEnchantments(), this);

        final PickaxeEnchantments pickaxeEnchantments = new PickaxeEnchantments();
        this.pluginManager.registerEvents(pickaxeEnchantments, this);
        final SwordEnchantments sword = new SwordEnchantments();
        this.pluginManager.registerEvents(sword, this);
        this.pluginManager.registerEvents(this.starter.getSprintLock(), this);

        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, block, EventPriority.HIGHEST, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit && hit.getEntity() instanceof Player) block.onHitResolved(hit);
        }, this, false);

        // See sword bonuses at HIGHEST, before armor handlers and all MONITOR observers.
        final FeignDeathListener feignDeath = new FeignDeathListener(
                event -> this.armorEnchantments != null && this.armorEnchantments.tryFeignDeath(event));
        this.pluginManager.registerEvents(feignDeath, this);

        this.pluginManager.registerEvents(this.armorEnchantments = new ArmorEnchantments(), this);
        this.pluginManager.registerEvents(this.starter.getNinjaDash(), this);
        this.pluginManager.registerEvents(new AllyEnchantments(), this);
        this.pluginManager.registerEvents(new ToolEnchantments(), this);
        this.pluginManager.registerEvents(new BootEnchantments(), this);
        this.pluginManager.registerEvents(this.axeEnchantments = new AxeEnchantments(), this);
        final BowEnchantments bow = new BowEnchantments();
        this.pluginManager.registerEvents(bow, this);
        this.pluginManager.registerEvents(new HoeEnchantments(), this);
        this.pluginManager.registerEvents(new ShovelEnchantments(), this);
        this.pluginManager.registerEvents(new FishingEnchantments(), this);
        this.pluginManager.registerEvents(new ShackleListener(), this);

        if (Bukkit.getPluginManager().isPluginEnabled("WildStacker")) {
            this.pluginManager.registerEvents(new KillAuraListener(this), this);
        }

        // Auto Sell needs EconomyShopGUI's prices; without it no drop is ever touched.
        if (Bukkit.getPluginManager().isPluginEnabled("EconomyShopGUI") || Bukkit.getPluginManager().isPluginEnabled("EconomyShopGUI-Premium")) {
            try {
                pickaxeEnchantments.setAutoSeller(new AutoSellSupport(this));
            } catch (LinkageError | RuntimeException failure) {
                getLogger().log(java.util.logging.Level.WARNING, "Auto Sell disabled: could not load the EconomyShopGUI API.", failure);
            }
        }

        if (Bukkit.getPluginManager().isPluginEnabled("mcMMO")) {
            this.pluginManager.registerEvents(new McMMOExperienceListener(this), this);
        }

        this.pluginManager.registerEvents(new DefensiveArmorListener(), this);

        // At MONITOR, resolve Feign after the sword/bow folds and Creeper Armor's reduction.
        this.pluginManager.registerEvent(EntityDamageEvent.class, feignDeath, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageEvent hit) feignDeath.onDamageResolved(hit);
        }, this, true);
        this.pluginManager.registerEvent(EntityDamageEvent.class, feignDeath, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageEvent hit && hit.isCancelled()) feignDeath.clearDamage(hit);
        }, this, false);
        // Bulwark already reduced the hit at NORMAL; commit its cooldown only now
        // that Feign Death's final cancel has been decided.
        this.pluginManager.registerEvent(EntityDamageEvent.class, this.armorEnchantments, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageEvent hit) this.armorEnchantments.onBulwarkResolved(hit);
        }, this, false);
        // Undying must see the final damage after the bow splash fold, Creeper
        // Armor's folded-splash reduction and Feign Death's cancel, but still
        // before lifesteal resolves below.
        this.pluginManager.registerEvent(EntityDamageEvent.class, this.armorEnchantments, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageEvent hit) this.armorEnchantments.onUndying(hit);
        }, this, true);
        // Blacksmith's wear and repair read the final damage Feign Death and Undying left, so its commit
        // is registered here (not annotated). Cancelled hits are delivered so the pending roll is cleaned.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, this.axeEnchantments, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit) this.axeEnchantments.onBlacksmithRepair(hit);
        }, this, false);
        // Tether must not proc on a hit Arrow Deflect or Feign Death cancelled.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, bow, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit) bow.onTetherResolved(hit);
        }, this, false);
        // Venom's poison lands only on a hit nobody cancelled. Its burst was already
        // added at LOWEST; this pass never changes damage and also drops a cancelled proc.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, bow, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit) bow.onVenomResolved(hit);
        }, this, false);
        // Run even on cancelled hits to consume their pending lifesteal without healing.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, bow, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit) bow.onArrowLifestealResolved(hit);
        }, this, false);
        // Sword Lifesteal heals from the final health loss, after Feign Death and Undying, and also
        // runs on cancelled hits so its pending proc is consumed without healing.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, sword, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit) sword.onLifestealResolved(hit);
        }, this, false);
        // Sticky Shot reads the final hit after defenses and the other bow callbacks.
        this.pluginManager.registerEvent(EntityDamageByEntityEvent.class, bow, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageByEntityEvent hit) bow.onStickyShotResolved(hit);
        }, this, true);

        this.pluginManager.registerEvents(new ProtectionCrystalListener(), this);
        this.pluginManager.registerEvents(this.auraListener = new AuraListener(this), this);
        this.auraListener.seedOnlinePlayers();

        this.pluginManager.registerEvents(new LostBookController(), this);

        this.pluginManager.registerEvents(new WorldSwitchListener(), this);
        this.pluginManager.registerEvents(new BleedSystem(), this);

        if (this.starter.getCustomManager().isGkitzEnabled()) {
            this.platform.getFusion().log(Level.WARNING, "G-Kitz Support is now enabled!");
        }

        // Registered regardless of the toggle: it only reacts to GKitz menu holders, which
        // are never opened while disabled, so enabling GKitz through /ce reload just works.
        this.pluginManager.registerEvents(new KitsMenu.KitsListener(), this);

        CommandManager.load();

        try {
            this.durabilityModule = new DurabilityModule(this);
            this.durabilityModule.enable();
        } catch (Throwable ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "Failed to enable DurabilityModifier module", ex);
            this.durabilityModule = null;
        }

        GearSetsModule gearsets = null;
        try {
            gearsets = new GearSetsModule(this);
            this.gearSetsModule = gearsets;
            gearsets.enable();
        } catch (Throwable ex) {
            getLogger().log(java.util.logging.Level.SEVERE, "Failed to enable GearSets module", ex);
            try {
                if (gearsets != null) gearsets.disable();
            } catch (Throwable cleanup) {
                getLogger().log(java.util.logging.Level.WARNING, "Failed to clean up GearSets module", cleanup);
            } finally {
                this.gearSetsModule = null;
            }
        }

        // Last HIGHEST handler: GearSets is the last lane, this writes the one total once.
        this.pluginManager.registerEvents(new DamageFinalizerListener(), this);

        // Keep overrides through all MONITOR procs; clear them even on cancelled hits.
        this.pluginManager.registerEvent(EntityDamageEvent.class, hitOverrides, EventPriority.MONITOR, (listener, event) -> {
            if (event instanceof EntityDamageEvent hit) HitOverrides.finish(hit);
        }, this, false);
    }

    @Override
    public void onDisable() {
        try {
            if (this.gearSetsModule != null) this.gearSetsModule.disable();
        } finally {
            try {
                if (this.strengthModule != null) this.strengthModule.disable();
            } finally {
                try {
                    if (this.durabilityModule != null) this.durabilityModule.disable();
                } finally {
                    disableCustomEnchantments();
                }
            }
        }
    }

    public DurabilityModule getDurabilityModule() {
        return this.durabilityModule;
    }

    public StrengthModule getStrengthModule() {
        return this.strengthModule;
    }

    private void disableCustomEnchantments() {
        if (this.metrics != null) {
            try {
                this.metrics.shutdown();
            } catch (final RuntimeException exception) {
                getLogger().log(java.util.logging.Level.WARNING, "Failed to shut down bStats metrics during disable", exception);
            } finally {
                this.metrics = null;
            }
        }

        if (this.starter != null && this.starter.getScramblerListener() != null) {
            try {
                this.starter.getScramblerListener().refundActiveRolls();
            } catch (final RuntimeException exception) {
                getLogger().log(java.util.logging.Level.WARNING,
                        "Failed to refund active Scrambler rolls during disable", exception);
            }
        }

        final Server server = getServer();

        server.getGlobalRegionScheduler().cancelTasks(this);
        server.getAsyncScheduler().cancelTasks(this);

        if (this.starter != null) {
            final var manager = this.starter.getCustomManager();
            if (manager != null) {
                try {
                    manager.cancelBackupTask();
                    manager.unloadAllCEPlayers();
                } catch (final RuntimeException exception) {
                    getLogger().log(java.util.logging.Level.WARNING,
                            "Failed to save player data during disable", exception);
                }
            }

            try {
                this.bossBarController.removeAllBossBars();
            } catch (final RuntimeException exception) {
                getLogger().log(java.util.logging.Level.WARNING, "Failed to clear boss bars during disable", exception);
            }

            if (this.starter.getNameTagListener() != null) this.starter.getNameTagListener().clearAll();

            BleedSystem.shutdown();

            if (this.armorEnchantments != null) this.armorEnchantments.stop();
            if (this.auraListener != null) this.auraListener.stop();

            if (this.starter.getAllyManager() != null) this.starter.getAllyManager().forceRemoveAllies();
        }

        ProcTest.clear();
        ProcNotify.clear();
    }

    public Starter getStarter() {
        return this.starter;
    }

    /**
     * The armor listener, or null during enable before it is constructed.
     */
    public ArmorEnchantments getArmorEnchantments() {
        return this.armorEnchantments;
    }

    public AxeEnchantments getAxeEnchantments() {
        return this.axeEnchantments;
    }

    // Plugin Listeners.
    public FireworkDamageListener getFireworkDamageListener() {
        return this.fireworkDamageListener;
    }

    public PluginManager getPluginManager() {
        return this.pluginManager;
    }

    public BossBarController getBossBarController() {
        return bossBarController;
    }

    public @NotNull final CustomPlatform getPlatform() {
        return this.platform;
    }
}
