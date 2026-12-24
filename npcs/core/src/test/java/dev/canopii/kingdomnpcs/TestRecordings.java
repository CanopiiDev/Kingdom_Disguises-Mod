package dev.canopii.kingdomnpcs;

import dev.canopii.kingdomnpcs.npc.NpcSlot;
import dev.canopii.kingdomnpcs.recording.Action;
import dev.canopii.kingdomnpcs.recording.FrameFlags;
import dev.canopii.kingdomnpcs.recording.Recording;
import dev.canopii.kingdomnpcs.recording.Vec3i;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Builds small recordings for tests. */
public final class TestRecordings {

    private TestRecordings() {
    }

    /** Walks +x one block per 10 ticks from tick 0 to {@code length}, one frame per tick. */
    public static Recording walk(String name, int length) {
        Recording rec = new Recording(name);
        rec.worlds().add("world");
        rec.author(UUID.fromString("10920508-d5d8-3eed-93d2-92f193afe7d7"), "Alice");
        rec.minecraftVersion("1.21.4");
        rec.sampleInterval(1);
        for (int t = 0; t <= length; t++) {
            rec.frames().add(t, 10 + t / 10.0, 64, 20, t * 3f, -10f, t * 3f, 0, 0, 0, 0);
        }
        return rec;
    }

    /** A walk with one of each kind of action. */
    public static Recording full() {
        Recording rec = walk("full", 100);
        rec.worlds().add("world_nether");
        rec.frames().setFlags(50, FrameFlags.CUT);
        rec.initialEquipment().put(NpcSlot.MAIN_HAND, new byte[]{1, 2, 3});
        rec.skin("value", "signature");
        rec.notes("notes");
        Vec3i pos = new Vec3i(11, 64, -3);
        UUID drop = UUID.randomUUID();
        List<Action> all = List.of(
                new Action.Swing(false),
                new Action.Equip(NpcSlot.HEAD, new byte[]{9}),
                new Action.BlockPlace(pos, "minecraft:stone", "minecraft:air", false),
                new Action.BlockBreak(pos, "minecraft:stone", new byte[]{4}),
                new Action.BlockProgress(pos, 5),
                new Action.BlockChange(pos, "minecraft:oak_door[open=false]", "minecraft:oak_door[open=true]"),
                new Action.Interact(pos, "minecraft:lever", true),
                new Action.ContainerOpen(pos),
                new Action.ContainerSlot(pos, 3, new byte[0], new byte[]{7}),
                new Action.ContainerClose(pos),
                new Action.ItemDrop(drop, new byte[]{5}, 1.5, 64, 2.5, 0.1, 0.2, 0.3, 40),
                new Action.ItemPickup(drop, new byte[]{5}, 1),
                new Action.Projectile("minecraft:arrow", new byte[0], 1, 65, 2, 0.5, 0.1, 1.5, true),
                new Action.Attack(UUID.randomUUID(), "minecraft:zombie", 6.5, true),
                new Action.Damage("ENTITY_ATTACK", 2.5),
                new Action.Death(),
                new Action.BedEnter(pos),
                new Action.BedLeave(),
                new Action.Consume(new byte[]{8}),
                new Action.Sound("minecraft:block.note_block.harp", 1f, 0.5f, pos),
                new Action.Marker("cue"),
                new Action.TntPrime(3.5, 64, -2.5, 0, 0.2, 0, 80, 4f));
        int tick = 1;
        for (Action action : all) {
            rec.addAction(tick, action);
            tick += 4;
        }
        rec.sortActions();
        return rec;
    }

    /** Record equality that compares byte arrays by content. */
    public static boolean sameAction(Action a, Action b) {
        if (a.getClass() != b.getClass()) {
            return false;
        }
        try {
            for (RecordComponent c : a.getClass().getRecordComponents()) {
                Object x = c.getAccessor().invoke(a);
                Object y = c.getAccessor().invoke(b);
                boolean same = x instanceof byte[] xa && y instanceof byte[] ya ? Arrays.equals(xa, ya)
                        : java.util.Objects.equals(x, y);
                if (!same) {
                    return false;
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return true;
    }
}
