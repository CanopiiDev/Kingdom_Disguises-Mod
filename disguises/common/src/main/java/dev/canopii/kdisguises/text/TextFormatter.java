package dev.canopii.kdisguises.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;


/**
 * Renders the display-name, tab-list and nametag formats.
 *
 * <p>Formats may come from players, so only styling tags (colours, decorations, gradients,
 * rainbow, reset) are allowed - no click/hover events, selectors or translations. The only
 * placeholder is {@code <name>}, the disguise (or real) profile name.</p>
 */
public final class TextFormatter {

    public static final String NAME_PLACEHOLDER = "<name>";
    /** Private-use character that stands in for the name while working out the name colour. */
    private static final String NAME_MARKER = "\uE000";

    private static final MiniMessage RESTRICTED = MiniMessage.builder()
            .tags(TagResolver.builder()
                    .resolver(StandardTags.color())
                    .resolver(StandardTags.decorations())
                    .resolver(StandardTags.gradient())
                    .resolver(StandardTags.rainbow())
                    .resolver(StandardTags.reset())
                    .build())
            .build();

    /** The parts of a nametag that a scoreboard team can express. */
    public record NametagParts(Component prefix, Component suffix, NamedTextColor color) {
        public boolean isPlain() {
            return prefix.equals(Component.empty()) && suffix.equals(Component.empty()) && color == null;
        }
    }

    private TextFormatter() {
    }

    public static Component render(String format, String name) {
        return RESTRICTED.deserialize(format, Placeholder.unparsed("name", name));
    }

    /** Length of the visible text after rendering. */
    public static int visibleLength(String format, String name) {
        return PlainTextComponentSerializer.plainText().serialize(render(format, name)).length();
    }

    /** True if the format parses without leftover tags that the restricted parser rejected. */
    public static boolean isValid(String format) {
        try {
            RESTRICTED.deserialize(format, Placeholder.unparsed("name", "x"));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Splits a nametag format around {@code <name>} into a team prefix, suffix and name colour.
     * Minecraft always renders the profile name in the nametag; the format can only decorate it.
     * A format without {@code <name>} is treated as a prefix followed by a space.
     */
    public static NametagParts nametag(String format) {
        String source = format.contains(NAME_PLACEHOLDER) ? format : format + " " + NAME_PLACEHOLDER;
        int index = source.indexOf(NAME_PLACEHOLDER);
        String before = source.substring(0, index);
        String after = source.substring(index + NAME_PLACEHOLDER.length()).replace(NAME_PLACEHOLDER, "");
        Component prefix = before.isEmpty() ? Component.empty() : RESTRICTED.deserialize(before).compact();
        Component suffix = after.isEmpty() ? Component.empty() : RESTRICTED.deserialize(after).compact();
        // Render the prefix with a marker where the name goes, so tags that are still open at that point
        // (e.g. "[VIP] <aqua>") decide the name colour even though they enclose no text in the prefix.
        TextColor trailing = colorAt(RESTRICTED.deserialize(before + NAME_PLACEHOLDER,
                Placeholder.unparsed("name", NAME_MARKER)), null);
        NamedTextColor color = trailing == null ? null : NamedTextColor.nearestTo(trailing);
        return new NametagParts(prefix, suffix, color);
    }

    /** The colour applied to the text component holding {@link #NAME_MARKER}, considering inheritance. */
    static TextColor colorAt(Component component, TextColor inherited) {
        TextColor own = component.color() != null ? component.color() : inherited;
        if (component instanceof TextComponent text && text.content().contains(NAME_MARKER)) {
            return own;
        }
        for (Component child : component.children()) {
            TextColor found = colorAt(child, own);
            if (found != null || containsMarker(child)) {
                return found;
            }
        }
        return null;
    }

    private static boolean containsMarker(Component component) {
        if (component instanceof TextComponent text && text.content().contains(NAME_MARKER)) {
            return true;
        }
        for (Component child : component.children()) {
            if (containsMarker(child)) {
                return true;
            }
        }
        return false;
    }
}
