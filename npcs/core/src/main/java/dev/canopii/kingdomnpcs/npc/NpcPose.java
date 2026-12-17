package dev.canopii.kingdomnpcs.npc;

/**
 * Player poses an NPC can render. Names match {@code net.minecraft.world.entity.Pose} so adapters can
 * convert by name.
 */
public enum NpcPose {
    STANDING,
    FALL_FLYING,
    SLEEPING,
    SWIMMING,
    SPIN_ATTACK,
    CROUCHING,
    DYING;

    private static final NpcPose[] VALUES = values();

    public static NpcPose byId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : STANDING;
    }

    /** Maps a Bukkit pose name (e.g. SNEAKING) to an NPC pose. */
    public static NpcPose fromBukkit(String name) {
        return switch (name) {
            case "SNEAKING", "CROUCHING" -> CROUCHING;
            case "FALL_FLYING" -> FALL_FLYING;
            case "SLEEPING" -> SLEEPING;
            case "SWIMMING" -> SWIMMING;
            case "SPIN_ATTACK" -> SPIN_ATTACK;
            case "DYING" -> DYING;
            default -> STANDING;
        };
    }
}
