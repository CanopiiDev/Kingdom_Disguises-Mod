package dev.canopii.kingdomnpcs.scene;

import dev.canopii.kingdomnpcs.playback.WorldMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** A set of NPC/recording tracks and timed effects played on one shared timeline. */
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
     * @param dx        where the recording is played, relative to where it was recorded (crowds)
     * @param dy        see dx
     * @param dz        see dx
     * @param crowd     name of the crowd this track belongs to, or null for a normal track
     */
    public record Track(String npc, String recording, int offset, double speed, WorldMode worldMode,
                        double dx, double dy, double dz, String crowd) {
        public Track {
            if (offset < 0) {
                throw new IllegalArgumentException("Offset must not be negative");
            }
            if (!(speed > 0) || speed > 16) {
                throw new IllegalArgumentException("Speed must be between 0 and 16");
            }
            if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {
                throw new IllegalArgumentException("Track offset must be a number");
            }
        }

        public Track(String npc, String recording, int offset, double speed, WorldMode worldMode) {
            this(npc, recording, offset, speed, worldMode, 0, 0, 0, null);
        }

        public boolean moved() {
            return dx != 0 || dy != 0 || dz != 0;
        }
    }

    /** What a timed scene effect does. */
    public enum EffectType {
        /** Primed TNT that explodes after its fuse (real blocks break; rolled back when the scene stops). */
        TNT,
        /** An explosion right away. */
        EXPLOSION,
        /** Sets fire to the block (and spreads like normal fire). */
        FIRE,
        /** A lightning strike that only looks and sounds real (no fire, no damage). */
        LIGHTNING;

        public static EffectType parse(String text) {
            return switch (text.toLowerCase(Locale.ROOT)) {
                case "tnt" -> TNT;
                case "explosion", "explode", "boom" -> EXPLOSION;
                case "fire", "ignite" -> FIRE;
                case "lightning", "bolt" -> LIGHTNING;
                default -> throw new IllegalArgumentException("Unknown effect '" + text
                        + "' (tnt, explosion, fire, lightning)");
            };
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A timed effect at a fixed spot.
     *
     * @param tick  scene tick at which it happens
     * @param power explosion power (TNT is 4)
     * @param fire  explosions also set fire
     * @param fuse  TNT fuse in ticks
     */
    public record Effect(EffectType type, int tick, String world, double x, double y, double z, float power,
                         boolean fire, int fuse) {
        public static final float MAX_POWER = 20f;

        public Effect {
            if (tick < 0) {
                throw new IllegalArgumentException("Effect time must not be negative");
            }
            if (!(power >= 0) || power > MAX_POWER) {
                throw new IllegalArgumentException("Power must be between 0 and " + (int) MAX_POWER);
            }
            if (fuse < 0 || fuse > 1200) {
                throw new IllegalArgumentException("Fuse must be between 0 and 1200 ticks");
            }
            if (world == null || world.isEmpty()) {
                throw new IllegalArgumentException("Effect has no world");
            }
        }

        /** Last tick at which this effect may still change the world. */
        public int settledTick() {
            return switch (type) {
                case TNT -> tick + fuse + 20;
                case EXPLOSION -> tick + 20;
                case FIRE, LIGHTNING -> tick + 5;
            };
        }
    }

    private final String name;
    private final List<Track> tracks = new ArrayList<>();
    private final List<Effect> effects = new ArrayList<>();
    private boolean loop;
    /** Null: use the config default. */
    private Boolean rollback;
    /** Null: use the config default. */
    private Boolean hideOnStop;

    public Scene(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    public List<Track> tracks() {
        return tracks;
    }

    public List<Effect> effects() {
        return effects;
    }

    public boolean loop() {
        return loop;
    }

    public void loop(boolean loop) {
        this.loop = loop;
    }

    public Boolean rollback() {
        return rollback;
    }

    public void rollback(Boolean rollback) {
        this.rollback = rollback;
    }

    public Boolean hideOnStop() {
        return hideOnStop;
    }

    public void hideOnStop(Boolean hideOnStop) {
        this.hideOnStop = hideOnStop;
    }

    /** Last tick at which an effect may still change the world, or -1 without effects. */
    public int lastEffectTick() {
        int last = -1;
        for (Effect effect : effects) {
            last = Math.max(last, effect.settledTick());
        }
        return last;
    }

    /** True if the scene has nothing to play. */
    public boolean empty() {
        return tracks.isEmpty() && effects.isEmpty();
    }

    /** Copies tracks, effects and settings into a new scene with another name. */
    public Scene copy(String newName) {
        Scene copy = new Scene(newName);
        copy.tracks.addAll(tracks);
        copy.effects.addAll(effects);
        copy.loop = loop;
        copy.rollback = rollback;
        copy.hideOnStop = hideOnStop;
        return copy;
    }

    /** Names of the crowds in this scene, in order of first appearance. */
    public List<String> crowds() {
        List<String> names = new ArrayList<>();
        for (Track track : tracks) {
            if (track.crowd() != null && !names.contains(track.crowd())) {
                names.add(track.crowd());
            }
        }
        return names;
    }
}
