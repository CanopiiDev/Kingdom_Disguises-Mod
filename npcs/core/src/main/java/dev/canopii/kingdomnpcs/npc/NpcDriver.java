package dev.canopii.kingdomnpcs.npc;

/**
 * Something that animates an NPC tick by tick: recording playback, path movement, an animation.
 * An NPC has at most one main driver and any number of overlay drivers, which run after the main
 * driver and may adjust its output (e.g. a head shake on top of a walking recording).
 */
public interface NpcDriver {

    /**
     * Advances one tick and writes the NPC's {@link RenderState}.
     *
     * @return false when finished
     */
    boolean tick(LiveNpc npc);

    /** Called once when the driver stops for any reason. */
    default void stopped(LiveNpc npc, StopReason reason) {
    }

    /** Short description for status output. */
    String describe();

    enum StopReason {
        FINISHED,
        STOPPED,
        REPLACED,
        REMOVED
    }
}
