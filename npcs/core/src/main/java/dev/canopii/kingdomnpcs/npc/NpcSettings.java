package dev.canopii.kingdomnpcs.npc;

/**
 * NPC engine settings from config.yml.
 *
 * @param viewDistance       blocks within which players see NPCs
 * @param visibilityInterval ticks between visibility checks
 * @param syncInterval       ticks between absolute position syncs while moving
 * @param skinLayers         displayed skin parts bit mask (0x7F = all layers)
 * @param seatAttachment     height of the vanilla player vehicle attachment (0.6 in 1.21.4 and 26.2)
 * @param sitHeightOffset    how far a sitting NPC is lowered relative to its stored location
 * @param lookCloseRange     range of idle head tracking
 */
public record NpcSettings(double viewDistance, int visibilityInterval, int syncInterval, int skinLayers,
                          double seatAttachment, double sitHeightOffset, double lookCloseRange) {

    public static NpcSettings defaults() {
        return new NpcSettings(48, 10, 60, 0x7F, 0.6, -0.7, 8);
    }
}
