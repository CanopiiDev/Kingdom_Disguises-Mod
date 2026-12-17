package dev.canopii.kingdomnpcs.playback;

import dev.canopii.kingdomnpcs.npc.Items;
import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.npc.RenderState;
import dev.canopii.kingdomnpcs.recording.FrameFlags;
import dev.canopii.kingdomnpcs.recording.FrameSample;
import dev.canopii.kingdomnpcs.recording.FrameTrack;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.playback.PlaybackReport.Outcome;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Plays a recording on an NPC. Time advances by {@code speed} recording ticks per server tick;
 * positions and angles are interpolated between samples, and every action fires on the server tick
 * in which playback time reaches the action's tick, so relative timing is kept exactly at any
 * speed (to the resolution of one server tick).
 */
public final class PlaybackDriver implements NpcDriver {

    private final Recording recording;
    private final PlaybackOptions options;
    private final PlaybackReport report;
    private final WorldInteractor interactor;
    private final FrameSample sample = new FrameSample();
    private final int end;
    private final List<BiConsumer<PlaybackDriver, StopReason>> listeners = new ArrayList<>();
    private final List<World> worlds = new ArrayList<>();

    private double time;
    private int delay;
    private int actionCursor;
    private int lastFrameIndex = -1;
    private boolean started;
    private boolean paused;
    private boolean finished;
    private int loops;
    private boolean missingWorldReported;

    public PlaybackDriver(PlaybackServices services, LiveNpc npc, Recording recording, PlaybackOptions options) {
        this.recording = recording;
        this.options = options;
        this.report = new PlaybackReport(recording.name());
        this.interactor = new WorldInteractor(services, npc, options, report);
        int duration = recording.durationTicks();
        this.end = options.to() < 0 ? duration : Math.min(options.to(), duration);
        if (options.from() > end) {
            throw new IllegalArgumentException("Start tick " + options.from() + " is after the end (" + end + ")");
        }
        this.delay = options.delay();
        for (String name : recording.worlds()) {
            worlds.add(Bukkit.getWorld(name));
        }
    }

    public Recording recording() {
        return recording;
    }

    public PlaybackOptions options() {
        return options;
    }

    public PlaybackReport report() {
        return report;
    }

    /** Current position in recording ticks. */
    public double time() {
        return time;
    }

    public int endTick() {
        return end;
    }

    public boolean paused() {
        return paused;
    }

    public boolean finished() {
        return finished;
    }

    public void pause() {
        paused = true;
    }

    public void resume() {
        paused = false;
    }

    public void onStop(BiConsumer<PlaybackDriver, StopReason> listener) {
        listeners.add(listener);
    }

    // ------------------------------------------------------------------ ticking

    @Override
    public boolean tick(LiveNpc npc) {
        if (!started) {
            begin(npc);
            return true;
        }
        if (paused) {
            return true;
        }
        if (delay > 0) {
            delay--;
            return true;
        }
        double next = Math.min(end, time + options.speed());
        fireActions(next, npc);
        time = next;
        apply(npc);
        if (time >= end) {
            if (options.loop()) {
                loops++;
                interactor.cleanup();
                restart(npc);
                return true;
            }
            finished = true;
            return false;
        }
        return true;
    }

    private void begin(LiveNpc npc) {
        started = true;
        restart(npc);
    }

    private void restart(LiveNpc npc) {
        time = options.from();
        lastFrameIndex = -1;
        actionCursor = firstActionAtOrAfter(options.from());
        RenderState state = npc.state();
        EnumMap<NpcSlot, ItemStack> items = new EnumMap<>(NpcSlot.class);
        for (Map.Entry<NpcSlot, byte[]> entry : recording.equipmentAt(options.from()).entrySet()) {
            items.put(entry.getKey(), Items.fromBytes(entry.getValue()));
        }
        for (NpcSlot slot : NpcSlot.values()) {
            items.putIfAbsent(slot, ItemStack.empty());
        }
        state.setAllEquipment(items);
        state.sleepingPos = null;
        // Actions exactly at the start tick belong to this run.
        fireActions(options.from(), npc);
        apply(npc);
        state.forceSync = true;
    }

    private int firstActionAtOrAfter(int tick) {
        List<Recording.TimedAction> actions = recording.actions();
        int lo = 0;
        int hi = actions.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (actions.get(mid).tick() < tick) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private void fireActions(double upTo, LiveNpc npc) {
        List<Recording.TimedAction> actions = recording.actions();
        while (actionCursor < actions.size()) {
            Recording.TimedAction timed = actions.get(actionCursor);
            if (timed.tick() > upTo || timed.tick() > end) {
                break;
            }
            actionCursor++;
            interactor.execute(timed.tick(), timed.action());
        }
    }

    /** Writes the sampled frame into the NPC's render state. */
    private void apply(LiveNpc npc) {
        FrameTrack frames = recording.frames();
        if (!sample.sample(frames, time)) {
            return;
        }
        RenderState state = npc.state();
        World world = sample.world >= 0 && sample.world < worlds.size() ? worlds.get(sample.world) : null;
        if (world == null) {
            world = Bukkit.getWorld(recording.worldName(sample.world));
            if (world != null && sample.world < worlds.size()) {
                worlds.set(sample.world, world);
            }
        }
        if (world == null) {
            if (!missingWorldReported) {
                missingWorldReported = true;
                report.note(Outcome.MISSING_TARGET, (int) time, "world " + recording.worldName(sample.world)
                        + " is not loaded; the NPC waits where it is");
            }
            return;
        }
        boolean cut = lastFrameIndex < 0;
        if (!cut && sample.index != lastFrameIndex) {
            int from = Math.min(lastFrameIndex, sample.index) + 1;
            int to = Math.max(lastFrameIndex, sample.index);
            for (int i = from; i <= to && i < frames.size(); i++) {
                if (FrameFlags.has(frames.flags(i), FrameFlags.CUT) || frames.world(i) != frames.world(Math.max(0, i - 1))) {
                    cut = true;
                    break;
                }
            }
        }
        lastFrameIndex = sample.index;
        state.world = world;
        state.x = sample.x + options.dx();
        state.y = sample.y + options.dy();
        state.z = sample.z + options.dz();
        state.yaw = sample.yaw;
        state.headYaw = sample.yaw;
        state.pitch = sample.pitch;
        int flags = sample.flags;
        state.onGround = FrameFlags.has(flags, FrameFlags.ON_GROUND);
        state.sneaking = FrameFlags.has(flags, FrameFlags.SNEAKING);
        state.sprinting = FrameFlags.has(flags, FrameFlags.SPRINTING);
        state.swimming = FrameFlags.has(flags, FrameFlags.SWIMMING);
        state.gliding = FrameFlags.has(flags, FrameFlags.GLIDING);
        state.onFire = FrameFlags.has(flags, FrameFlags.ON_FIRE);
        state.invisible = FrameFlags.has(flags, FrameFlags.INVISIBLE);
        state.riding = FrameFlags.has(flags, FrameFlags.RIDING);
        NpcPose pose = NpcPose.byId(sample.pose);
        state.pose = pose == null ? NpcPose.STANDING : pose;
        if (state.pose != NpcPose.SLEEPING) {
            state.sleepingPos = null;
        }
        state.hand = sample.hand;
        if (cut) {
            state.forceSync = true;
        }
    }

    @Override
    public void stopped(LiveNpc npc, StopReason reason) {
        interactor.cleanup();
        // Clear any block-break overlay this NPC left behind.
        npc.state().hand = 0;
        if (reason != StopReason.REPLACED && reason != StopReason.REMOVED && options.returnToIdle()) {
            npc.resetToIdle();
        }
        for (BiConsumer<PlaybackDriver, StopReason> listener : List.copyOf(listeners)) {
            listener.accept(this, reason);
        }
    }

    @Override
    public String describe() {
        return "playing " + recording.name() + " " + (int) time + "/" + end
                + (paused ? " (paused)" : "") + (delay > 0 ? " (starts in " + delay + " ticks)" : "")
                + (options.speed() != 1.0 ? " x" + options.speed() : "") + (loops > 0 ? " loop " + loops : "");
    }
}
