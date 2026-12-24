package dev.canopii.kingdomnpcs.scene;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.NpcManager;
import dev.canopii.kingdomnpcs.playback.PlaybackDriver;
import dev.canopii.kingdomnpcs.playback.PlaybackFootprint;
import dev.canopii.kingdomnpcs.playback.PlaybackManager;
import dev.canopii.kingdomnpcs.playback.PlaybackOptions;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.rollback.Journals;
import dev.canopii.kingdomnpcs.rollback.WorldJournal;
import dev.canopii.kingdomnpcs.storage.RecordingStore;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.TNTPrimed;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

/**
 * Runs scenes. All recordings of a scene are loaded first; then every track starts in the same
 * server tick, each holding its first frame until its offset. Because all drivers advance in the
 * same tick loop, tracks never drift apart, and pause/resume/stop apply to all of them at once.
 *
 * <p>Every run keeps a {@link WorldJournal}: what its NPCs, effects, explosions and fire change in
 * the world is put back when the run is stopped (or replayed, or looped). A run that reaches its
 * end stays "ended" with its changes in place, so the last shot stays visible until it is stopped.</p>
 */
public final class SceneManager {

    /** Config defaults for scenes. */
    public record Settings(boolean rollback, boolean hideOnStop, int areaMargin, boolean explosionDrops,
                           boolean bypassProtection) {
        public static Settings defaults() {
            return new Settings(true, true, 12, false, true);
        }
    }

    /** What stopping a scene did. */
    public record StopResult(String scene, boolean rolledBack, int blocks, int entities, int hidden) {
    }

    /** A scene being played. */
    public final class Run {
        private final Scene scene;
        private final Map<String, PlaybackDriver> drivers = new LinkedHashMap<>();
        private final List<Scene.Effect> effects;
        private final WorldJournal journal;
        private boolean paused;
        private boolean stopped;
        private boolean finished;
        private int tick;
        private int ended;
        private int nextEffect;

        private Run(Scene scene, WorldJournal journal) {
            this.scene = scene;
            this.journal = journal;
            this.effects = new ArrayList<>(scene.effects());
            this.effects.sort(Comparator.comparingInt(Scene.Effect::tick));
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

        /** True once every track and effect is done (the run stays until it is stopped). */
        public boolean finished() {
            return finished;
        }

        /** Blocks changed so far that a stop puts back. */
        public int changedBlocks() {
            return journal.blocks();
        }

        public void pause() {
            paused = true;
            drivers.values().forEach(PlaybackDriver::pause);
        }

        public void resume() {
            paused = false;
            drivers.values().forEach(PlaybackDriver::resume);
        }

        /** Stops the tracks; world changes and NPC visibility are left alone (see {@link SceneManager#stop}). */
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
            return !stopped && !finished;
        }

        private boolean done() {
            return ended >= drivers.size() && nextEffect >= effects.size() && tick > scene.lastEffectTick();
        }
    }

    private final NpcManager npcs;
    private final PlaybackManager playback;
    private final RecordingStore recordings;
    private final SceneStore store;
    private final Journals journals;
    private final PlaybackFootprint footprint;
    private final Executor mainThread;
    private final Logger logger;
    private final Map<String, Run> runs = new LinkedHashMap<>();
    private Settings settings = Settings.defaults();

    public SceneManager(NpcManager npcs, PlaybackManager playback, RecordingStore recordings, SceneStore store,
                        Journals journals, PlaybackFootprint footprint, Executor mainThread, Logger logger) {
        this.npcs = npcs;
        this.playback = playback;
        this.recordings = recordings;
        this.store = store;
        this.journals = journals;
        this.footprint = footprint;
        this.mainThread = mainThread;
        this.logger = logger;
    }

    public SceneStore store() {
        return store;
    }

    public Settings settings() {
        return settings;
    }

    public void settings(Settings settings) {
        this.settings = settings;
    }

    public Run run(String name) {
        return runs.get(name.toLowerCase(Locale.ROOT));
    }

    /** Running and ended (not yet stopped) scenes. */
    public Map<String, Run> runs() {
        return runs;
    }

    public boolean rollbackOf(Scene scene) {
        return scene.rollback() != null ? scene.rollback() : settings.rollback();
    }

    public boolean hideOnStopOf(Scene scene) {
        return scene.hideOnStop() != null ? scene.hideOnStop() : settings.hideOnStop();
    }

    /** Loads the scene's recordings and starts all tracks together. Completes on the main thread. */
    public CompletableFuture<Run> play(String name) {
        Scene scene = store.get(name);
        if (scene == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("No scene named " + name));
        }
        if (scene.empty()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Scene " + scene.name()
                    + " has no tracks or effects"));
        }
        for (Scene.Track track : scene.tracks()) {
            if (npcs.get(track.npc()) == null) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("Scene uses unknown NPC " + track.npc()));
            }
        }
        // Each recording once, even when a crowd plays it on a hundred NPCs.
        Map<String, CompletableFuture<Recording>> loads = new LinkedHashMap<>();
        for (Scene.Track track : scene.tracks()) {
            loads.computeIfAbsent(track.recording(), recordings::load);
        }
        CompletableFuture<Run> result = new CompletableFuture<>();
        CompletableFuture.allOf(loads.values().toArray(CompletableFuture[]::new)).whenCompleteAsync((ignored, error) -> {
            if (error != null) {
                result.completeExceptionally(error.getCause() != null ? error.getCause() : error);
                return;
            }
            try {
                Map<String, Recording> loaded = new HashMap<>();
                loads.forEach((key, future) -> loaded.put(key, future.join()));
                result.complete(start(scene, loaded));
            } catch (RuntimeException e) {
                result.completeExceptionally(e);
            }
        }, mainThread);
        return result;
    }

    private Run start(Scene scene, Map<String, Recording> loaded) {
        Run previous = runs.remove(scene.name());
        if (previous != null) {
            // Playing again (or looping) starts from the world as it was before the scene.
            end(previous, rollbackOf(scene), false);
        }
        WorldJournal journal = new WorldJournal(scene.name(), settings.areaMargin());
        journals.open(journal);
        Run run = new Run(scene, journal);
        runs.put(scene.name(), run);

        // Actors: the player who made a recording is played by that track's NPC, so recorded hits
        // between players become hits between NPCs. Normal tracks take precedence over crowds.
        Map<UUID, LiveNpc> actors = new HashMap<>();
        for (boolean crowds : new boolean[]{false, true}) {
            for (Scene.Track track : scene.tracks()) {
                if ((track.crowd() != null) != crowds) {
                    continue;
                }
                UUID author = loaded.get(track.recording()).authorId();
                LiveNpc npc = npcs.get(track.npc());
                if (author != null && npc != null) {
                    actors.putIfAbsent(author, npc);
                }
            }
        }
        boolean shown = false;
        for (Scene.Track track : scene.tracks()) {
            LiveNpc npc = npcs.get(track.npc());
            if (npc == null) {
                logger.warning("Scene " + scene.name() + ": NPC " + track.npc() + " no longer exists");
                continue;
            }
            shown |= npcs.setHidden(npc, false);
            PlaybackOptions options = PlaybackOptions.defaults().withSpeed(track.speed()).withDelay(track.offset())
                    .withWorldMode(track.worldMode()).withActors(actors::get)
                    .withOffset(track.dx(), track.dy(), track.dz());
            PlaybackDriver driver = playback.play(npc, loaded.get(track.recording()), options);
            run.drivers.put(npc.name(), driver);
            journals.attach(npc, driver, journal);
            driver.onStop((d, reason) -> run.ended++);
        }
        if (shown) {
            npcs.save();
        }
        for (Scene.Effect effect : run.effects) {
            World world = Bukkit.getWorld(effect.world());
            if (world != null) {
                journal.include(new Location(world, effect.x(), effect.y(), effect.z()), effectRadius(effect));
            }
        }
        return run;
    }

    private int effectRadius(Scene.Effect effect) {
        return switch (effect.type()) {
            case TNT, EXPLOSION -> (int) Math.ceil(effect.power() * 2) + 4;
            case FIRE, LIGHTNING -> 4;
        };
    }

    /** Called every tick before NPCs are ticked. */
    public void tick() {
        if (runs.isEmpty()) {
            return;
        }
        for (Run run : new ArrayList<>(runs.values())) {
            if (run.stopped || run.finished || run.paused) {
                continue;
            }
            while (run.nextEffect < run.effects.size() && run.effects.get(run.nextEffect).tick() <= run.tick) {
                fire(run, run.effects.get(run.nextEffect++));
            }
            run.tick++;
            if (run.done()) {
                run.finished = true;
                if (run.scene.loop()) {
                    play(run.scene.name()).exceptionally(e -> {
                        logger.warning("Could not loop scene " + run.scene.name() + ": " + e.getMessage());
                        return null;
                    });
                }
            }
        }
    }

    private void fire(Run run, Scene.Effect effect) {
        World world = Bukkit.getWorld(effect.world());
        if (world == null) {
            logger.warning("Scene " + run.scene.name() + ": world " + effect.world() + " of a " + effect.type().id()
                    + " effect is not loaded");
            return;
        }
        Location loc = new Location(world, effect.x(), effect.y(), effect.z());
        WorldJournal journal = run.journal;
        switch (effect.type()) {
            case TNT -> {
                TNTPrimed tnt = world.spawn(loc, TNTPrimed.class, spawned -> {
                    spawned.setFuseTicks(Math.max(1, effect.fuse()));
                    spawned.setYield(effect.power());
                    spawned.setIsIncendiary(effect.fire());
                    footprint.markEntity(spawned.getUniqueId());
                });
                journal.explosive(tnt);
                world.playSound(loc, org.bukkit.Sound.ENTITY_TNT_PRIMED, 1.0f, 1.0f);
            }
            case EXPLOSION -> journals.explode(journal,
                    () -> world.createExplosion(loc, effect.power(), effect.fire(), true));
            case FIRE -> {
                Block block = loc.getBlock();
                if (!block.getType().isAir()) {
                    block = block.getRelative(BlockFace.UP);
                }
                if (block.getType().isAir()) {
                    journal.record(block);
                    footprint.markBlock(world, block.getX(), block.getY(), block.getZ());
                    block.setType(Material.FIRE, true);
                }
            }
            case LIGHTNING -> world.strikeLightningEffect(loc);
        }
    }

    // ------------------------------------------------------------------ stopping

    /**
     * Stops a running or ended scene. {@code rollback} puts the world back as it was before the
     * scene; {@code hide} hides the scene's NPCs so the next scene can be set up.
     */
    public StopResult stop(String name, boolean rollback, boolean hide) {
        Run run = runs.remove(name.toLowerCase(Locale.ROOT));
        if (run == null) {
            return null;
        }
        return end(run, rollback, hide);
    }

    /** Stops a scene with its own (or the config's) rollback and hide settings. */
    public StopResult stop(String name) {
        Run run = run(name);
        if (run == null) {
            return null;
        }
        return stop(name, rollbackOf(run.scene), hideOnStopOf(run.scene));
    }

    private StopResult end(Run run, boolean rollback, boolean hide) {
        run.stop();
        int blocks = 0;
        int entities = 0;
        journals.close(run.journal);
        if (rollback) {
            WorldJournal.Result result = run.journal.rollback((world, pos) -> footprint.markBlock(world, pos[0], pos[1], pos[2]));
            blocks = result.blocks();
            entities = result.entities();
            if (blocks > 0 || entities > 0) {
                logger.info("Scene " + run.scene.name() + ": rolled back " + blocks + " block(s) and removed "
                        + entities + " entit" + (entities == 1 ? "y" : "ies"));
            }
        } else {
            run.journal.close();
        }
        int hidden = 0;
        if (hide) {
            for (String npcName : npcNames(run.scene)) {
                LiveNpc npc = npcs.get(npcName);
                if (npc != null && npcs.setHidden(npc, true)) {
                    hidden++;
                }
            }
            if (hidden > 0) {
                npcs.save();
            }
        }
        return new StopResult(run.scene.name(), rollback, blocks, entities, hidden);
    }

    private static Set<String> npcNames(Scene scene) {
        Set<String> names = new LinkedHashSet<>();
        scene.tracks().forEach(t -> names.add(t.npc()));
        return names;
    }

    /** Stops every scene with its own settings; returns what was done, per scene. */
    public List<StopResult> stopAll() {
        List<StopResult> results = new ArrayList<>();
        for (String name : new ArrayList<>(runs.keySet())) {
            StopResult result = stop(name);
            if (result != null) {
                results.add(result);
            }
        }
        return results;
    }

    /** Shutdown: puts the world back (where scenes roll back) without hiding NPCs. */
    public void shutdown() {
        for (Run run : new ArrayList<>(runs.values())) {
            end(run, rollbackOf(run.scene), false);
        }
        runs.clear();
    }

    /**
     * Switches scenes: stops {@code from} (or every other scene when null), rolling back and hiding
     * as configured, then plays {@code to}.
     */
    public CompletableFuture<Run> switchTo(String to, String from, List<StopResult> stopped) {
        Scene target = store.get(to);
        if (target == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("No scene named " + to));
        }
        if (from != null) {
            StopResult result = stop(from);
            if (result == null && store.get(from) == null) {
                return CompletableFuture.failedFuture(new IllegalArgumentException("No scene named " + from));
            }
            if (result != null) {
                stopped.add(result);
            }
        } else {
            for (String name : new ArrayList<>(runs.keySet())) {
                if (!name.equals(target.name())) {
                    StopResult result = stop(name);
                    if (result != null) {
                        stopped.add(result);
                    }
                }
            }
        }
        return play(target.name());
    }
}
