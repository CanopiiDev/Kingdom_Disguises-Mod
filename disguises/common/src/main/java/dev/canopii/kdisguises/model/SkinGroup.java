package dev.canopii.kdisguises.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * An organisational container for library skins. Groups only reference skins by id, so a skin
 * can belong to several groups without its data being duplicated.
 *
 * @param id      normalised, unique identifier
 * @param name    display name
 * @param owner   creator, or null for console-created groups
 * @param skinIds ordered skin ids
 */
public record SkinGroup(String id, String name, UUID owner, List<String> skinIds, long createdAt) {

    public SkinGroup {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        skinIds = skinIds == null ? List.of() : List.copyOf(skinIds);
    }

    public boolean contains(String skinId) {
        return skinIds.contains(skinId);
    }

    public SkinGroup withSkin(String skinId) {
        if (contains(skinId)) {
            return this;
        }
        List<String> copy = new ArrayList<>(skinIds);
        copy.add(skinId);
        return new SkinGroup(id, name, owner, copy, createdAt);
    }

    public SkinGroup withoutSkin(String skinId) {
        if (!contains(skinId)) {
            return this;
        }
        List<String> copy = new ArrayList<>(skinIds);
        copy.remove(skinId);
        return new SkinGroup(id, name, owner, copy, createdAt);
    }

    public SkinGroup renamed(String newId, String newName) {
        return new SkinGroup(newId, newName, owner, skinIds, createdAt);
    }

    public boolean ownedBy(UUID uuid) {
        return owner != null && owner.equals(uuid);
    }
}
