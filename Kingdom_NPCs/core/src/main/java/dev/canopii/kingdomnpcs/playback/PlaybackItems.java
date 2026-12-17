package dev.canopii.kingdomnpcs.playback;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Items and projectiles spawned by playback. Items are linked to the UUID the original drop had at
 * recording time, so an NPC can pick up an item that another NPC dropped in the same scene.
 * Playback items are tagged and cannot be picked up by players or mobs.
 */
public final class PlaybackItems {

    private final NamespacedKey tag;
    private final PlaybackFootprint footprint;
    private final Map<UUID, UUID> byOriginal = new HashMap<>();

    public PlaybackItems(Plugin plugin, PlaybackFootprint footprint) {
        this.tag = new NamespacedKey(plugin, "playback");
        this.footprint = footprint;
    }

    public NamespacedKey tag() {
        return tag;
    }

    /** Marks a spawned entity as playback-owned. */
    public void adopt(Entity entity, UUID originalId) {
        entity.getPersistentDataContainer().set(tag, PersistentDataType.STRING,
                originalId == null ? "" : originalId.toString());
        footprint.markEntity(entity.getUniqueId());
        if (originalId != null) {
            byOriginal.put(originalId, entity.getUniqueId());
        }
    }

    public boolean isPlaybackEntity(Entity entity) {
        return footprint.isPlaybackEntity(entity.getUniqueId())
                || entity.getPersistentDataContainer().has(tag, PersistentDataType.STRING);
    }

    /** The live item spawned for the drop that had {@code originalId} at recording time. */
    public Item find(UUID originalId) {
        UUID live = byOriginal.get(originalId);
        if (live == null) {
            return null;
        }
        Entity entity = Bukkit.getEntity(live);
        if (entity instanceof Item item && item.isValid()) {
            return item;
        }
        byOriginal.remove(originalId);
        return null;
    }

    public void forget(Entity entity) {
        footprint.forgetEntity(entity.getUniqueId());
        byOriginal.values().remove(entity.getUniqueId());
    }

    /** Drops links to entities that no longer exist. */
    public void prune() {
        Iterator<Map.Entry<UUID, UUID>> it = byOriginal.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, UUID> entry = it.next();
            Entity entity = Bukkit.getEntity(entry.getValue());
            if (entity == null || !entity.isValid()) {
                footprint.forgetEntity(entry.getValue());
                it.remove();
            }
        }
    }
}
