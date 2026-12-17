package dev.canopii.kingdomnpcs.sequence;

import dev.canopii.kingdomnpcs.animation.Animations;
import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcManager;
import dev.canopii.kingdomnpcs.playback.PlaybackManager;
import dev.canopii.kingdomnpcs.scene.SceneManager;
import dev.canopii.kingdomnpcs.storage.RecordingStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Stored sequences (sequences.yml), custom animations (animations.yml) and the runners executing
 * them. Each NPC runs at most one sequence; starting another replaces it.
 */
public final class SequenceManager {

    public record Settings(int pathNodes, double sayRange, String sayFormat) {
        public static Settings defaults() {
            return new Settings(6000, 24, "<gray>[<white><npc></white>]</gray> <message>");
        }
    }

    private final NpcManager npcs;
    private final PlaybackManager playback;
    private final RecordingStore recordings;
    private final SceneManager scenes;
    private final Animations animations;
    private final Logger logger;
    private Settings settings;
    private final Map<String, SequenceRunner> runners = new LinkedHashMap<>();
    private final Set<String> flags = new HashSet<>();
    private final Map<String, List<Node>> sequences = new LinkedHashMap<>();
    private final Map<String, List<Node>> customAnimations = new LinkedHashMap<>();

    public SequenceManager(NpcManager npcs, PlaybackManager playback, RecordingStore recordings, SceneManager scenes,
                           Animations animations, Settings settings, Logger logger) {
        this.npcs = npcs;
        this.playback = playback;
        this.recordings = recordings;
        this.scenes = scenes;
        this.animations = animations;
        this.settings = settings;
        this.logger = logger;
    }

    // ------------------------------------------------------------------ accessors for runners

    NpcManager npcs() {
        return npcs;
    }

    PlaybackManager playback() {
        return playback;
    }

    RecordingStore recordings() {
        return recordings;
    }

    SceneManager scenes() {
        return scenes;
    }

    Animations animations() {
        return animations;
    }

    Logger logger() {
        return logger;
    }

    int pathNodes() {
        return settings.pathNodes();
    }

    double sayRange() {
        return settings.sayRange();
    }

    String sayFormat() {
        return settings.sayFormat();
    }

    public void settings(Settings settings) {
        this.settings = settings;
    }

    public Set<String> flags() {
        return flags;
    }

    // ------------------------------------------------------------------ definitions

    /**
     * Loads sequences and custom animations.
     *
     * @return problems found (one line each); valid entries are loaded regardless
     */
    public List<String> load(Path sequencesFile, Path animationsFile) {
        List<String> problems = new ArrayList<>();
        sequences.clear();
        customAnimations.clear();
        loadFile(sequencesFile, "sequences", sequences, problems);
        loadFile(animationsFile, "animations", customAnimations, problems);
        for (String name : customAnimations.keySet()) {
            if (Animations.isBuiltIn(name)) {
                problems.add("animations.yml: '" + name + "' replaces the built-in animation of that name");
            }
        }
        return problems;
    }

    private void loadFile(Path file, String section, Map<String, List<Node>> into, List<String> problems) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            problems.add(file.getFileName() + ": " + e.getMessage());
            return;
        }
        ConfigurationSection root = yaml.getConfigurationSection(section);
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            String name = key.toLowerCase(Locale.ROOT);
            String source = root.isList(key) ? String.join("\n", root.getStringList(key)) : root.getString(key, "");
            try {
                into.put(name, SequenceParser.parse(source));
            } catch (SequenceException e) {
                problems.add(file.getFileName() + " '" + name + "' " + e.getMessage());
            }
        }
    }

    public List<String> sequenceNames() {
        return new ArrayList<>(sequences.keySet());
    }

    public List<String> animationNames() {
        List<String> names = new ArrayList<>(Animations.BUILT_IN);
        for (String custom : customAnimations.keySet()) {
            if (!names.contains(custom)) {
                names.add(custom);
            }
        }
        return names;
    }

    List<Node> definition(String name) {
        return sequences.get(name.toLowerCase(Locale.ROOT));
    }

    List<Node> animation(String name) {
        return customAnimations.get(name.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ running

    public SequenceRunner runner(String npc) {
        return runners.get(npc.toLowerCase(Locale.ROOT));
    }

    public Map<String, SequenceRunner> runners() {
        return runners;
    }

    /** Starts a parsed body on an NPC, replacing its current sequence. */
    public SequenceRunner start(LiveNpc npc, List<Node> body, Player player, String label) {
        SequenceRunner previous = runners.remove(npc.name());
        if (previous != null) {
            previous.stop();
        }
        SequenceRunner runner = new SequenceRunner(this, npc, label, body, player);
        runners.put(npc.name(), runner);
        return runner;
    }

    /** Runs a stored sequence. */
    public SequenceRunner run(LiveNpc npc, String sequence, Player player) {
        List<Node> body = definition(sequence);
        if (body == null) {
            throw new IllegalArgumentException("No sequence named " + sequence);
        }
        return start(npc, body, player, sequence.toLowerCase(Locale.ROOT));
    }

    /** Parses and runs a script given inline. */
    public SequenceRunner runScript(LiveNpc npc, String script, Player player) {
        return start(npc, SequenceParser.parse(script), player, "inline");
    }

    /** Runs an NPC's click action: a stored sequence name or an inline script. */
    public void click(LiveNpc npc, Player player) {
        String action = npc.definition().clickSequence();
        if (action == null || action.isBlank()) {
            return;
        }
        SequenceRunner current = runner(npc.name());
        if (current != null && !current.done()) {
            return; // do not restart a click sequence while it is still running
        }
        try {
            if (definition(action.trim()) != null) {
                run(npc, action.trim(), player);
            } else {
                start(npc, SequenceParser.parse(action), player, "click");
            }
        } catch (SequenceException e) {
            logger.warning("Click action of NPC " + npc.name() + " is invalid: " + e.getMessage());
        }
    }

    public boolean stop(String npc) {
        SequenceRunner runner = runners.remove(npc.toLowerCase(Locale.ROOT));
        if (runner == null) {
            return false;
        }
        runner.stop();
        return true;
    }

    public void stopAll() {
        runners.values().forEach(SequenceRunner::stop);
        runners.clear();
    }

    public void tick() {
        if (runners.isEmpty()) {
            return;
        }
        for (SequenceRunner runner : new ArrayList<>(runners.values())) {
            runner.tick();
            if (runner.done() && runners.get(runner.npc().name()) == runner) {
                runners.remove(runner.npc().name());
            }
        }
    }

    // ------------------------------------------------------------------ conditions

    Conditions.Env env(SequenceRunner runner) {
        return new Conditions.Env() {
            @Override
            public boolean flag(String name) {
                return flags.contains(name);
            }

            @Override
            public boolean playerWithin(double range) {
                LiveNpc npc = runner.npc();
                var here = npc.location();
                for (Player p : npc.viewerPlayers()) {
                    if (p.getWorld().equals(here.getWorld()) && p.getLocation().distanceSquared(here) <= range * range) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            public boolean isDay() {
                var world = runner.npc().state().world;
                if (world == null) {
                    return true;
                }
                long time = world.getTime() % 24000;
                return time < 12300 || time > 23850;
            }

            @Override
            public boolean busy(String npc) {
                LiveNpc other = npcs.get(npc);
                SequenceRunner r = runners.get(npc);
                return other != null && (!other.idle() || (r != null && r != runner && !r.done()));
            }

            @Override
            public boolean hasPlayer() {
                return runner.player() != null;
            }
        };
    }
}
