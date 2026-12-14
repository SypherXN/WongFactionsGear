package dev.sypherxn.customenchantments.paper.commands;

import dev.sypherxn.customenchantments.paper.CrazyEnchantments;
import dev.sypherxn.customenchantments.paper.Methods;
import dev.sypherxn.customenchantments.paper.Starter;
import dev.sypherxn.customenchantments.paper.api.CrazyManager;
import dev.sypherxn.customenchantments.paper.api.CrazyPlatform;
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

    protected final CrazyEnchantments plugin = JavaPlugin.getPlugin(CrazyEnchantments.class);

    protected final CrazyPlatform platform = this.plugin.getPlatform();

    protected final PaperFileManager fileManager = this.platform.getFileManager();

    protected final Starter starter = this.plugin.getStarter();

    protected final ScramblerListener scrambler = this.starter.getScramblerListener();

    protected final ProtectionCrystalSettings crystal = this.starter.getProtectionCrystalSettings();

    protected final SlotCrystalListener slotCrystal = this.starter.getSlotCrystalListener();

    protected final Methods methods = this.starter.getMethods();

    protected final EnchantmentBookSettings bookSettings = this.starter.getEnchantmentBookSettings();

    protected final Server server = this.plugin.getServer();

    protected final CrazyManager crazyManager = this.starter.getCrazyManager();

}