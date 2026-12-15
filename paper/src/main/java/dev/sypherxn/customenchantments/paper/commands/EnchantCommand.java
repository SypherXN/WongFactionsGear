package dev.sypherxn.customenchantments.paper.commands;

import dev.sypherxn.customenchantments.paper.CustomEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CustomManager;
import dev.sypherxn.customenchantments.paper.api.CustomPlatform;
import dev.sypherxn.customenchantments.paper.controllers.settings.EnchantmentBookSettings;
import dev.sypherxn.customenchantments.paper.controllers.settings.ProtectionCrystalSettings;
import dev.sypherxn.customenchantments.paper.listeners.ScramblerListener;
import dev.sypherxn.customenchantments.paper.listeners.SlotCrystalListener;
import com.ryderbelserion.fusion.paper.files.PaperFileManager;
import dev.triumphteam.cmd.core.annotations.Command;
import org.bukkit.Server;
import org.bukkit.plugin.java.JavaPlugin;

@Command(value = "customenchantments", alias = {"ce", "enchanter"})
public class EnchantCommand {

    protected final CustomEnchantments plugin = JavaPlugin.getPlugin(CustomEnchantments.class);

    protected final CustomPlatform platform = this.plugin.getPlatform();

    protected final PaperFileManager fileManager = this.platform.getFileManager();

    protected final Starter starter = this.plugin.getStarter();

    protected final ScramblerListener scrambler = this.starter.getScramblerListener();

    protected final ProtectionCrystalSettings crystal = this.starter.getProtectionCrystalSettings();

    protected final SlotCrystalListener slotCrystal = this.starter.getSlotCrystalListener();

    protected final Methods methods = this.starter.getMethods();

    protected final EnchantmentBookSettings bookSettings = this.starter.getEnchantmentBookSettings();

    protected final Server server = this.plugin.getServer();

    protected final CustomManager customManager = this.starter.getCustomManager();

}