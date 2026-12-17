package dev.canopii.kingdomnpcs.scene;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcManager;
import dev.canopii.kingdomnpcs.playback.PlaybackDriver;
import dev.canopii.kingdomnpcs.playback.PlaybackManager;
import dev.canopii.kingdomnpcs.playback.PlaybackOptions;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.storage.RecordingStore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

/**
 * Runs scenes. All recordings of a scene are loaded first; then every track starts in the same
 * server tick, each holding its first frame until its offset. Because all drivers advance in the
 * same tick loop, tracks never drift apart, and pause/resume/stop apply to all of them at once.
 */
public final class SceneManager {

    /** A scene being played. */
    public final class Run {
        private final Scene scene;
        private final Map<String, PlaybackDriver> drivers = new LinkedHashMap<>();
        private boolean paused;
        private boolean stopped;
        private int tick;
        private int ended;

        private Run(Scene scene) {
            this.scene = scene;
        }

        public Scene scene() {
            return scene;
        }

        public boolean paused() {
            return paused;
        }

        public int tick() {
            return tick;
        }

        public Map<String, PlaybackDriver> drivers() {
            return drivers;
        }

        public void pause() {
            paused = true;
            drivers.values().forEach(PlaybackDriver::pause);
        }

        public void resume() {
            paused = false;
            drivers.values().forEach(PlaybackDriver::resume);
        }

        public void stop() {
            stopped = true;
            for (String name : new ArrayList<>(drivers.keySet())) {
                LiveNpc npc = npcs.get(name);
                PlaybackDriver driver = drivers.get(name);
                if (npc != null && npc.driver() == driver) {
                    npc.stopDriver(NpcDriver.StopReason.STOPPED);
                }
            }
            drivers.clear();
        }

        public boolean running() {
            return !stopped && ended < drivers.size();
        }
    }

    private final NpcManager npcs;
    private final PlaybackManager playback;
    private final RecordingStore recordings;
    private final SceneStore store;
    private final Executor mainThread;
    private final Logger logger;
    private final Map<String, Run> runs = new HashMap<>();

    public SceneManager(NpcManager npcs, PlaybackManager playback, RecordingStore recordings, SceneStore store,
                        Executor mainThread, Logger logger) {
        this.npcs = npcs;
        this.playback = playback;
        this.recordings = recordings;
        this.store = store;
        this.mainThread = mainThread;
        this.logger = logger;
    }

    public SceneStore store() {
        return store;
    }

    public Run run(String name) {
        return runs.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    public Map<String, Run> runs() {
        return runs;
    }

    /** Loads the scene's recordings and starts all tracks together. Completes on the main thread. */
    public CompletableFuture<Run> play(String name) {
        Scene scene = store.get(name);
        if (scene == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("No scene named " + name));
        }
        if (scene.tracks().isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Scene " + scene.name() + " has no tracks"));
        }
        for (Scene.Track track : scene.tracks()) {
            if (npcs.get(track.npc()) == null) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("Scene uses unknown NPC " + track.npc()));
            }
        }
        List<CompletableFuture<Recording>> loads = new ArrayList<>();
        for (Scene.Track track : scene.tracks()) {
            loads.add(recordings.load(track.recording()));
        }
        CompletableFuture<Run> result = new CompletableFuture<>();
        CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).whenCompleteAsync((ignored, error) -> {
            if (error != null) {
                result.completeExceptionally(error.getCause() != null ? error.getCause() : error);
                return;
            }
            try {
                List<Recording> loaded = new ArrayList<>();
                loads.forEach(f -> loaded.add(f.join()));
                result.complete(start(scene, loaded));
            } catch (RuntimeException e) {
                result.completeExceptionally(e);
            }
        }, mainThread);
        return result;
    }

    private Run start(Scene scene, List<Recording> loaded) {
        Run previous = runs.remove(scene.name());
        if (previous != null) {
            previous.stop();
        }
        // Actors: the player who made a recording is played by that track's NPC, so recorded hits
        // between players become hits between NPCs.
        Map<UUID, LiveNpc> actors = new HashMap<>();
        for (int i = 0; i < scene.tracks().size(); i++) {
            UUID author = loaded.get(i).authorId();
            LiveNpc npc = npcs.get(scene.tracks().get(i).npc());
            if (author != null && npc != null) {
                actors.putIfAbsent(author, npc);
            }
        }
        Run run = new Run(scene);
        runs.put(scene.name(), run);
        for (int i = 0; i < scene.tracks().size(); i++) {
            Scene.Track track = scene.tracks().get(i);
            LiveNpc npc = npcs.get(track.npc());
            if (npc == null) {
                logger.warning("Scene " + scene.name() + ": NPC " + track.npc() + " no longer exists");
                continue;
            }
            PlaybackOptions options = PlaybackOptions.defaults().withSpeed(track.speed()).withDelay(track.offset())
                    .withWorldMode(track.worldMode()).withActors(actors::get);
            PlaybackDriver driver = playback.play(npc, loaded.get(i), options);
            run.drivers.put(npc.name(), driver);
            driver.onStop((d, reason) -> run.ended++);
        }
        return run;
    }

    /** Called every tick before NPCs are ticked. */
    public void tick() {
        if (runs.isEmpty()) {
            return;
        }
        for (Run run : new ArrayList<>(runs.values())) {
            if (!run.paused && !run.stopped) {
                run.tick++;
            }
            if (!run.running()) {
                runs.remove(run.scene.name());
                if (!run.stopped && run.scene.loop()) {
                    play(run.scene.name()).exceptionally(e -> {
                        logger.warning("Could not loop scene " + run.scene.name() + ": " + e.getMessage());
                        return null;
                    });
                }
            }
        }
    }

    public void stopAll() {
        runs.values().forEach(Run::stop);
        runs.clear();
    }
}
