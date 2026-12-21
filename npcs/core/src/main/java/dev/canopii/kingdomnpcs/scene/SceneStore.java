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
            // get(key, null) reads only what the file holds (an explicit default ignores defaults).
            scene.rollback(section.get("rollback", null) instanceof Boolean b ? b : null);
            scene.hideOnStop(section.get("hide-on-stop", null) instanceof Boolean b ? b : null);
            for (Map<?, ?> map : section.getMapList("tracks")) {
                try {
                    scene.tracks().add(track(map));
                } catch (RuntimeException e) {
                    logger.warning("Skipping a track of scene '" + name + "': " + e.getMessage());
                }
            }
            for (Map<?, ?> map : section.getMapList("effects")) {
                try {
                    scene.effects().add(effect(map));
                } catch (RuntimeException e) {
                    logger.warning("Skipping an effect of scene '" + name + "': " + e.getMessage());
                }
            }
            scenes.put(name, scene);
        }
    }

    static Scene.Track track(Map<?, ?> map) {
        Object npc = map.get("npc");
        Object recording = map.get("recording");
        if (npc == null || recording == null) {
            throw new IllegalArgumentException("a track needs npc and recording");
        }
        int offset = map.get("offset") instanceof Number n ? n.intValue() : 0;
        double speed = map.get("speed") instanceof Number n ? n.doubleValue() : 1.0;
        WorldMode mode = map.get("world") == null ? WorldMode.REAL : WorldMode.parse(String.valueOf(map.get("world")));
        double dx = map.get("dx") instanceof Number n ? n.doubleValue() : 0;
        double dy = map.get("dy") instanceof Number n ? n.doubleValue() : 0;
        double dz = map.get("dz") instanceof Number n ? n.doubleValue() : 0;
        String crowd = map.get("crowd") == null ? null : String.valueOf(map.get("crowd")).toLowerCase(Locale.ROOT);
        return new Scene.Track(String.valueOf(npc).toLowerCase(Locale.ROOT),
                String.valueOf(recording).toLowerCase(Locale.ROOT), offset, speed, mode, dx, dy, dz, crowd);
    }

    static Scene.Effect effect(Map<?, ?> map) {
        Scene.EffectType type = Scene.EffectType.parse(String.valueOf(map.get("type")));
        int tick = map.get("at") instanceof Number n ? n.intValue() : 0;
        Object world = map.get("world");
        double x = map.get("x") instanceof Number n ? n.doubleValue() : Double.NaN;
        double y = map.get("y") instanceof Number n ? n.doubleValue() : Double.NaN;
        double z = map.get("z") instanceof Number n ? n.doubleValue() : Double.NaN;
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("an effect needs x, y and z");
        }
        float power = map.get("power") instanceof Number n ? n.floatValue() : 4f;
        boolean fire = map.get("fire") instanceof Boolean b && b;
        int fuse = map.get("fuse") instanceof Number n ? n.intValue() : 40;
        return new Scene.Effect(type, tick, world == null ? null : String.valueOf(world), x, y, z, power, fire, fuse);
    }

    static Map<String, Object> serialise(Scene.Track track) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("npc", track.npc());
        map.put("recording", track.recording());
        map.put("offset", track.offset());
        map.put("speed", track.speed());
        map.put("world", track.worldMode().name().toLowerCase(Locale.ROOT));
        if (track.moved()) {
            map.put("dx", track.dx());
            map.put("dy", track.dy());
            map.put("dz", track.dz());
        }
        if (track.crowd() != null) {
            map.put("crowd", track.crowd());
        }
        return map;
    }

    static Map<String, Object> serialise(Scene.Effect effect) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", effect.type().id());
        map.put("at", effect.tick());
        map.put("world", effect.world());
        map.put("x", effect.x());
        map.put("y", effect.y());
        map.put("z", effect.z());
        if (effect.type() == Scene.EffectType.TNT || effect.type() == Scene.EffectType.EXPLOSION) {
            map.put("power", (double) effect.power());
            map.put("fire", effect.fire());
        }
        if (effect.type() == Scene.EffectType.TNT) {
            map.put("fuse", effect.fuse());
        }
        return map;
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

    /** Copies a scene under a new name. */
    public Scene copy(String from, String to) {
        Scene source = get(from);
        if (source == null) {
            throw new IllegalArgumentException("No scene named " + from);
        }
        Scene created = create(to);
        Scene copy = source.copy(created.name());
        scenes.put(copy.name(), copy);
        save();
        return copy;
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

    String serialise() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Scene scene : scenes.values()) {
            String base = "scenes." + scene.name();
            yaml.set(base + ".loop", scene.loop());
            if (scene.rollback() != null) {
                yaml.set(base + ".rollback", scene.rollback());
            }
            if (scene.hideOnStop() != null) {
                yaml.set(base + ".hide-on-stop", scene.hideOnStop());
            }
            List<Map<String, Object>> tracks = new ArrayList<>();
            for (Scene.Track track : scene.tracks()) {
                tracks.add(serialise(track));
            }
            yaml.set(base + ".tracks", tracks);
            if (!scene.effects().isEmpty()) {
                List<Map<String, Object>> effects = new ArrayList<>();
                for (Scene.Effect effect : scene.effects()) {
                    effects.add(serialise(effect));
                }
                yaml.set(base + ".effects", effects);
            }
        }
        return yaml.saveToString();
    }
}
