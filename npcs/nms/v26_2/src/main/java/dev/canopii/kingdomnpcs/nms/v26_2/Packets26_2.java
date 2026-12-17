package dev.canopii.kingdomnpcs.nms.v26_2;

import com.mojang.authlib.GameProfile;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.datafixers.util.Pair;
import dev.canopii.kingdomnpcs.nms.NpcPackets;
import dev.canopii.kingdomnpcs.npc.NpcSlot;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Packet layer for Paper 26.2 (authlib 9 immutable {@code GameProfile} record). Player metadata
 * accessors moved to the new {@code net.minecraft.world.entity.Avatar} superclass, the main-hand
 * value is a {@code HumanoidArm}, entity type constants live in {@code EntityTypes} and entity ids
 * are allocated per world.
 */
public final class Packets26_2 implements NpcPackets {

    private static final EntityDataAccessor<Byte> SHARED_FLAGS = accessor(Entity.class, "DATA_SHARED_FLAGS_ID");
    private static final EntityDataAccessor<Pose> POSE = accessor(Entity.class, "DATA_POSE");
    private static final EntityDataAccessor<Byte> LIVING_FLAGS = accessor(LivingEntity.class, "DATA_LIVING_ENTITY_FLAGS");
    private static final EntityDataAccessor<Optional<BlockPos>> SLEEPING_POS = accessor(LivingEntity.class, "SLEEPING_POS_ID");
    private static final EntityDataAccessor<Byte> SKIN_PARTS = Avatar.DATA_PLAYER_MODE_CUSTOMISATION;
    private static final EntityDataAccessor<HumanoidArm> MAIN_HAND = accessor(Avatar.class, "DATA_PLAYER_MAIN_HAND");

    public Packets26_2(Plugin plugin) {
        // Plugin kept for symmetry with other adapters; nothing to initialise.
    }

    @SuppressWarnings("unchecked")
    private static <T> EntityDataAccessor<T> accessor(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return (EntityDataAccessor<T>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Missing entity data field " + owner.getSimpleName() + "." + name, e);
        }
    }

    @Override
    public String id() {
        return "26.2";
    }

    @Override
    public int nextEntityId(World world) {
        return Bukkit.getUnsafe().nextEntityId(world);
    }

    // ------------------------------------------------------------------ sending

    private static void send(Collection<? extends Player> viewers, Packet<?> packet) {
        for (Player viewer : viewers) {
            ServerPlayer handle = ((CraftPlayer) viewer).getHandle();
            if (handle.connection != null) {
                handle.connection.send(packet);
            }
        }
    }

    private static FriendlyByteBuf buffer() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    // ------------------------------------------------------------------ spawning

    @Override
    public void spawnPlayer(Collection<? extends Player> viewers, PlayerSpawn spawn) {
        Multimap<String, Property> properties = LinkedHashMultimap.create();
        if (spawn.textureValue() != null) {
            properties.put("textures", new Property("textures", spawn.textureValue(), spawn.textureSignature()));
        }
        GameProfile profile = new GameProfile(spawn.profileId(), spawn.profileName(), new PropertyMap(properties));
        ClientboundPlayerInfoUpdatePacket.Entry entry = new ClientboundPlayerInfoUpdatePacket.Entry(spawn.profileId(),
                profile, false, 0, GameType.SURVIVAL, null, true, 0, null);
        send(viewers, new ClientboundPlayerInfoUpdatePacket(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED), List.of(entry)));
        List<Packet<? super ClientGamePacketListener>> bundle = new ArrayList<>();
        bundle.add(new ClientboundAddEntityPacket(spawn.entityId(), spawn.profileId(), spawn.x(), spawn.y(), spawn.z(),
                spawn.pitch(), spawn.yaw(), EntityTypes.PLAYER, 0, Vec3.ZERO, spawn.headYaw()));
        bundle.add(new ClientboundSetEntityDataPacket(spawn.entityId(), dataValues(spawn.metadata())));
        ClientboundSetEquipmentPacket equipment = equipmentPacket(spawn.entityId(), spawn.equipment());
        if (equipment != null) {
            bundle.add(equipment);
        }
        bundle.add(rotateHead(spawn.entityId(), spawn.headYaw()));
        send(viewers, new ClientboundBundlePacket(bundle));
    }

    @Override
    public void despawnPlayer(Collection<? extends Player> viewers, UUID profileId, int... entityIds) {
        send(viewers, new ClientboundRemoveEntitiesPacket(entityIds));
        send(viewers, new ClientboundPlayerInfoRemovePacket(List.of(profileId)));
    }

    @Override
    public void removeEntities(Collection<? extends Player> viewers, int... entityIds) {
        send(viewers, new ClientboundRemoveEntitiesPacket(entityIds));
    }

    // ------------------------------------------------------------------ movement

    @Override
    public void moveRelative(Collection<? extends Player> viewers, int entityId, short dx, short dy, short dz,
                             float yaw, float pitch, boolean onGround) {
        send(viewers, new ClientboundMoveEntityPacket.PosRot(entityId, dx, dy, dz, Mth.packDegrees(yaw),
                Mth.packDegrees(pitch), onGround));
    }

    @Override
    public void positionSync(Collection<? extends Player> viewers, int entityId, double x, double y, double z,
                             float yaw, float pitch, boolean onGround) {
        send(viewers, new ClientboundEntityPositionSyncPacket(entityId,
                new PositionMoveRotation(new Vec3(x, y, z), Vec3.ZERO, yaw, pitch), onGround));
    }

    @Override
    public void headRotation(Collection<? extends Player> viewers, int entityId, float headYaw) {
        send(viewers, rotateHead(entityId, headYaw));
    }

    private static ClientboundRotateHeadPacket rotateHead(int entityId, float headYaw) {
        FriendlyByteBuf buf = buffer();
        buf.writeVarInt(entityId);
        buf.writeByte(Mth.packDegrees(headYaw));
        return ClientboundRotateHeadPacket.STREAM_CODEC.decode(buf);
    }

    // ------------------------------------------------------------------ state

    @Override
    public void metadata(Collection<? extends Player> viewers, int entityId, Metadata metadata) {
        send(viewers, new ClientboundSetEntityDataPacket(entityId, dataValues(metadata)));
    }

    private static List<SynchedEntityData.DataValue<?>> dataValues(Metadata m) {
        List<SynchedEntityData.DataValue<?>> values = new ArrayList<>(6);
        values.add(SynchedEntityData.DataValue.create(SHARED_FLAGS, m.sharedFlags()));
        values.add(SynchedEntityData.DataValue.create(POSE, Pose.valueOf(m.pose().name())));
        values.add(SynchedEntityData.DataValue.create(LIVING_FLAGS, m.livingFlags()));
        values.add(SynchedEntityData.DataValue.create(SKIN_PARTS, m.skinParts()));
        int[] bed = m.sleepingPos();
        values.add(SynchedEntityData.DataValue.create(SLEEPING_POS,
                bed == null ? Optional.empty() : Optional.of(new BlockPos(bed[0], bed[1], bed[2]))));
        values.add(SynchedEntityData.DataValue.create(MAIN_HAND, m.leftHanded() ? HumanoidArm.LEFT : HumanoidArm.RIGHT));
        return values;
    }

    @Override
    public void equipment(Collection<? extends Player> viewers, int entityId, Map<NpcSlot, ItemStack> equipment) {
        ClientboundSetEquipmentPacket packet = equipmentPacket(entityId, equipment);
        if (packet != null) {
            send(viewers, packet);
        }
    }

    private static ClientboundSetEquipmentPacket equipmentPacket(int entityId, Map<NpcSlot, ItemStack> equipment) {
        List<Pair<EquipmentSlot, net.minecraft.world.item.ItemStack>> list = new ArrayList<>();
        for (Map.Entry<NpcSlot, ItemStack> entry : equipment.entrySet()) {
            ItemStack item = entry.getValue();
            list.add(Pair.of(slot(entry.getKey()), item == null ? net.minecraft.world.item.ItemStack.EMPTY
                    : CraftItemStack.asNMSCopy(item)));
        }
        return list.isEmpty() ? null : new ClientboundSetEquipmentPacket(entityId, list);
    }

    private static EquipmentSlot slot(NpcSlot slot) {
        return switch (slot) {
            case MAIN_HAND -> EquipmentSlot.MAINHAND;
            case OFF_HAND -> EquipmentSlot.OFFHAND;
            case HEAD -> EquipmentSlot.HEAD;
            case CHEST -> EquipmentSlot.CHEST;
            case LEGS -> EquipmentSlot.LEGS;
            case FEET -> EquipmentSlot.FEET;
        };
    }

    // ------------------------------------------------------------------ effects

    @Override
    public void animate(Collection<? extends Player> viewers, int entityId, int action) {
        FriendlyByteBuf buf = buffer();
        buf.writeVarInt(entityId);
        buf.writeByte(action);
        send(viewers, ClientboundAnimatePacket.STREAM_CODEC.decode(buf));
    }

    @Override
    public void entityEvent(Collection<? extends Player> viewers, int entityId, byte event) {
        FriendlyByteBuf buf = buffer();
        buf.writeInt(entityId);
        buf.writeByte(event);
        send(viewers, ClientboundEntityEventPacket.STREAM_CODEC.decode(buf));
    }

    @Override
    public void hurtAnimation(Collection<? extends Player> viewers, int entityId, float yaw) {
        send(viewers, new ClientboundHurtAnimationPacket(entityId, yaw));
    }

    @Override
    public void collectItem(Collection<? extends Player> viewers, int itemEntityId, int collectorId, int amount) {
        send(viewers, new ClientboundTakeItemEntityPacket(itemEntityId, collectorId, amount));
    }

    // ------------------------------------------------------------------ seats

    @Override
    public void spawnSeat(Collection<? extends Player> viewers, int seatId, UUID seatUuid, double x, double y, double z) {
        send(viewers, new ClientboundAddEntityPacket(seatId, seatUuid, x, y, z, 0f, 0f, EntityTypes.ITEM_DISPLAY, 0,
                Vec3.ZERO, 0d));
    }

    @Override
    public void passengers(Collection<? extends Player> viewers, int vehicleId, int... passengerIds) {
        FriendlyByteBuf buf = buffer();
        buf.writeVarInt(vehicleId);
        buf.writeVarIntArray(passengerIds);
        send(viewers, ClientboundSetPassengersPacket.STREAM_CODEC.decode(buf));
    }

    // ------------------------------------------------------------------ teams

    @Override
    public void team(Collection<? extends Player> viewers, String teamName, boolean nametagVisible,
                     Collection<String> members, boolean create) {
        PlayerTeam team = new PlayerTeam(new Scoreboard(), teamName);
        team.setNameTagVisibility(nametagVisible ? Team.Visibility.ALWAYS : Team.Visibility.NEVER);
        team.setCollisionRule(Team.CollisionRule.NEVER);
        if (create) {
            team.getPlayers().addAll(members);
            send(viewers, ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
        } else {
            send(viewers, ClientboundSetPlayerTeamPacket.createMultiplePlayerPacket(team, members,
                    ClientboundSetPlayerTeamPacket.Action.ADD));
        }
    }

    @Override
    public void teamRemove(Collection<? extends Player> viewers, String teamName) {
        send(viewers, ClientboundSetPlayerTeamPacket.createRemovePacket(new PlayerTeam(new Scoreboard(), teamName)));
    }

    // ------------------------------------------------------------------ world

    @Override
    public void updateNeighbours(Block block) {
        ServerLevel level = ((CraftWorld) block.getWorld()).getHandle();
        BlockPos pos = new BlockPos(block.getX(), block.getY(), block.getZ());
        level.updateNeighborsAt(pos, level.getBlockState(pos).getBlock(), null);
    }
}
