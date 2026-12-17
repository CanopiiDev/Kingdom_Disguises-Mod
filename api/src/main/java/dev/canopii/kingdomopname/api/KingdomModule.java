package dev.canopii.kingdomopname.api;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * One part of Kingdom Opname Utilities (disguises, NPCs, items). A module looks like a small plugin:
 * it has its own folder inside the plugin's data folder, its own config.yml and a logger with its
 * name in front, but everything that needs a real {@link Plugin} (scheduler, events, keys) uses
 * {@link #host()}, the one plugin that is actually loaded by the server.
 *
 * <p>Bundled files of a module live in the jar under {@code <id>/}, for example
 * {@code disguises/config.yml}, and are saved to {@code plugins/KingdomOpnameUtilities/<id>/}.
 */
public abstract class KingdomModule {

    private JavaPlugin host;
    private String id;
    private String displayName;
    private File dataFolder;
    private Logger logger;
    private FileConfiguration config;
    private boolean enabled;

    /** Called once by the main plugin before {@link #onEnable()}. */
    public final void init(JavaPlugin host, String id, String displayName) {
        if (this.host != null) {
            throw new IllegalStateException("module " + id + " is already initialised");
        }
        this.host = Objects.requireNonNull(host, "host");
        this.id = Objects.requireNonNull(id, "id");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.dataFolder = new File(host.getDataFolder(), id);
        this.logger = new ModuleLogger(host.getLogger(), displayName);
    }

    /** Starts the module. Throwing here disables only this module. */
    public abstract void onEnable();

    /** Stops the module; only called when {@link #onEnable()} finished. */
    public void onDisable() {
    }

    /** Called by the main plugin; not for modules. */
    public final void markEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    // ------------------------------------------------------------------ identity

    /** The plugin that the server loaded. Use it for the scheduler, events, keys and metadata. */
    public final JavaPlugin host() {
        if (host == null) {
            throw new IllegalStateException("module not initialised");
        }
        return host;
    }

    public final String id() {
        return id;
    }

    public final String displayName() {
        return displayName;
    }

    public boolean isEnabled() {
        return enabled && host != null && host.isEnabled();
    }

    public final PluginMeta getPluginMeta() {
        return host().getPluginMeta();
    }

    public final Server getServer() {
        return Bukkit.getServer();
    }

    public final LifecycleEventManager<Plugin> getLifecycleManager() {
        return host().getLifecycleManager();
    }

    public final Logger getLogger() {
        return logger;
    }

    /** Registers a listener for the plugin; it is removed when the plugin is disabled. */
    public final void registerEvents(Listener listener) {
        getServer().getPluginManager().registerEvents(listener, host());
    }

    // ------------------------------------------------------------------ files

    /** {@code plugins/KingdomOpnameUtilities/<id>/}. */
    public final File getDataFolder() {
        return dataFolder;
    }

    /** A bundled file of this module ({@code <id>/<path>} in the jar), or null. */
    public final InputStream getResource(String path) {
        return host().getResource(id + "/" + path);
    }

    /** Copies a bundled file of this module to its data folder. */
    public final void saveResource(String path, boolean replace) {
        File target = new File(dataFolder, path);
        if (target.exists() && !replace) {
            return;
        }
        host().saveResource(id + "/" + path, replace);
    }

    public final void saveDefaultConfig() {
        saveResource("config.yml", false);
    }

    public final FileConfiguration getConfig() {
        if (config == null) {
            reloadConfig();
        }
        return config;
    }

    /** Reads config.yml again; values missing from the file come from the bundled default. */
    public final void reloadConfig() {
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(new File(dataFolder, "config.yml"));
        InputStream defaults = getResource("config.yml");
        if (defaults != null) {
            try (InputStreamReader reader = new InputStreamReader(defaults, StandardCharsets.UTF_8)) {
                loaded.setDefaults(YamlConfiguration.loadConfiguration(reader));
            } catch (IOException e) {
                logger.log(Level.WARNING, "Could not read the bundled config.yml", e);
            }
        }
        config = loaded;
    }

    public final void saveConfig() {
        try {
            getConfig().save(new File(dataFolder, "config.yml"));
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save config.yml", e);
        }
    }

    /** Logs through the plugin's logger with the module name in front: {@code [Plugin] [Module] msg}. */
    private static final class ModuleLogger extends Logger {

        private final Logger target;
        private final String prefix;

        ModuleLogger(Logger target, String name) {
            super(target.getName() + "." + name, null);
            this.target = target;
            this.prefix = "[" + name + "] ";
            setParent(target);
        }

        @Override
        public void log(LogRecord record) {
            if (!isLoggable(record.getLevel())) {
                return;
            }
            record.setMessage(prefix + record.getMessage());
            // Show the plugin's name, not this logger's: "[KingdomOpnameUtilities] [Disguises] ...".
            record.setLoggerName(target.getName());
            target.log(record);
        }
    }
}
