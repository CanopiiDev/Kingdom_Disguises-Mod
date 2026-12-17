package dev.canopii.kingdomnpcs.nms;

import dev.canopii.kingdomnpcs.npc.NpcPose;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * The version-specific packet layer. Everything that touches Minecraft server internals goes through
 * this interface; one implementation exists per supported Minecraft version (1.21.4 and 26.2), each
 * compiled against that version's dev bundle. NPCs are never added to the server world: they exist
 * only as packets sent to the players that can see them.
 */
public interface NpcPackets {

    /** Adapter id, e.g. "1.21.4" or "26.2". */
    String id();

    /** Allocates a server-unique entity id (per world on 26.x, global on 1.21.4). */
    int nextEntityId(World world);

    /**
     * Sends the unlisted player-info entry, then spawns the fake player entity with its metadata,
     * equipment and head rotation. The entry is kept until {@link #despawnPlayer} so the client keeps
     * the skin.
     */
    void spawnPlayer(Collection<? extends Player> viewers, PlayerSpawn spawn);

    /** Removes the entity (and optional extra entities such as a seat) and the player-info entry. */
    void despawnPlayer(Collection<? extends Player> viewers, UUID profileId, int... entityIds);

    /** Removes entities without touching player info. */
    void removeEntities(Collection<? extends Player> viewers, int... entityIds);

    /** Relative move in 1/4096 block units plus body rotation (packed angle bytes). */
    void moveRelative(Collection<? extends Player> viewers, int entityId, short dx, short dy, short dz,
                      float yaw, float pitch, boolean onGround);

    /** Absolute position synchronisation (also used after discontinuities). */
    void positionSync(Collection<? extends Player> viewers, int entityId, double x, double y, double z,
                      float yaw, float pitch, boolean onGround);

    void headRotation(Collection<? extends Player> viewers, int entityId, float headYaw);

    /** Sends shared flags, pose, living-entity flags, skin layers and sleeping position. */
    void metadata(Collection<? extends Player> viewers, int entityId, Metadata metadata);

    void equipment(Collection<? extends Player> viewers, int entityId, Map<NpcSlot, ItemStack> equipment);

    /** Vanilla animate-packet action (0 swing main, 2 wake up, 3 swing off hand, 4 crit, 5 magic crit). */
    void animate(Collection<? extends Player> viewers, int entityId, int action);

    /** Vanilla entity event (e.g. 3 = death animation). */
    void entityEvent(Collection<? extends Player> viewers, int entityId, byte event);

    void hurtAnimation(Collection<? extends Player> viewers, int entityId, float yaw);

    /** Item pick-up animation: the item entity flies into the collector. */
    void collectItem(Collection<? extends Player> viewers, int itemEntityId, int collectorId, int amount);

    /** Spawns an invisible, packet-only item display used as a seat. */
    void spawnSeat(Collection<? extends Player> viewers, int seatId, UUID seatUuid, double x, double y, double z);

    void passengers(Collection<? extends Player> viewers, int vehicleId, int... passengerIds);

    /**
     * Creates a client-side team (when {@code create}) or adds members to it. NPC teams disable
     * collisions and hide nametags unless {@code nametagVisible}.
     */
    void team(Collection<? extends Player> viewers, String teamName, boolean nametagVisible, Collection<String> members,
              boolean create);

    void teamRemove(Collection<? extends Player> viewers, String teamName);

    /** Notifies neighbours of a block that was changed without physics (redstone, doors, ...). */
    void updateNeighbours(Block block);

    record Metadata(byte sharedFlags, NpcPose pose, byte livingFlags, byte skinParts, int[] sleepingPos,
                    boolean leftHanded) {
    }

    record PlayerSpawn(int entityId, UUID profileId, String profileName, String textureValue,
                       String textureSignature, double x, double y, double z, float yaw, float pitch,
                       float headYaw, Metadata metadata, Map<NpcSlot, ItemStack> equipment) {
    }
}
