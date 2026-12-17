package dev.canopii.kingdomnpcs.npc;

import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** What an NPC should look like this tick. Drivers write it; {@link LiveNpc#flush} sends the changes. */
public final class RenderState {

    public World world;
    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public float headYaw;
    public boolean onGround = true;
    public boolean sneaking;
    public boolean sprinting;
    public boolean swimming;
    public boolean gliding;
    public boolean onFire;
    public boolean invisible;
    public boolean riding;
    public NpcPose pose = NpcPose.STANDING;
    /** 0 none, 1 main hand raised, 2 off hand raised; bit 4 riptide. */
    public int hand;
    /** Bed position while sleeping in a bed, or null. */
    public int[] sleepingPos;
    /** Request an absolute position sync instead of a relative move (teleport, cut). */
    public boolean forceSync;
    public final EnumMap<NpcSlot, ItemStack> equipment = new EnumMap<>(NpcSlot.class);
    private boolean equipmentDirty = true;

    public void setEquipment(NpcSlot slot, ItemStack item) {
        ItemStack value = item == null || item.getType().isAir() ? null : item;
        ItemStack old = equipment.get(slot);
        if (!Objects.equals(old, value)) {
            if (value == null) {
                equipment.remove(slot);
            } else {
                equipment.put(slot, value);
            }
            equipmentDirty = true;
        }
    }

    public void setAllEquipment(Map<NpcSlot, ItemStack> items) {
        for (NpcSlot slot : NpcSlot.values()) {
            setEquipment(slot, items.get(slot));
        }
    }

    public boolean takeEquipmentDirty() {
        boolean dirty = equipmentDirty;
        equipmentDirty = false;
        return dirty;
    }

    public void markEquipmentDirty() {
        equipmentDirty = true;
    }

    public byte sharedFlags() {
        int flags = 0;
        if (onFire) {
            flags |= 0x01;
        }
        if (sneaking) {
            flags |= 0x02;
        }
        if (sprinting) {
            flags |= 0x08;
        }
        if (swimming) {
            flags |= 0x10;
        }
        if (invisible) {
            flags |= 0x20;
        }
        if (gliding) {
            flags |= 0x80;
        }
        return (byte) flags;
    }

    public byte livingFlags() {
        int flags = 0;
        if ((hand & 3) != 0) {
            flags |= 0x01;
            if ((hand & 3) == 2) {
                flags |= 0x02;
            }
        }
        if ((hand & 4) != 0) {
            flags |= 0x04;
        }
        return (byte) flags;
    }

    public void copyTransformFrom(RenderState other) {
        world = other.world;
        x = other.x;
        y = other.y;
        z = other.z;
        yaw = other.yaw;
        pitch = other.pitch;
        headYaw = other.headYaw;
    }
}
