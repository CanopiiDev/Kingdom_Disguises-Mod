package dev.canopii.kdisguises.listener;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.Perms;
import dev.canopii.kdisguises.text.IdentityScrubber;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.TabCompleteEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps disguises alive across joins and hides real names in server generated messages.
 */
public final class DisguiseListener implements Listener {

    private final KDisguisesPlugin plugin;

    public DisguiseListener(KDisguisesPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Runs before Paper sends any player-info packets for the joining player, so a stored
     * disguise is in place before any client learns the real profile.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoinEarly(PlayerJoinEvent event) {
        plugin.disguises().handleJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoinMessage(PlayerJoinEvent event) {
        if (scrubbing() && event.joinMessage() != null) {
            event.joinMessage(IdentityScrubber.scrub(event.joinMessage(), plugin.disguises().nameReplacements()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuitMessage(PlayerQuitEvent event) {
        if (scrubbing() && event.quitMessage() != null) {
            event.quitMessage(IdentityScrubber.scrub(event.quitMessage(), plugin.disguises().nameReplacements()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        plugin.disguises().handleQuit(event.getPlayer());
        plugin.cooldowns().forget(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onKick(PlayerKickEvent event) {
        if (scrubbing()) {
            event.leaveMessage(IdentityScrubber.scrub(event.leaveMessage(), plugin.disguises().nameReplacements()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (scrubbing() && event.deathMessage() != null) {
            event.deathMessage(IdentityScrubber.scrub(event.deathMessage(), plugin.disguises().nameReplacements()));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (scrubbing() && event.message() != null) {
            event.message(IdentityScrubber.scrub(event.message(), plugin.disguises().nameReplacements()));
        }
    }

    /**
     * Replaces real names with disguise names in tab completions of plugin commands. Players
     * with {@code kdisguise.seereal} keep seeing real names.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTabComplete(TabCompleteEvent event) {
        if (!plugin.config().disguise().hideRealNamesInTabComplete()
                || !(event.getSender() instanceof Player sender) || sender.hasPermission(Perms.SEE_REAL)) {
            return;
        }
        Map<String, String> replacements = plugin.disguises().nameReplacements();
        if (replacements.isEmpty() || event.getCompletions().isEmpty()) {
            return;
        }
        List<String> completions = new ArrayList<>(event.getCompletions());
        ListIterator<String> it = completions.listIterator();
        while (it.hasNext()) {
            it.set(IdentityScrubber.scrubPlain(it.next(), replacements));
        }
        Set<String> unique = new LinkedHashSet<>(completions);
        event.setCompletions(new ArrayList<>(unique));
    }

    /** Shows disguise names (with an unrelated, name-derived UUID) in the server list sample. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPing(PaperServerListPingEvent event) {
        if (!scrubbing()) {
            return;
        }
        Map<String, String> replacements = plugin.disguises().nameReplacements();
        if (replacements.isEmpty()) {
            return;
        }
        ListIterator<PaperServerListPingEvent.ListedPlayerInfo> it = event.getListedPlayers().listIterator();
        while (it.hasNext()) {
            PaperServerListPingEvent.ListedPlayerInfo info = it.next();
            String fake = replacements.get(info.name());
            if (fake != null) {
                UUID offline = UUID.nameUUIDFromBytes(("OfflinePlayer:" + fake).getBytes(StandardCharsets.UTF_8));
                it.set(new PaperServerListPingEvent.ListedPlayerInfo(fake, offline));
            }
        }
    }

    private boolean scrubbing() {
        return plugin.config().disguise().scrubRealNamesInMessages();
    }
}
