package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.util.UserException;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Captures the next chat message of a player as text input for a menu (group names etc.).
 */
public final class ChatPrompts implements Listener {

    private static final long TIMEOUT_MILLIS = 60_000;

    private record Prompt(Consumer<String> callback, long expiresAt) {
    }

    private final KDisguisesPlugin plugin;
    private final Map<UUID, Prompt> prompts = new ConcurrentHashMap<>();

    public ChatPrompts(KDisguisesPlugin plugin) {
        this.plugin = plugin;
    }

    /** Closes the player's inventory and waits for them to type a value in chat. */
    public void prompt(Player player, String messageKey, Consumer<String> callback) {
        player.closeInventory();
        prompts.put(player.getUniqueId(), new Prompt(callback, System.currentTimeMillis() + TIMEOUT_MILLIS));
        plugin.messages().send(player, messageKey);
        plugin.messages().send(player, "prompt.how-to-cancel");
    }

    public void clear() {
        prompts.clear();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Prompt prompt = prompts.remove(uuid);
        if (prompt == null) {
            return;
        }
        event.setCancelled(true);
        String input = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin.host(), () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) {
                return;
            }
            if (System.currentTimeMillis() > prompt.expiresAt()) {
                plugin.messages().send(player, "prompt.expired");
                return;
            }
            if (input.equalsIgnoreCase("cancel")) {
                plugin.messages().send(player, "prompt.cancelled");
                return;
            }
            try {
                prompt.callback().accept(input);
            } catch (UserException e) {
                plugin.messages().send(player, e.messageKey(), Menu.placeholders(e));
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        prompts.remove(event.getPlayer().getUniqueId());
    }
}
