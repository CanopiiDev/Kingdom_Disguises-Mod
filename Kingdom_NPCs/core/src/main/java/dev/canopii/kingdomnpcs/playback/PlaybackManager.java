package dev.canopii.kingdomnpcs.playback;

import dev.canopii.kingdomnpcs.npc.LiveNpc;
import dev.canopii.kingdomnpcs.npc.NpcDriver;
import dev.canopii.kingdomnpcs.recording.Recording;

import java.util.HashMap;
import java.util.Map;

/** Starts playbacks and keeps the last report per NPC. */
public final class PlaybackManager {

    private final PlaybackServices services;
    private final Map<String, PlaybackReport> lastReports = new HashMap<>();
    private long ticks;

    public PlaybackManager(PlaybackServices services) {
        this.services = services;
    }

    public PlaybackServices services() {
        return services;
    }

    /** Starts playing {@code recording} on {@code npc}, replacing whatever it was doing. */
    public PlaybackDriver play(LiveNpc npc, Recording recording, PlaybackOptions options) {
        if (recording.frames().isEmpty()) {
            throw new IllegalArgumentException("Recording " + recording.name() + " has no frames");
        }
        PlaybackDriver driver = new PlaybackDriver(services, npc, recording, options);
        driver.onStop((d, reason) -> lastReports.put(npc.name(), d.report()));
        npc.drive(driver);
        return driver;
    }

    /** The playback currently driving the NPC, or null. */
    public PlaybackDriver playback(LiveNpc npc) {
        return npc.driver() instanceof PlaybackDriver driver ? driver : null;
    }

    public void stop(LiveNpc npc) {
        if (npc.driver() != null) {
            npc.stopDriver(NpcDriver.StopReason.STOPPED);
        }
    }

    /** The report of the playback running now, or else the last finished one. */
    public PlaybackReport report(LiveNpc npc) {
        PlaybackDriver running = playback(npc);
        return running != null ? running.report() : lastReports.get(npc.name());
    }

    public void tick() {
        ticks++;
        if (ticks % 200 == 0) {
            services.items().prune();
            services.pending().saveIfDirty();
        }
    }

    public void shutdown() {
        services.pending().saveNow();
    }
}
