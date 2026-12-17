package dev.canopii.kdisguises.text;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class IdentityScrubberTest {

    private static final Map<String, String> NAMES = Map.of("Steve", "Herobrine");

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void replacesWholeWordsOnly() {
        Component scrubbed = IdentityScrubber.scrub(Component.text("Steve joined, Steve123 did not"), NAMES);
        assertEquals("Herobrine joined, Steve123 did not", plain(scrubbed));
    }

    @Test
    void replacesTranslatableArgumentsInsertionAndHover() {
        UUID id = UUID.randomUUID();
        Component name = Component.text("Steve")
                .insertion("Steve")
                .hoverEvent(HoverEvent.showEntity(Key.key("minecraft:player"), id, Component.text("Steve")));
        TranslatableComponent death = Component.translatable("death.attack.generic", name);

        TranslatableComponent scrubbed = (TranslatableComponent) IdentityScrubber.scrub(death, NAMES);
        Component argument = scrubbed.arguments().getFirst().asComponent();
        assertEquals("Herobrine", plain(argument));
        assertEquals("Herobrine", argument.insertion());
        HoverEvent.ShowEntity entity = (HoverEvent.ShowEntity) argument.hoverEvent().value();
        assertEquals("Herobrine", plain(entity.name()));
        assertEquals(id, entity.id());
    }

    @Test
    void scrubsHoverTextInChildren() {
        Component message = Component.text("Hello ")
                .append(Component.text("world").hoverEvent(HoverEvent.showText(Component.text("by Steve"))));
        Component scrubbed = IdentityScrubber.scrub(message, NAMES);
        Component hover = (Component) scrubbed.children().getFirst().hoverEvent().value();
        assertEquals("by Herobrine", plain(hover));
    }

    @Test
    void emptyReplacementsReturnSameInstance() {
        Component message = Component.text("Steve");
        assertSame(message, IdentityScrubber.scrub(message, Map.of()));
    }

    @Test
    void plainReplacementIsCaseInsensitiveAndExact() {
        assertEquals("Herobrine", IdentityScrubber.scrubPlain("steve", NAMES));
        assertEquals("Steven", IdentityScrubber.scrubPlain("Steven", NAMES));
    }
}
