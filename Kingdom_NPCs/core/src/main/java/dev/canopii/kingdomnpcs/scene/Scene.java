package dev.canopii.kingdomnpcs.scene;

import dev.canopii.kingdomnpcs.playback.WorldMode;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** A set of NPC/recording tracks played on one shared timeline. */
public final class Scene {

    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    /**
     * One NPC's part in a scene.
     *
     * @param npc       NPC name
     * @param recording recording name
     * @param offset    scene tick at which this track starts
     * @param speed     playback speed of this track
     * @param worldMode how this track's world actions are executed
     */
    public record Track(String npc, String recording, int offset, double speed, WorldMode worldMode) {
        public Track {
            if (offset < 0) {
                throw new IllegalArgumentException("Offset must not be negative");
            }
            if (!(speed > 0) || speed > 16) {
                throw new IllegalArgumentException("Speed must be between 0 and 16");
            }
        }
    }

    private final String name;
    private final List<Track> tracks = new ArrayList<>();
    private boolean loop;

    public Scene(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    public List<Track> tracks() {
        return tracks;
    }

    public boolean loop() {
        return loop;
    }

    public void loop(boolean loop) {
        this.loop = loop;
    }
}
