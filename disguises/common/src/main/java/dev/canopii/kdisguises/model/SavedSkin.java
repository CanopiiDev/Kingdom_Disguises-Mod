package dev.canopii.kdisguises.model;

import java.util.Objects;
import java.util.UUID;

/**
 * A skin stored in the server's skin library.
 *
 * @param id        normalised, unique identifier (lower case name)
 * @param name      display name as typed by its creator
 * @param owner     UUID of the creator, or null for console-created skins
 * @param texture   signed texture data
 * @param source    human readable description of where the skin came from
 * @param createdAt epoch millis
 */
public record SavedSkin(String id, String name, UUID owner, SkinTexture texture, String source, long createdAt) {

    public SavedSkin {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(texture, "texture");
        if (source == null) {
            source = "unknown";
        }
    }

    public boolean ownedBy(UUID uuid) {
        return owner != null && owner.equals(uuid);
    }
}
