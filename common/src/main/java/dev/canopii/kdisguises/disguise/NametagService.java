package dev.canopii.kdisguises.disguise;

import dev.canopii.kdisguises.text.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Renders custom nametags with scoreboard teams.
 *
 * <p>The client draws the player's <em>profile name</em> above the head and decorates it with
 * the prefix, suffix and colour of the scoreboard team that contains that name. KDisguises
 * registers one team per disguised player, keyed by the name the clients know (the disguise
 * name), on every scoreboard that online players are viewing. Teams are matched by name on the
 * client, so a disguised player's real-name team memberships no longer apply to them.</p>
 */
public final class NametagService {

    private record Tag(String entry, String realName, TextFormatter.NametagParts parts) {
    }

    private final Map<UUID, Tag> tags = new HashMap<>();
    /** Team a real-name entry was in before we claimed it, per scoreboard, so it can be restored. */
    private final Map<UUID, Map<Scoreboard, String>> previousTeams = new HashMap<>();
    private volatile boolean collision;

    public NametagService(boolean collision) {
        this.collision = collision;
    }

    public void collision(boolean collision) {
        this.collision = collision;
    }

    static String teamName(UUID uuid) {
        return "kdis" + uuid.toString().replace("-", "").substring(0, 12);
    }

    /** Shows the nametag for a player. Must run on the main thread. */
    public void apply(Player player, String entry, TextFormatter.NametagParts parts) {
        Tag old = tags.get(player.getUniqueId());
        Tag tag = new Tag(entry, player.getName(), parts);
        tags.put(player.getUniqueId(), tag);
        for (Scoreboard scoreboard : scoreboards()) {
            if (old != null && !old.entry().equals(entry)) {
                releaseEntry(player.getUniqueId(), scoreboard, old);
            }
            write(player.getUniqueId(), scoreboard, tag, true);
        }
    }

    /** Removes the nametag of a player. Must run on the main thread. */
    public void remove(UUID uuid) {
        Tag tag = tags.remove(uuid);
        if (tag == null) {
            return;
        }
        for (Scoreboard scoreboard : scoreboards()) {
            Team team = scoreboard.getTeam(teamName(uuid));
            if (team != null) {
                team.unregister();
            }
            restorePrevious(uuid, scoreboard, tag);
        }
        previousTeams.remove(uuid);
    }

    public boolean has(UUID uuid) {
        return tags.containsKey(uuid);
    }

    /** Re-creates missing teams, e.g. after another plugin gave a player a new scoreboard. */
    public void sync() {
        if (tags.isEmpty()) {
            return;
        }
        for (Scoreboard scoreboard : scoreboards()) {
            for (Map.Entry<UUID, Tag> entry : tags.entrySet()) {
                Team team = scoreboard.getTeam(teamName(entry.getKey()));
                if (team == null || !team.hasEntry(entry.getValue().entry())) {
                    write(entry.getKey(), scoreboard, entry.getValue(), false);
                }
            }
        }
    }

    /** Removes every team this service created. */
    public void clear() {
        for (UUID uuid : Set.copyOf(tags.keySet())) {
            remove(uuid);
        }
    }

    private void write(UUID uuid, Scoreboard scoreboard, Tag tag, boolean recreate) {
        String name = teamName(uuid);
        Team team = scoreboard.getTeam(name);
        if (team != null && recreate) {
            // Recreating guarantees cleared colour/prefix state on clients.
            team.unregister();
            team = null;
        }
        if (team == null) {
            team = scoreboard.registerNewTeam(name);
        }
        team.prefix(tag.parts().prefix());
        team.suffix(tag.parts().suffix());
        if (tag.parts().color() != null) {
            team.color(tag.parts().color());
        }
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.ALWAYS);
        team.setOption(Team.Option.COLLISION_RULE, collision ? Team.OptionStatus.ALWAYS : Team.OptionStatus.NEVER);
        if (!team.hasEntry(tag.entry())) {
            if (tag.entry().equals(tag.realName())) {
                Team current = scoreboard.getEntryTeam(tag.entry());
                if (current != null && !current.getName().equals(name)) {
                    previousTeams.computeIfAbsent(uuid, k -> new IdentityHashMap<>()).put(scoreboard, current.getName());
                }
            }
            team.addEntry(tag.entry());
        }
    }

    private void releaseEntry(UUID uuid, Scoreboard scoreboard, Tag old) {
        Team team = scoreboard.getTeam(teamName(uuid));
        if (team != null && team.hasEntry(old.entry())) {
            team.removeEntry(old.entry());
        }
        restorePrevious(uuid, scoreboard, old);
    }

    private void restorePrevious(UUID uuid, Scoreboard scoreboard, Tag tag) {
        if (!tag.entry().equals(tag.realName())) {
            return;
        }
        Map<Scoreboard, String> previous = previousTeams.getOrDefault(uuid, Collections.emptyMap());
        String teamName = previous.remove(scoreboard);
        if (teamName == null) {
            return;
        }
        Team team = scoreboard.getTeam(teamName);
        if (team != null && scoreboard.getEntryTeam(tag.entry()) == null) {
            team.addEntry(tag.entry());
        }
    }

    private static Set<Scoreboard> scoreboards() {
        Set<Scoreboard> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (Player online : Bukkit.getOnlinePlayers()) {
            set.add(online.getScoreboard());
        }
        return set;
    }
}
