package dev.canopii.kingdomnpcs.playback;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.canopii.kingdomnpcs.storage.AtomicFiles;
import dev.canopii.kingdomnpcs.storage.IoExecutor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Block changes a playback could not apply because their chunk was not loaded. They are applied, in
 * order, when the chunk loads, and survive restarts (pending-blocks.json).
 */
public final class PendingBlockChanges {

    public record Change(String world, int x, int y, int z, String data) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final IoExecutor io;
    private final PlaybackFootprint footprint;
    private final Logger logger;
    private final Map<String, List<Change>> byChunk = new LinkedHashMap<>();
    private boolean dirty;

    public PendingBlockChanges(Path file, IoExecutor io, PlaybackFootprint footprint, Logger logger) {
        this.file = file;
        this.io = io;
        this.footprint = footprint;
        this.logger = logger;
    }

    private static String key(String world, int chunkX, int chunkZ) {
        return world + ':' + chunkX + ':' + chunkZ;
    }

    public void load() {
        byChunk.clear();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            List<Change> list = GSON.fromJson(json, new TypeToken<List<Change>>() { }.getType());
            if (list != null) {
                list.forEach(this::addQuiet);
            }
        } catch (IOException | RuntimeException e) {
            logger.log(Level.WARNING, "Could not read " + file.getFileName() + "; pending block changes were lost", e);
        }
    }

    private void addQuiet(Change change) {
        byChunk.computeIfAbsent(key(change.world(), change.x() >> 4, change.z() >> 4), k -> new ArrayList<>())
                .add(change);
    }

    public void add(Change change) {
        addQuiet(change);
        dirty = true;
    }

    public int size() {
        return byChunk.values().stream().mapToInt(List::size).sum();
    }

    /** Applies the changes for a chunk that just loaded. */
    public int applyChunk(World world, int chunkX, int chunkZ) {
        List<Change> list = byChunk.remove(key(world.getName(), chunkX, chunkZ));
        if (list == null) {
            return 0;
        }
        int applied = 0;
        for (Change change : list) {
            try {
                BlockData data = Bukkit.createBlockData(change.data());
                world.getBlockAt(change.x(), change.y(), change.z()).setBlockData(data, false);
                footprint.markBlock(world, change.x(), change.y(), change.z());
                applied++;
            } catch (IllegalArgumentException e) {
                logger.warning("Skipping pending block change with invalid data " + change.data());
            }
        }
        dirty = true;
        return applied;
    }

    /** Applies changes for chunks that are loaded right now (startup). */
    public void applyLoaded() {
        for (String key : new ArrayList<>(byChunk.keySet())) {
            String[] parts = key.split(":");
            World world = Bukkit.getWorld(parts[0]);
            if (world == null) {
                continue;
            }
            int cx = Integer.parseInt(parts[1]);
            int cz = Integer.parseInt(parts[2]);
            if (world.isChunkLoaded(cx, cz)) {
                applyChunk(world, cx, cz);
            }
        }
    }

    public void saveIfDirty() {
        if (!dirty) {
            return;
        }
        dirty = false;
        List<Change> all = new ArrayList<>();
        byChunk.values().forEach(all::addAll);
        byte[] bytes = GSON.toJson(all).getBytes(StandardCharsets.UTF_8);
        io.run(() -> AtomicFiles.write(file, bytes, false));
    }

    public void saveNow() {
        dirty = false;
        List<Change> all = new ArrayList<>();
        byChunk.values().forEach(all::addAll);
        try {
            AtomicFiles.write(file, GSON.toJson(all).getBytes(StandardCharsets.UTF_8), false);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save pending block changes", e);
        }
    }

    Map<String, Integer> describe() {
        Map<String, Integer> map = new HashMap<>();
        byChunk.forEach((k, v) -> map.put(k, v.size()));
        return map;
    }
}
