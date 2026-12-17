package dev.canopii.kingdomnpcs.editor;

import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.FrameFlags;
import dev.canopii.kingdomnpcs.recording.FrameSample;
import dev.canopii.kingdomnpcs.recording.FrameTrack;
import dev.canopii.kingdomnpcs.recording.Recording;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

/**
 * Timeline edits. Every operation is a pure function: the input recording is never changed and a
 * new recording is returned, which makes undo/redo a matter of keeping references. Frame and
 * action ticks are remapped with the same function, so motion and actions stay in sync.
 */
public final class RecordingEdits {

    private RecordingEdits() {
    }

    // ------------------------------------------------------------------ helpers

    private static void checkRange(Recording rec, int from, int to) {
        int duration = rec.durationTicks();
        if (from < 0 || to > duration || from >= to) {
            throw new IllegalArgumentException("Range " + from + ".." + to + " is outside 0.." + duration);
        }
    }

    /** Appends to {@code out} the state of {@code track} at {@code t} as a frame at {@code newTick}. */
    private static void addSampled(FrameTrack out, FrameTrack track, int t, int newTick, int extraFlags) {
        FrameSample s = new FrameSample();
        if (!s.sample(track, t)) {
            return;
        }
        out.add(newTick, s.x, s.y, s.z, s.yaw, s.pitch, s.bodyYaw, s.flags | extraFlags, s.pose, s.hand, s.world);
    }

    /** A copy of the track that has a frame exactly at each of the given ticks (inside the track). */
    static FrameTrack withFramesAt(FrameTrack track, int... ticks) {
        int[] sorted = ticks.clone();
        Arrays.sort(sorted);
        FrameTrack out = new FrameTrack(track.size() + sorted.length);
        int k = 0;
        for (int i = 0; i < track.size(); i++) {
            int t = track.tick(i);
            while (k < sorted.length && sorted[k] < t) {
                int at = sorted[k++];
                if (i > 0 && at > track.tick(i - 1) && (out.isEmpty() || at > out.lastTick())) {
                    addSampled(out, track, at, at, 0);
                }
            }
            while (k < sorted.length && sorted[k] == t) {
                k++;
            }
            out.addFrom(track, i, t, 0);
        }
        return out;
    }

    private static Recording build(Recording source, String name, FrameTrack frames, List<Recording.TimedAction> actions,
                                   Map<NpcSlot, byte[]> initial) {
        Recording rec = new Recording(name, new ArrayList<>(source.worlds()), new EnumMap<>(NpcSlot.class), frames,
                new ArrayList<>(actions));
        rec.initialEquipment().putAll(initial);
        rec.sortActions();
        return rec.withMetaOf(source);
    }

    private static Map<NpcSlot, byte[]> equipmentBefore(Recording rec, int tick) {
        return rec.equipmentAt(tick - 1);
    }

    /** Equip actions that turn equipment {@code from} into {@code to}. */
    private static List<Action> equipDiff(Map<NpcSlot, byte[]> from, Map<NpcSlot, byte[]> to) {
        List<Action> list = new ArrayList<>();
        for (NpcSlot slot : NpcSlot.values()) {
            byte[] a = from.getOrDefault(slot, new byte[0]);
            byte[] b = to.getOrDefault(slot, new byte[0]);
            if (!Arrays.equals(a, b)) {
                list.add(new Action.Equip(slot, b));
            }
        }
        return list;
    }

    // ------------------------------------------------------------------ operations

    /** Keeps only ticks {@code from..to}; the result starts at tick 0. */
    public static Recording trim(Recording rec, int from, int to, String name) {
        checkRange(rec, from, to);
        FrameTrack src = withFramesAt(rec.frames(), from, to);
        FrameTrack frames = new FrameTrack(src.size());
        if (src.isEmpty() || src.firstTick() > from) {
            addSampled(frames, src, from, 0, 0);
        }
        for (int i = 0; i < src.size(); i++) {
            int t = src.tick(i);
            if (t < from || t > to) {
                continue;
            }
            int nt = t - from;
            if (!frames.isEmpty() && nt <= frames.lastTick()) {
                continue;
            }
            frames.addFrom(src, i, nt, 0);
        }
        if (frames.size() > 0) {
            frames.setFlags(0, frames.flags(0) & ~FrameFlags.CUT);
        }
        List<Recording.TimedAction> actions = new ArrayList<>();
        for (Recording.TimedAction timed : rec.actions()) {
            if (timed.tick() >= from && timed.tick() <= to) {
                actions.add(new Recording.TimedAction(timed.tick() - from, timed.action()));
            }
        }
        return build(rec, name, frames, actions, equipmentBefore(rec, from));
    }

    /**
     * Removes ticks {@code from} (inclusive) to {@code to} (exclusive). Later content moves back; the
     * NPC jumps (cut) from the state at {@code from} to the state at {@code to}. Equipment changes
     * inside the removed part are kept as their net effect.
     */
    public static Recording cut(Recording rec, int from, int to, String name) {
        checkRange(rec, from, to);
        int length = to - from;
        FrameTrack src = withFramesAt(rec.frames(), to);
        FrameTrack frames = new FrameTrack(src.size());
        boolean first = true;
        for (int i = 0; i < src.size(); i++) {
            int t = src.tick(i);
            if (t < from) {
                frames.addFrom(src, i, t, 0);
            } else if (t >= to) {
                frames.addFrom(src, i, t - length, first && from > 0 ? FrameFlags.CUT : 0);
                first = false;
            }
        }
        List<Recording.TimedAction> actions = new ArrayList<>();
        for (Recording.TimedAction timed : rec.actions()) {
            if (timed.tick() < from) {
                actions.add(timed);
            } else if (timed.tick() >= to) {
                actions.add(new Recording.TimedAction(timed.tick() - length, timed.action()));
            }
        }
        for (Action equip : equipDiff(rec.equipmentAt(from - 1), rec.equipmentAt(to - 1))) {
            actions.add(new Recording.TimedAction(from, equip));
        }
        return build(rec, name, frames, actions, rec.initialEquipment());
    }

    /** Holds the state at {@code at} for {@code ticks} ticks; everything after moves later. */
    public static Recording insertPause(Recording rec, int at, int ticks, String name) {
        if (ticks <= 0 || ticks > 20 * 60 * 60) {
            throw new IllegalArgumentException("Pause length must be 1.." + (20 * 60 * 60) + " ticks");
        }
        if (at < 0 || at > rec.durationTicks()) {
            throw new IllegalArgumentException("Tick " + at + " is outside 0.." + rec.durationTicks());
        }
        FrameTrack src = withFramesAt(rec.frames(), at);
        FrameTrack frames = new FrameTrack(src.size() + 1);
        boolean held = false;
        for (int i = 0; i < src.size(); i++) {
            int t = src.tick(i);
            if (t <= at) {
                frames.addFrom(src, i, t, 0);
                continue;
            }
            if (!held) {
                addSampled(frames, src, at, at + ticks, 0);
                held = true;
            }
            frames.addFrom(src, i, t + ticks, 0);
        }
        if (!held && !src.isEmpty() && src.lastTick() <= at) {
            addSampled(frames, src, at, at + ticks, 0);
        }
        List<Recording.TimedAction> actions = new ArrayList<>();
        for (Recording.TimedAction timed : rec.actions()) {
            actions.add(timed.tick() <= at ? timed : new Recording.TimedAction(timed.tick() + ticks, timed.action()));
        }
        return build(rec, name, frames, actions, rec.initialEquipment());
    }

    /**
     * Changes the speed of ticks {@code from..to} by {@code factor} (2 = twice as fast). Ticks after
     * the range move so that nothing overlaps.
     */
    public static Recording speed(Recording rec, double factor, int from, int to, String name) {
        if (!(factor >= 0.05 && factor <= 20)) {
            throw new IllegalArgumentException("Speed factor must be between 0.05 and 20");
        }
        checkRange(rec, from, to);
        int newLength = Math.max(1, (int) Math.round((to - from) / factor));
        int shift = newLength - (to - from);
        IntUnaryOperator map = t -> {
            if (t < from) {
                return t;
            }
            if (t <= to) {
                return from + (int) Math.round((t - from) / factor);
            }
            return t + shift;
        };
        FrameTrack src = withFramesAt(rec.frames(), from, to);
        return remap(rec, src, map, name);
    }

    /** Remaps every frame and action tick with a non-decreasing function. */
    static Recording remap(Recording rec, FrameTrack src, IntUnaryOperator map, String name) {
        // Frames that land on the same tick collapse into the latest one; a cut among them is kept.
        int n = src.size();
        int[] keepIndex = new int[n];
        int[] keepTick = new int[n];
        int[] extra = new int[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            int nt = map.applyAsInt(src.tick(i));
            int cut = src.flags(i) & FrameFlags.CUT;
            if (count > 0 && nt <= keepTick[count - 1]) {
                keepIndex[count - 1] = i;
                extra[count - 1] |= cut;
                continue;
            }
            keepIndex[count] = i;
            keepTick[count] = nt;
            extra[count] = cut;
            count++;
        }
        FrameTrack frames = new FrameTrack(count);
        for (int k = 0; k < count; k++) {
            frames.addFrom(src, keepIndex[k], keepTick[k], k == 0 ? 0 : extra[k]);
        }
        List<Recording.TimedAction> actions = new ArrayList<>();
        for (Recording.TimedAction timed : rec.actions()) {
            actions.add(new Recording.TimedAction(map.applyAsInt(timed.tick()), timed.action()));
        }
        return build(rec, name, frames, actions, rec.initialEquipment());
    }

    /** Moves the actions in {@code from..to} (optionally only those matching {@code filter}) by {@code delta} ticks. */
    public static Recording shiftActions(Recording rec, int from, int to, int delta, Predicate<Action> filter,
                                         String name) {
        if (from < 0 || to < from) {
            throw new IllegalArgumentException("Invalid range " + from + ".." + to);
        }
        int duration = rec.durationTicks();
        List<Recording.TimedAction> actions = new ArrayList<>();
        int moved = 0;
        for (Recording.TimedAction timed : rec.actions()) {
            if (timed.tick() >= from && timed.tick() <= to && (filter == null || filter.test(timed.action()))) {
                int nt = Math.max(0, Math.min(duration, timed.tick() + delta));
                actions.add(new Recording.TimedAction(nt, timed.action()));
                moved++;
            } else {
                actions.add(timed);
            }
        }
        if (moved == 0) {
            throw new IllegalArgumentException("No actions in " + from + ".." + to);
        }
        return build(rec, name, rec.frames().copy(), actions, rec.initialEquipment());
    }

    /** Splits into two recordings at {@code at}: {@code 0..at} and {@code at..end}. */
    public static Recording[] split(Recording rec, int at, String firstName, String secondName) {
        int duration = rec.durationTicks();
        if (at <= 0 || at >= duration) {
            throw new IllegalArgumentException("Split tick must be between 1 and " + (duration - 1));
        }
        return new Recording[]{trim(rec, 0, at, firstName), trim(rec, at, duration, secondName)};
    }

    /**
     * Appends {@code b} after {@code a}, {@code gap} ticks after a's last tick (at least 1). The NPC
     * holds a's last state during the gap and then jumps (cut) to b's first state.
     */
    public static Recording append(Recording a, Recording b, int gap, String name) {
        if (gap < 1) {
            throw new IllegalArgumentException("Gap must be at least 1 tick");
        }
        Recording out = build(a, name, a.frames().copy(), a.actions(), a.initialEquipment());
        int offset = a.durationTicks() + gap;
        int[] worldMap = new int[b.worlds().size()];
        for (int i = 0; i < worldMap.length; i++) {
            worldMap[i] = out.worldIndex(b.worlds().get(i));
        }
        FrameTrack bf = b.frames();
        FrameTrack frames = out.frames();
        for (int i = 0; i < bf.size(); i++) {
            int world = bf.world(i) < worldMap.length ? worldMap[bf.world(i)] : 0;
            frames.add(bf.tick(i) + offset, bf.x(i), bf.y(i), bf.z(i), bf.yaw(i), bf.pitch(i), bf.bodyYaw(i),
                    bf.flags(i) | (i == 0 ? FrameFlags.CUT : 0), bf.pose(i), bf.hand(i), world);
        }
        for (Action equip : equipDiff(a.equipmentAt(a.durationTicks()), b.initialEquipment())) {
            out.addAction(offset, equip);
        }
        for (Recording.TimedAction timed : b.actions()) {
            out.addAction(timed.tick() + offset, timed.action());
        }
        return out;
    }

    /** Replaces ticks {@code from..to} of {@code rec} with all of {@code insert}. */
    public static Recording replace(Recording rec, int from, int to, Recording insert, String name) {
        checkRange(rec, from, to);
        Recording result = from == 0 ? insert.copy(name)
                : append(trim(rec, 0, from, name), insert, 1, name);
        if (from == 0) {
            result.withMetaOf(rec);
        }
        int duration = rec.durationTicks();
        if (to < duration) {
            result = append(result, trim(rec, to, duration, name), 1, name);
        }
        return result;
    }
}
