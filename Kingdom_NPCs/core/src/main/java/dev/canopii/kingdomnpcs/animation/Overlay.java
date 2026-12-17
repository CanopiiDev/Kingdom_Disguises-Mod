package dev.canopii.kingdomnpcs.animation;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.npc.RenderState;

/**
 * A timed animation layered on top of whatever the NPC is doing. While a main driver (playback,
 * walking) runs, it rewrites the state every tick and the overlay adds to it; while the NPC is
 * idle, the overlay works from the state it captured at its start and restores it at the end.
 */
abstract class Overlay implements NpcDriver {

    protected final String name;
    protected final int duration;
    protected int age;
    private boolean captured;
    protected double baseY;
    protected float baseYaw;
    protected float baseHead;
    protected float basePitch;

    Overlay(String name, int duration) {
        this.name = name;
        this.duration = Math.max(1, duration);
    }

    @Override
    public final boolean tick(LiveNpc npc) {
        RenderState s = npc.state();
        if (!captured) {
            captured = true;
            capture(s);
            start(npc);
        }
        if (npc.driver() != null) {
            // The main driver has written a fresh state this tick: animate relative to it.
            capture(s);
        }
        apply(npc, age);
        age++;
        return age < duration;
    }

    private void capture(RenderState s) {
        baseY = s.y;
        baseYaw = s.yaw;
        baseHead = s.headYaw;
        basePitch = s.pitch;
    }

    protected void start(LiveNpc npc) {
    }

    protected abstract void apply(LiveNpc npc, int t);

    /** Restores what this overlay changed (only needed while idle). */
    protected void restore(LiveNpc npc) {
        RenderState s = npc.state();
        s.y = baseY;
        s.headYaw = baseHead;
        s.pitch = basePitch;
    }

    @Override
    public void stopped(LiveNpc npc, StopReason reason) {
        if (npc.driver() == null && reason != StopReason.REMOVED) {
            restore(npc);
        }
    }

    @Override
    public String describe() {
        return name + " " + age + "/" + duration;
    }
}
