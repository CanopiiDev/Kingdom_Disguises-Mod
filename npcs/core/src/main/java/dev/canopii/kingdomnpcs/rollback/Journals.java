package dev.canopii.kingdomnpcs.rollback;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.playback.WorldWatch;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TNTPrimed;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The open journals (one per scene run) and which NPC playbacks write into them. Main thread only.
 */
public final class Journals implements WorldWatch {

    private record Attached(WorldJournal journal, NpcDriver driver) {
    }

    private final List<WorldJournal> open = new ArrayList<>();
    private final Map<LiveNpc, Attached> npcs = new IdentityHashMap<>();
    private WorldJournal exploding;

    public void open(WorldJournal journal) {
        if (!open.contains(journal)) {
            open.add(journal);
        }
    }

    public void close(WorldJournal journal) {
        open.remove(journal);
        npcs.values().removeIf(a -> a.journal() == journal);
    }

    /** World changes of this NPC's playback {@code driver} go into the journal. */
    public void attach(LiveNpc npc, NpcDriver driver, WorldJournal journal) {
        npcs.put(npc, new Attached(journal, driver));
    }

    public boolean isEmpty() {
        return open.isEmpty();
    }

    private WorldJournal journalOf(LiveNpc npc) {
        Attached attached = npcs.get(npc);
        if (attached == null || attached.journal().closed()) {
            return null;
        }
        // Only the scene's own playback: a later /knpc play on the same NPC is not part of the scene.
        return npc.driver() == attached.driver() ? attached.journal() : null;
    }

    @Override
    public void beforeChange(LiveNpc npc, Block block) {
        WorldJournal journal = journalOf(npc);
        if (journal != null) {
            journal.record(block);
        }
    }

    @Override
    public void spawned(LiveNpc npc, Entity entity) {
        WorldJournal journal = journalOf(npc);
        if (journal == null) {
            return;
        }
        if (entity instanceof TNTPrimed) {
            journal.explosive(entity);
        } else {
            journal.entity(entity);
        }
    }

    /** The open journal whose area contains the location, or null. */
    public WorldJournal covering(Location location) {
        for (WorldJournal journal : open) {
            if (journal.covers(location)) {
                return journal;
            }
        }
        return null;
    }

    /** The journal that set off this explosive entity, or null. */
    public WorldJournal ownerOf(UUID entity) {
        for (WorldJournal journal : open) {
            if (journal.isExplosive(entity)) {
                return journal;
            }
        }
        return null;
    }

    /** Runs an explosion the journal causes (a scene effect), so its events are attributed to it. */
    public void explode(WorldJournal journal, Runnable explosion) {
        WorldJournal previous = exploding;
        exploding = journal;
        try {
            explosion.run();
        } finally {
            exploding = previous;
        }
    }

    /** The journal whose explosion is happening right now, or null. */
    public WorldJournal exploding() {
        return exploding;
    }
}
