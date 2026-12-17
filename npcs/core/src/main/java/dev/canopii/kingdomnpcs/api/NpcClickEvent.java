package dev.canopii.kingdomnpcs.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** A player clicked a KingdomNPCs NPC. Cancel it to suppress the NPC's click sequence. */
public final class NpcClickEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String npc;
    private final boolean attack;
    private boolean cancelled;

    public NpcClickEvent(Player player, String npc, boolean attack) {
        this.player = player;
        this.npc = npc;
        this.attack = attack;
    }

    public Player getPlayer() {
        return player;
    }

    /** The NPC's name. */
    public String getNpc() {
        return npc;
    }

    /** True for a left click (attack), false for a right click. */
    public boolean isAttack() {
        return attack;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
