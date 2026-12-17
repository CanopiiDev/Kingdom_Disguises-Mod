package dev.canopii.kingdomnpcs.capture;

import dev.canopii.kingdomnpcs.playback.PlaybackFootprint;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.Vec3i;
import org.bukkit.World;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Watches the blocks around a recorded player's interactions and records every change that follows
 * them: the other half of a door, a button popping back out, a lever powering a lamp, a cake being
 * eaten. Each watched block has a baseline (the last recorded state) and an expiry tick.
 */
final class BlockWatcher {

    private final Map<Vec3i, Watched> watched = new HashMap<>();
    private World world;

    /** Starts (or extends) watching a cube around {@code center}. Baselines are the current states. */
    void watch(World w, Vec3i center, int radius, int untilTick) {
        if (world != w) {
            watched.clear();
            world = w;
        }
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Vec3i pos = center.offset(dx, dy, dz);
                    Watched entry = watched.get(pos);
                    if (entry != null) {
                        entry.until = Math.max(entry.until, untilTick);
                    } else if (w.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                        watched.put(pos, new Watched(state(w, pos), untilTick));
                    }
                }
            }
        }
    }

    /** Sets the expected state of a block that a primary action (place/break) already recorded. */
    void expect(Vec3i pos, String state) {
        Watched entry = watched.get(pos);
        if (entry != null) {
            entry.baseline = state;
        }
    }

    /** Compares watched blocks with their baselines and reports changes. */
    void scan(int tick, PlaybackFootprint footprint, BiConsumer<Integer, Action> sink) {
        if (watched.isEmpty() || world == null) {
            return;
        }
        Iterator<Map.Entry<Vec3i, Watched>> it = watched.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Vec3i, Watched> entry = it.next();
            Vec3i pos = entry.getKey();
            Watched w = entry.getValue();
            if (!world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                it.remove();
                continue;
            }
            String now = state(world, pos);
            if (!now.equals(w.baseline)) {
                if (!footprint.isPlaybackBlock(world, pos.x(), pos.y(), pos.z())) {
                    sink.accept(tick, new Action.BlockChange(pos, w.baseline, now));
                }
                w.baseline = now;
            }
            if (tick >= w.until) {
                it.remove();
            }
        }
    }

    void clear() {
        watched.clear();
    }

    static String state(World world, Vec3i pos) {
        return world.getBlockAt(pos.x(), pos.y(), pos.z()).getBlockData().getAsString();
    }

    private static final class Watched {
        String baseline;
        int until;

        Watched(String baseline, int until) {
            this.baseline = baseline;
            this.until = until;
        }
    }
}
