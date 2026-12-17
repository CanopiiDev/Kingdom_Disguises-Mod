package dev.canopii.kdisguises.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import dev.canopii.kingdomopname.api.KingdomModule;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * User facing messages from messages.yml (MiniMessage format). Missing keys fall back to the
 * defaults bundled in the jar, so old message files keep working after updates.
 */
public final class Messages {

    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private YamlConfiguration messages = new YamlConfiguration();

    public void load(KingdomModule plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                loaded.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Could not read bundled messages.yml: " + e.getMessage());
        }
        this.messages = loaded;
    }

    /** Raw MiniMessage string for a key. */
    public String raw(String key) {
        return messages.getString(key, "<red>Missing message: " + key);
    }

    public Component component(String key, TagResolver... resolvers) {
        return miniMessage.deserialize(raw(key), resolvers);
    }

    /** Message with the configured prefix. */
    public Component prefixed(String key, TagResolver... resolvers) {
        TagResolver all = TagResolver.resolver(TagResolver.resolver(resolvers),
                Placeholder.parsed("prefix", messages.getString("prefix", "")));
        return miniMessage.deserialize("<prefix>" + raw(key), all);
    }

    public void send(CommandSender sender, String key, TagResolver... resolvers) {
        sender.sendMessage(prefixed(key, resolvers));
    }

    /** A list of lines (used for help and GUI lore). */
    public List<Component> lines(String key, TagResolver... resolvers) {
        List<Component> lines = new ArrayList<>();
        for (String line : messages.getStringList(key)) {
            lines.add(miniMessage.deserialize(line, resolvers));
        }
        return lines;
    }

    /** Placeholder that inserts untrusted text literally (no tag parsing). */
    public static TagResolver text(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    public static TagResolver comp(String key, Component value) {
        return Placeholder.component(key, value);
    }
}
