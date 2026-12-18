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
        YamlConfiguration defaults = bundled(plugin, "messages.yml");
        if (defaults != null) {
            loaded.setDefaults(defaults);
            YamlConfiguration previous = bundled(plugin, "messages-previous.yml");
            List<String> upgraded = previous == null ? List.of() : upgrade(loaded, defaults, previous);
            if (!upgraded.isEmpty()) {
                try {
                    loaded.save(file);
                    plugin.getLogger().info("Updated unchanged messages to the new defaults: " + String.join(", ", upgraded));
                } catch (java.io.IOException e) {
                    plugin.getLogger().warning("Could not save the updated messages.yml: " + e.getMessage());
                }
            }
        }
        this.messages = loaded;
    }

    private static YamlConfiguration bundled(KingdomModule plugin, String name) {
        try (InputStream in = plugin.getResource(name)) {
            return in == null ? null : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("Could not read bundled " + name + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Replaces messages that still hold an earlier default word for word (so nobody edited them)
     * with the current default. Edited messages are left alone.
     *
     * @param file     the server's messages.yml
     * @param defaults the bundled messages.yml
     * @param previous earlier defaults: every key maps to a list of former values
     * @return the keys that were replaced
     */
    static List<String> upgrade(YamlConfiguration file, YamlConfiguration defaults, YamlConfiguration previous) {
        List<String> upgraded = new ArrayList<>();
        for (String key : previous.getKeys(true)) {
            if (previous.isConfigurationSection(key)) {
                continue;
            }
            Object current = file.get(key, null); // explicit null: only what the file itself holds
            Object replacement = defaults.get(key, null);
            if (current == null || replacement == null || current.equals(replacement)) {
                continue;
            }
            List<?> former = previous.getList(key, List.of());
            if (former.contains(current)) {
                file.set(key, replacement);
                upgraded.add(key);
            }
        }
        return upgraded;
    }

    /** Raw MiniMessage string for a key. */
    public String raw(String key) {
        // getString(key, fallback) would skip the bundled defaults, so new keys added in an update
        // would show as missing on servers that still have an older messages.yml.
        String value = messages.getString(key);
        return value != null ? value : "<red>Missing message: " + key;
    }

    public Component component(String key, TagResolver... resolvers) {
        return miniMessage.deserialize(raw(key), resolvers);
    }

    /** Message with the configured prefix. */
    public Component prefixed(String key, TagResolver... resolvers) {
        TagResolver all = TagResolver.resolver(TagResolver.resolver(resolvers),
                Placeholder.parsed("prefix", java.util.Objects.requireNonNullElse(messages.getString("prefix"), "")));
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
