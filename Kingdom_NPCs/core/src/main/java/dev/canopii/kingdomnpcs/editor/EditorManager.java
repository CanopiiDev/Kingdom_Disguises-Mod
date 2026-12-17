package dev.canopii.kingdomnpcs.editor;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.Npc;
import dev.canopii.kingdomnpcs.npc.NpcManager;
import dev.canopii.kingdomnpcs.npc.NpcSkin;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.npc.DefaultSkins;
import dev.canopii.kingdomnpcs.playback.PlaybackDriver;
import dev.canopii.kingdomnpcs.playback.PlaybackManager;
import dev.canopii.kingdomnpcs.playback.PlaybackOptions;
import dev.canopii.kingdomnpcs.playback.WorldMode;
import dev.canopii.kingdomnpcs.recording.Recording;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Editor sessions and previews. A preview plays a recording on a temporary NPC that only the
 * requesting player can see, with world changes shown as fake blocks to that player only.
 */
public final class EditorManager {

    private final NpcManager npcs;
    private final PlaybackManager playback;
    private final Map<UUID, EditorSession> sessions = new HashMap<>();
    private final Map<UUID, LiveNpc> previews = new HashMap<>();
    private final List<LiveNpc> toRemove = new ArrayList<>();

    public EditorManager(NpcManager npcs, PlaybackManager playback) {
        this.npcs = npcs;
        this.playback = playback;
    }

    public EditorSession session(Player player) {
        return sessions.get(player.getUniqueId());
    }

    public EditorSession open(Player player, Recording recording) {
        EditorSession session = new EditorSession(player.getUniqueId(), recording);
        sessions.put(player.getUniqueId(), session);
        return session;
    }

    public void close(Player player) {
        sessions.remove(player.getUniqueId());
        stopPreview(player);
    }

    /** Plays {@code recording} on a temporary NPC visible only to {@code player}. */
    public PlaybackDriver preview(Player player, Recording recording, double speed, int from) {
        stopPreview(player);
        if (recording.frames().isEmpty()) {
            throw new IllegalArgumentException("Recording has no frames");
        }
        String world = recording.worldName(recording.frames().world(0));
        NpcSkin skin = recording.skinValue() != null
                ? NpcSkin.texture("recording:" + recording.name(), recording.skinValue(), recording.skinSignature())
                : NpcSkin.STEVE;
        Npc template = new Npc("preview", DefaultSkins.uuidFor(skin), skin, world, recording.frames().x(0),
                recording.frames().y(0), recording.frames().z(0), recording.frames().yaw(0), recording.frames().pitch(0));
        for (Map.Entry<NpcSlot, byte[]> entry : recording.initialEquipment().entrySet()) {
            template.equipment().put(entry.getKey(), entry.getValue());
        }
        UUID viewer = player.getUniqueId();
        String name = "preview-" + Integer.toHexString(viewer.hashCode() & 0xFFFFFF);
        LiveNpc npc = npcs.createTemporary(template, name, p -> p.getUniqueId().equals(viewer));
        previews.put(viewer, npc);
        PlaybackOptions options = PlaybackOptions.defaults().withWorldMode(WorldMode.VISUAL).withSpeed(speed)
                .withRange(Math.max(0, from), -1);
        PlaybackDriver driver = playback.play(npc, recording, options);
        driver.onStop((d, reason) -> {
            if (previews.get(viewer) == npc) {
                previews.remove(viewer);
            }
            toRemove.add(npc);
        });
        npcs.updateVisibility(npc);
        return driver;
    }

    public boolean stopPreview(Player player) {
        LiveNpc npc = previews.remove(player.getUniqueId());
        if (npc == null) {
            return false;
        }
        toRemove.add(npc);
        return true;
    }

    public LiveNpc preview(Player player) {
        return previews.get(player.getUniqueId());
    }

    /** Removes finished preview NPCs (outside the NPC tick loop). */
    public void tick() {
        if (toRemove.isEmpty()) {
            return;
        }
        List<LiveNpc> list = new ArrayList<>(toRemove);
        toRemove.clear();
        for (LiveNpc npc : list) {
            if (!npc.removed()) {
                playback.stop(npc);
                npcs.remove(npc);
            }
        }
    }

    public void playerQuit(Player player) {
        stopPreview(player);
    }

    public void shutdown() {
        previews.values().forEach(toRemove::add);
        previews.clear();
        tick();
    }
}
