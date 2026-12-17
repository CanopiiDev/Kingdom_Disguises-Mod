package dev.canopii.kingdomnpcs.playback;

import org.bukkit.World;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers which blocks and entities were changed or created by playback, so a player recording
 * at the same time never records the NPCs' actions as their own. Main thread only (entity set is
 * concurrent for safety).
 */
public final class PlaybackFootprint {

    /** How long (ticks) a block changed by playback is ignored by recorders. */
    private static final int BLOCK_MEMORY = 60;

    private final Map<BlockKey, Long> blocks = new HashMap<>();
    private final Set<UUID> entities = ConcurrentHashMap.newKeySet();
    private long now;

    public void tick(long serverTick) {
        now = serverTick;
        if (serverTick % 20 == 0 && !blocks.isEmpty()) {
            Iterator<Map.Entry<BlockKey, Long>> it = blocks.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue() < now) {
                    it.remove();
                }
            }
        }
    }

    public void markBlock(World world, int x, int y, int z) {
        blocks.put(new BlockKey(world.getUID(), x, y, z), now + BLOCK_MEMORY);
    }

    public boolean isPlaybackBlock(World world, int x, int y, int z) {
        Long until = blocks.get(new BlockKey(world.getUID(), x, y, z));
        return until != null && until >= now;
    }

    public void markEntity(UUID entity) {
        entities.add(entity);
    }

    public void forgetEntity(UUID entity) {
        entities.remove(entity);
    }

    public boolean isPlaybackEntity(UUID entity) {
        return entities.contains(entity);
    }

    private record BlockKey(UUID world, int x, int y, int z) {
    }
}
