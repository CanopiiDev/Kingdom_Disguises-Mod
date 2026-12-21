package dev.canopii.kingdomnpcs;

import dev.canopii.kingdomnpcs.animation.Animations;
import dev.canopii.kingdomnpcs.capture.CaptureListener;
import dev.canopii.kingdomnpcs.capture.RecordingManager;
import dev.canopii.kingdomnpcs.command.KnpcCommand;
import dev.canopii.kingdomnpcs.editor.EditorManager;
import dev.canopii.kingdomnpcs.nms.NpcPackets;
import dev.canopii.kingdomnpcs.nms.PacketAdapters;
import dev.canopii.kingdomnpcs.npc.NpcManager;
import dev.canopii.kingdomnpcs.npc.NpcStore;
import dev.canopii.kingdomnpcs.playback.PendingBlockChanges;
import dev.canopii.kingdomnpcs.playback.PlaybackFootprint;
import dev.canopii.kingdomnpcs.playback.PlaybackItems;
import dev.canopii.kingdomnpcs.playback.PlaybackManager;
import dev.canopii.kingdomnpcs.playback.PlaybackServices;
import dev.canopii.kingdomnpcs.rollback.Journals;
import dev.canopii.kingdomnpcs.rollback.RollbackListener;
import dev.canopii.kingdomnpcs.scene.SceneManager;
import dev.canopii.kingdomnpcs.scene.SceneStore;
import dev.canopii.kingdomnpcs.sequence.SequenceManager;
import dev.canopii.kingdomnpcs.skin.SkinResolver;
import dev.canopii.kingdomnpcs.storage.IoExecutor;
import dev.canopii.kingdomnpcs.storage.RecordingStore;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import dev.canopii.kingdomopname.api.KingdomModule;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.logging.Level;

/** The NPC module (formerly KingdomNPCs): packet NPCs with motion capture, playback, editing, scenes and sequences. */
public final class KingdomNPCsPlugin extends KingdomModule {

    private PluginSettings settings;
    private IoExecutor io;
    private NpcPackets packets;
    private NpcManager npcs;
    private RecordingStore recordings;
    private RecordingManager recorder;
    private PlaybackFootprint footprint;
    private PlaybackManager playback;
    private EditorManager editor;
    private SceneManager scenes;
    private Journals journals;
    private SequenceManager sequences;
    private Animations animations;
    private SkinResolver skins;
    private boolean enabled;

    @Override
    public void onEnable() {
        try {
            packets = PacketAdapters.load(host(), Bukkit.getMinecraftVersion());
        } catch (RuntimeException e) {
            throw new IllegalStateException("NPCs do not support Minecraft " + Bukkit.getMinecraftVersion()
                    + " (supported: 1.21.4 and 26.2): " + e.getMessage(), e);
        }
        saveDefaultConfig();
        saveIfMissing("sequences.yml");
        saveIfMissing("animations.yml");
        settings = PluginSettings.load(getConfig(), getLogger());

        Path data = getDataFolder().toPath();
        io = new IoExecutor(getLogger());
        Executor mainThread = task -> {
            if (Bukkit.isPrimaryThread()) {
                task.run();
            } else {
                Bukkit.getScheduler().runTask(host(), task);
            }
        };

        footprint = new PlaybackFootprint();
        recordings = new RecordingStore(data.resolve("recordings"), io, getLogger());
        io.run(() -> {
            recordings.scan();
            List<String> recovered = recordings.recoverJournals();
            for (String name : recovered) {
                getLogger().warning("Recovered interrupted recording as '" + name + "'");
            }
        });

        npcs = new NpcManager(packets, settings.npc(), new NpcStore(data.resolve("npcs.json"), io, getLogger()), getLogger());
        npcs.loadAll();
        skins = new SkinResolver(data.resolve(settings.kdisSkinsFile()).normalize(), recordings::load);

        PendingBlockChanges pending = new PendingBlockChanges(data.resolve("pending-blocks.json"), io, footprint, getLogger());
        pending.load();
        pending.applyLoaded();
        PlaybackItems items = new PlaybackItems(host(), footprint);
        journals = new Journals();
        PlaybackServices services = new PlaybackServices(packets, footprint, items, pending,
                (npc, label) -> getLogger().fine("NPC " + npc.name() + " passed marker " + label), getLogger(), journals);
        playback = new PlaybackManager(services);
        editor = new EditorManager(npcs, playback);

        SceneStore sceneStore = new SceneStore(data.resolve("scenes.yml"), io, getLogger());
        sceneStore.load();
        scenes = new SceneManager(npcs, playback, recordings, sceneStore, journals, footprint, mainThread, getLogger());
        scenes.settings(settings.scenes());

        animations = new Animations(settings.npc().sitHeightOffset());
        sequences = new SequenceManager(npcs, playback, recordings, scenes, animations, settings.sequences(), getLogger());
        loadSequences();

        recorder = new RecordingManager(recordings, footprint, settings.recording(), getLogger());

        registerEvents(new CaptureListener(recorder, footprint, getLogger()));
        registerEvents(new NpcListener(this));
        registerEvents(new RollbackListener(journals, () -> new RollbackListener.Settings(
                settings.scenes().bypassProtection(), settings.scenes().explosionDrops())));
        if (Bukkit.getPluginManager().getPlugin("WorldGuard") != null) {
            getLogger().info("WorldGuard found: recordings keep block actions it blocks ("
                    + (settings.recording().recordBlocked() ? "on" : "off") + "), scene explosions "
                    + (settings.scenes().bypassProtection() ? "go through protected regions" : "follow its flags")
                    + " and are rolled back");
        }

        KnpcCommand command = new KnpcCommand(this, mainThread);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("knpc", "KingdomNPCs: NPCs, recordings, playback, scenes and sequences",
                        List.of("kingdomnpcs", "npc"), command));

        Bukkit.getScheduler().runTaskTimer(host(), this::tick, 1L, 1L);
        enabled = true;
        getLogger().info("Enabled for Minecraft " + Bukkit.getMinecraftVersion() + " (" + packets.id()
                + " adapter), " + npcs.names().size() + " NPC(s)");
    }

    private void saveIfMissing(String resource) {
        saveResource(resource, false);
    }

    /** Loads sequences.yml and animations.yml; returns the problems found. */
    public List<String> loadSequences() {
        List<String> problems = sequences.load(getDataFolder().toPath().resolve("sequences.yml"),
                getDataFolder().toPath().resolve("animations.yml"));
        problems.forEach(p -> getLogger().warning(p));
        return problems;
    }

    /** Reloads config.yml, sequences, animations and scenes. */
    public List<String> reload() {
        reloadConfig();
        settings = PluginSettings.load(getConfig(), getLogger());
        npcs.settings(settings.npc());
        recorder.settings(settings.recording());
        sequences.settings(settings.sequences());
        scenes.settings(settings.scenes());
        animations.sitOffset(settings.npc().sitHeightOffset());
        scenes.store().load();
        npcs.refreshVisibility();
        return loadSequences();
    }

    private void tick() {
        long tick = Bukkit.getCurrentTick();
        try {
            footprint.tick(tick);
            scenes.tick();
            sequences.tick();
            npcs.tick();
            recorder.tick(tick);
            playback.tick();
            editor.tick();
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "NPC tick failed", e);
        }
    }

    @Override
    public void onDisable() {
        if (!enabled) {
            return;
        }
        enabled = false;
        try {
            recorder.shutdown();
        } catch (RuntimeException e) {
            getLogger().log(Level.SEVERE, "Could not save active recordings", e);
        }
        sequences.stopAll();
        scenes.shutdown();
        editor.shutdown();
        npcs.saveNow();
        npcs.shutdown();
        playback.shutdown();
        io.shutdown(15);
    }

    // ------------------------------------------------------------------ accessors

    public PluginSettings settings() {
        return settings;
    }

    public NpcManager npcs() {
        return npcs;
    }

    public RecordingStore recordings() {
        return recordings;
    }

    public RecordingManager recorder() {
        return recorder;
    }

    public PlaybackManager playback() {
        return playback;
    }

    public EditorManager editor() {
        return editor;
    }

    public SceneManager scenes() {
        return scenes;
    }

    public SequenceManager sequences() {
        return sequences;
    }

    public Animations animations() {
        return animations;
    }

    public SkinResolver skins() {
        return skins;
    }

    public NpcPackets packets() {
        return packets;
    }
}
