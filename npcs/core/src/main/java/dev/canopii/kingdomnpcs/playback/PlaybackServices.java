package dev.canopii.kingdomnpcs.playback;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.nms.NpcPackets;

import java.util.function.BiConsumer;
import java.util.logging.Logger;

/** Shared services a playback needs to touch the world. */
public record PlaybackServices(NpcPackets packets, PlaybackFootprint footprint, PlaybackItems items,
                               PendingBlockChanges pending, BiConsumer<LiveNpc, String> markers, Logger logger,
                               WorldWatch watch) {
}
