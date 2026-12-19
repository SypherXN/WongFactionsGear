package dev.sypherxn.customenchantments.paper;

import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.MenuManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.blacksmith.BlackSmithManager;
import dev.sypherxn.customenchantments.paper.api.builders.types.gkitz.KitsManager;
import dev.sypherxn.customenchantments.paper.api.economy.CurrencyAPI;
import dev.sypherxn.customenchantments.paper.api.economy.vault.VaultSupport;
import dev.sypherxn.customenchantments.paper.api.managers.AllyManager;
import dev.sypherxn.customenchantments.paper.api.managers.ArmorEnchantmentManager;
import dev.sypherxn.customenchantments.paper.api.managers.BowEnchantmentManager;
import dev.sypherxn.customenchantments.paper.api.managers.ShopManager;
import dev.sypherxn.customenchantments.paper.api.managers.WingsManager;
import dev.sypherxn.customenchantments.paper.api.utils.BowUtils;
import dev.sypherxn.customenchantments.paper.api.utils.NinjaDash;
import dev.sypherxn.customenchantments.paper.api.utils.SprintLock;
import dev.sypherxn.customenchantments.paper.controllers.EnchantmentControl;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.controllers.settings.ProtectionCrystalSettings;
import dev.sypherxn.customenchantments.paper.listeners.NameTagListener;
import dev.sypherxn.customenchantments.paper.listeners.ScramblerListener;
import dev.sypherxn.customenchantments.paper.listeners.ScrollListener;
import dev.sypherxn.customenchantments.paper.listeners.SlotCrystalListener;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NonNull;

public class Starter {

    @NotNull
    private final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    private CustomManager customManager;
    private Methods methods;

    // Settings.
    private ProtectionCrystalSettings protectionCrystalSettings;
    private EnchantmentBookSettings enchantmentBookSettings;

    // Plugin Utils.
    private BowUtils bowUtils;
    private NinjaDash ninjaDash;
    private final SprintLock sprintLock = new SprintLock();

    // Plugin Support.
    private VaultSupport vaultSupport;

    // Plugin Managers.
    private ArmorEnchantmentManager armorEnchantmentManager;
    private BowEnchantmentManager bowEnchantmentManager;
    private WingsManager wingsManager;
    private AllyManager allyManager;
    private ShopManager shopManager;

    // Economy Management.
    private CurrencyAPI currencyAPI;

    // Listeners.
    private ScramblerListener scramblerListener;
    private ScrollListener scrollListener;
    private SlotCrystalListener slotCrystalListener;
    private NameTagListener nameTagListener;


    public void run() {
        // Methods
        this.methods = new Methods();

        // Settings.
        this.protectionCrystalSettings = new ProtectionCrystalSettings();
        this.enchantmentBookSettings = new EnchantmentBookSettings();

        BlackSmithManager.load();
        KitsManager.load();

        MenuManager.load();

        // Economy Management.
        this.currencyAPI = new CurrencyAPI();

        this.shopManager = new ShopManager();

        // Plugin Managers.
        this.armorEnchantmentManager = new ArmorEnchantmentManager();
        this.bowEnchantmentManager = new BowEnchantmentManager();
        this.wingsManager = new WingsManager();
        this.allyManager = new AllyManager();

        // Listeners.
        this.plugin.pluginManager.registerEvents(this.scramblerListener = new ScramblerListener(), this.plugin);
        this.plugin.pluginManager.registerEvents(this.scrollListener = new ScrollListener(), this.plugin);
        this.plugin.pluginManager.registerEvents(this.slotCrystalListener = new SlotCrystalListener(), this.plugin);
        this.plugin.pluginManager.registerEvents(this.nameTagListener = new NameTagListener(), this.plugin);

        this.customManager = new CustomManager();

        // Plugin Utils.
        this.bowUtils = new BowUtils();
        this.ninjaDash = new NinjaDash(this.plugin, this);

        this.plugin.pluginManager.registerEvents(new EnchantmentControl(), this.plugin);
    }

    public Methods getMethods() {
        return this.methods;
    }

    public CustomManager getCustomManager() {
        return this.customManager;
    }

    // Settings.
    public ProtectionCrystalSettings getProtectionCrystalSettings() {
        return this.protectionCrystalSettings;
    }

    public EnchantmentBookSettings getEnchantmentBookSettings() {
        return this.enchantmentBookSettings;
    }

    public VaultSupport getVaultSupport() {
        return this.vaultSupport;
    }

    public void setVaultSupport(@NonNull final VaultSupport vaultSupport) {
        this.vaultSupport = vaultSupport;
        this.vaultSupport.loadVault();
    }

    // Economy Management.
    public CurrencyAPI getCurrencyAPI() {
        return this.currencyAPI;
    }

    // Plugin Managers.
    public ArmorEnchantmentManager getArmorEnchantmentManager() {
        return this.armorEnchantmentManager;
    }

    public BowEnchantmentManager getBowEnchantmentManager() {
        return this.bowEnchantmentManager;
    }

    public WingsManager getWingsManager() {
        return this.wingsManager;
    }

    public AllyManager getAllyManager() {
        return this.allyManager;
    }

    public ShopManager getShopManager() {
        return this.shopManager;
    }

    // Listeners.
    public ScramblerListener getScramblerListener() {
        return this.scramblerListener;
    }

    public ScrollListener getScrollListener() {
        return this.scrollListener;
    }

    public SlotCrystalListener getSlotCrystalListener() {
        return this.slotCrystalListener;
    }

    public NameTagListener getNameTagListener() {
        return this.nameTagListener;
    }

    // Plugin Utils.
    public BowUtils getBowUtils() {
        return this.bowUtils;
    }

    public SprintLock getSprintLock() {
        return this.sprintLock;
    }

    public NinjaDash getNinjaDash() {
        return this.ninjaDash;
    }
}