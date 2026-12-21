package dev.canopii.kingdomnpcs.playback;

import dev.canopii.kingdomnpcs.npc.Items;
import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.nms.NpcPackets;
import dev.canopii.kingdomnpcs.playback.PlaybackReport.Outcome;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.Vec3i;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Lidded;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Executes the recorded actions of one playback against the world. Each action is reproduced for
 * real where the world mode and the world allow it; everything else is reported, never silently
 * replaced by an animation.
 */
final class WorldInteractor {

    private final PlaybackServices services;
    private final LiveNpc npc;
    private final PlaybackOptions options;
    private final PlaybackReport report;
    /** VISUAL mode: fake blocks sent to viewers, to be reverted when playback ends. */
    private final Map<Location, Boolean> fakeBlocks = new HashMap<>();
    /** Containers this playback opened (so they can be closed if playback stops early). */
    private final Map<Location, Boolean> openContainers = new HashMap<>();

    WorldInteractor(PlaybackServices services, LiveNpc npc, PlaybackOptions options, PlaybackReport report) {
        this.services = services;
        this.npc = npc;
        this.options = options;
        this.report = report;
    }

    // ------------------------------------------------------------------ helpers

    private World world() {
        return npc.state().world;
    }

    private Location at(Vec3i pos) {
        return new Location(world(), pos.x() + options.blockDx(), pos.y() + options.blockDy(),
                pos.z() + options.blockDz());
    }

    private Location centre(Vec3i pos) {
        return at(pos).add(0.5, 0.5, 0.5);
    }

    private static String describe(Vec3i pos) {
        return pos.x() + " " + pos.y() + " " + pos.z();
    }

    private boolean loaded(Location location) {
        return location.getWorld() != null && location.getWorld().isChunkLoaded(location.getBlockX() >> 4,
                location.getBlockZ() >> 4);
    }

    private static BlockData parse(String data) {
        if (data == null || data.isEmpty()) {
            return null;
        }
        try {
            return Bukkit.createBlockData(data);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void sound(Location location, String key, float volume, float pitch) {
        if (location.getWorld() == null) {
            return;
        }
        if (options.worldMode() == WorldMode.REAL) {
            location.getWorld().playSound(location, key, SoundCategory.BLOCKS, volume, pitch);
        } else {
            for (Player viewer : npc.viewerPlayers()) {
                viewer.playSound(location, key, SoundCategory.BLOCKS, volume, pitch);
            }
        }
    }

    private void sound(Location location, org.bukkit.Sound sound, float volume, float pitch) {
        if (location.getWorld() == null) {
            return;
        }
        if (options.worldMode() == WorldMode.REAL) {
            location.getWorld().playSound(location, sound, SoundCategory.BLOCKS, volume, pitch);
        } else {
            for (Player viewer : npc.viewerPlayers()) {
                viewer.playSound(location, sound, SoundCategory.BLOCKS, volume, pitch);
            }
        }
    }

    private void fakeBlock(Location location, BlockData data) {
        fakeBlocks.put(location.toBlockLocation(), Boolean.TRUE);
        for (Player viewer : npc.viewerPlayers()) {
            viewer.sendBlockChange(location, data);
        }
    }

    /**
     * Sets a block for real (marking it as a playback change so recordings ignore it), deferring it
     * if the chunk is not loaded.
     */
    private boolean setReal(Location location, BlockData data, int tick, String what) {
        if (!loaded(location)) {
            services.pending().add(new PendingBlockChanges.Change(location.getWorld().getName(),
                    location.getBlockX(), location.getBlockY(), location.getBlockZ(), data.getAsString()));
            report.note(Outcome.DEFERRED, tick, what + " at " + location.getBlockX() + " " + location.getBlockY()
                    + " " + location.getBlockZ() + " (chunk not loaded)");
            return false;
        }
        services.footprint().markBlock(location.getWorld(), location.getBlockX(), location.getBlockY(),
                location.getBlockZ());
        Block block = location.getBlock();
        services.watch().beforeChange(npc, block);
        block.setBlockData(data, false);
        return true;
    }

    // ------------------------------------------------------------------ dispatch

    void execute(int tick, Action action) {
        try {
            switch (action) {
                case Action.Swing swing -> {
                    npc.swing(swing.offHand());
                    report.count(Outcome.NPC);
                }
                case Action.Equip equip -> {
                    npc.state().setEquipment(equip.slot(), Items.fromBytes(equip.item()));
                    report.count(Outcome.NPC);
                }
                case Action.BlockPlace place -> place(tick, place);
                case Action.BlockBreak broken -> breakBlock(tick, broken);
                case Action.BlockProgress progress -> progress(progress);
                case Action.BlockChange change -> change(tick, change);
                case Action.Interact interact -> interact(tick, interact);
                case Action.ContainerOpen open -> container(tick, open.pos(), true);
                case Action.ContainerClose close -> container(tick, close.pos(), false);
                case Action.ContainerSlot slot -> containerSlot(tick, slot);
                case Action.ItemDrop drop -> drop(tick, drop);
                case Action.ItemPickup pickup -> pickup(tick, pickup);
                case Action.Projectile projectile -> projectile(tick, projectile);
                case Action.Attack attack -> attack(tick, attack);
                case Action.TntPrime tnt -> tnt(tick, tnt);
                case Action.Damage damage -> {
                    npc.hurt();
                    Location loc = npc.location();
                    sound(loc, "entity.player.hurt", 1.0f, 1.0f);
                    report.count(Outcome.NPC);
                }
                case Action.Death death -> {
                    npc.entityEvent((byte) 3);
                    report.note(Outcome.VISUAL, tick, "death: sound and pose only (NPCs have no health)");
                }
                case Action.BedEnter bed -> {
                    Location loc = at(bed.pos());
                    npc.state().sleepingPos = new int[]{loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()};
                    report.note(Outcome.VISUAL, tick, "sleep in bed at " + describe(bed.pos())
                            + " (bed is not marked occupied)");
                }
                case Action.BedLeave leave -> {
                    npc.state().sleepingPos = null;
                    report.count(Outcome.NPC);
                }
                case Action.Consume consume -> {
                    ItemStack item = Items.fromBytes(consume.item());
                    if (item.getType().isEdible()) {
                        sound(npc.location(), "entity.player.burp", 0.5f, 1.0f);
                    }
                    report.count(Outcome.NPC);
                }
                case Action.Sound sound -> {
                    Location loc = sound.at() == null ? npc.location() : centre(sound.at());
                    sound(loc, sound.key(), sound.volume(), sound.pitch());
                    report.count(Outcome.VISUAL);
                }
                case Action.Marker marker -> {
                    services.markers().accept(npc, marker.label());
                    report.count(Outcome.NPC);
                }
            }
        } catch (RuntimeException e) {
            report.note(Outcome.SKIPPED, tick, action.getClass().getSimpleName() + " failed: " + e.getMessage());
            services.logger().log(java.util.logging.Level.WARNING, "Playback action failed for " + npc.name(), e);
        }
    }

    // ------------------------------------------------------------------ blocks

    private void place(int tick, Action.BlockPlace place) {
        Location loc = at(place.pos());
        BlockData data = parse(place.data());
        if (data == null) {
            report.note(Outcome.SKIPPED, tick, "unknown block data " + place.data());
            return;
        }
        if (options.worldMode() == WorldMode.NONE) {
            report.count(Outcome.SKIPPED);
            return;
        }
        if (options.worldMode() == WorldMode.VISUAL) {
            fakeBlock(loc, data);
            sound(loc.clone().add(0.5, 0.5, 0.5), data.getSoundGroup().getPlaceSound(), 1.0f, 0.8f);
            report.count(Outcome.VISUAL);
            return;
        }
        if (loaded(loc)) {
            Block block = loc.getBlock();
            BlockData previous = parse(place.previous());
            BlockData current = block.getBlockData();
            boolean matches = current.matches(data) || previous == null || current.matches(previous)
                    || block.isReplaceable() || block.getType().isAir();
            if (!matches) {
                report.note(Outcome.CONFLICT, tick, "place " + data.getMaterial().getKey().getKey() + " at "
                        + describe(place.pos()) + ": block is now " + current.getMaterial().getKey().getKey());
                return;
            }
        }
        if (setReal(loc, data, tick, "place " + data.getMaterial().getKey().getKey())) {
            loc.getWorld().playSound(loc.clone().add(0.5, 0.5, 0.5), data.getSoundGroup().getPlaceSound(),
                    SoundCategory.BLOCKS, 1.0f, 0.8f);
            report.count(Outcome.REAL);
        }
    }

    private void breakBlock(int tick, Action.BlockBreak broken) {
        Location loc = at(broken.pos());
        progress(new Action.BlockProgress(broken.pos(), -1));
        if (options.worldMode() == WorldMode.NONE) {
            report.count(Outcome.SKIPPED);
            return;
        }
        BlockData air = Material.AIR.createBlockData();
        if (options.worldMode() == WorldMode.VISUAL) {
            BlockData previous = parse(broken.previous());
            fakeBlock(loc, air);
            if (previous != null) {
                for (Player viewer : npc.viewerPlayers()) {
                    viewer.spawnParticle(Particle.BLOCK, loc.clone().add(0.5, 0.5, 0.5), 30, 0.25, 0.25, 0.25, previous);
                    viewer.playSound(loc, previous.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, 1.0f, 0.8f);
                }
            }
            report.count(Outcome.VISUAL);
            return;
        }
        if (!loaded(loc)) {
            setReal(loc, air, tick, "break");
            return;
        }
        Block block = loc.getBlock();
        if (block.getType().isAir()) {
            report.note(Outcome.MISSING_TARGET, tick, "break at " + describe(broken.pos()) + ": block already gone");
            return;
        }
        BlockData previous = parse(broken.previous());
        if (previous != null && previous.getMaterial() != block.getType()) {
            report.note(Outcome.CONFLICT, tick, "break " + previous.getMaterial().getKey().getKey() + " at "
                    + describe(broken.pos()) + ": block is now " + block.getType().getKey().getKey());
            return;
        }
        services.footprint().markBlock(loc.getWorld(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        services.watch().beforeChange(npc, block);
        BlockData before = block.getBlockData();
        if (options.blockDrops()) {
            ItemStack tool = Items.fromBytes(broken.tool());
            block.breakNaturally(tool, true);
        } else {
            Location mid = loc.clone().add(0.5, 0.5, 0.5);
            loc.getWorld().spawnParticle(Particle.BLOCK, mid, 30, 0.25, 0.25, 0.25, before);
            loc.getWorld().playSound(mid, before.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, 1.0f, 0.8f);
            block.setBlockData(air, false);
        }
        services.packets().updateNeighbours(block);
        report.count(Outcome.REAL);
    }

    private void progress(Action.BlockProgress progress) {
        Location loc = at(progress.pos());
        float value = progress.stage() < 0 ? 0f : Math.min(1f, (progress.stage() + 0.5f) / 9f);
        for (Player viewer : npc.viewerPlayers()) {
            if (viewer.getWorld().equals(loc.getWorld())) {
                viewer.sendBlockDamage(loc, value, npc.entityId());
            }
        }
        if (progress.stage() >= 0) {
            report.count(Outcome.NPC);
        }
    }

    private void change(int tick, Action.BlockChange change) {
        Location loc = at(change.pos());
        BlockData to = parse(change.to());
        if (to == null) {
            report.note(Outcome.SKIPPED, tick, "unknown block data " + change.to());
            return;
        }
        if (options.worldMode() == WorldMode.NONE) {
            report.count(Outcome.SKIPPED);
            return;
        }
        BlockData from = parse(change.from());
        InteractionSounds.Cue cue = InteractionSounds.forChange(from, to);
        if (options.worldMode() == WorldMode.VISUAL) {
            fakeBlock(loc, to);
            if (cue != null) {
                sound(loc.clone().add(0.5, 0.5, 0.5), cue.key(), 1.0f, cue.pitch());
            }
            report.count(Outcome.VISUAL);
            return;
        }
        if (loaded(loc)) {
            BlockData current = loc.getBlock().getBlockData();
            if (current.matches(to)) {
                report.count(Outcome.REAL);
                return; // already in the recorded state (e.g. the door was opened by the first half)
            }
            if (from != null && !current.matches(from) && current.getMaterial() != from.getMaterial()) {
                report.note(Outcome.CONFLICT, tick, "change at " + describe(change.pos()) + ": expected "
                        + from.getMaterial().getKey().getKey() + " but found " + current.getMaterial().getKey().getKey());
                return;
            }
        }
        if (setReal(loc, to, tick, "change to " + to.getMaterial().getKey().getKey())) {
            services.packets().updateNeighbours(loc.getBlock());
            if (cue != null) {
                sound(loc.clone().add(0.5, 0.5, 0.5), cue.key(), 1.0f, cue.pitch());
            }
            report.count(Outcome.REAL);
        }
    }

    private void interact(int tick, Action.Interact interact) {
        // The click itself has no world effect; its effects follow as BlockChange/container actions.
        Location loc = at(interact.pos());
        if (options.worldMode() == WorldMode.REAL && loaded(loc)) {
            Material material = loc.getBlock().getType();
            NamespacedKey recorded = NamespacedKey.fromString(interact.block());
            if (recorded != null && !material.getKey().equals(recorded)) {
                report.note(Outcome.MISSING_TARGET, tick, "interaction with " + recorded.getKey() + " at "
                        + describe(interact.pos()) + ": block is now " + material.getKey().getKey());
                return;
            }
        }
        report.count(Outcome.NPC);
    }

    // ------------------------------------------------------------------ containers

    private void container(int tick, Vec3i pos, boolean open) {
        Location loc = at(pos);
        if (options.worldMode() != WorldMode.REAL) {
            report.count(options.worldMode() == WorldMode.NONE ? Outcome.SKIPPED : Outcome.VISUAL);
            return;
        }
        if (!loaded(loc)) {
            report.note(Outcome.MISSING_TARGET, tick, (open ? "open" : "close") + " container at " + describe(pos)
                    + ": chunk not loaded");
            return;
        }
        BlockState state = loc.getBlock().getState(false);
        if (state instanceof Lidded lidded) {
            if (open) {
                lidded.open();
                openContainers.put(loc.toBlockLocation(), Boolean.TRUE);
            } else {
                lidded.close();
                openContainers.remove(loc.toBlockLocation());
            }
            report.count(Outcome.REAL);
        } else if (state instanceof Container) {
            report.count(Outcome.REAL); // furnaces, hoppers etc. have no lid animation
        } else {
            report.note(Outcome.MISSING_TARGET, tick, "container at " + describe(pos) + " is gone (now "
                    + loc.getBlock().getType().getKey().getKey() + ")");
        }
    }

    private void containerSlot(int tick, Action.ContainerSlot slot) {
        Location loc = at(slot.pos());
        if (options.worldMode() != WorldMode.REAL) {
            report.count(options.worldMode() == WorldMode.NONE ? Outcome.SKIPPED : Outcome.VISUAL);
            return;
        }
        if (!loaded(loc)) {
            report.note(Outcome.MISSING_TARGET, tick, "container slot at " + describe(slot.pos()) + ": chunk not loaded");
            return;
        }
        if (!(loc.getBlock().getState(false) instanceof Container container)) {
            report.note(Outcome.MISSING_TARGET, tick, "container at " + describe(slot.pos()) + " is gone");
            return;
        }
        Inventory inventory = container.getInventory();
        if (slot.slot() < 0 || slot.slot() >= inventory.getSize()) {
            report.note(Outcome.CONFLICT, tick, "container at " + describe(slot.pos()) + " has no slot " + slot.slot());
            return;
        }
        ItemStack current = inventory.getItem(slot.slot());
        ItemStack before = Items.fromBytes(slot.before());
        if (!sameItem(current, before)) {
            report.note(Outcome.CONFLICT, tick, "slot " + slot.slot() + " of container at " + describe(slot.pos())
                    + " holds " + Items.describe(Items.toBytes(current)) + ", expected " + Items.describe(slot.before()));
            return;
        }
        ItemStack after = Items.fromBytes(slot.after());
        services.watch().beforeChange(npc, loc.getBlock());
        inventory.setItem(slot.slot(), after.isEmpty() ? null : after);
        report.count(Outcome.REAL);
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        boolean emptyA = a == null || a.isEmpty();
        boolean emptyB = b == null || b.isEmpty();
        if (emptyA || emptyB) {
            return emptyA == emptyB;
        }
        return a.equals(b);
    }

    // ------------------------------------------------------------------ items

    private void drop(int tick, Action.ItemDrop drop) {
        if (options.worldMode() == WorldMode.NONE) {
            report.count(Outcome.SKIPPED);
            return;
        }
        ItemStack stack = Items.fromBytes(drop.item());
        if (stack.isEmpty()) {
            report.note(Outcome.SKIPPED, tick, "drop of an unreadable item");
            return;
        }
        Location loc = new Location(world(), drop.x() + options.dx(), drop.y() + options.dy(), drop.z() + options.dz());
        if (!loaded(loc)) {
            report.note(Outcome.MISSING_TARGET, tick, "drop " + Items.describe(drop.item()) + ": chunk not loaded");
            return;
        }
        Item item = loc.getWorld().dropItem(loc, stack, spawned -> {
            spawned.setVelocity(new Vector(drop.vx(), drop.vy(), drop.vz()));
            spawned.setPickupDelay(Math.max(drop.pickupDelay(), 10));
            spawned.setCanPlayerPickup(false);
            spawned.setCanMobPickup(false);
            services.items().adopt(spawned, drop.dropId());
        });
        services.watch().spawned(npc, item);
        Objects.requireNonNull(item);
        report.count(options.worldMode() == WorldMode.REAL ? Outcome.REAL : Outcome.VISUAL);
    }

    private void pickup(int tick, Action.ItemPickup pickup) {
        if (options.worldMode() == WorldMode.NONE) {
            report.count(Outcome.SKIPPED);
            return;
        }
        Item item = services.items().find(pickup.dropId());
        if (item == null && options.worldMode() == WorldMode.REAL) {
            item = nearbyItem(Items.fromBytes(pickup.item()));
        }
        if (item == null) {
            report.note(Outcome.MISSING_TARGET, tick, "pick up " + Items.describe(pickup.item()) + ": item not found");
            return;
        }
        ItemStack stack = item.getItemStack();
        int amount = Math.min(Math.max(1, pickup.amount()), stack.getAmount());
        npc.collect(item.getEntityId(), amount);
        if (amount >= stack.getAmount()) {
            services.items().forget(item);
            item.remove();
        } else {
            stack.setAmount(stack.getAmount() - amount);
            item.setItemStack(stack);
        }
        sound(npc.location(), "entity.item.pickup", 0.2f, 1.4f);
        report.count(Outcome.REAL);
    }

    /** An item of the same kind near the NPC (for pickups of drops that were not made by playback). */
    private Item nearbyItem(ItemStack wanted) {
        if (wanted.isEmpty() || world() == null) {
            return null;
        }
        Location here = npc.location();
        if (!loaded(here)) {
            return null;
        }
        Item best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity entity : world().getNearbyEntities(here, 2.5, 1.5, 2.5)) {
            if (entity instanceof Item item && item.isValid() && item.getItemStack().isSimilar(wanted)) {
                double dist = entity.getLocation().distanceSquared(here);
                if (dist < bestDist) {
                    best = item;
                    bestDist = dist;
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ combat

    private void projectile(int tick, Action.Projectile shot) {
        Location loc = new Location(world(), shot.x() + options.dx(), shot.y() + options.dy(), shot.z() + options.dz());
        InteractionSounds.Cue cue = InteractionSounds.forProjectile(shot.entityType());
        if (cue != null) {
            float pitch = cue.pitch() == 1.0f ? 1.0f : 0.4f + cue.pitch() * 0.4f;
            sound(loc, cue.key(), 1.0f, pitch);
        }
        if (options.worldMode() != WorldMode.REAL) {
            report.note(options.worldMode() == WorldMode.NONE ? Outcome.SKIPPED : Outcome.VISUAL, tick,
                    "projectile " + shot.entityType() + " not spawned (world mode " + options.worldMode() + ")");
            return;
        }
        NamespacedKey key = NamespacedKey.fromString(shot.entityType());
        EntityType type = key == null ? null : Registry.ENTITY_TYPE.get(key);
        if (type == null || type.getEntityClass() == null || !Projectile.class.isAssignableFrom(type.getEntityClass())
                || !type.isSpawnable()) {
            report.note(Outcome.SKIPPED, tick, "projectile type " + shot.entityType() + " cannot be spawned");
            return;
        }
        if (!loaded(loc)) {
            report.note(Outcome.MISSING_TARGET, tick, "projectile " + shot.entityType() + ": chunk not loaded");
            return;
        }
        ItemStack item = Items.fromBytes(shot.item());
        Entity entity = loc.getWorld().spawn(loc, type.getEntityClass(), spawned -> {
            spawned.setVelocity(new Vector(shot.vx(), shot.vy(), shot.vz()));
            if (spawned instanceof AbstractArrow arrow) {
                arrow.setCritical(shot.critical());
                arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                if (!item.isEmpty()) {
                    arrow.setItemStack(item);
                }
            } else if (spawned instanceof ThrowableProjectile throwable && !item.isEmpty()) {
                throwable.setItem(item);
            } else if (spawned instanceof Firework firework && item.getItemMeta() instanceof FireworkMeta meta) {
                firework.setFireworkMeta(meta);
            }
            services.items().adopt(spawned, null);
        });
        Objects.requireNonNull(entity);
        services.watch().spawned(npc, entity);
        report.count(Outcome.REAL);
    }

    private void tnt(int tick, Action.TntPrime tnt) {
        Location loc = new Location(world(), tnt.x() + options.dx(), tnt.y() + options.dy(), tnt.z() + options.dz());
        if (options.worldMode() != WorldMode.REAL) {
            sound(loc, "entity.tnt.primed", 1.0f, 1.0f);
            report.note(options.worldMode() == WorldMode.NONE ? Outcome.SKIPPED : Outcome.VISUAL, tick,
                    "TNT not lit (world mode " + options.worldMode() + ")");
            return;
        }
        if (!loaded(loc)) {
            report.note(Outcome.MISSING_TARGET, tick, "TNT: chunk not loaded");
            return;
        }
        TNTPrimed primed = loc.getWorld().spawn(loc, TNTPrimed.class, spawned -> {
            spawned.setFuseTicks(Math.max(1, tnt.fuse()));
            spawned.setVelocity(new Vector(tnt.vx(), tnt.vy(), tnt.vz()));
            if (tnt.power() > 0) {
                spawned.setYield(tnt.power());
            }
            services.footprint().markEntity(spawned.getUniqueId());
        });
        sound(loc, "entity.tnt.primed", 1.0f, 1.0f);
        services.watch().spawned(npc, primed);
        report.count(Outcome.REAL);
    }

    private void attack(int tick, Action.Attack attack) {
        LiveNpc actor = options.actors() == null ? null : options.actors().apply(attack.target());
        Location soundAt = npc.location();
        sound(soundAt, attack.critical() ? "entity.player.attack.crit" : "entity.player.attack.strong", 1.0f, 1.0f);
        if (actor != null) {
            actor.hurt();
            if (attack.critical()) {
                crit(actor.location());
            }
            report.count(Outcome.NPC);
            return;
        }
        if (options.worldMode() != WorldMode.REAL) {
            report.note(options.worldMode() == WorldMode.NONE ? Outcome.SKIPPED : Outcome.VISUAL, tick,
                    "attack on " + attack.entityType() + " (no damage in world mode " + options.worldMode() + ")");
            return;
        }
        Entity target = Bukkit.getEntity(attack.target());
        if (!(target instanceof LivingEntity living) || !living.isValid() || !living.getWorld().equals(world())
                || living.getLocation().distanceSquared(npc.location()) > 64) {
            report.note(Outcome.MISSING_TARGET, tick, "attack on " + attack.entityType() + ": target not near the NPC");
            return;
        }
        living.damage(attack.damage());
        if (attack.critical()) {
            crit(living.getLocation());
        }
        report.count(Outcome.REAL);
    }

    private void crit(Location at) {
        for (Player viewer : npc.viewerPlayers()) {
            viewer.spawnParticle(Particle.CRIT, at.clone().add(0, 1.0, 0), 12, 0.3, 0.4, 0.3, 0.2);
        }
    }

    // ------------------------------------------------------------------ cleanup

    /** Reverts fake blocks for viewers, closes containers left open, clears break progress. */
    void cleanup() {
        if (!fakeBlocks.isEmpty()) {
            List<Player> viewers = npc.viewerPlayers();
            for (Location loc : fakeBlocks.keySet()) {
                if (loc.getWorld() == null || !loaded(loc)) {
                    continue;
                }
                BlockData real = loc.getBlock().getBlockData();
                for (Player viewer : viewers) {
                    if (viewer.getWorld().equals(loc.getWorld())) {
                        viewer.sendBlockChange(loc, real);
                    }
                }
            }
            fakeBlocks.clear();
        }
        for (Location loc : openContainers.keySet()) {
            if (loaded(loc) && loc.getBlock().getState(false) instanceof Lidded lidded) {
                lidded.close();
            }
        }
        openContainers.clear();
    }

    NpcPackets packets() {
        return services.packets();
    }
}
