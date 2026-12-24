package dev.canopii.kingdomnpcs.recording;

import dev.canopii.kingdomnpcs.npc.NpcSlot;

import java.util.UUID;

/**
 * A discrete recorded event. Items are stored as Paper's version-tagged item bytes
 * ({@code ItemStack#serializeAsBytes}); an empty array means "nothing". Block states are stored as
 * block-data strings (e.g. {@code minecraft:oak_door[facing=north,half=lower,...]}).
 *
 * <p>Actions marked "world" change the server world when played back in world mode. Every other
 * action is purely visual by nature (an arm swing is an arm swing).</p>
 */
public sealed interface Action {

    /** Stable id used by the binary format. Never reuse or renumber. */
    int typeId();

    /** Short lower-case name for listings and filters. */
    String kind();

    /** Arm swing (attacks, block interactions, item use). */
    record Swing(boolean offHand) implements Action {
        public int typeId() { return 1; }
        public String kind() { return "swing"; }
    }

    /** An equipment slot changed (hotbar scroll, armour change, item used up, ...). */
    record Equip(NpcSlot slot, byte[] item) implements Action {
        public int typeId() { return 2; }
        public String kind() { return "equip"; }
    }

    /** World: a block was placed. {@code previous} is the state it replaced. */
    record BlockPlace(Vec3i pos, String data, String previous, boolean offHand) implements Action {
        public int typeId() { return 3; }
        public String kind() { return "place"; }
    }

    /** World: a block was broken. */
    record BlockBreak(Vec3i pos, String previous, byte[] tool) implements Action {
        public int typeId() { return 4; }
        public String kind() { return "break"; }
    }

    /** Mining crack overlay, stage 0-9, or -1 to clear. */
    record BlockProgress(Vec3i pos, int stage) implements Action {
        public int typeId() { return 5; }
        public String kind() { return "progress"; }
    }

    /**
     * World: a block changed as a consequence of an action (other door half, button release, lever,
     * trapdoor, cake bite, ...). Captured by diffing the area around each interaction.
     */
    record BlockChange(Vec3i pos, String from, String to) implements Action {
        public int typeId() { return 6; }
        public String kind() { return "blockchange"; }
    }

    /** Right-click on a block. Its effects are recorded as separate BlockChange / container actions. */
    record Interact(Vec3i pos, String block, boolean offHand) implements Action {
        public int typeId() { return 7; }
        public String kind() { return "interact"; }
    }

    /** World: container lid opened (chest, barrel, shulker box, ender chest). */
    record ContainerOpen(Vec3i pos) implements Action {
        public int typeId() { return 8; }
        public String kind() { return "open"; }
    }

    /** World: container lid closed. */
    record ContainerClose(Vec3i pos) implements Action {
        public int typeId() { return 9; }
        public String kind() { return "close"; }
    }

    /** World: a container slot changed while the recorded player had it open. */
    record ContainerSlot(Vec3i pos, int slot, byte[] before, byte[] after) implements Action {
        public int typeId() { return 10; }
        public String kind() { return "container"; }
    }

    /** World: the player dropped an item. {@code dropId} is the original item entity's UUID. */
    record ItemDrop(UUID dropId, byte[] item, double x, double y, double z, double vx, double vy, double vz,
                    int pickupDelay) implements Action {
        public int typeId() { return 11; }
        public String kind() { return "drop"; }
    }

    /** World: the player picked up an item entity (possibly one dropped by another recorded player). */
    record ItemPickup(UUID dropId, byte[] item, int amount) implements Action {
        public int typeId() { return 12; }
        public String kind() { return "pickup"; }
    }

    /** World: the player launched a projectile (bow, crossbow, trident, snowball, ...). */
    record Projectile(String entityType, byte[] item, double x, double y, double z, double vx, double vy, double vz,
                      boolean critical) implements Action {
        public int typeId() { return 13; }
        public String kind() { return "projectile"; }
    }

    /** The player hit an entity. {@code target} is that entity's UUID at recording time. */
    record Attack(UUID target, String entityType, double damage, boolean critical) implements Action {
        public int typeId() { return 14; }
        public String kind() { return "attack"; }
    }

    /** The player took damage. */
    record Damage(String cause, double amount) implements Action {
        public int typeId() { return 15; }
        public String kind() { return "damage"; }
    }

    /** The player died (death animation). */
    record Death() implements Action {
        public int typeId() { return 16; }
        public String kind() { return "death"; }
    }

    /** The player lay down in a bed at {@code pos}. */
    record BedEnter(Vec3i pos) implements Action {
        public int typeId() { return 17; }
        public String kind() { return "bed"; }
    }

    record BedLeave() implements Action {
        public int typeId() { return 18; }
        public String kind() { return "wake"; }
    }

    /** Finished eating or drinking an item. */
    record Consume(byte[] item) implements Action {
        public int typeId() { return 19; }
        public String kind() { return "consume"; }
    }

    /** A sound at the NPC (or at a block). */
    record Sound(String key, float volume, float pitch, Vec3i at) implements Action {
        public int typeId() { return 20; }
        public String kind() { return "sound"; }
    }

    /** A named marker, e.g. a sync point set in the editor. No effect on playback. */
    record Marker(String label) implements Action {
        public int typeId() { return 21; }
        public String kind() { return "marker"; }
    }

    /** World: the player lit TNT (or TNT they lit was primed). It explodes after {@code fuse} ticks. */
    record TntPrime(double x, double y, double z, double vx, double vy, double vz, int fuse, float power)
            implements Action {
        public int typeId() { return 22; }
        public String kind() { return "tnt"; }
    }

    /** True for actions that change the world when played back in world mode. */
    static boolean changesWorld(Action action) {
        return action instanceof BlockPlace || action instanceof BlockBreak || action instanceof BlockChange
                || action instanceof ContainerOpen || action instanceof ContainerClose
                || action instanceof ContainerSlot || action instanceof ItemDrop || action instanceof ItemPickup
                || action instanceof Projectile || action instanceof Attack || action instanceof TntPrime;
    }
}
