package dev.sypherxn.customenchantments.paper.commands;

import dev.sypherxn.customenchantments.paper.commands.types.admin.EnchantCommand;
import dev.triumphteam.cmd.bukkit.annotation.Permission;
import dev.triumphteam.cmd.core.annotations.ArgName;
import dev.triumphteam.cmd.core.annotations.Command;
import dev.triumphteam.cmd.core.annotations.Flag;
import dev.triumphteam.cmd.core.annotations.Join;
import dev.triumphteam.cmd.core.annotations.Syntax;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TriumphCmd registers only the first class per root name and scans only
 * declared methods, so the single /ce handler must declare every subcommand
 * and CommandManager must not register the old admin subclasses.
 *
 * <p>The real BukkitCommandManager cannot be constructed without a running
 * server, so registration order is pinned from CommandManager source while the
 * wrapper command metadata is verified by reflection.
 */
class CommandRegistrationTest {

    private static final Path COMMANDS = Path.of("src/main/java/dev/sypherxn/customenchantments/paper/commands");
    private static final Path RESOURCES = Path.of("src/main/resources");

    private static final List<String> DELEGATES = List.of(
            "dev.sypherxn.customenchantments.paper.commands.types.admin.BookCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.BottleCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.BowDebugCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.DustCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.LostBookCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.NameTagCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.ProcTestCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.RandomGearCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.ReloadCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.ScrollCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.crystal.CrystalCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.crystal.ScramblerCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.crystal.SlotCrystalCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.debug.CheckCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.debug.ConvertCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.debug.DebugCommand",
            "dev.sypherxn.customenchantments.paper.commands.types.admin.debug.FixCommand");

    private record Expected(String permission, PermissionDefault def, String syntax, List<String> aliases,
                            List<String> params) {
        static Expected of(final String permission, final PermissionDefault def, final String syntax,
                           final List<String> aliases, final String... params) {
            return new Expected(permission, def, syntax, aliases, List.of(params));
        }
    }

    private static final Map<String, Expected> EXPECTED = Map.ofEntries(
            Map.entry("", Expected.of("customenchantments.gui", PermissionDefault.TRUE, "/customenchantments",
                    List.of(), "Player")),
            Map.entry("help", Expected.of("customenchantments.help", PermissionDefault.TRUE, "/customenchantments help",
                    List.of(), "CommandSender")),
            Map.entry("limit", Expected.of("customenchantments.limit", PermissionDefault.TRUE, "/customenchantments limit",
                    List.of(), "Player")),
            Map.entry("procnotify", Expected.of("customenchantments.procnotify", PermissionDefault.TRUE, "/customenchantments procnotify",
                    List.of(), "Player")),
            Map.entry("add", Expected.of("customenchantments.add", PermissionDefault.OP, "/customenchantments add <enchantment> <level>",
                    List.of(), "Player", "String[ArgName=custom_enchantment, Suggestion=enchantments]",
                    "int[Suggestion=enchantment_numbers]")),
            Map.entry("spawn", Expected.of("customenchantments.spawn", PermissionDefault.OP,
                    "/customenchantments spawn [-enchantment/-category] [-world,-level,-x,-y,-z]",
                    List.of(), "CommandSender", "Flags")),
            Map.entry("info", Expected.of("customenchantments.info", PermissionDefault.TRUE, "/customenchantments info [enchantment]",
                    List.of(), "Player", "String[Optional, Suggestion=enchantments_info]")),
            Map.entry("remove", Expected.of("customenchantments.remove", PermissionDefault.OP, "/customenchantments remove <enchantment>",
                    List.of(), "Player", "String[Suggestion=player_enchantments]")),
            Map.entry("dust", Expected.of("customenchantments.dust", PermissionDefault.OP,
                    "/customenchantments dust <destroy,failed,mystery,success> <amount> [player] [percent] [tier]",
                    List.of(), "CommandSender", "String[Suggestion=dust]", "int[Suggestion=numbers]", "Player",
                    "int[Suggestion=numbers]", "String[Optional, Suggestion=tiers]")),
            Map.entry("scroll", Expected.of("customenchantments.scroll", PermissionDefault.OP,
                    "/customenchantments scroll <White/Black/Transmog> <amount> [player]",
                    List.of(), "CommandSender", "String[Suggestion=scrolls]", "int[Suggestion=numbers]", "Player")),
            Map.entry("reload", Expected.of("customenchantments.reload", PermissionDefault.OP, "/customenchantments reload",
                    List.of(), "CommandSender")),
            Map.entry("fix", Expected.of("customenchantments.fix", PermissionDefault.OP, "/customenchantments fix",
                    List.of(), "CommandSender")),
            Map.entry("randomgear", Expected.of("customenchantments.randomgear", PermissionDefault.OP,
                    "/customenchantments randomgear <hand|material> <rarity|any|mixed> <count|min-max> [player]",
                    List.of(), "CommandSender", "String", "String", "String", "Player[Optional, Suggestion=players]")),
            Map.entry("debug", Expected.of("customenchantments.debug", PermissionDefault.OP, "/customenchantments debug",
                    List.of(), "CommandSender")),
            Map.entry("proctest", Expected.of("customenchantments.proctest", PermissionDefault.OP,
                    "/customenchantments proctest <player>", List.of(), "CommandSender", "Player")),
            Map.entry("bowdebug", Expected.of("customenchantments.bowdebug", PermissionDefault.OP,
                    "/customenchantments bowdebug", List.of("cebowdebug"), "CommandSender")),
            Map.entry("nametag", Expected.of("customenchantments.nametag", PermissionDefault.OP,
                    "/customenchantments nametag <amount> [player]",
                    List.of(), "CommandSender", "int[Suggestion=numbers]", "Player[Optional]")),
            Map.entry("nametagset", Expected.of(null, null, "/customenchantments nametagset <token> <name>",
                    List.of(), "Player", "String", "String[Join]")),
            Map.entry("nametagconfirm", Expected.of(null, null, "/customenchantments nametagconfirm <token>",
                    List.of(), "Player", "String")),
            Map.entry("nametagcancel", Expected.of(null, null, "/customenchantments nametagcancel <token>",
                    List.of(), "Player", "String")),
            Map.entry("book", Expected.of("customenchantments.book", PermissionDefault.OP,
                    "/customenchantments book <enchantment> <level> <amount> [player]",
                    List.of(), "CommandSender", "String[ArgName=custom_enchantment, Suggestion=custom_enchantments]",
                    "int[Suggestion=ce_enchantment_numbers]", "int[Suggestion=numbers]", "Player")),
            Map.entry("bottle", Expected.of("customenchantments.bottle", PermissionDefault.OP,
                    "/customenchantments bottle [player] [xp-amount] [amount]",
                    List.of(), "CommandSender", "Player", "int[Suggestion=numbers]", "int[Suggestion=numbers]")),
            Map.entry("convert", Expected.of("customenchantments.convert", PermissionDefault.OP, "/customenchantments convert",
                    List.of(), "CommandSender")),
            Map.entry("lostbook", Expected.of("customenchantments.lostbook", PermissionDefault.OP,
                    "/customenchantments lostbook <category> <amount> [player]",
                    List.of("lb"), "CommandSender", "String[Suggestion=categories]", "int[Suggestion=numbers]", "Player")),
            Map.entry("check", Expected.of("customenchantments.check", PermissionDefault.OP,
                    "/customenchantments check [player]",
                    List.of("checkenchants"), "CommandSender", "Player[Suggestion=players]")),
            Map.entry("crystal", Expected.of("customenchantments.crystal", PermissionDefault.OP,
                    "/customenchantments crystal [amount] [player]",
                    List.of(), "CommandSender", "int[Suggestion=numbers]", "Player")),
            Map.entry("slotcrystal", Expected.of("customenchantments.slotcrystal", PermissionDefault.OP,
                    "/customenchantments slotcrystal [amount] [player]",
                    List.of(), "CommandSender", "int[Suggestion=numbers]", "Player")),
            Map.entry("scrambler", Expected.of("customenchantments.scrambler", PermissionDefault.OP,
                    "/customenchantments scrambler [amount] [player]",
                    List.of(), "CommandSender", "int[Suggestion=numbers]", "Player")));

    private static final Set<String> EXPECTED_SPAWN_FLAGS = Set.of(
            "enchantment:custom_enchantments:String",
            "category:categories:String",
            "world:worlds:String",
            "level:numbers:String",
            "x::Integer",
            "y::Integer",
            "z::Integer");

    @Test
    void registersOneHandlerPerRoot() throws IOException {
        final String manager = Files.readString(COMMANDS.resolve("api/CommandManager.java"));

        final Matcher matcher = Pattern.compile("new\\s+(\\w+Command)\\s*\\(\\s*\\)").matcher(manager);
        final Set<String> registered = new HashSet<>();

        while (matcher.find()) {
            assertTrue(registered.add(matcher.group(1)), "duplicate registration: " + matcher.group(1));
        }

        assertEquals(Set.of("BlackSmithCommand", "TinkerCommand", "EnchantCommand", "KitCommand"), registered);
    }

    @Test
    void pluginYmlDoesNotShadowDynamicRootRegistration() throws IOException {
        final List<String> lines = Files.readAllLines(RESOURCES.resolve("plugin.yml"));

        assertFalse(lines.stream().anyMatch(line -> line.trim().equals("customenchantments:")),
                "plugin.yml must not define a static /customenchantments stub");
        assertTrue(lines.stream().anyMatch(line -> line.trim().equals("durabilitymodifier:")));
        assertTrue(lines.stream().anyMatch(line -> line.trim().equals("strengthmodifier:")));
    }

    @Test
    void rootHandlersCarryExactMetadata() {
        final Command root = EnchantCommand.class.getAnnotation(Command.class);

        assertNotNull(root);
        assertEquals("customenchantments", root.value());
        assertEquals(List.of("ce", "enchanter"), Arrays.asList(root.alias()));

        final Map<String, Method> methods = new HashMap<>();

        for (final Method method : EnchantCommand.class.getDeclaredMethods()) {
            final Command command = method.getAnnotation(Command.class);

            if (command == null) continue;

            assertNull(methods.put(command.value(), method), "duplicate @Command value: " + command.value());
        }

        assertEquals(EXPECTED.keySet(), methods.keySet());

        for (final Map.Entry<String, Expected> entry : EXPECTED.entrySet()) {
            final String name = entry.getKey();
            final Expected expected = entry.getValue();
            final Method method = methods.get(name);
            final Command command = method.getAnnotation(Command.class);

            assertEquals(expected.aliases(), Arrays.asList(command.alias()), name + " aliases");

            final Permission permission = method.getAnnotation(Permission.class);

            if (expected.permission() == null) {
                assertNull(permission, name + " permission");
            } else {
                assertNotNull(permission, name + " permission");
                assertEquals(List.of(expected.permission()), Arrays.asList(permission.value()), name + " permission value");
                assertEquals(expected.def(), permission.def(), name + " permission default");
            }

            final Syntax syntax = method.getAnnotation(Syntax.class);

            assertNotNull(syntax, name + " syntax");
            assertEquals(expected.syntax(), syntax.value(), name + " syntax value");

            final List<String> params = Arrays.stream(method.getParameters()).map(CommandRegistrationTest::describe).toList();

            assertEquals(expected.params(), params, name + " parameters");

            if (name.equals("spawn")) {
                final Set<String> flags = new HashSet<>();

                for (final Flag flag : method.getAnnotationsByType(Flag.class)) {
                    flags.add(flag.flag() + ":" + flag.suggestion() + ":" + flag.argument().getSimpleName());
                }

                assertEquals(EXPECTED_SPAWN_FLAGS, flags, "spawn flags");
            } else {
                assertEquals(0, method.getAnnotationsByType(Flag.class).length, name + " unexpected flags");
            }
        }
    }

    @Test
    void delegateClassesHaveNoLiveCommandAnnotations() throws Exception {
        for (final String name : DELEGATES) {
            final Class<?> clazz = Class.forName(name, false, CommandRegistrationTest.class.getClassLoader());

            assertNull(clazz.getDeclaredAnnotation(Command.class), name + " declares a root @Command");
            assertNotNull(clazz.getDeclaredConstructor(), name + " must remain constructible");

            for (final Method method : clazz.getDeclaredMethods()) {
                assertFalse(hasCommandAnnotation(method), name + "." + method.getName() + " still carries command annotations");

                for (final Parameter parameter : method.getParameters()) {
                    assertFalse(hasCommandAnnotation(parameter),
                            name + "." + method.getName() + " parameter still carries a command annotation");
                }
            }
        }
    }

    @Test
    void commandHandlersDoNotExtendAdminRoot() throws Exception {
        final Class<?> admin = EnchantCommand.class;
        final Class<?> root = Class.forName("dev.sypherxn.customenchantments.paper.commands.EnchantCommand", false,
                CommandRegistrationTest.class.getClassLoader());

        for (final java.lang.reflect.Field field : admin.getDeclaredFields()) {
            assertFalse(admin.isAssignableFrom(field.getType()),
                    admin.getSimpleName() + "." + field.getName() + " creates a constructor cycle through "
                            + field.getType().getSimpleName());
        }

        for (final String name : DELEGATES) {
            final Class<?> clazz = Class.forName(name, false, CommandRegistrationTest.class.getClassLoader());
            assertEquals(root, clazz.getSuperclass(), name + " must extend the shared root EnchantCommand");
        }
    }

    private static boolean hasCommandAnnotation(final AnnotatedElement element) {
        return Arrays.stream(element.getAnnotations())
                .anyMatch(annotation -> annotation.annotationType().getName().startsWith("dev.triumphteam.cmd."));
    }

    private static String describe(final Parameter parameter) {
        final List<String> annotations = new ArrayList<>();

        final ArgName argName = parameter.getAnnotation(ArgName.class);

        if (argName != null) annotations.add("ArgName=" + argName.value());

        final dev.triumphteam.cmd.core.annotations.Suggestion suggestion =
                parameter.getAnnotation(dev.triumphteam.cmd.core.annotations.Suggestion.class);

        if (suggestion != null) annotations.add("Suggestion=" + suggestion.value());

        if (parameter.isAnnotationPresent(dev.triumphteam.cmd.core.annotations.Optional.class)) annotations.add("Optional");

        if (parameter.isAnnotationPresent(Join.class)) annotations.add("Join");

        Collections.sort(annotations);

        return parameter.getType().getSimpleName() + (annotations.isEmpty() ? "" : annotations);
    }
}
