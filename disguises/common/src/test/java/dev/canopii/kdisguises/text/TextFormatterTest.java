package dev.canopii.kdisguises.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextFormatterTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void rendersNamePlaceholderWithoutParsingIt() {
        assertEquals("[VIP] Bob", plain(TextFormatter.render("<gold>[VIP]</gold> <name>", "Bob")));
        // A name can never inject tags.
        assertEquals("<red>x", plain(TextFormatter.render("<name>", "<red>x")));
    }

    @Test
    void restrictedParserIgnoresClickAndHoverTags() {
        Component rendered = TextFormatter.render("<click:run_command:'/op me'>hi</click>", "Bob");
        assertNull(rendered.clickEvent());
        for (Component child : rendered.children()) {
            assertNull(child.clickEvent());
        }
        assertTrue(plain(rendered).contains("hi"));
    }

    @Test
    void visibleLengthCountsOnlyText() {
        assertEquals(9, TextFormatter.visibleLength("<gradient:red:blue>[VIP]</gradient> <name>", "Bob"));
    }

    @Test
    void nametagSplitsAroundName() {
        TextFormatter.NametagParts parts = TextFormatter.nametag("<gray>[<red>Mod</red>]</gray> <aqua><name> <yellow>*");
        assertEquals("[Mod] ", plain(parts.prefix()));
        assertEquals(" *", plain(parts.suffix()));
        assertEquals(NamedTextColor.AQUA, parts.color());
    }

    @Test
    void nametagWithoutNameIsPrefix() {
        TextFormatter.NametagParts parts = TextFormatter.nametag("<green>Guard");
        assertEquals("Guard ", plain(parts.prefix()));
        assertEquals("", plain(parts.suffix()));
        assertEquals(NamedTextColor.GREEN, parts.color());
    }

    @Test
    void closedColourDoesNotLeakIntoName() {
        assertNull(TextFormatter.nametag("<red>[A]</red> <name>").color());
        assertEquals(NamedTextColor.RED, TextFormatter.nametag("<red>[A] <name>").color());
    }

    @Test
    void plainNametagHasNoColour() {
        TextFormatter.NametagParts parts = TextFormatter.nametag("<name>");
        assertTrue(parts.isPlain());
        assertNull(parts.color());
    }
}
