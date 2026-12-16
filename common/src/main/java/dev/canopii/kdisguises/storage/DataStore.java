package dev.canopii.kdisguises.storage;

import com.google.gson.reflect.TypeToken;
import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinGroup;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * In-memory state backed by JSON files. All values are immutable records, so reads are safe from
 * any thread; writes are debounced and performed on a dedicated I/O thread.
 */
public final class DataStore {

    /** Data sets that are saved independently. */
    public enum Kind {
        SKINS("skins.json"),
        GROUPS("groups.json"),
        PRESETS("presets.json"),
        DISGUISES("disguises.json");

        private final String fileName;

        Kind(String fileName) {
            this.fileName = fileName;
        }
    }

    private static final Type SKIN_LIST = new TypeToken<List<SavedSkin>>() { }.getType();
    private static final Type GROUP_LIST = new TypeToken<List<SkinGroup>>() { }.getType();
    private static final Type PRESET_LIST = new TypeToken<List<DisguisePreset>>() { }.getType();
    private static final Type DISGUISE_LIST = new TypeToken<List<ActiveDisguise>>() { }.getType();

    private final Path directory;
    private final Logger logger;
    private final ScheduledExecutorService io;
    private volatile Duration saveDelay;
    private volatile boolean keepBackups;

    private final Map<String, SavedSkin> skins = new ConcurrentHashMap<>();
    private final Map<String, SkinGroup> groups = new ConcurrentHashMap<>();
    private final Map<String, DisguisePreset> presets = new ConcurrentHashMap<>();
    private final Map<UUID, ActiveDisguise> disguises = new ConcurrentHashMap<>();
    private final Set<Kind> pending = EnumSet.noneOf(Kind.class);

    public DataStore(Path directory, Duration saveDelay, boolean keepBackups, Logger logger) {
        this.directory = directory;
        this.saveDelay = saveDelay;
        this.keepBackups = keepBackups;
        this.logger = logger;
        this.io = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "KDisguises-Storage");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void reconfigure(Duration saveDelay, boolean keepBackups) {
        this.saveDelay = saveDelay;
        this.keepBackups = keepBackups;
    }

    /** Loads every data set synchronously. Corrupt files are logged and skipped. */
    public void load() {
        skins.clear();
        groups.clear();
        presets.clear();
        disguises.clear();
        List<SavedSkin> loadedSkins = readList(Kind.SKINS, SKIN_LIST);
        loadedSkins.forEach(s -> skins.put(s.id(), s));
        List<SkinGroup> loadedGroups = readList(Kind.GROUPS, GROUP_LIST);
        loadedGroups.forEach(g -> groups.put(g.id(), g));
        List<DisguisePreset> loadedPresets = readList(Kind.PRESETS, PRESET_LIST);
        loadedPresets.forEach(p -> presets.put(p.id(), p));
        List<ActiveDisguise> loadedDisguises = readList(Kind.DISGUISES, DISGUISE_LIST);
        loadedDisguises.forEach(d -> disguises.put(d.target(), d));
        logger.info("Loaded " + skins.size() + " skins, " + groups.size() + " groups, " + presets.size()
                + " presets and " + disguises.size() + " stored disguises.");
    }

    private <T> List<T> readList(Kind kind, Type type) {
        try {
            List<T> list = JsonFiles.read(directory.resolve(kind.fileName), type);
            if (list == null) {
                return List.of();
            }
            list.removeIf(java.util.Objects::isNull);
            return list;
        } catch (IOException | RuntimeException e) {
            logger.log(Level.SEVERE, "Could not read " + kind.fileName + "; starting with an empty data set. "
                    + "The file has not been overwritten yet - fix or remove it before changing data.", e);
            return List.of();
        }
    }

    // ------------------------------------------------------------------ skins

    public Optional<SavedSkin> skin(String id) {
        return Optional.ofNullable(skins.get(id));
    }

    public List<SavedSkin> skins() {
        List<SavedSkin> list = new ArrayList<>(skins.values());
        list.sort(Comparator.comparing(SavedSkin::id));
        return list;
    }

    public void putSkin(SavedSkin skin) {
        skins.put(skin.id(), skin);
        markDirty(Kind.SKINS);
    }

    /** Removes a skin and every group reference to it. */
    public Optional<SavedSkin> removeSkin(String id) {
        SavedSkin removed = skins.remove(id);
        if (removed != null) {
            markDirty(Kind.SKINS);
            boolean groupsChanged = false;
            for (SkinGroup group : List.copyOf(groups.values())) {
                if (group.contains(id)) {
                    groups.put(group.id(), group.withoutSkin(id));
                    groupsChanged = true;
                }
            }
            if (groupsChanged) {
                markDirty(Kind.GROUPS);
            }
        }
        return Optional.ofNullable(removed);
    }

    // ------------------------------------------------------------------ groups

    public Optional<SkinGroup> group(String id) {
        return Optional.ofNullable(groups.get(id));
    }

    public List<SkinGroup> groups() {
        List<SkinGroup> list = new ArrayList<>(groups.values());
        list.sort(Comparator.comparing(SkinGroup::id));
        return list;
    }

    public void putGroup(SkinGroup group) {
        groups.put(group.id(), group);
        markDirty(Kind.GROUPS);
    }

    public Optional<SkinGroup> removeGroup(String id) {
        SkinGroup removed = groups.remove(id);
        if (removed != null) {
            markDirty(Kind.GROUPS);
        }
        return Optional.ofNullable(removed);
    }

    // ------------------------------------------------------------------ presets

    public Optional<DisguisePreset> preset(String id) {
        return Optional.ofNullable(presets.get(id));
    }

    public List<DisguisePreset> presets() {
        List<DisguisePreset> list = new ArrayList<>(presets.values());
        list.sort(Comparator.comparing(DisguisePreset::id));
        return list;
    }

    public void putPreset(DisguisePreset preset) {
        presets.put(preset.id(), preset);
        markDirty(Kind.PRESETS);
    }

    public Optional<DisguisePreset> removePreset(String id) {
        DisguisePreset removed = presets.remove(id);
        if (removed != null) {
            markDirty(Kind.PRESETS);
        }
        return Optional.ofNullable(removed);
    }

    // ------------------------------------------------------------------ stored disguises

    public Optional<ActiveDisguise> storedDisguise(UUID player) {
        return Optional.ofNullable(disguises.get(player));
    }

    public Collection<ActiveDisguise> storedDisguises() {
        return List.copyOf(disguises.values());
    }

    public void putDisguise(ActiveDisguise disguise) {
        disguises.put(disguise.target(), disguise);
        markDirty(Kind.DISGUISES);
    }

    public void removeDisguise(UUID player) {
        if (disguises.remove(player) != null) {
            markDirty(Kind.DISGUISES);
        }
    }

    public void clearDisguises() {
        if (!disguises.isEmpty()) {
            disguises.clear();
            markDirty(Kind.DISGUISES);
        }
    }

    // ------------------------------------------------------------------ persistence

    public void markDirty(Kind kind) {
        boolean schedule;
        synchronized (pending) {
            schedule = pending.isEmpty();
            pending.add(kind);
        }
        if (schedule && !io.isShutdown()) {
            io.schedule(this::flushPending, saveDelay.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    private void flushPending() {
        Set<Kind> kinds;
        synchronized (pending) {
            kinds = EnumSet.copyOf(pending.isEmpty() ? EnumSet.noneOf(Kind.class) : pending);
            pending.clear();
        }
        for (Kind kind : kinds) {
            write(kind);
        }
    }

    private synchronized void write(Kind kind) {
        Object data = switch (kind) {
            case SKINS -> skins();
            case GROUPS -> groups();
            case PRESETS -> presets();
            case DISGUISES -> new ArrayList<>(disguises.values());
        };
        try {
            JsonFiles.write(directory.resolve(kind.fileName), data, keepBackups);
        } catch (IOException | RuntimeException e) {
            logger.log(Level.SEVERE, "Could not save " + kind.fileName, e);
        }
    }

    /** Writes everything that is pending and stops the I/O thread. Blocks until done. */
    public void shutdown() {
        io.shutdown();
        try {
            if (!io.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.warning("Storage thread did not stop in time.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        flushPending();
    }

    /** Writes pending changes now on the calling thread (used before reloads). */
    public void flushNow() {
        flushPending();
    }

    public Path directory() {
        return directory;
    }
}
