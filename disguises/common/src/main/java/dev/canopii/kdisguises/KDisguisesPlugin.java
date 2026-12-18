package dev.canopii.kdisguises;

import dev.canopii.kdisguises.command.DisguiseActions;
import dev.canopii.kdisguises.command.KdisCommand;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.config.PluginConfig;
import dev.canopii.kdisguises.disguise.DisguiseService;
import dev.canopii.kdisguises.disguise.NametagService;
import dev.canopii.kdisguises.disguise.OverrideRegistry;
import dev.canopii.kdisguises.gui.ChatPrompts;
import dev.canopii.kdisguises.gui.MenuListener;
import dev.canopii.kdisguises.listener.DisguiseListener;
import dev.canopii.kdisguises.mob.MobModels;
import dev.canopii.kdisguises.mob.MobResolver;
import dev.canopii.kdisguises.mob.MythicMobModels;
import dev.canopii.kdisguises.mob.modelengine.ModelEngineModels;
import dev.canopii.kdisguises.mob.mythic.MythicMobsModels;
import dev.canopii.kdisguises.nms.VersionAdapter;
import dev.canopii.kdisguises.nms.VersionAdapters;
import dev.canopii.kdisguises.preset.LibraryService;
import dev.canopii.kdisguises.preset.PresetService;
import dev.canopii.kdisguises.skin.SkinService;
import dev.canopii.kdisguises.storage.DataStore;
import dev.canopii.kdisguises.util.Cooldowns;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import dev.canopii.kingdomopname.api.KingdomModule;
import org.bukkit.scheduler.BukkitTask;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The disguises module (formerly the KDisguises plugin). Wires the services together and owns their lifecycle.
 */
public final class KDisguisesPlugin extends KingdomModule {

    private final Messages messages = new Messages();
    private final Cooldowns cooldowns = new Cooldowns();
    private final Executor mainThread = task -> {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (isEnabled()) {
            Bukkit.getScheduler().runTask(host(), task);
        }
    };

    private volatile PluginConfig config;
    private DataStore store;
    private volatile SkinService skins;
    private OverrideRegistry registry;
    private NametagService nametags;
    private VersionAdapter adapter;
    private DisguiseService disguises;
    private LibraryService library;
    private PresetService presets;
    private ChatPrompts prompts;
    private DisguiseActions actions;
    private BukkitTask nametagSync;
    private MobResolver mobs;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();
        config = PluginConfig.load(getConfig(), getPluginMeta().getVersion(), getLogger());
        messages.load(this);

        Path dataFolder = getDataFolder().toPath();
        store = new DataStore(dataFolder.resolve(config.storage().directory()), config.storage().saveDelay(),
                config.storage().keepBackups(), getLogger());
        store.load();
        if (!config.disguise().persistAcrossRestart()) {
            store.clearDisguises();
        }

        skins = new SkinService(config, dataFolder, getLogger());
        registry = new OverrideRegistry(config.disguise().showToSelf());
        nametags = new NametagService(config.nametag().collision());
        adapter = VersionAdapters.load(host(), registry, Bukkit.getMinecraftVersion(), config.versionAdapter(), getLogger());
        getLogger().info("Using version adapter '" + adapter.id() + "' for Minecraft " + Bukkit.getMinecraftVersion() + ".");

        mobs = new MobResolver(loadMobModels(), loadMythicModels());
        disguises = new DisguiseService(host(), this::config, store, registry, nametags, adapter, this::skins, mainThread,
                mobs.models());
        library = new LibraryService(store, () -> config.limits().maxSkinsPerPlayer(), () -> config.limits().maxGroups());
        presets = new PresetService(store, () -> config.limits().maxPresetsPerPlayer());
        prompts = new ChatPrompts(this);
        actions = new DisguiseActions(this);

        registerEvents(new DisguiseListener(this));
        registerEvents(new MenuListener());
        registerEvents(prompts);

        KdisCommand command = new KdisCommand(this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(command.build(), "Manage disguises, skins and presets",
                        List.of("kdisguise", "kdisguises")));

        disguises.restoreOnline();
        scheduleNametagSync();
    }

    @Override
    public void onDisable() {
        if (nametagSync != null) {
            nametagSync.cancel();
        }
        if (prompts != null) {
            prompts.clear();
        }
        MenuListener.closeAll();
        if (disguises != null) {
            disguises.shutdown();
        }
        if (store != null) {
            store.shutdown();
        }
        if (skins != null) {
            skins.shutdown();
        }
    }

    /** Reloads config.yml and messages.yml. The version adapter only changes after a restart. */
    public void reload() {
        reloadConfig();
        PluginConfig old = config;
        config = PluginConfig.load(getConfig(), getPluginMeta().getVersion(), getLogger());
        messages.load(this);
        store.flushNow();
        store.reconfigure(config.storage().saveDelay(), config.storage().keepBackups());
        if (!old.storage().directory().equals(config.storage().directory())) {
            getLogger().warning("storage.directory changed; the new directory is used after a restart.");
        }
        SkinService previous = skins;
        skins = new SkinService(config, getDataFolder().toPath(), getLogger());
        previous.shutdown();
        registry.showToSelf(config.disguise().showToSelf());
        nametags.collision(config.nametag().collision());
        if (!config.nametag().enabled()) {
            nametags.clear();
        }
        boolean selfViewChanged = old.disguise().showToSelf() != config.disguise().showToSelf();
        disguises.reapplyAll(selfViewChanged);
        scheduleNametagSync();
        if (!old.versionAdapter().equals(config.versionAdapter())) {
            getLogger().warning("version-adapter changed; restart the server to apply it.");
        }
    }

    /** ModelEngine hook, only touched when ModelEngine is enabled so its classes are never needed otherwise. */
    private MobModels loadMobModels() {
        if (!Bukkit.getPluginManager().isPluginEnabled("ModelEngine")) {
            getLogger().info("ModelEngine not found: /kdis mob is unavailable.");
            return MobModels.NONE;
        }
        try {
            MobModels models = new ModelEngineModels();
            getLogger().info("ModelEngine found: /kdis mob can disguise players as models.");
            return models;
        } catch (LinkageError e) {
            getLogger().warning("This ModelEngine version is not supported (" + e + "); /kdis mob is unavailable.");
            return MobModels.NONE;
        }
    }

    /** MythicMobs hook so boss names work as well as model ids. */
    private MythicMobModels loadMythicModels() {
        if (!Bukkit.getPluginManager().isPluginEnabled("MythicMobs")) {
            return MythicMobModels.NONE;
        }
        try {
            return new MythicMobsModels();
        } catch (LinkageError e) {
            getLogger().warning("Could not read MythicMobs mobs (" + e + "); /kdis mob only accepts model ids.");
            return MythicMobModels.NONE;
        }
    }

    private void scheduleNametagSync() {
        if (nametagSync != null) {
            nametagSync.cancel();
        }
        long period = Math.max(20L, config.nametag().syncInterval().toSeconds() * 20L);
        nametagSync = Bukkit.getScheduler().runTaskTimer(host(), nametags::sync, period, period);
    }

    // ------------------------------------------------------------------ accessors

    public PluginConfig config() {
        return config;
    }

    public Messages messages() {
        return messages;
    }

    public DataStore store() {
        return store;
    }

    public SkinService skins() {
        return skins;
    }

    public MobResolver mobs() {
        return mobs;
    }

    public DisguiseService disguises() {
        return disguises;
    }

    public LibraryService library() {
        return library;
    }

    public PresetService presets() {
        return presets;
    }

    public ChatPrompts prompts() {
        return prompts;
    }

    public DisguiseActions actions() {
        return actions;
    }

    public Cooldowns cooldowns() {
        return cooldowns;
    }

    public VersionAdapter adapter() {
        return adapter;
    }

    /** Runs tasks on the server thread (directly if already on it). */
    public Executor mainThread() {
        return mainThread;
    }
}
