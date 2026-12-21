package dev.canopii.kingdomnpcs;

import dev.canopii.kingdomnpcs.capture.RecordingManager;
import dev.canopii.kingdomnpcs.npc.NpcSettings;
import dev.canopii.kingdomnpcs.scene.SceneManager;
import dev.canopii.kingdomnpcs.sequence.SequenceManager;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.logging.Logger;

/** config.yml, read into typed settings with range checks. */
public record PluginSettings(NpcSettings npc, RecordingManager.Settings recording, SequenceManager.Settings sequences,
                             SceneManager.Settings scenes,
                      String kdisSkinsFile, boolean clickRightOnly) {

    public static PluginSettings load(FileConfiguration c, Logger logger) {
        NpcSettings d = NpcSettings.defaults();
        NpcSettings npc = new NpcSettings(
                clamp(c.getDouble("npc.view-distance", d.viewDistance()), 8, 256, "npc.view-distance", logger),
                (int) clamp(c.getInt("npc.visibility-interval", d.visibilityInterval()), 1, 100, "npc.visibility-interval", logger),
                (int) clamp(c.getInt("npc.position-sync-interval", d.syncInterval()), 5, 1200, "npc.position-sync-interval", logger),
                (int) clamp(c.getInt("npc.skin-layers", d.skinLayers()), 0, 127, "npc.skin-layers", logger),
                clamp(c.getDouble("npc.seat-attachment", d.seatAttachment()), -2, 2, "npc.seat-attachment", logger),
                clamp(c.getDouble("npc.sit-height-offset", d.sitHeightOffset()), -2, 2, "npc.sit-height-offset", logger),
                clamp(c.getDouble("npc.look-close-range", d.lookCloseRange()), 1, 64, "npc.look-close-range", logger));
        RecordingManager.Settings r = RecordingManager.Settings.defaults();
        RecordingManager.Settings recording = new RecordingManager.Settings(
                (int) clamp(c.getInt("recording.sample-interval", r.defaultInterval()), 1, 20, "recording.sample-interval", logger),
                (int) clamp(c.getInt("recording.journal-interval", r.journalInterval()), 20, 6000, "recording.journal-interval", logger),
                (int) clamp(c.getInt("recording.watch-radius", r.watchRadius()), 0, 6, "recording.watch-radius", logger),
                (int) clamp(c.getInt("recording.watch-ticks", r.watchTicks()), 1, 400, "recording.watch-ticks", logger),
                (int) clamp(c.getInt("recording.max-length-minutes", r.maxTicks() / 1200), 1, 600, "recording.max-length-minutes", logger) * 1200,
                c.getBoolean("recording.action-bar", r.actionBar()),
                c.getBoolean("recording.record-blocked-actions", r.recordBlocked()));
        SceneManager.Settings sd = SceneManager.Settings.defaults();
        SceneManager.Settings scenes = new SceneManager.Settings(
                c.getBoolean("scenes.rollback", sd.rollback()),
                c.getBoolean("scenes.hide-npcs-on-stop", sd.hideOnStop()),
                (int) clamp(c.getInt("scenes.area-margin", sd.areaMargin()), 0, 64, "scenes.area-margin", logger),
                c.getBoolean("scenes.explosion-drops", sd.explosionDrops()),
                c.getBoolean("scenes.bypass-protection", sd.bypassProtection()));
        SequenceManager.Settings s = SequenceManager.Settings.defaults();
        SequenceManager.Settings sequences = new SequenceManager.Settings(
                (int) clamp(c.getInt("movement.max-path-nodes", s.pathNodes()), 200, 50000, "movement.max-path-nodes", logger),
                clamp(c.getDouble("sequences.say-range", s.sayRange()), 1, 256, "sequences.say-range", logger),
                c.getString("sequences.say-format", s.sayFormat()));
        return new PluginSettings(npc, recording, sequences, scenes,
                c.getString("skins.kdisguises-file", "../disguises/data/skins.json"),
                c.getBoolean("npc.click-right-only", true));
    }

    private static double clamp(double value, double min, double max, String key, Logger logger) {
        if (value < min || value > max || Double.isNaN(value)) {
            double fixed = Double.isNaN(value) ? min : Math.max(min, Math.min(max, value));
            logger.warning("config.yml: " + key + " = " + value + " is outside " + min + ".." + max + "; using " + fixed);
            return fixed;
        }
        return value;
    }
}
