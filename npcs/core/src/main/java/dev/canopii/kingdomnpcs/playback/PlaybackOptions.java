package dev.canopii.kingdomnpcs.playback;

import dev.canopii.kingdomnpcs.npc.LiveNpc;

import java.util.UUID;
import java.util.function.Function;

/**
 * Settings for one playback.
 *
 * @param speed        playback speed (1 = recorded speed); timing of every frame and action scales with it
 * @param from         first recording tick to play
 * @param to           last recording tick to play, or -1 for the end
 * @param delay        server ticks to hold the first frame before starting (scene start offsets)
 * @param loop         start again at {@code from} after reaching the end
 * @param worldMode    how world-changing actions are executed
 * @param dx           translation applied to positions (frames and actions)
 * @param dy           translation applied to positions
 * @param dz           translation applied to positions
 * @param returnToIdle put the NPC back at its stored spot when playback ends
 * @param blockDrops   broken blocks drop their items (REAL mode)
 * @param actors       maps an entity UUID from recording time to an NPC playing that actor (scenes), or null
 */
public record PlaybackOptions(double speed, int from, int to, int delay, boolean loop, WorldMode worldMode,
                              double dx, double dy, double dz, boolean returnToIdle,
                              boolean blockDrops, Function<UUID, LiveNpc> actors) {

    public PlaybackOptions {
        if (!(speed > 0) || speed > 16) {
            throw new IllegalArgumentException("Speed must be between 0 and 16");
        }
        if (from < 0) {
            throw new IllegalArgumentException("Start tick must not be negative");
        }
        if (to >= 0 && to < from) {
            throw new IllegalArgumentException("End tick is before start tick");
        }
        if (delay < 0) {
            throw new IllegalArgumentException("Delay must not be negative");
        }
    }

    public static PlaybackOptions defaults() {
        return new PlaybackOptions(1.0, 0, -1, 0, false, WorldMode.REAL, 0, 0, 0, false, false, null);
    }

    public PlaybackOptions withSpeed(double value) {
        return new PlaybackOptions(value, from, to, delay, loop, worldMode, dx, dy, dz, returnToIdle, blockDrops, actors);
    }

    public PlaybackOptions withRange(int start, int end) {
        return new PlaybackOptions(speed, start, end, delay, loop, worldMode, dx, dy, dz, returnToIdle, blockDrops, actors);
    }

    public PlaybackOptions withDelay(int value) {
        return new PlaybackOptions(speed, from, to, value, loop, worldMode, dx, dy, dz, returnToIdle, blockDrops, actors);
    }

    public PlaybackOptions withLoop(boolean value) {
        return new PlaybackOptions(speed, from, to, delay, value, worldMode, dx, dy, dz, returnToIdle, blockDrops, actors);
    }

    public PlaybackOptions withWorldMode(WorldMode value) {
        return new PlaybackOptions(speed, from, to, delay, loop, value, dx, dy, dz, returnToIdle, blockDrops, actors);
    }

    public PlaybackOptions withOffset(double x, double y, double z) {
        return new PlaybackOptions(speed, from, to, delay, loop, worldMode, x, y, z, returnToIdle, blockDrops, actors);
    }


    public PlaybackOptions withReturnToIdle(boolean value) {
        return new PlaybackOptions(speed, from, to, delay, loop, worldMode, dx, dy, dz, value, blockDrops, actors);
    }

    public PlaybackOptions withBlockDrops(boolean value) {
        return new PlaybackOptions(speed, from, to, delay, loop, worldMode, dx, dy, dz, returnToIdle, value, actors);
    }

    public PlaybackOptions withActors(Function<UUID, LiveNpc> value) {
        return new PlaybackOptions(speed, from, to, delay, loop, worldMode, dx, dy, dz, returnToIdle, blockDrops, value);
    }

    /** Whole block offset used for block actions (fractional offsets are rounded). */
    public int blockDx() {
        return (int) Math.round(dx);
    }

    public int blockDy() {
        return (int) Math.round(dy);
    }

    public int blockDz() {
        return (int) Math.round(dz);
    }
}
