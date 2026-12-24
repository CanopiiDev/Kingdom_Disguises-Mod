package dev.canopii.kingdomnpcs.rollback;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Remembers the original state of every block a scene changed (by NPCs, TNT, explosions, fire) and
 * the loose entities it created, so everything can be put back exactly when the scene stops. Only
 * the first state of each block is kept: that is the state before the scene. Main thread only.
 */
public final class WorldJournal {

    /** What a rollback did. */
    public record Result(int blocks, int entities) {
    }

    private record Key(UUID world, int x, int y, int z) {
    }

    private final String owner;
    private final int margin;
    private final Map<Key, BlockState> originals = new LinkedHashMap<>();
    private final Map<UUID, JournalArea> areas = new HashMap<>();
    private final Set<UUID> entities = new LinkedHashSet<>();
    private final Set<UUID> explosives = new HashSet<>();
    private boolean closed;

    /**
     * @param owner  what the journal belongs to (scene name), for messages
     * @param margin blocks around recorded changes that still belong to the scene
     */
    public WorldJournal(String owner, int margin) {
        this.owner = owner;
        this.margin = Math.max(0, margin);
    }

    public String owner() {
        return owner;
    }

    public boolean closed() {
        return closed;
    }

    /** Remembers the block's current state if this is the first change to it. */
    public boolean record(Block block) {
        if (closed) {
            return false;
        }
        Key key = new Key(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        if (originals.containsKey(key)) {
            return false;
        }
        originals.put(key, block.getState());
        area(block.getWorld()).include(block.getX(), block.getY(), block.getZ(), 0);
        return true;
    }

    /** Marks a region as belonging to the scene before anything changes there (effects). */
    public void include(Location location, int radius) {
        if (!closed && location.getWorld() != null) {
            area(location.getWorld()).include(location.getBlockX(), location.getBlockY(), location.getBlockZ(), radius);
        }
    }

    private JournalArea area(World world) {
        return areas.computeIfAbsent(world.getUID(), k -> new JournalArea());
    }

    /** True if the location is in the scene's area (changes so far, plus the margin). */
    public boolean covers(Location location) {
        if (closed || location.getWorld() == null) {
            return false;
        }
        JournalArea area = areas.get(location.getWorld().getUID());
        return area != null && area.contains(location.getX(), location.getY(), location.getZ(), margin);
    }

    /** A loose entity (item, arrow, falling block, primed TNT) to remove on rollback. */
    public void entity(Entity entity) {
        if (!closed && !(entity instanceof org.bukkit.entity.Player)) {
            entities.add(entity.getUniqueId());
            include(entity.getLocation(), 0);
        }
    }

    /** An explosive the scene set off: its explosion belongs to the scene wherever it lands. */
    public void explosive(Entity entity) {
        if (!closed) {
            explosives.add(entity.getUniqueId());
            entity(entity);
        }
    }

    public boolean isExplosive(UUID entity) {
        return !closed && explosives.contains(entity);
    }

    public int blocks() {
        return originals.size();
    }

    public int entityCount() {
        return entities.size();
    }

    /**
     * Removes the entities and puts every block back as it was before the scene. Blocks are set
     * without physics, so nothing falls, flows or pops off while the area is restored.
     *
     * @param restored called for each restored block (to mark it as a playback change)
     */
    public Result rollback(BiConsumer<World, int[]> restored) {
        int removed = 0;
        for (UUID id : entities) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null && entity.isValid()) {
                entity.remove();
                removed++;
            }
        }
        // Solid blocks first, so torches, doors and plants find their support when physics resumes.
        List<BlockState> solid = new ArrayList<>();
        List<BlockState> rest = new ArrayList<>();
        for (BlockState state : originals.values()) {
            (state.getType().isSolid() ? solid : rest).add(state);
        }
        int blocks = 0;
        for (List<BlockState> list : List.of(solid, rest)) {
            for (BlockState state : list) {
                World world = state.getWorld();
                if (Bukkit.getWorld(world.getUID()) == null) {
                    continue;
                }
                restored.accept(world, new int[]{state.getX(), state.getY(), state.getZ()});
                state.update(true, false);
                blocks++;
            }
        }
        close();
        return new Result(blocks, removed);
    }

    /** Forgets everything without restoring (the scene's changes are kept). */
    public void close() {
        closed = true;
        originals.clear();
        entities.clear();
        explosives.clear();
        areas.clear();
    }
}
