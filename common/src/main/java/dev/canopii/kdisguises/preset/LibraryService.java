package dev.canopii.kdisguises.preset;

import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinGroup;
import dev.canopii.kdisguises.model.SkinTexture;
import dev.canopii.kdisguises.storage.DataStore;
import dev.canopii.kdisguises.util.Names;
import dev.canopii.kdisguises.util.UserException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntSupplier;

/**
 * The server's skin library and its groups.
 *
 * <p>Skins are stored once; groups only hold skin ids. Modifying a skin or group requires being
 * its owner or an administrator ({@code admin} flag). A null actor means the console.</p>
 */
public final class LibraryService {

    private final DataStore store;
    private final IntSupplier maxSkinsPerPlayer;
    private final IntSupplier maxGroups;

    public LibraryService(DataStore store, IntSupplier maxSkinsPerPlayer, IntSupplier maxGroups) {
        this.store = store;
        this.maxSkinsPerPlayer = maxSkinsPerPlayer;
        this.maxGroups = maxGroups;
    }

    // ------------------------------------------------------------------ skins

    public Optional<SavedSkin> skin(String name) {
        return store.skin(Names.normalize(name));
    }

    public List<SavedSkin> skins() {
        return store.skins();
    }

    /** Skins not in any group. */
    public List<SavedSkin> ungroupedSkins() {
        List<SkinGroup> groups = store.groups();
        return store.skins().stream()
                .filter(skin -> groups.stream().noneMatch(group -> group.contains(skin.id())))
                .toList();
    }

    public List<SavedSkin> skinsIn(SkinGroup group) {
        return group.skinIds().stream().map(store::skin).flatMap(Optional::stream).toList();
    }

    public List<SkinGroup> groupsContaining(String skinId) {
        return store.groups().stream().filter(group -> group.contains(skinId)).toList();
    }

    public SavedSkin addSkin(String name, UUID actor, boolean bypassLimits, SkinTexture texture, String source) {
        if (!Names.isValidIdentifier(name)) {
            throw new UserException("library.invalid-name", "name", name);
        }
        String id = Names.normalize(name);
        if (store.skin(id).isPresent()) {
            throw new UserException("library.skin-exists", "name", name);
        }
        if (actor != null && !bypassLimits) {
            long owned = store.skins().stream().filter(s -> s.ownedBy(actor)).count();
            if (owned >= maxSkinsPerPlayer.getAsInt()) {
                throw new UserException("library.skin-limit", "limit", maxSkinsPerPlayer.getAsInt());
            }
        }
        SavedSkin skin = new SavedSkin(id, name, actor, texture, source, System.currentTimeMillis());
        store.putSkin(skin);
        return skin;
    }

    public SavedSkin removeSkin(String name, UUID actor, boolean admin) {
        SavedSkin skin = requireSkin(name);
        if (!admin && !skin.ownedBy(actor)) {
            throw new UserException("library.not-owner", "name", skin.name());
        }
        store.removeSkin(skin.id());
        return skin;
    }

    public SavedSkin requireSkin(String name) {
        return skin(name).orElseThrow(() -> new UserException("library.skin-not-found", "name", name));
    }

    // ------------------------------------------------------------------ groups

    public Optional<SkinGroup> group(String name) {
        return store.group(Names.normalize(name));
    }

    public List<SkinGroup> groups() {
        return store.groups();
    }

    public SkinGroup requireGroup(String name) {
        return group(name).orElseThrow(() -> new UserException("group.not-found", "name", name));
    }

    public SkinGroup createGroup(String name, UUID actor) {
        if (!Names.isValidIdentifier(name)) {
            throw new UserException("library.invalid-name", "name", name);
        }
        String id = Names.normalize(name);
        if (store.group(id).isPresent()) {
            throw new UserException("group.exists", "name", name);
        }
        if (store.groups().size() >= maxGroups.getAsInt()) {
            throw new UserException("group.limit", "limit", maxGroups.getAsInt());
        }
        SkinGroup group = new SkinGroup(id, name, actor, List.of(), System.currentTimeMillis());
        store.putGroup(group);
        return group;
    }

    public SkinGroup deleteGroup(String name, UUID actor, boolean admin) {
        SkinGroup group = requireOwnedGroup(name, actor, admin);
        store.removeGroup(group.id());
        return group;
    }

    public SkinGroup renameGroup(String oldName, String newName, UUID actor, boolean admin) {
        SkinGroup group = requireOwnedGroup(oldName, actor, admin);
        if (!Names.isValidIdentifier(newName)) {
            throw new UserException("library.invalid-name", "name", newName);
        }
        String newId = Names.normalize(newName);
        if (!newId.equals(group.id()) && store.group(newId).isPresent()) {
            throw new UserException("group.exists", "name", newName);
        }
        store.removeGroup(group.id());
        SkinGroup renamed = group.renamed(newId, newName);
        store.putGroup(renamed);
        return renamed;
    }

    public SkinGroup addToGroup(String skinName, String groupName, UUID actor, boolean admin) {
        SavedSkin skin = requireSkin(skinName);
        SkinGroup group = requireOwnedGroup(groupName, actor, admin);
        if (group.contains(skin.id())) {
            throw new UserException("group.already-contains", "name", skin.name());
        }
        SkinGroup updated = group.withSkin(skin.id());
        store.putGroup(updated);
        return updated;
    }

    public SkinGroup removeFromGroup(String skinName, String groupName, UUID actor, boolean admin) {
        SavedSkin skin = requireSkin(skinName);
        SkinGroup group = requireOwnedGroup(groupName, actor, admin);
        if (!group.contains(skin.id())) {
            throw new UserException("group.not-contains", "name", skin.name());
        }
        SkinGroup updated = group.withoutSkin(skin.id());
        store.putGroup(updated);
        return updated;
    }

    /** Moves a skin from one group to another (or just adds it when {@code fromGroup} is null). */
    public void moveSkin(String skinName, String fromGroup, String toGroup, UUID actor, boolean admin) {
        SavedSkin skin = requireSkin(skinName);
        SkinGroup target = requireOwnedGroup(toGroup, actor, admin);
        if (fromGroup != null) {
            SkinGroup source = requireOwnedGroup(fromGroup, actor, admin);
            if (source.id().equals(target.id())) {
                return;
            }
            store.putGroup(source.withoutSkin(skin.id()));
        }
        store.putGroup(target.withSkin(skin.id()));
    }

    public boolean canModify(SkinGroup group, UUID actor, boolean admin) {
        return admin || actor == null || group.ownedBy(actor);
    }

    private SkinGroup requireOwnedGroup(String name, UUID actor, boolean admin) {
        SkinGroup group = requireGroup(name);
        if (!canModify(group, actor, admin)) {
            throw new UserException("group.not-owner", "name", group.name());
        }
        return group;
    }
}
