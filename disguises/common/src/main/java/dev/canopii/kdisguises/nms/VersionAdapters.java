package dev.canopii.kdisguises.nms;

import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Picks the version adapter matching the running server.
 *
 * <p>Adapters are loaded reflectively so that classes compiled for a newer Java/Minecraft version
 * are never loaded on an older server.</p>
 */
public final class VersionAdapters {

    /** Minecraft version (or "major.minor" prefix) to adapter class. */
    private static final Map<String, String> ADAPTERS = Map.of(
            "1.21.4", "dev.canopii.kdisguises.nms.v1_21_4.PaperAdapter1_21_4",
            "26.2", "dev.canopii.kdisguises.nms.v26_2.PaperAdapter26_2"
    );

    private VersionAdapters() {
    }

    /**
     * @param minecraftVersion the server's Minecraft version (e.g. "1.21.4" or "26.2.1")
     * @param forced           adapter id from the config, or "auto"
     */
    public static VersionAdapter load(Plugin plugin, ProfileOverrideProvider provider, String minecraftVersion,
                                      String forced, Logger logger) {
        String key = forced == null || forced.isBlank() || forced.equalsIgnoreCase("auto")
                ? match(minecraftVersion) : forced;
        if (key == null || key.equalsIgnoreCase("api-only")) {
            if (key == null) {
                logger.warning("Minecraft " + minecraftVersion + " is not a supported version (supported: "
                        + String.join(", ", ADAPTERS.keySet()) + "). Running in API-only mode: display names, "
                        + "tab-list names and nametags work, but profile names and skins cannot be changed.");
            }
            return new ApiOnlyAdapter();
        }
        String className = ADAPTERS.get(key);
        if (className == null) {
            logger.warning("Unknown version adapter '" + key + "' in config; falling back to API-only mode.");
            return new ApiOnlyAdapter();
        }
        try {
            Class<?> type = Class.forName(className, true, VersionAdapters.class.getClassLoader());
            Constructor<?> constructor = type.getConstructor(Plugin.class, ProfileOverrideProvider.class);
            return (VersionAdapter) constructor.newInstance(plugin, provider);
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.log(Level.SEVERE, "Could not load the " + key + " version adapter; falling back to API-only mode.", e);
            return new ApiOnlyAdapter();
        }
    }

    /** Returns the adapter key for a version, or null if unsupported. */
    public static String match(String minecraftVersion) {
        if (minecraftVersion == null) {
            return null;
        }
        if (ADAPTERS.containsKey(minecraftVersion)) {
            return minecraftVersion;
        }
        // 26.2.x hotfix releases share the 26.2 protocol classes.
        for (String key : ADAPTERS.keySet()) {
            if (!key.startsWith("1.") && minecraftVersion.startsWith(key + ".")) {
                return key;
            }
        }
        return null;
    }
}
