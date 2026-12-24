package dev.canopii.kingdomnpcs.capture;

import dev.canopii.kingdomnpcs.npc.Items;
import dev.canopii.kingdomnpcs.playback.PlaybackFootprint;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.Vec3i;
import io.papermc.paper.event.block.BlockBreakProgressUpdateEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.projectiles.ProjectileSource;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Turns player events into recorded actions for players that are being recorded. All handlers run
 * at MONITOR priority and ignore cancelled events, so only things that actually happened are
 * recorded. The exception is block placing and breaking that a protection plugin (WorldGuard)
 * blocked: with {@code recording.record-blocked-actions} those are recorded anyway, so a scene can
 * be recorded on a protected set. Events caused by playback (items, projectiles, block changes) are filtered through
 * {@link PlaybackFootprint}.
 */
public final class CaptureListener implements Listener {

    private final RecordingManager manager;
    private final PlaybackFootprint footprint;
    private final Logger logger;
    /** Players told once that a protected area blocked them while recording. */
    private final java.util.Set<java.util.UUID> warned = new java.util.HashSet<>();

    public CaptureListener(RecordingManager manager, PlaybackFootprint footprint, Logger logger) {
        this.manager = manager;
        this.footprint = footprint;
        this.logger = logger;
    }

    private RecordingSession session(Entity entity) {
        if (!(entity instanceof Player player)) {
            return null;
        }
        RecordingSession session = manager.session(player);
        return session != null && session.isRecording() ? session : null;
    }

    private static Vec3i pos(Block block) {
        return new Vec3i(block.getX(), block.getY(), block.getZ());
    }

    // ------------------------------------------------------------------ animation

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwing(PlayerArmSwingEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session != null) {
            session.event(new Action.Swing(event.getHand() == EquipmentSlot.OFF_HAND));
        }
    }

    // ------------------------------------------------------------------ blocks

    /**
     * True if a cancelled event should still be recorded: a protection plugin such as WorldGuard
     * stopped the player, but the NPC should do it on playback (scenes put it back afterwards).
     */
    private boolean recordBlocked(Cancellable event, Player player) {
        if (!event.isCancelled()) {
            return true;
        }
        if (!manager.settings().recordBlocked()) {
            return false;
        }
        if (warned.add(player.getUniqueId())) {
            player.sendMessage(net.kyori.adventure.text.Component.text(
                    "This area is protected (WorldGuard?): the world does not change now, but the block is recorded "
                            + "and NPCs will place or break it on playback.", net.kyori.adventure.text.format.NamedTextColor.YELLOW));
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlace(BlockPlaceEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session == null || !recordBlocked(event, event.getPlayer())) {
            return;
        }
        boolean blocked = event.isCancelled();
        boolean offHand = event.getHand() == EquipmentSlot.OFF_HAND;
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState replaced : multi.getReplacedBlockStates()) {
                Block block = replaced.getBlock();
                placed(session, block, replaced.getBlockData().getAsString(), offHand, blocked);
            }
        } else {
            placed(session, event.getBlockPlaced(), event.getBlockReplacedState().getBlockData().getAsString(), offHand,
                    blocked);
        }
    }

    private void placed(RecordingSession session, Block block, String previous, boolean offHand, boolean blocked) {
        Vec3i pos = pos(block);
        String now = block.getBlockData().getAsString();
        if (!blocked) {
            // A blocked placement is undone by the server right after this event: nothing to watch.
            session.watch(block.getWorld(), pos);
            session.expect(pos, now);
        }
        session.event(new Action.BlockPlace(pos, now, previous, offHand));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session == null || !recordBlocked(event, event.getPlayer())) {
            return;
        }
        Block block = event.getBlock();
        Vec3i pos = pos(block);
        session.stopProgress();
        if (!event.isCancelled()) {
            session.watch(block.getWorld(), pos);
            session.expect(pos, "minecraft:air");
        }
        session.event(new Action.BlockBreak(pos, block.getBlockData().getAsString(),
                Items.toBytes(event.getPlayer().getInventory().getItemInMainHand())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onProgress(BlockBreakProgressUpdateEvent event) {
        RecordingSession session = session(event.getEntity());
        if (session == null) {
            return;
        }
        float progress = event.getProgress();
        int stage = progress <= 0 ? -1 : Math.min(9, (int) (progress * 10.0f));
        if (stage < 0) {
            session.stopProgress();
        } else {
            session.progress(pos(event.getBlock()), stage);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAbort(BlockDamageAbortEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session != null) {
            session.stopProgress();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                && event.getAction() != org.bukkit.event.block.Action.PHYSICAL) {
            return;
        }
        if (event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        RecordingSession session = session(event.getPlayer());
        Block block = event.getClickedBlock();
        if (session == null || block == null) {
            return;
        }
        Vec3i pos = pos(block);
        session.watch(block.getWorld(), pos);
        if (event.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            session.event(new Action.Interact(pos, block.getType().getKey().toString(),
                    event.getHand() == EquipmentSlot.OFF_HAND));
        }
    }

    // ------------------------------------------------------------------ containers

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session == null) {
            return;
        }
        Inventory inventory = event.getInventory();
        Location location = containerLocation(inventory);
        if (location == null) {
            return;
        }
        boolean trackContents = inventory.getType() != InventoryType.ENDER_CHEST;
        Vec3i pos = new Vec3i(location.getBlockX(), location.getBlockY(), location.getBlockZ());
        session.containerOpened(location.getWorld(), pos, inventory, trackContents);
    }

    private static Location containerLocation(Inventory inventory) {
        if (inventory instanceof DoubleChestInventory chest) {
            Inventory left = chest.getLeftSide();
            return left.getLocation();
        }
        if (inventory.getHolder(false) instanceof BlockInventoryHolder holder) {
            return holder.getBlock().getLocation();
        }
        if (inventory.getType() == InventoryType.ENDER_CHEST) {
            return inventory.getLocation();
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        RecordingSession session = session(event.getWhoClicked());
        if (session != null && session.isTrackingContainer(event.getView().getTopInventory())) {
            session.containerChanged();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        RecordingSession session = session(event.getWhoClicked());
        if (session != null && session.isTrackingContainer(event.getView().getTopInventory())) {
            session.containerChanged();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            RecordingSession session = manager.session(player);
            if (session != null) {
                session.containerClosed();
            }
        }
    }

    // ------------------------------------------------------------------ items

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session == null) {
            return;
        }
        Item item = event.getItemDrop();
        Location l = item.getLocation();
        org.bukkit.util.Vector v = item.getVelocity();
        session.event(new Action.ItemDrop(item.getUniqueId(), Items.toBytes(item.getItemStack()), l.getX(), l.getY(),
                l.getZ(), v.getX(), v.getY(), v.getZ(), item.getPickupDelay()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        RecordingSession session = session(event.getEntity());
        if (session == null || footprint.isPlaybackEntity(event.getItem().getUniqueId())) {
            return;
        }
        ItemStack stack = event.getItem().getItemStack();
        int amount = stack.getAmount() - Math.max(0, event.getRemaining());
        session.event(new Action.ItemPickup(event.getItem().getUniqueId(), Items.toBytes(stack), amount));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session != null) {
            session.event(new Action.Consume(Items.toBytes(event.getItem())));
        }
    }

    // ------------------------------------------------------------------ combat

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        ProjectileSource shooter = projectile.getShooter();
        if (!(shooter instanceof Player player)) {
            return;
        }
        RecordingSession session = session(player);
        if (session == null) {
            return;
        }
        ItemStack item = null;
        boolean critical = false;
        try {
            if (projectile instanceof AbstractArrow arrow) {
                item = arrow.getItemStack();
                critical = arrow.isCritical();
            } else if (projectile instanceof ThrowableProjectile throwable) {
                item = throwable.getItem();
            } else if (projectile instanceof Firework firework) {
                item = firework.getItem();
            }
        } catch (RuntimeException e) {
            logger.log(Level.FINE, "Could not read projectile item", e);
        }
        Location l = projectile.getLocation();
        org.bukkit.util.Vector v = projectile.getVelocity();
        session.event(new Action.Projectile(projectile.getType().getKey().toString(), Items.toBytes(item), l.getX(),
                l.getY(), l.getZ(), v.getX(), v.getY(), v.getZ(), critical));
    }

    /**
     * TNT the player lights directly (flint and steel, fire charge, burning arrow). TNT set off by
     * the explosion is not recorded: on playback the explosion sets it off again by itself.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTnt(TNTPrimeEvent event) {
        Entity priming = event.getPrimingEntity();
        if (priming instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            priming = shooter;
        }
        if (event.getCause() != TNTPrimeEvent.PrimeCause.PLAYER && event.getCause() != TNTPrimeEvent.PrimeCause.PROJECTILE) {
            return;
        }
        RecordingSession session = session(priming);
        if (session == null) {
            return;
        }
        Block block = event.getBlock();
        session.watch(block.getWorld(), pos(block));
        session.event(new Action.TntPrime(block.getX() + 0.5, block.getY(), block.getZ() + 0.5, 0, 0.2, 0, 80, 4f));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        RecordingSession session = session(event.getDamager());
        if (session == null) {
            return;
        }
        Entity target = event.getEntity();
        session.event(new Action.Attack(target.getUniqueId(), target.getType().getKey().toString(),
                event.getFinalDamage(), event.isCritical()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        RecordingSession session = session(event.getEntity());
        if (session != null && event.getFinalDamage() > 0) {
            session.event(new Action.Damage(event.getCause().name().toLowerCase(java.util.Locale.ROOT),
                    event.getFinalDamage()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        RecordingSession session = session(event.getEntity());
        if (session != null) {
            session.event(new Action.Death());
        }
    }

    // ------------------------------------------------------------------ beds, movement discontinuities

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session != null && event.getBedEnterResult() == PlayerBedEnterEvent.BedEnterResult.OK) {
            session.event(new Action.BedEnter(pos(event.getBed())));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWake(PlayerBedLeaveEvent event) {
        RecordingSession session = session(event.getPlayer());
        if (session != null) {
            session.event(new Action.BedLeave());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        RecordingSession session = manager.session(event.getPlayer());
        if (session != null) {
            session.markCut();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        RecordingSession session = manager.session(event.getPlayer());
        if (session != null) {
            session.markCut();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        RecordingSession session = manager.session(event.getPlayer());
        if (session != null) {
            session.markCut();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        warned.remove(event.getPlayer().getUniqueId());
        if (manager.session(event.getPlayer()) != null) {
            manager.stop(event.getPlayer().getUniqueId()).whenComplete((recording, error) -> {
                if (error != null) {
                    logger.log(Level.SEVERE, "Could not save the recording of " + event.getPlayer().getName(), error);
                } else {
                    logger.info(event.getPlayer().getName() + " left while recording; saved " + recording.name());
                }
            });
        }
    }
}
