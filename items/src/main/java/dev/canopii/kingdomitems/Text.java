package dev.canopii.kingdomitems;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;

/** Small helpers for MiniMessage text. */
public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    public static final String PREFIX = "<gold>[KingdomItems]</gold> ";

    private Text() {
    }

    /** Parses MiniMessage, or legacy {@code &} / {@code §} colour codes when the text uses those. */
    public static Component parse(String text, TagResolver... resolvers) {
        if (text == null) {
            return Component.empty();
        }
        Component c;
        if ((text.indexOf('&') >= 0 || text.indexOf('§') >= 0) && text.indexOf('<') < 0) {
            c = LegacyComponentSerializer.legacyAmpersand().deserialize(text.replace('§', '&'));
        } else {
            c = MM.deserialize(text, resolvers);
        }
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static Component lore(String text) {
        return parse(text);
    }

    public static void send(CommandSender to, String text, TagResolver... resolvers) {
        to.sendMessage(MM.deserialize(PREFIX + text, resolvers));
    }

    /** Escapes user-provided text so it is shown literally inside MiniMessage. */
    public static String escape(String text) {
        return MM.escapeTags(text);
    }
}
