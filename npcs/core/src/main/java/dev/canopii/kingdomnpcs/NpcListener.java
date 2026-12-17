package dev.canopii.kingdomnpcs;

import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import dev.canopii.kingdomnpcs.api.NpcClickEvent;
import dev.canopii.kingdomnpcs.npc.LiveNpc;
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Player and world events for NPC visibility, clicks and playback bookkeeping. */
final class NpcListener implements Listener {

    private final KingdomNPCsPlugin plugin;
    private final Map<UUID, Long> lastClick = new HashMap<>();

    NpcListener(KingdomNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        plugin.npcs().playerQuit(event.getPlayer());
        plugin.editor().playerQuit(event.getPlayer());
        lastClick.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        plugin.npcs().playerReset(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        plugin.npcs().playerReset(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(PlayerChunkUnloadEvent event) {
        plugin.npcs().chunkUnloaded(event.getPlayer(), event.getChunk().getX(), event.getChunk().getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        int applied = plugin.playback().services().pending().applyChunk(event.getWorld(), event.getChunk().getX(),
                event.getChunk().getZ());
        if (applied > 0) {
            plugin.getLogger().info("Applied " + applied + " deferred playback block change(s) in chunk "
                    + event.getChunk().getX() + "," + event.getChunk().getZ() + " of " + event.getWorld().getName());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent event) {
        if (plugin.playback().services().items().isPlaybackEntity(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onUse(PlayerUseUnknownEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        LiveNpc npc = plugin.npcs().byEntityId(event.getEntityId());
        if (npc == null) {
            return;
        }
        if (event.isAttack() && plugin.settings().clickRightOnly()) {
            return;
        }
        Player player = event.getPlayer();
        // The client sends INTERACT and INTERACT_AT for one right click; handle one per 4 ticks.
        long now = Bukkit.getCurrentTick();
        Long last = lastClick.get(player.getUniqueId());
        if (last != null && now - last < 4) {
            return;
        }
        lastClick.put(player.getUniqueId(), now);
        Runnable handle = () -> {
            if (npc.removed()) {
                return;
            }
            NpcClickEvent click = new NpcClickEvent(player, npc.name(), event.isAttack());
            Bukkit.getPluginManager().callEvent(click);
            if (!click.isCancelled()) {
                plugin.sequences().click(npc, player);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            handle.run();
        } else {
            Bukkit.getScheduler().runTask(plugin.host(), handle);
        }
    }
}
