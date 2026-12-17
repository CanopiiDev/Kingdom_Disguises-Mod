package dev.canopii.kingdomnpcs.scene;

import dev.canopii.kingdomnpcs.playback.WorldMode;
import dev.canopii.kingdomnpcs.storage.AtomicFiles;
import dev.canopii.kingdomnpcs.storage.IoExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** scenes.yml: scene definitions, editable by hand or with commands. */
public final class SceneStore {

    private final Path file;
    private final IoExecutor io;
    private final Logger logger;
    private final Map<String, Scene> scenes = new LinkedHashMap<>();

    public SceneStore(Path file, IoExecutor io, Logger logger) {
        this.file = file;
        this.io = io;
        this.logger = logger;
    }

    public void load() {
        scenes.clear();
        if (!Files.isRegularFile(file)) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            logger.log(Level.SEVERE, "Could not read " + file.getFileName() + "; scenes are not loaded", e);
            return;
        }
        ConfigurationSection root = yaml.getConfigurationSection("scenes");
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(key);
            String name = key.toLowerCase(Locale.ROOT);
            if (section == null || !Scene.NAME.matcher(name).matches()) {
                logger.warning("Skipping scene '" + key + "': invalid name");
                continue;
            }
            Scene scene = new Scene(name);
            scene.loop(section.getBoolean("loop", false));
            for (Map<?, ?> map : section.getMapList("tracks")) {
                try {
                    String npc = String.valueOf(map.get("npc"));
                    String recording = String.valueOf(map.get("recording"));
                    int offset = map.get("offset") instanceof Number n ? n.intValue() : 0;
                    double speed = map.get("speed") instanceof Number n ? n.doubleValue() : 1.0;
                    WorldMode mode = map.get("world") == null ? WorldMode.REAL : WorldMode.parse(String.valueOf(map.get("world")));
                    scene.tracks().add(new Scene.Track(npc.toLowerCase(Locale.ROOT), recording.toLowerCase(Locale.ROOT),
                            offset, speed, mode));
                } catch (RuntimeException e) {
                    logger.warning("Skipping a track of scene '" + name + "': " + e.getMessage());
                }
            }
            scenes.put(name, scene);
        }
    }

    public Scene get(String name) {
        return scenes.get(name.toLowerCase(Locale.ROOT));
    }

    public List<String> names() {
        return new ArrayList<>(scenes.keySet());
    }

    public Scene create(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (!Scene.NAME.matcher(key).matches()) {
            throw new IllegalArgumentException("Scene names use a-z, 0-9, _ and - (max 32)");
        }
        if (scenes.containsKey(key)) {
            throw new IllegalArgumentException("Scene " + key + " already exists");
        }
        Scene scene = new Scene(key);
        scenes.put(key, scene);
        save();
        return scene;
    }

    public boolean delete(String name) {
        boolean removed = scenes.remove(name.toLowerCase(Locale.ROOT)) != null;
        if (removed) {
            save();
        }
        return removed;
    }

    public void save() {
        String text = serialise();
        io.run(() -> AtomicFiles.write(file, text.getBytes(StandardCharsets.UTF_8), true));
    }

    private String serialise() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Scene scene : scenes.values()) {
            String base = "scenes." + scene.name();
            yaml.set(base + ".loop", scene.loop());
            List<Map<String, Object>> tracks = new ArrayList<>();
            for (Scene.Track track : scene.tracks()) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("npc", track.npc());
                map.put("recording", track.recording());
                map.put("offset", track.offset());
                map.put("speed", track.speed());
                map.put("world", track.worldMode().name().toLowerCase(Locale.ROOT));
                tracks.add(map);
            }
            yaml.set(base + ".tracks", tracks);
        }
        return yaml.saveToString();
    }
}
