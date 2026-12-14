package com.badbones69.customenchantments.paper.controllers.settings;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A stored enchantment book whose name no longer resolves (an old Sticky book)
 * must be treated as "not a book" rather than becoming a CEBook with a null
 * enchantment. Building the settings object needs a live Bukkit plugin, so the
 * lookups are read as source text in the style of the armour logic tests.
 */
class LegacyBookLookupTest {

    private static final String SETTINGS =
            "src/main/java/com/badbones69/customenchantments/paper/controllers/settings/EnchantmentBookSettings.java";

    private static final String CONTROL =
            "src/main/java/com/badbones69/customenchantments/paper/controllers/EnchantmentControl.java";

    @Test
    void aBookWhoseNameNoLongerResolvesIsNotABook() throws IOException {
        final String source = read(SETTINGS);
        final String getCEBook = method(source, "getCEBook");
        final int guard = getCEBook.indexOf("if (enchantment == null) return null;");

        assertTrue(getCEBook.contains("getRegisteredEnchantment(data.getName())"),
                "getCEBook must resolve the stored name through the registry");
        assertTrue(guard >= 0, "a legacy book must not become a CEBook with a null enchantment");
        assertTrue(guard < getCEBook.indexOf("new CEBook("),
                "the null guard must run before the CEBook is built");

        assertTrue(method(source, "getNewScrambledBook").contains("if (enchantment == null) return null;"),
                "the sibling lookup already rejects an unresolved name");
        assertTrue(method(source, "isEnchantmentBook").contains("getRegisteredEnchantment(data.getName()) != null"),
                "isEnchantmentBook already reports an unresolved name as not a book");
    }

    @Test
    void descriptionRightClickSkipsABookWhoseLookupFailed() throws IOException {
        final String handler = method(read(CONTROL), "onDescriptionSend");
        final int bookGuard = handler.indexOf("if (book != null)");
        final int firstUse = handler.indexOf("book.getEnchantment()");

        assertTrue(bookGuard >= 0, "a null CEBook must be skipped, not consumed");
        assertTrue(firstUse > bookGuard, "the enchantment is only read after the book is known non-null");
    }

    private static String method(final String source, final String name) {
        final Matcher start = Pattern.compile("(?m)^    (?:public |private )?(?:static )?\\w+ " + Pattern.quote(name) + "\\(").matcher(source);

        assertTrue(start.find(), "missing method " + name);

        final int end = source.indexOf("\n    }\n", start.start());

        assertTrue(end > 0, "could not find the end of " + name);

        return source.substring(start.start(), end + 6);
    }

    private static String read(final String relative) throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));

        if (!Files.exists(root.resolve(relative))) root = root.resolve("paper");

        return Files.readString(root.resolve(relative)).replace("\r\n", "\n");
    }
}
