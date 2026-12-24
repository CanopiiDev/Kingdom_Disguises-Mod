package dev.canopii.kingdomnpcs.npc;

import java.util.EnumMap;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Persistent NPC definition (stored in {@code npcs.json}). */
public final class Npc {

    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private final String name;
    private UUID profileId;
    private NpcSkin skin;
    private String world;
    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;
    private final EnumMap<NpcSlot, byte[]> equipment = new EnumMap<>(NpcSlot.class);
    /** Show the nametag (the NPC's name, max 16 characters). Hidden by default. */
    private boolean nametag;
    /** Idle NPCs turn their head towards nearby players. */
    private boolean lookClose;
    private NpcPose pose = NpcPose.STANDING;
    private boolean sitting;
    private boolean leftHanded;
    /** Sequence started when a player right-clicks the NPC, or null. */
    private String clickSequence;
    /** Hidden NPCs are not shown to anyone (scenes hide their NPCs when they stop). */
    private boolean hidden;

    public Npc(String name, UUID profileId, NpcSkin skin, String world, double x, double y, double z, float yaw,
               float pitch) {
        this.name = normalise(name);
        this.profileId = profileId;
        this.skin = skin;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public static String normalise(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public static boolean validName(String name) {
        return NAME.matcher(normalise(name)).matches();
    }

    /** Name sent in the player profile (max 16 characters, letters, digits, underscore). */
    public String profileName() {
        String cleaned = name.replaceAll("[^a-z0-9_]", "_");
        if (nametag) {
            return cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned;
        }
        // Hidden-nametag NPCs get a short unique name so team membership never clashes with real players.
        return "npc_" + Long.toHexString(profileId.getMostSignificantBits() & 0xFFFFFFFFFFL);
    }

    public String name() {
        return name;
    }

    public UUID profileId() {
        return profileId;
    }

    public void profileId(UUID profileId) {
        this.profileId = profileId;
    }

    public NpcSkin skin() {
        return skin;
    }

    public void skin(NpcSkin skin) {
        this.skin = skin;
    }

    public String world() {
        return world;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public void location(String world, double x, double y, double z, float yaw, float pitch) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public EnumMap<NpcSlot, byte[]> equipment() {
        return equipment;
    }

    public boolean nametag() {
        return nametag;
    }

    public void nametag(boolean nametag) {
        this.nametag = nametag;
    }

    public boolean lookClose() {
        return lookClose;
    }

    public void lookClose(boolean lookClose) {
        this.lookClose = lookClose;
    }

    public NpcPose pose() {
        return pose;
    }

    public void pose(NpcPose pose) {
        this.pose = pose;
    }

    public boolean sitting() {
        return sitting;
    }

    public void sitting(boolean sitting) {
        this.sitting = sitting;
    }

    public boolean leftHanded() {
        return leftHanded;
    }

    public void leftHanded(boolean leftHanded) {
        this.leftHanded = leftHanded;
    }

    public String clickSequence() {
        return clickSequence;
    }

    public void clickSequence(String clickSequence) {
        this.clickSequence = clickSequence;
    }

    public boolean hidden() {
        return hidden;
    }

    public void hidden(boolean hidden) {
        this.hidden = hidden;
    }
}
