package dev.canopii.kingdomnpcs.npc;

import dev.canopii.kingdomnpcs.nms.NpcPackets;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Owns all live NPCs: ticks their drivers, flushes their state and decides which players see them.
 * Main thread only.
 */
public final class NpcManager {

    public static final String TEAM_HIDDEN = "knpc_hidden";
    public static final String TEAM_NAMED = "knpc_named";

    private final NpcPackets packets;
    private final Logger logger;
    private final NpcStore store;
    private NpcSettings settings;

    private final Map<String, LiveNpc> byName = new LinkedHashMap<>();
    private final List<LiveNpc> temporary = new ArrayList<>();
    private final Map<Integer, LiveNpc> byEntityId = new HashMap<>();
    /** viewer -> team name -> members already sent. */
    private final Map<UUID, Map<String, Set<String>>> teams = new HashMap<>();
    private long tick;

    public NpcManager(NpcPackets packets, NpcSettings settings, NpcStore store, Logger logger) {
        this.packets = packets;
        this.settings = settings;
        this.store = store;
        this.logger = logger;
    }

    public NpcPackets packets() {
        return packets;
    }

    public NpcSettings settings() {
        return settings;
    }

    public void settings(NpcSettings settings) {
        this.settings = settings;
    }

    public Logger logger() {
        return logger;
    }

    // ------------------------------------------------------------------ registry

    public void loadAll() {
        for (Npc npc : store.load()) {
            byName.put(npc.name(), new LiveNpc(npc, this, false, null));
        }
        logger.info("Loaded " + byName.size() + " NPCs");
    }

    public LiveNpc create(String name, Location location, NpcSkin skin) {
        return create(name, location, skin, true);
    }

    /** Creates an NPC; with {@code save} false the caller saves once after creating many (crowds). */
    public LiveNpc create(String name, Location location, NpcSkin skin, boolean save) {
        String key = Npc.normalise(name);
        if (byName.containsKey(key)) {
            throw new IllegalArgumentException("An NPC named " + key + " already exists");
        }
        Npc npc = new Npc(key, DefaultSkins.uuidFor(skin), skin, location.getWorld().getName(), location.getX(),
                location.getY(), location.getZ(), location.getYaw(), location.getPitch());
        LiveNpc live = new LiveNpc(npc, this, false, null);
        byName.put(key, live);
        if (save) {
            save();
        }
        return live;
    }

    /**
     * Creates a temporary (never saved) copy of an NPC, visible only to players matching
     * {@code audience}. Used for editor previews.
     */
    public LiveNpc createTemporary(Npc template, String name, Predicate<Player> audience) {
        Npc npc = new Npc(name, DefaultSkins.uuidFor(template.skin()), template.skin(), template.world(), template.x(), template.y(), template.z(), template.yaw(),
                template.pitch());
        npc.equipment().putAll(template.equipment());
        npc.leftHanded(template.leftHanded());
        LiveNpc live = new LiveNpc(npc, this, true, audience);
        temporary.add(live);
        return live;
    }

    /**
     * Hides or shows an NPC for everyone. Returns true if it changed. The caller saves (so a batch
     * of changes is written once).
     */
    public boolean setHidden(LiveNpc npc, boolean hidden) {
        if (npc.definition().hidden() == hidden) {
            return false;
        }
        npc.definition().hidden(hidden);
        updateVisibility(npc);
        return true;
    }

    public void remove(LiveNpc npc) {
        remove(npc, true);
    }

    public void remove(LiveNpc npc, boolean save) {
        npc.remove();
        byEntityId.values().removeIf(n -> n == npc);
        if (npc.temporary()) {
            temporary.remove(npc);
        } else {
            byName.remove(npc.name());
            if (save) {
                save();
            }
        }
    }

    public LiveNpc get(String name) {
        return name == null ? null : byName.get(Npc.normalise(name));
    }

    public LiveNpc byEntityId(int id) {
        return byEntityId.get(id);
    }

    public Collection<LiveNpc> all() {
        return Collections.unmodifiableCollection(byName.values());
    }

    public List<String> names() {
        return new ArrayList<>(byName.keySet());
    }

    /** Nearest persistent NPC within range of a location, or null. */
    public LiveNpc nearest(Location location, double range) {
        LiveNpc best = null;
        double bestSq = range * range;
        for (LiveNpc npc : byName.values()) {
            RenderState s = npc.state();
            if (s.world == null || !s.world.equals(location.getWorld())) {
                continue;
            }
            double dx = s.x - location.getX();
            double dy = s.y - location.getY();
            double dz = s.z - location.getZ();
            double sq = dx * dx + dy * dy + dz * dz;
            if (sq <= bestSq) {
                bestSq = sq;
                best = npc;
            }
        }
        return best;
    }

    void reindex(LiveNpc npc) {
        byEntityId.values().removeIf(n -> n == npc);
        byEntityId.put(npc.entityId(), npc);
    }

    public void save() {
        List<Npc> list = new ArrayList<>();
        for (LiveNpc npc : byName.values()) {
            list.add(npc.definition());
        }
        store.saveAsync(list);
    }

    public void saveNow() {
        List<Npc> list = new ArrayList<>();
        for (LiveNpc npc : byName.values()) {
            list.add(npc.definition());
        }
        store.saveSync(list);
    }

    /** Changes skin; a new profile UUID is assigned when the client-side default skin must change. */
    public void changeSkin(LiveNpc npc, NpcSkin skin) {
        Npc def = npc.definition();
        List<Player> viewers = npc.viewerPlayers();
        npc.despawnAll();
        if (!DefaultSkins.matches(def.profileId(), skin) || skin.type() != def.skin().type()) {
            def.profileId(DefaultSkins.uuidFor(skin));
        }
        def.skin(skin);
        for (Player viewer : viewers) {
            npc.spawnFor(viewer);
        }
        if (!npc.temporary()) {
            save();
        }
    }

    // ------------------------------------------------------------------ ticking

    public void tick() {
        tick++;
        List<LiveNpc> live = liveList();
        for (LiveNpc npc : live) {
            npc.tickDrivers();
            if (npc.definition().lookClose() && npc.idle() && npc.viewerCount() > 0) {
                npc.flush();
                if (tick % 2 == 0) {
                    npc.lookAtViewers(settings.lookCloseRange());
                }
                continue;
            }
            if (npc.hasLookAt()) {
                npc.flush();
                npc.clearLookAt();
                continue;
            }
            npc.flush();
        }
        if (tick % Math.max(1, settings.visibilityInterval()) == 0) {
            for (LiveNpc npc : live) {
                updateVisibility(npc);
            }
        }
    }

    private List<LiveNpc> liveList() {
        List<LiveNpc> list = new ArrayList<>(byName.size() + temporary.size());
        list.addAll(byName.values());
        list.addAll(temporary);
        return list;
    }

    public void updateVisibility(LiveNpc npc) {
        RenderState s = npc.state();
        World world = s.world;
        double rangeSq = settings.viewDistance() * settings.viewDistance();
        Set<UUID> shouldSee = new HashSet<>();
        if (world != null && !npc.removed() && !npc.definition().hidden()) {
            int chunkX = ((int) Math.floor(s.x)) >> 4;
            int chunkZ = ((int) Math.floor(s.z)) >> 4;
            boolean chunkLoaded = world.isChunkLoaded(chunkX, chunkZ);
            for (Player player : world.getPlayers()) {
                if (!npc.canBeSeenBy(player)) {
                    continue;
                }
                Location loc = player.getLocation();
                double dx = loc.getX() - s.x;
                double dz = loc.getZ() - s.z;
                double dy = loc.getY() - s.y;
                // Player#isChunkSent is not usable here: on Paper it reads a tracking view that
                // Paper's own chunk loader does not keep up to date, so it is always false. The
                // client has the chunk when it is loaded and within the player's send distance.
                if (!chunkLoaded || dx * dx + dy * dy + dz * dz > rangeSq
                        || !withinSendDistance(player, chunkX, chunkZ)) {
                    continue;
                }
                shouldSee.add(player.getUniqueId());
            }
        }
        for (Player viewer : npc.viewerPlayers()) {
            if (!shouldSee.contains(viewer.getUniqueId())) {
                npc.despawnFor(viewer, true);
            }
        }
        for (UUID id : shouldSee) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && !npc.isViewer(player)) {
                npc.spawnFor(player);
            }
        }
    }

    private static boolean withinSendDistance(Player player, int chunkX, int chunkZ) {
        Location loc = player.getLocation();
        int distance = Math.max(Math.abs((loc.getBlockX() >> 4) - chunkX), Math.abs((loc.getBlockZ() >> 4) - chunkZ));
        return distance <= player.getSendViewDistance();
    }

    public void refreshVisibility() {
        for (LiveNpc npc : liveList()) {
            updateVisibility(npc);
        }
    }

    void ensureTeam(Player viewer, Npc npc) {
        String team = npc.nametag() ? TEAM_NAMED : TEAM_HIDDEN;
        Map<String, Set<String>> viewerTeams = teams.computeIfAbsent(viewer.getUniqueId(), k -> new HashMap<>());
        Set<String> members = viewerTeams.get(team);
        String member = npc.profileName();
        if (members == null) {
            members = new HashSet<>();
            members.add(member);
            viewerTeams.put(team, members);
            packets.team(List.of(viewer), team, npc.nametag(), List.of(member), true);
        } else if (members.add(member)) {
            packets.team(List.of(viewer), team, npc.nametag(), List.of(member), false);
        }
    }

    // ------------------------------------------------------------------ player events

    public void playerQuit(Player player) {
        for (LiveNpc npc : liveList()) {
            npc.forgetViewer(player.getUniqueId());
        }
        teams.remove(player.getUniqueId());
    }

    /** The client dropped all entities (respawn or world change). */
    public void playerReset(Player player) {
        for (LiveNpc npc : liveList()) {
            npc.forgetViewer(player.getUniqueId());
        }
    }

    public void chunkUnloaded(Player player, int chunkX, int chunkZ) {
        for (LiveNpc npc : liveList()) {
            RenderState s = npc.state();
            if (npc.isViewer(player) && ((int) Math.floor(s.x)) >> 4 == chunkX && ((int) Math.floor(s.z)) >> 4 == chunkZ) {
                npc.despawnFor(player, true);
            }
        }
    }

    public void shutdown() {
        for (LiveNpc npc : liveList()) {
            npc.stopDriver(NpcDriver.StopReason.STOPPED);
            npc.stopOverlays(NpcDriver.StopReason.STOPPED);
            npc.despawnAll();
        }
        temporary.clear();
        teams.forEach((viewerId, viewerTeams) -> {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null) {
                for (String team : viewerTeams.keySet()) {
                    packets.teamRemove(List.of(viewer), team);
                }
            }
        });
        teams.clear();
    }
}
