package dev.canopii.kingdomnpcs.playback;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;

/**
 * Told about every real world change a playback makes, just before it happens, so a scene can undo
 * them when it stops. Main thread only.
 */
public interface WorldWatch {

    WorldWatch NONE = new WorldWatch() {
        @Override
        public void beforeChange(LiveNpc npc, Block block) {
        }

        @Override
        public void spawned(LiveNpc npc, Entity entity) {
        }
    };

    /** The block (its type, state and contents) is about to be changed by the NPC's playback. */
    void beforeChange(LiveNpc npc, Block block);

    /** The NPC's playback spawned an entity (dropped item, projectile, primed TNT). */
    void spawned(LiveNpc npc, Entity entity);
}
