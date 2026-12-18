package dev.canopii.kdisguises.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A complete, saved disguise.
 *
 * <p>The skin is either a reference to a library skin ({@code skinRef}) - so the library stays the
 * single source of truth - or an embedded texture for skins that were resolved directly from a
 * source without being added to the library.</p>
 *
 * @param id          normalised unique identifier
 * @param name        display name
 * @param owner       creator (null when created by the console)
 * @param skinRef     id of a library skin, or null
 * @param texture     embedded texture, used when {@code skinRef} is null or no longer exists
 * @param username    disguise profile name, or null to keep the real name
 * @param displayName MiniMessage display-name format, or null for the configured default
 * @param nametag     MiniMessage nametag format, or null for the configured default
 * @param tabName     MiniMessage tab-list format, or null for the configured default
 * @param mob         ModelEngine model (or MythicMobs mob with a model) to show instead of the player
 * @param shared      whether players other than the owner may apply the preset
 * @param metadata    free-form key/value metadata
 */
public record DisguisePreset(
        String id,
        String name,
        UUID owner,
        String skinRef,
        SkinTexture texture,
        String username,
        String displayName,
        String nametag,
        String tabName,
        String mob,
        boolean shared,
        Map<String, String> metadata,
        long createdAt,
        long updatedAt
) {

    public DisguisePreset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        metadata = metadata == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(metadata));
    }

    public static DisguisePreset empty(String id, String name, UUID owner) {
        long now = System.currentTimeMillis();
        return new DisguisePreset(id, name, owner, null, null, null, null, null, null, null, false, Map.of(), now, now);
    }

    public boolean ownedBy(UUID uuid) {
        return owner != null && owner.equals(uuid);
    }

    public boolean hasSkin() {
        return skinRef != null || texture != null;
    }

    /** True if applying this preset would change anything at all. */
    public boolean isApplicable() {
        return hasSkin() || username != null || displayName != null || nametag != null || tabName != null
                || mob != null;
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    /** Mutable builder used by the edit command. */
    public static final class Builder {
        private String id;
        private String name;
        private final UUID owner;
        private String skinRef;
        private SkinTexture texture;
        private String username;
        private String displayName;
        private String nametag;
        private String tabName;
        private String mob;
        private boolean shared;
        private final Map<String, String> metadata;
        private final long createdAt;

        private Builder(DisguisePreset preset) {
            this.id = preset.id;
            this.name = preset.name;
            this.owner = preset.owner;
            this.skinRef = preset.skinRef;
            this.texture = preset.texture;
            this.username = preset.username;
            this.displayName = preset.displayName;
            this.nametag = preset.nametag;
            this.tabName = preset.tabName;
            this.mob = preset.mob;
            this.shared = preset.shared;
            this.metadata = new LinkedHashMap<>(preset.metadata);
            this.createdAt = preset.createdAt;
        }

        public Builder id(String id, String name) {
            this.id = id;
            this.name = name;
            return this;
        }

        public Builder skinRef(String skinRef) {
            this.skinRef = skinRef;
            this.texture = null;
            return this;
        }

        public Builder texture(SkinTexture texture) {
            this.texture = texture;
            this.skinRef = null;
            return this;
        }

        public Builder clearSkin() {
            this.texture = null;
            this.skinRef = null;
            return this;
        }

        public Builder username(String username) {
            this.username = username;
            return this;
        }

        public Builder displayName(String displayName) {
            this.displayName = displayName;
            return this;
        }

        public Builder nametag(String nametag) {
            this.nametag = nametag;
            return this;
        }

        public Builder tabName(String tabName) {
            this.tabName = tabName;
            return this;
        }

        public Builder mob(String mob) {
            this.mob = mob;
            return this;
        }

        public Builder shared(boolean shared) {
            this.shared = shared;
            return this;
        }

        public Builder metadata(String key, String value) {
            if (value == null) {
                metadata.remove(key);
            } else {
                metadata.put(key, value);
            }
            return this;
        }

        public DisguisePreset build() {
            return new DisguisePreset(id, name, owner, skinRef, texture, username, displayName, nametag,
                    tabName, mob, shared, metadata, createdAt, System.currentTimeMillis());
        }
    }
}
