package dev.canopii.kingdomnpcs.capture;

import dev.canopii.kingdomnpcs.playback.PlaybackFootprint;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.recording.codec.Journal;
import dev.canopii.kingdomnpcs.skin.SkinResolver;
import dev.canopii.kingdomnpcs.storage.RecordingStore;
import dev.canopii.kingdomnpcs.npc.NpcSkin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Starts, pauses, resumes and finishes recordings. Every active session is journaled to disk at a
 * fixed interval so a crash loses at most that interval; journals are converted back into
 * recordings on the next start ({@link RecordingStore#recoverJournals()}).
 */
public final class RecordingManager {

    private final RecordingStore store;
    private final PlaybackFootprint footprint;
    private final Logger logger;
    private final Map<UUID, RecordingSession> sessions = new HashMap<>();
    private Settings settings;

    public RecordingManager(RecordingStore store, PlaybackFootprint footprint, Settings settings, Logger logger) {
        this.store = store;
        this.footprint = footprint;
        this.settings = settings;
        this.logger = logger;
    }

    public void settings(Settings settings) {
        this.settings = settings;
    }

    public Settings settings() {
        return settings;
    }

    /**
     * @param journalInterval ticks between journal flushes
     * @param watchRadius     radius of the area watched for follow-up block changes
     * @param watchTicks      how long the area stays watched
     * @param maxTicks        maximum recording length
     * @param actionBar       show a recording indicator to the recorded player
     */
    public record Settings(int defaultInterval, int journalInterval, int watchRadius, int watchTicks, int maxTicks,
                           boolean actionBar, boolean recordBlocked) {
        public static Settings defaults() {
            return new Settings(1, 100, 2, 60, 20 * 60 * 60, true, true);
        }
    }

    public RecordingSession session(Player player) {
        return sessions.get(player.getUniqueId());
    }

    public RecordingSession session(UUID player) {
        return sessions.get(player);
    }

    public Collection<RecordingSession> sessions() {
        return List.copyOf(sessions.values());
    }

    public boolean isNameInUse(String name) {
        String key = RecordingStore.normalise(name);
        if (store.exists(key)) {
            return true;
        }
        for (RecordingSession session : sessions.values()) {
            if (session.recording().name().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Starts recording a player. */
    public RecordingSession start(Player player, String name, int interval, String notes) {
        if (sessions.containsKey(player.getUniqueId())) {
            throw new IllegalStateException(player.getName() + " is already being recorded");
        }
        String key = RecordingStore.normalise(name);
        if (!RecordingStore.validName(key)) {
            throw new IllegalArgumentException("Recording names may only contain a-z, 0-9, _ and - (max 48)");
        }
        if (isNameInUse(key)) {
            throw new IllegalArgumentException("A recording named " + key + " already exists");
        }
        Recording recording = new Recording(key);
        recording.author(player.getUniqueId(), player.getName());
        recording.minecraftVersion(Bukkit.getMinecraftVersion());
        recording.sampleInterval(interval <= 0 ? settings.defaultInterval() : interval);
        recording.notes(notes);
        NpcSkin skin = SkinResolver.fromOnlinePlayer(player);
        if (skin != null) {
            recording.skin(skin.value(), skin.signature());
        }
        String sessionId = key + "-" + Long.toString(System.currentTimeMillis(), 36);
        RecordingSession session = new RecordingSession(player, recording, sessionId, recording.sampleInterval(),
                settings.watchRadius(), settings.watchTicks(), footprint);
        sessions.put(player.getUniqueId(), session);
        Recording header = new Recording(key, new ArrayList<>(recording.worlds()),
                new java.util.EnumMap<>(recording.initialEquipment()), new dev.canopii.kingdomnpcs.recording.FrameTrack(),
                new ArrayList<>()).withMetaOf(recording);
        Path journalFile = store.journalFile(sessionId);
        store.io().run(() -> session.journal = Journal.create(journalFile, header));
        return session;
    }

    public void pause(Player player) {
        RecordingSession session = require(player);
        if (session.state() == RecordingSession.State.PAUSED) {
            throw new IllegalStateException("The recording is already paused");
        }
        session.pause();
    }

    public void resume(Player player) {
        RecordingSession session = require(player);
        if (session.state() == RecordingSession.State.RECORDING) {
            throw new IllegalStateException("The recording is not paused");
        }
        session.resume();
    }

    /** Stops and saves. The future completes with the saved recording. */
    public CompletableFuture<Recording> stop(UUID player) {
        RecordingSession session = sessions.remove(player);
        if (session == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Not recording"));
        }
        session.finish();
        Recording recording = session.recording();
        recording.sortActions();
        if (store.exists(recording.name())) {
            recording.name(recording.name() + "-" + Long.toString(System.currentTimeMillis(), 36));
        }
        Path journalFile = store.journalFile(session.sessionId());
        return store.save(recording).thenCompose(v -> store.io().run(() -> closeJournal(session, journalFile, true)))
                .thenApply(v -> recording);
    }

    /** Stops without saving. */
    public void cancel(UUID player) {
        RecordingSession session = sessions.remove(player);
        if (session == null) {
            throw new IllegalStateException("Not recording");
        }
        session.finish();
        Path journalFile = store.journalFile(session.sessionId());
        store.io().run(() -> closeJournal(session, journalFile, true));
    }

    private static void closeJournal(RecordingSession session, Path file, boolean delete) throws IOException {
        if (session.journal != null) {
            session.journal.close();
            session.journal = null;
        }
        if (delete) {
            Files.deleteIfExists(file);
        }
    }

    private RecordingSession require(Player player) {
        RecordingSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            throw new IllegalStateException("You are not recording");
        }
        return session;
    }

    // ------------------------------------------------------------------ ticking

    public void tick(long serverTick) {
        if (sessions.isEmpty()) {
            return;
        }
        List<UUID> finished = new ArrayList<>();
        for (RecordingSession session : sessions.values()) {
            Player player = Bukkit.getPlayer(session.playerId());
            if (player == null) {
                finished.add(session.playerId());
                continue;
            }
            session.tick(player);
            if (session.tick() >= settings.maxTicks()) {
                player.sendMessage(Component.text("Maximum recording length reached; recording saved.",
                        NamedTextColor.YELLOW));
                finished.add(session.playerId());
                continue;
            }
            if (serverTick % settings.journalInterval() == 0) {
                Journal.Chunk chunk = session.drainChunk();
                store.io().run(() -> {
                    if (session.journal != null) {
                        session.journal.append(chunk);
                    }
                });
            }
            if (settings.actionBar() && serverTick % 10 == 0) {
                int seconds = session.tick() / 20;
                boolean paused = session.state() == RecordingSession.State.PAUSED;
                player.sendActionBar(Component.text(paused ? "❚❚ PAUSED " : "● REC ",
                                paused ? NamedTextColor.YELLOW : NamedTextColor.RED)
                        .append(Component.text(session.recording().name() + "  "
                                + String.format("%d:%02d", seconds / 60, seconds % 60), NamedTextColor.WHITE)));
            }
        }
        for (UUID id : finished) {
            stop(id).whenComplete((recording, error) -> {
                if (error != null) {
                    logger.log(Level.SEVERE, "Could not save recording", error);
                } else {
                    logger.info("Saved recording " + recording.name() + " (" + recording.durationTicks() + " ticks)");
                }
            });
        }
    }

    /** Saves every active recording synchronously (plugin disable). */
    public void shutdown() {
        for (RecordingSession session : new ArrayList<>(sessions.values())) {
            sessions.remove(session.playerId());
            session.finish();
            Recording recording = session.recording();
            recording.sortActions();
            if (store.exists(recording.name())) {
                recording.name(recording.name() + "-" + Long.toString(System.currentTimeMillis(), 36));
            }
            recording.notes((recording.notes().isEmpty() ? "" : recording.notes() + " ")
                    + "[saved at server shutdown]");
            try {
                store.saveNow(recording);
                Path journalFile = store.journalFile(session.sessionId());
                store.io().run(() -> closeJournal(session, journalFile, true));
                logger.info("Saved in-progress recording " + recording.name() + " at shutdown");
            } catch (IOException e) {
                logger.log(Level.SEVERE, "Could not save recording " + recording.name()
                        + " at shutdown; its journal will be recovered on the next start", e);
            }
        }
    }
}
