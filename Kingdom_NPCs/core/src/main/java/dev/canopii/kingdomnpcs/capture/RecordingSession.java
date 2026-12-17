package dev.canopii.kingdomnpcs.capture;

import dev.canopii.kingdomnpcs.npc.Items;
import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.playback.PlaybackFootprint;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.FrameFlags;
import dev.canopii.kingdomnpcs.recording.FrameTrack;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.recording.Vec3i;
import dev.canopii.kingdomnpcs.recording.codec.Journal;
import dev.canopii.kingdomnpcs.recording.codec.Quant;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Captures one player into a {@link Recording}: a frame every tick (or every N ticks plus every tick
 * on which a discrete state changes), equipment changes, and the actions reported by
 * {@link CaptureListener}. Main thread only, except the journal which is only touched on the I/O
 * thread.
 */
public final class RecordingSession {

    public enum State {
        RECORDING,
        PAUSED
    }

    private final UUID playerId;
    private final String playerName;
    private final Recording recording;
    private final String sessionId;
    private final int interval;
    private final int watchRadius;
    private final int watchTicks;
    private final PlaybackFootprint footprint;
    private final BlockWatcher watcher = new BlockWatcher();
    private final EnumMap<NpcSlot, ItemStack> lastEquipment = new EnumMap<>(NpcSlot.class);

    private State state = State.RECORDING;
    private int tick;
    private boolean pendingCut;
    private int lastFlags = -1;
    private int lastPose = -1;
    private int lastHand = -1;
    private int lastWorld = -1;

    // Open container being tracked.
    private World containerWorld;
    private Vec3i containerPos;
    private ItemStack[] containerSnapshot;
    private Inventory containerInventory;
    private boolean containerDirty;

    // Mining progress.
    private Vec3i progressPos;
    private int progressStage = -1;

    // Journal bookkeeping (indices into frames/actions already flushed).
    Journal journal;
    private int flushedFrames;
    private final List<Recording.TimedAction> unflushedActions = new ArrayList<>();

    RecordingSession(Player player, Recording recording, String sessionId, int interval, int watchRadius,
                     int watchTicks, PlaybackFootprint footprint) {
        this.playerId = player.getUniqueId();
        this.playerName = player.getName();
        this.recording = recording;
        this.sessionId = sessionId;
        this.interval = Math.max(1, interval);
        this.watchRadius = watchRadius;
        this.watchTicks = watchTicks;
        this.footprint = footprint;
        PlayerInventory inventory = player.getInventory();
        for (NpcSlot slot : NpcSlot.values()) {
            ItemStack item = inventory.getItem(slot.bukkit());
            lastEquipment.put(slot, copy(item));
            byte[] bytes = Items.toBytes(item);
            if (bytes.length > 0) {
                recording.initialEquipment().put(slot, bytes);
            }
        }
        captureFrame(player, true);
    }

    public UUID playerId() {
        return playerId;
    }

    public String playerName() {
        return playerName;
    }

    public Recording recording() {
        return recording;
    }

    public String sessionId() {
        return sessionId;
    }

    public State state() {
        return state;
    }

    public int tick() {
        return tick;
    }

    public boolean isRecording() {
        return state == State.RECORDING;
    }

    void pause() {
        state = State.PAUSED;
        stopProgress();
    }

    void resume() {
        state = State.RECORDING;
        pendingCut = true;
    }

    /** Called when the player teleports or changes world: no interpolation across the jump. */
    void markCut() {
        pendingCut = true;
    }

    /** Tick at which an event happening now is recorded (the frame captured at the end of this tick). */
    int eventTick() {
        return tick + 1;
    }

    // ------------------------------------------------------------------ per tick

    void tick(Player player) {
        if (state != State.RECORDING) {
            return;
        }
        tick++;
        captureFrame(player, false);
        captureEquipment(player);
        watcher.scan(tick, footprint, this::add);
        if (containerDirty) {
            diffContainer();
        }
    }

    private void captureFrame(Player player, boolean first) {
        Location l = player.getLocation();
        int world = recording.worldIndex(l.getWorld().getName());
        int flags = 0;
        if (player.isOnGround()) {
            flags |= FrameFlags.ON_GROUND;
        }
        if (player.isSneaking()) {
            flags |= FrameFlags.SNEAKING;
        }
        if (player.isSprinting()) {
            flags |= FrameFlags.SPRINTING;
        }
        if (player.isSwimming()) {
            flags |= FrameFlags.SWIMMING;
        }
        if (player.isGliding()) {
            flags |= FrameFlags.GLIDING;
        }
        if (player.getFireTicks() > 0 || player.isVisualFire()) {
            flags |= FrameFlags.ON_FIRE;
        }
        if (player.isInvisible()) {
            flags |= FrameFlags.INVISIBLE;
        }
        if (player.isInsideVehicle()) {
            flags |= FrameFlags.RIDING;
        }
        boolean cut = pendingCut && !first;
        pendingCut = false;
        int pose = NpcPose.fromBukkit(player.getPose().name()).ordinal();
        int hand = FrameFlags.HAND_NONE;
        if (player.isHandRaised()) {
            hand = player.getHandRaised() == EquipmentSlot.OFF_HAND ? FrameFlags.HAND_OFF : FrameFlags.HAND_MAIN;
        }
        if (player.isRiptiding()) {
            hand |= FrameFlags.HAND_RIPTIDE;
        }
        boolean discreteChange = flags != lastFlags || pose != lastPose || hand != lastHand || world != lastWorld;
        if (!first && !cut && !discreteChange && interval > 1 && tick % interval != 0) {
            return;
        }
        if (cut) {
            flags |= FrameFlags.CUT;
        }
        recording.frames().add(tick, Quant.roundPos(l.getX()), Quant.roundPos(l.getY()), Quant.roundPos(l.getZ()),
                Quant.roundAngle(l.getYaw()), Quant.roundAngle(l.getPitch()), Quant.roundAngle(player.getBodyYaw()),
                flags, pose, hand, world);
        lastFlags = flags & ~FrameFlags.CUT;
        lastPose = pose;
        lastHand = hand;
        lastWorld = world;
    }

    private void captureEquipment(Player player) {
        PlayerInventory inventory = player.getInventory();
        for (NpcSlot slot : NpcSlot.values()) {
            ItemStack now = inventory.getItem(slot.bukkit());
            ItemStack before = lastEquipment.get(slot);
            if (!sameItem(before, now)) {
                lastEquipment.put(slot, copy(now));
                add(tick, new Action.Equip(slot, Items.toBytes(now)));
            }
        }
    }

    static boolean sameItem(ItemStack a, ItemStack b) {
        boolean aEmpty = a == null || a.getType().isAir() || a.getAmount() <= 0;
        boolean bEmpty = b == null || b.getType().isAir() || b.getAmount() <= 0;
        if (aEmpty || bEmpty) {
            return aEmpty == bEmpty;
        }
        return a.getAmount() == b.getAmount() && a.isSimilar(b);
    }

    private static ItemStack copy(ItemStack item) {
        return item == null || item.getType().isAir() ? null : item.clone();
    }

    // ------------------------------------------------------------------ actions

    void add(int atTick, Action action) {
        recording.addAction(atTick, action);
        unflushedActions.add(new Recording.TimedAction(atTick, action));
    }

    /** Records an action reported by an event during the current tick. */
    void event(Action action) {
        if (state == State.RECORDING) {
            add(eventTick(), action);
        }
    }

    /** Starts watching the area around a block for follow-up changes. */
    void watch(World world, Vec3i pos) {
        if (state == State.RECORDING) {
            watcher.watch(world, pos, watchRadius, eventTick() + watchTicks);
        }
    }

    void expect(Vec3i pos, String blockState) {
        watcher.expect(pos, blockState);
    }

    void progress(Vec3i pos, int stage) {
        if (state != State.RECORDING) {
            return;
        }
        if (!pos.equals(progressPos)) {
            stopProgress();
            progressPos = pos;
        }
        if (stage != progressStage) {
            progressStage = stage;
            event(new Action.BlockProgress(pos, stage));
        }
    }

    void stopProgress() {
        if (progressPos != null && progressStage >= 0) {
            add(eventTick(), new Action.BlockProgress(progressPos, -1));
        }
        progressPos = null;
        progressStage = -1;
    }

    void containerOpened(World world, Vec3i pos, Inventory inventory, boolean trackContents) {
        if (state != State.RECORDING) {
            return;
        }
        containerWorld = world;
        containerPos = pos;
        containerInventory = trackContents ? inventory : null;
        containerSnapshot = trackContents ? snapshot(inventory) : null;
        containerDirty = false;
        event(new Action.ContainerOpen(pos));
    }

    void containerChanged() {
        if (containerInventory != null) {
            containerDirty = true;
        }
    }

    void containerClosed() {
        if (containerPos == null) {
            return;
        }
        if (state == State.RECORDING) {
            diffContainer();
            event(new Action.ContainerClose(containerPos));
        }
        containerPos = null;
        containerWorld = null;
        containerInventory = null;
        containerSnapshot = null;
    }

    boolean isTrackingContainer(Inventory inventory) {
        return containerInventory != null && containerInventory.equals(inventory);
    }

    private void diffContainer() {
        containerDirty = false;
        if (containerInventory == null || containerSnapshot == null) {
            return;
        }
        ItemStack[] now = snapshot(containerInventory);
        int size = Math.min(now.length, containerSnapshot.length);
        for (int slot = 0; slot < size; slot++) {
            if (!sameItem(containerSnapshot[slot], now[slot])) {
                add(tick, new Action.ContainerSlot(containerPos, slot, Items.toBytes(containerSnapshot[slot]),
                        Items.toBytes(now[slot])));
            }
        }
        containerSnapshot = now;
    }

    private static ItemStack[] snapshot(Inventory inventory) {
        ItemStack[] contents = inventory.getContents();
        ItemStack[] copy = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            copy[i] = copy(contents[i]);
        }
        return copy;
    }

    // ------------------------------------------------------------------ journal

    /** Captures what changed since the last flush (main thread). */
    Journal.Chunk drainChunk() {
        FrameTrack frames = recording.frames();
        FrameTrack slice = new FrameTrack(Math.max(4, frames.size() - flushedFrames));
        for (int i = flushedFrames; i < frames.size(); i++) {
            slice.addFrom(frames, i, frames.tick(i), 0);
        }
        flushedFrames = frames.size();
        List<Recording.TimedAction> newActions = new ArrayList<>(unflushedActions);
        unflushedActions.clear();
        return new Journal.Chunk(new ArrayList<>(recording.worlds()), slice, newActions);
    }

    void finish() {
        stopProgress();
        containerClosed();
        watcher.clear();
    }

    @Override
    public String toString() {
        return "RecordingSession[" + recording.name() + ", " + playerName + ", " + state + ", tick " + tick + "]";
    }

    boolean sameWorld(World world) {
        return Objects.equals(containerWorld, world);
    }
}
