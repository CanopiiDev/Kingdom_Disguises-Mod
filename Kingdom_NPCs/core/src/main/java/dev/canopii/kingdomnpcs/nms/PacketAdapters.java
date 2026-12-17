package dev.canopii.kingdomnpcs.nms;

import org.bukkit.plugin.Plugin;

import java.util.Map;

/**
 * Loads the packet adapter for the running Minecraft version. Adapters are loaded reflectively so
 * classes compiled for another Minecraft/Java version are never touched.
 */
public final class PacketAdapters {

    private static final Map<String, String> ADAPTERS = Map.of(
            "1.21.4", "dev.canopii.kingdomnpcs.nms.v1_21_4.Packets1_21_4",
            "26.2", "dev.canopii.kingdomnpcs.nms.v26_2.Packets26_2"
    );

    private PacketAdapters() {
    }

    /** @throws UnsupportedOperationException if the version is not supported */
    public static NpcPackets load(Plugin plugin, String minecraftVersion) {
        String key = match(minecraftVersion);
        if (key == null) {
            throw new UnsupportedOperationException("Minecraft " + minecraftVersion + " is not supported (supported: "
                    + String.join(", ", ADAPTERS.keySet()) + ")");
        }
        try {
            Class<?> type = Class.forName(ADAPTERS.get(key), true, PacketAdapters.class.getClassLoader());
            return (NpcPackets) type.getConstructor(Plugin.class).newInstance(plugin);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("Could not load the " + key + " packet adapter", e);
        }
    }

    /** Adapter key for a Minecraft version, or null. 26.2.x hotfixes share the 26.2 adapter. */
    public static String match(String version) {
        if (version == null) {
            return null;
        }
        if (ADAPTERS.containsKey(version)) {
            return version;
        }
        for (String key : ADAPTERS.keySet()) {
            if (!key.startsWith("1.") && version.startsWith(key + ".")) {
                return key;
            }
        }
        return null;
    }
}
