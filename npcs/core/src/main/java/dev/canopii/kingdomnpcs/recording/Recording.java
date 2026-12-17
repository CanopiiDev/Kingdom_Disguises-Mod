package dev.canopii.kingdomnpcs.recording;

import dev.canopii.kingdomnpcs.npc.NpcSlot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A motion-capture recording: per-tick frames plus timed discrete actions.
 *
 * <p>Ticks are server ticks (20 per second) counted from the start of the recording. Pauses during
 * recording do not advance the tick counter. Frames may be sampled every tick or at a coarser
 * interval ({@link #sampleInterval}); playback interpolates between samples.</p>
 */
public final class Recording {

    /** Recording name (file name without extension). */
    private String name;
    private UUID authorId;
    private String authorName;
    private long createdAt;
    private String minecraftVersion;
    private int sampleInterval = 1;
    private String notes = "";
    /** Skin of the recorded player, if known (signed texture). */
    private String skinValue;
    private String skinSignature;
    /** Worlds referenced by frame world indices. */
    private final List<String> worlds;
    /** Equipment at tick 0 (empty array = empty slot). */
    private final EnumMap<NpcSlot, byte[]> initialEquipment;
    private final FrameTrack frames;
    private final List<TimedAction> actions;

    public Recording(String name) {
        this(name, new ArrayList<>(), new EnumMap<>(NpcSlot.class), new FrameTrack(), new ArrayList<>());
    }

    public Recording(String name, List<String> worlds, EnumMap<NpcSlot, byte[]> initialEquipment, FrameTrack frames,
                     List<TimedAction> actions) {
        this.name = name;
        this.worlds = worlds;
        this.initialEquipment = initialEquipment;
        this.frames = frames;
        this.actions = actions;
        this.createdAt = System.currentTimeMillis();
    }

    /** Copies metadata (not frames/actions) from another recording. */
    public Recording withMetaOf(Recording other) {
        authorId = other.authorId;
        authorName = other.authorName;
        createdAt = other.createdAt;
        minecraftVersion = other.minecraftVersion;
        sampleInterval = other.sampleInterval;
        notes = other.notes;
        skinValue = other.skinValue;
        skinSignature = other.skinSignature;
        return this;
    }

    /** Deep copy (item byte arrays are shared; they are never mutated). */
    public Recording copy(String newName) {
        Recording copy = new Recording(newName, new ArrayList<>(worlds), new EnumMap<>(initialEquipment),
                frames.copy(), new ArrayList<>(actions));
        return copy.withMetaOf(this);
    }

    /** Index of a world name, adding it if needed. */
    public int worldIndex(String world) {
        int index = worlds.indexOf(world);
        if (index >= 0) {
            return index;
        }
        if (worlds.size() >= 127) {
            throw new IllegalStateException("Too many worlds in one recording");
        }
        worlds.add(world);
        return worlds.size() - 1;
    }

    public String worldName(int index) {
        return index >= 0 && index < worlds.size() ? worlds.get(index) : null;
    }

    public void addAction(int tick, Action action) {
        TimedAction timed = new TimedAction(tick, action);
        // Actions usually arrive in order; keep the list sorted (stable for equal ticks).
        int i = actions.size();
        while (i > 0 && actions.get(i - 1).tick() > tick) {
            i--;
        }
        actions.add(i, timed);
    }

    public void sortActions() {
        actions.sort(Comparator.comparingInt(TimedAction::tick));
    }

    /** Duration in ticks: the last frame or action tick. */
    public int durationTicks() {
        int last = frames.lastTick();
        if (!actions.isEmpty()) {
            last = Math.max(last, actions.get(actions.size() - 1).tick());
        }
        return last;
    }

    /** Equipment state at the given tick (initial equipment plus equip actions up to and including tick). */
    public Map<NpcSlot, byte[]> equipmentAt(int tick) {
        EnumMap<NpcSlot, byte[]> state = new EnumMap<>(initialEquipment);
        for (TimedAction timed : actions) {
            if (timed.tick() > tick) {
                break;
            }
            if (timed.action() instanceof Action.Equip equip) {
                state.put(equip.slot(), equip.item());
            }
        }
        return state;
    }

    public String name() {
        return name;
    }

    public void name(String name) {
        this.name = name;
    }

    public UUID authorId() {
        return authorId;
    }

    public String authorName() {
        return authorName;
    }

    public void author(UUID id, String name) {
        this.authorId = id;
        this.authorName = name;
    }

    public long createdAt() {
        return createdAt;
    }

    public void createdAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public String minecraftVersion() {
        return minecraftVersion;
    }

    public void minecraftVersion(String version) {
        this.minecraftVersion = version;
    }

    public int sampleInterval() {
        return sampleInterval;
    }

    public void sampleInterval(int interval) {
        this.sampleInterval = Math.max(1, interval);
    }

    public String notes() {
        return notes;
    }

    public void notes(String notes) {
        this.notes = notes == null ? "" : notes;
    }

    public String skinValue() {
        return skinValue;
    }

    public String skinSignature() {
        return skinSignature;
    }

    public void skin(String value, String signature) {
        this.skinValue = value;
        this.skinSignature = signature;
    }

    public List<String> worlds() {
        return worlds;
    }

    public EnumMap<NpcSlot, byte[]> initialEquipment() {
        return initialEquipment;
    }

    public FrameTrack frames() {
        return frames;
    }

    /** Mutable, tick-sorted action list. */
    public List<TimedAction> actions() {
        return actions;
    }

    public List<TimedAction> actionsView() {
        return Collections.unmodifiableList(actions);
    }

    /** An action at a tick. */
    public record TimedAction(int tick, Action action) {
    }
}
