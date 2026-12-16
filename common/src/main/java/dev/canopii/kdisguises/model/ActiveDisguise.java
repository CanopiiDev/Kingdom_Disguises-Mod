package dev.canopii.kdisguises.model;

import java.util.Objects;
import java.util.UUID;

/**
 * The disguise currently worn by a player. Every field except {@code target} is optional; a null
 * field means "keep the player's real value" (or the configured default format for texts).
 *
 * @param target      the disguised player's real UUID (never changed)
 * @param username    profile name shown to other clients
 * @param texture     skin shown to other clients
 * @param skinLabel   human readable description of the skin
 * @param displayName MiniMessage display-name format
 * @param nametag     MiniMessage nametag format
 * @param tabName     MiniMessage tab-list format
 * @param presetId    preset this disguise was created from, if any
 */
public record ActiveDisguise(
        UUID target,
        String username,
        SkinTexture texture,
        String skinLabel,
        String displayName,
        String nametag,
        String tabName,
        String presetId,
        long appliedAt
) {

    public ActiveDisguise {
        Objects.requireNonNull(target, "target");
    }

    public static ActiveDisguise empty(UUID target) {
        return new ActiveDisguise(target, null, null, null, null, null, null, null, System.currentTimeMillis());
    }

    public boolean isEmpty() {
        return username == null && texture == null && displayName == null && nametag == null && tabName == null;
    }

    /** True if other clients need to receive a modified player profile. */
    public boolean changesProfile() {
        return username != null || texture != null;
    }

    public ActiveDisguise withUsername(String value) {
        return new ActiveDisguise(target, value, texture, skinLabel, displayName, nametag, tabName, null, now());
    }

    public ActiveDisguise withTexture(SkinTexture value, String label) {
        return new ActiveDisguise(target, username, value, value == null ? null : label, displayName, nametag,
                tabName, null, now());
    }

    public ActiveDisguise withDisplayName(String value) {
        return new ActiveDisguise(target, username, texture, skinLabel, value, nametag, tabName, null, now());
    }

    public ActiveDisguise withNametag(String value) {
        return new ActiveDisguise(target, username, texture, skinLabel, displayName, value, tabName, null, now());
    }

    public ActiveDisguise withTabName(String value) {
        return new ActiveDisguise(target, username, texture, skinLabel, displayName, nametag, value, null, now());
    }

    private static long now() {
        return System.currentTimeMillis();
    }
}
