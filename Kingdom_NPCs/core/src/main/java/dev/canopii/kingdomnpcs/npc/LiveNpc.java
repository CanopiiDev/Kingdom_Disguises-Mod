package dev.canopii.kingdomnpcs.npc;

import dev.canopii.kingdomnpcs.nms.NpcPackets;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Runtime side of an NPC: its entity ids, the players that currently see it, the state drivers write
 * each tick and the last state sent to clients. Packets are only sent when something changed.
 * Main thread only.
 */
public final class LiveNpc {

    private static final double NET_SCALE = 4096.0;

    private final Npc definition;
    private final NpcManager manager;
    private final boolean temporary;
    private final Predicate<Player> audience;
    private final RenderState state = new RenderState();
    private final Set<UUID> viewers = new LinkedHashSet<>();
    private final Map<UUID, float[]> lookAt = new HashMap<>();

    private World entityWorld;
    private int entityId;
    private int seatId;
    private final UUID seatUuid = UUID.randomUUID();

    private NpcDriver driver;
    private final List<NpcDriver> overlays = new ArrayList<>();

    // Last state sent to viewers.
    private long sentX;
    private long sentY;
    private long sentZ;
    private byte sentYaw;
    private byte sentPitch;
    private byte sentHead;
    private NpcPackets.Metadata sentMeta;
    private boolean seatActive;
    private double seatX;
    private double seatY;
    private double seatZ;
    private int ticksSinceSync;
    private boolean removed;

    LiveNpc(Npc definition, NpcManager manager, boolean temporary, Predicate<Player> audience) {
        this.definition = definition;
        this.manager = manager;
        this.temporary = temporary;
        this.audience = audience;
        resetToIdle();
    }

    // ------------------------------------------------------------------ state

    /** Puts the NPC back at its stored location, pose and equipment. */
    public void resetToIdle() {
        World world = Bukkit.getWorld(definition.world());
        state.world = world;
        state.x = definition.x();
        state.y = definition.y();
        state.z = definition.z();
        state.yaw = definition.yaw();
        state.pitch = definition.pitch();
        state.headYaw = definition.yaw();
        state.pose = definition.pose();
        state.sneaking = definition.pose() == NpcPose.CROUCHING;
        state.sprinting = false;
        state.swimming = false;
        state.gliding = false;
        state.onFire = false;
        state.invisible = false;
        state.hand = 0;
        state.sleepingPos = null;
        state.riding = definition.sitting();
        state.onGround = true;
        state.forceSync = true;
        EnumMap<NpcSlot, ItemStack> items = new EnumMap<>(NpcSlot.class);
        definition.equipment().forEach((slot, bytes) -> items.put(slot, Items.fromBytes(bytes)));
        state.setAllEquipment(items);
    }

    public RenderState state() {
        return state;
    }

    public Npc definition() {
        return definition;
    }

    public String name() {
        return definition.name();
    }

    public boolean temporary() {
        return temporary;
    }

    public int entityId() {
        return entityId;
    }

    public boolean removed() {
        return removed;
    }

    public Location location() {
        return new Location(state.world, state.x, state.y, state.z, state.yaw, state.pitch);
    }

    /** Player-like y of the rendered model (seated NPCs are lowered). */
    double renderY() {
        return state.riding && seatOwnedBySitPose() ? state.y + manager.settings().sitHeightOffset() : state.y;
    }

    private boolean seatOwnedBySitPose() {
        // A sit pose from the definition (not a recorded vehicle) sits on the block surface.
        return driver == null && definition.sitting();
    }

    // ------------------------------------------------------------------ drivers

    public NpcDriver driver() {
        return driver;
    }

    /** Replaces the main driver, stopping the previous one. */
    public void drive(NpcDriver next) {
        NpcDriver previous = this.driver;
        this.driver = next;
        if (previous != null && previous != next) {
            previous.stopped(this, NpcDriver.StopReason.REPLACED);
        }
    }

    public void stopDriver(NpcDriver.StopReason reason) {
        NpcDriver previous = this.driver;
        this.driver = null;
        if (previous != null) {
            previous.stopped(this, reason);
        }
    }

    public void addOverlay(NpcDriver overlay) {
        overlays.add(overlay);
    }

    public List<NpcDriver> overlays() {
        return Collections.unmodifiableList(overlays);
    }

    public void stopOverlays(NpcDriver.StopReason reason) {
        List<NpcDriver> copy = new ArrayList<>(overlays);
        overlays.clear();
        copy.forEach(o -> o.stopped(this, reason));
    }

    void tickDrivers() {
        if (driver != null) {
            NpcDriver current = driver;
            boolean keep;
            try {
                keep = current.tick(this);
            } catch (RuntimeException e) {
                manager.logger().log(java.util.logging.Level.SEVERE, "NPC driver failed for " + name(), e);
                keep = false;
            }
            if (!keep && driver == current) {
                driver = null;
                current.stopped(this, NpcDriver.StopReason.FINISHED);
            }
        }
        if (!overlays.isEmpty()) {
            Iterator<NpcDriver> it = overlays.iterator();
            while (it.hasNext()) {
                NpcDriver overlay = it.next();
                boolean keep;
                try {
                    keep = overlay.tick(this);
                } catch (RuntimeException e) {
                    manager.logger().log(java.util.logging.Level.SEVERE, "NPC overlay failed for " + name(), e);
                    keep = false;
                }
                if (!keep) {
                    it.remove();
                    overlay.stopped(this, NpcDriver.StopReason.FINISHED);
                }
            }
        }
    }

    public boolean idle() {
        return driver == null && overlays.isEmpty();
    }

    // ------------------------------------------------------------------ viewers

    public boolean canBeSeenBy(Player player) {
        return audience == null || audience.test(player);
    }

    public boolean isViewer(Player player) {
        return viewers.contains(player.getUniqueId());
    }

    public List<Player> viewerPlayers() {
        if (viewers.isEmpty()) {
            return List.of();
        }
        List<Player> list = new ArrayList<>(viewers.size());
        Iterator<UUID> it = viewers.iterator();
        while (it.hasNext()) {
            Player player = Bukkit.getPlayer(it.next());
            if (player == null || !player.isOnline()) {
                it.remove();
            } else {
                list.add(player);
            }
        }
        return list;
    }

    public int viewerCount() {
        return viewers.size();
    }

    void spawnFor(Player viewer) {
        if (entityWorld == null || removed) {
            return;
        }
        if (viewers.isEmpty()) {
            rebaseToState();
        }
        List<Player> one = List.of(viewer);
        manager.ensureTeam(viewer, definition);
        NpcPackets packets = manager.packets();
        float yaw = byteToAngle(sentYaw);
        float pitch = byteToAngle(sentPitch);
        packets.spawnPlayer(one, new NpcPackets.PlayerSpawn(entityId, definition.profileId(),
                definition.profileName(), definition.skin().value(), definition.skin().signature(),
                sentX / NET_SCALE, sentY / NET_SCALE, sentZ / NET_SCALE, yaw, pitch, byteToAngle(sentHead),
                currentMetadata(), new EnumMap<>(state.equipment)));
        if (seatActive) {
            packets.spawnSeat(one, seatId, seatUuid, seatX, seatY, seatZ);
            packets.passengers(one, seatId, entityId);
        }
        viewers.add(viewer.getUniqueId());
    }

    void despawnFor(Player viewer, boolean sendPackets) {
        if (viewers.remove(viewer.getUniqueId()) && sendPackets) {
            sendDespawn(List.of(viewer));
        }
        lookAt.remove(viewer.getUniqueId());
    }

    void forgetViewer(UUID viewer) {
        viewers.remove(viewer);
        lookAt.remove(viewer);
    }

    void despawnAll() {
        List<Player> all = viewerPlayers();
        if (!all.isEmpty()) {
            sendDespawn(all);
        }
        viewers.clear();
        lookAt.clear();
    }

    private void sendDespawn(List<Player> to) {
        if (seatActive) {
            manager.packets().despawnPlayer(to, definition.profileId(), entityId, seatId);
        } else {
            manager.packets().despawnPlayer(to, definition.profileId(), entityId);
        }
    }

    /** Despawns and spawns again for current viewers (skin or name changes). */
    public void respawn() {
        List<Player> all = viewerPlayers();
        despawnAll();
        for (Player player : all) {
            spawnFor(player);
        }
    }

    void remove() {
        despawnAll();
        removed = true;
        stopDriver(NpcDriver.StopReason.REMOVED);
        stopOverlays(NpcDriver.StopReason.REMOVED);
    }

    // ------------------------------------------------------------------ flushing

    /** Sends whatever changed since the last tick to current viewers. */
    void flush() {
        if (state.world != entityWorld) {
            despawnAll();
            entityWorld = state.world;
            if (entityWorld != null) {
                entityId = manager.packets().nextEntityId(entityWorld);
                seatId = manager.packets().nextEntityId(entityWorld);
                manager.reindex(this);
            }
            seatActive = false;
            rebaseToState();
            state.forceSync = false;
            state.takeEquipmentDirty();
            return;
        }
        if (entityWorld == null) {
            return;
        }
        List<Player> to = viewerPlayers();
        if (to.isEmpty()) {
            rebaseToState();
            state.forceSync = false;
            state.takeEquipmentDirty();
            return;
        }
        NpcPackets packets = manager.packets();
        double ry = renderY();
        long qx = Math.round(state.x * NET_SCALE);
        long qy = Math.round(ry * NET_SCALE);
        long qz = Math.round(state.z * NET_SCALE);
        byte yaw = angleToByte(state.yaw);
        byte pitch = angleToByte(state.pitch);
        long dx = qx - sentX;
        long dy = qy - sentY;
        long dz = qz - sentZ;
        boolean moved = dx != 0 || dy != 0 || dz != 0;
        boolean rotated = yaw != sentYaw || pitch != sentPitch;
        ticksSinceSync++;
        boolean far = Math.abs(dx) > Short.MAX_VALUE || Math.abs(dy) > Short.MAX_VALUE || Math.abs(dz) > Short.MAX_VALUE;
        if (state.forceSync || far || (moved && ticksSinceSync >= manager.settings().syncInterval())) {
            packets.positionSync(to, entityId, state.x, ry, state.z, state.yaw, state.pitch, state.onGround);
            sentX = qx;
            sentY = qy;
            sentZ = qz;
            sentYaw = yaw;
            sentPitch = pitch;
            ticksSinceSync = 0;
        } else if (moved || rotated) {
            packets.moveRelative(to, entityId, (short) dx, (short) dy, (short) dz, state.yaw, state.pitch,
                    state.onGround);
            sentX = qx;
            sentY = qy;
            sentZ = qz;
            sentYaw = yaw;
            sentPitch = pitch;
        }
        state.forceSync = false;
        byte head = angleToByte(state.headYaw);
        if (head != sentHead) {
            packets.headRotation(to, entityId, state.headYaw);
            sentHead = head;
        }
        NpcPackets.Metadata meta = currentMetadata();
        if (!metaEquals(meta, sentMeta)) {
            packets.metadata(to, entityId, meta);
            sentMeta = meta;
        }
        if (state.takeEquipmentDirty()) {
            packets.equipment(to, entityId, fullEquipment());
        }
        updateSeat(to, ry);
    }

    private void updateSeat(List<Player> to, double ry) {
        NpcPackets packets = manager.packets();
        if (state.riding) {
            double sy = ry + manager.settings().seatAttachment();
            if (!seatActive) {
                seatActive = true;
                seatX = state.x;
                seatY = sy;
                seatZ = state.z;
                packets.spawnSeat(to, seatId, seatUuid, seatX, seatY, seatZ);
                packets.passengers(to, seatId, entityId);
            } else if (seatX != state.x || seatY != sy || seatZ != state.z) {
                seatX = state.x;
                seatY = sy;
                seatZ = state.z;
                packets.positionSync(to, seatId, seatX, seatY, seatZ, 0, 0, false);
            }
        } else if (seatActive) {
            seatActive = false;
            packets.removeEntities(to, seatId);
            packets.positionSync(to, entityId, state.x, ry, state.z, state.yaw, state.pitch, state.onGround);
        }
    }

    private Map<NpcSlot, ItemStack> fullEquipment() {
        EnumMap<NpcSlot, ItemStack> all = new EnumMap<>(NpcSlot.class);
        for (NpcSlot slot : NpcSlot.values()) {
            ItemStack item = state.equipment.get(slot);
            all.put(slot, item == null ? ItemStack.empty() : item);
        }
        return all;
    }

    private void rebaseToState() {
        sentX = Math.round(state.x * NET_SCALE);
        sentY = Math.round(renderY() * NET_SCALE);
        sentZ = Math.round(state.z * NET_SCALE);
        sentYaw = angleToByte(state.yaw);
        sentPitch = angleToByte(state.pitch);
        sentHead = angleToByte(state.headYaw);
        sentMeta = currentMetadata();
        seatActive = state.riding;
        if (seatActive) {
            seatX = state.x;
            seatY = renderY() + manager.settings().seatAttachment();
            seatZ = state.z;
        }
        ticksSinceSync = 0;
    }

    private NpcPackets.Metadata currentMetadata() {
        return new NpcPackets.Metadata(state.sharedFlags(), state.pose, state.livingFlags(),
                (byte) manager.settings().skinLayers(), state.sleepingPos, definition.leftHanded());
    }

    private static boolean metaEquals(NpcPackets.Metadata a, NpcPackets.Metadata b) {
        return b != null && a.sharedFlags() == b.sharedFlags() && a.pose() == b.pose()
                && a.livingFlags() == b.livingFlags() && a.skinParts() == b.skinParts()
                && a.leftHanded() == b.leftHanded() && Arrays.equals(a.sleepingPos(), b.sleepingPos());
    }

    // ------------------------------------------------------------------ one-shot effects

    public void swing(boolean offHand) {
        List<Player> to = viewerPlayers();
        if (!to.isEmpty()) {
            manager.packets().animate(to, entityId, offHand ? 3 : 0);
        }
    }

    public void animate(int action) {
        List<Player> to = viewerPlayers();
        if (!to.isEmpty()) {
            manager.packets().animate(to, entityId, action);
        }
    }

    public void hurt() {
        List<Player> to = viewerPlayers();
        if (!to.isEmpty()) {
            manager.packets().hurtAnimation(to, entityId, state.yaw);
        }
    }

    public void entityEvent(byte event) {
        List<Player> to = viewerPlayers();
        if (!to.isEmpty()) {
            manager.packets().entityEvent(to, entityId, event);
        }
    }

    public void collect(int itemEntityId, int amount) {
        List<Player> to = viewerPlayers();
        if (!to.isEmpty()) {
            manager.packets().collectItem(to, itemEntityId, entityId, amount);
        }
    }

    /** Idle head tracking: every viewer sees the NPC look at them. */
    void lookAtViewers(double range) {
        double rangeSq = range * range;
        for (Player viewer : viewerPlayers()) {
            Location eye = viewer.getEyeLocation();
            double dx = eye.getX() - state.x;
            double dy = eye.getY() - (state.y + 1.62);
            double dz = eye.getZ() - state.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            float yaw;
            float pitch;
            if (distSq > rangeSq || !viewer.getWorld().equals(state.world)) {
                yaw = state.yaw;
                pitch = state.pitch;
            } else {
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            }
            float[] last = lookAt.get(viewer.getUniqueId());
            byte by = angleToByte(yaw);
            byte bp = angleToByte(pitch);
            if (last != null && angleToByte(last[0]) == by && angleToByte(last[1]) == bp) {
                continue;
            }
            lookAt.put(viewer.getUniqueId(), new float[]{yaw, pitch});
            List<Player> one = List.of(viewer);
            manager.packets().moveRelative(one, entityId, (short) 0, (short) 0, (short) 0, yaw, pitch, state.onGround);
            manager.packets().headRotation(one, entityId, yaw);
        }
    }

    /** After per-viewer look tracking ends, make sure every viewer gets the shared rotation again. */
    void clearLookAt() {
        if (lookAt.isEmpty()) {
            return;
        }
        lookAt.clear();
        List<Player> to = viewerPlayers();
        if (!to.isEmpty()) {
            manager.packets().moveRelative(to, entityId, (short) 0, (short) 0, (short) 0, state.yaw, state.pitch,
                    state.onGround);
            manager.packets().headRotation(to, entityId, state.headYaw);
        }
    }

    boolean hasLookAt() {
        return !lookAt.isEmpty();
    }

    static byte angleToByte(float degrees) {
        return (byte) Math.floor(degrees * 256.0f / 360.0f);
    }

    static float byteToAngle(byte value) {
        return value * 360.0f / 256.0f;
    }
}
