package dev.canopii.kdisguises.preset;

import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinTexture;
import dev.canopii.kdisguises.storage.DataStore;
import dev.canopii.kdisguises.util.Names;
import dev.canopii.kdisguises.util.UserException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntSupplier;

/**
 * Creation, editing and resolution of disguise presets.
 *
 * <p>Presets are visible to their owner, to everyone when marked shared, and to administrators.
 * Only owners and administrators may edit or delete them.</p>
 */
public final class PresetService {

    private final DataStore store;
    private final IntSupplier maxPresetsPerPlayer;

    public PresetService(DataStore store, IntSupplier maxPresetsPerPlayer) {
        this.store = store;
        this.maxPresetsPerPlayer = maxPresetsPerPlayer;
    }

    public Optional<DisguisePreset> find(String name) {
        return store.preset(Names.normalize(name));
    }

    public List<DisguisePreset> all() {
        return store.presets();
    }

    /** Presets the actor may apply. */
    public List<DisguisePreset> usableBy(UUID actor, boolean admin) {
        return store.presets().stream().filter(p -> canUse(p, actor, admin)).toList();
    }

    /** Presets the actor may edit or delete. */
    public List<DisguisePreset> editableBy(UUID actor, boolean admin) {
        return store.presets().stream().filter(p -> canEdit(p, actor, admin)).toList();
    }

    public boolean canUse(DisguisePreset preset, UUID actor, boolean admin) {
        return admin || actor == null || preset.shared() || preset.ownedBy(actor);
    }

    public boolean canEdit(DisguisePreset preset, UUID actor, boolean admin) {
        return admin || actor == null || preset.ownedBy(actor);
    }

    public DisguisePreset requireUsable(String name, UUID actor, boolean admin) {
        DisguisePreset preset = find(name).orElseThrow(() -> new UserException("preset.not-found", "name", name));
        if (!canUse(preset, actor, admin)) {
            throw new UserException("preset.not-found", "name", name);
        }
        return preset;
    }

    public DisguisePreset requireEditable(String name, UUID actor, boolean admin) {
        DisguisePreset preset = requireUsable(name, actor, admin);
        if (!canEdit(preset, actor, admin)) {
            throw new UserException("preset.not-owner", "name", preset.name());
        }
        return preset;
    }

    /**
     * Creates a preset, copying the actor's current disguise when there is one.
     */
    public DisguisePreset create(String name, UUID actor, boolean bypassLimits, ActiveDisguise from) {
        if (!Names.isValidIdentifier(name)) {
            throw new UserException("library.invalid-name", "name", name);
        }
        String id = Names.normalize(name);
        if (store.preset(id).isPresent()) {
            throw new UserException("preset.exists", "name", name);
        }
        if (actor != null && !bypassLimits) {
            long owned = store.presets().stream().filter(p -> p.ownedBy(actor)).count();
            if (owned >= maxPresetsPerPlayer.getAsInt()) {
                throw new UserException("preset.limit", "limit", maxPresetsPerPlayer.getAsInt());
            }
        }
        DisguisePreset preset = DisguisePreset.empty(id, name, actor);
        if (from != null) {
            DisguisePreset.Builder builder = preset.toBuilder()
                    .username(from.username())
                    .displayName(from.displayName())
                    .nametag(from.nametag())
                    .tabName(from.tabName());
            if (from.texture() != null) {
                builder.texture(from.texture());
            }
            if (from.skinLabel() != null) {
                builder.metadata("skin-source", from.skinLabel());
            }
            preset = builder.build();
        }
        store.putPreset(preset);
        return preset;
    }

    public DisguisePreset save(DisguisePreset preset) {
        store.putPreset(preset);
        return preset;
    }

    public DisguisePreset rename(DisguisePreset preset, String newName) {
        if (!Names.isValidIdentifier(newName)) {
            throw new UserException("library.invalid-name", "name", newName);
        }
        String newId = Names.normalize(newName);
        if (!newId.equals(preset.id()) && store.preset(newId).isPresent()) {
            throw new UserException("preset.exists", "name", newName);
        }
        store.removePreset(preset.id());
        DisguisePreset renamed = preset.toBuilder().id(newId, newName).build();
        store.putPreset(renamed);
        return renamed;
    }

    public DisguisePreset delete(String name, UUID actor, boolean admin) {
        DisguisePreset preset = requireEditable(name, actor, admin);
        store.removePreset(preset.id());
        return preset;
    }

    /** Presets that use a given library skin. */
    public List<DisguisePreset> usingSkin(String skinId) {
        return store.presets().stream().filter(p -> skinId.equals(p.skinRef())).toList();
    }

    /** The texture a preset applies, following library references. */
    public Optional<SkinTexture> textureOf(DisguisePreset preset) {
        if (preset.skinRef() != null) {
            Optional<SavedSkin> skin = store.skin(preset.skinRef());
            if (skin.isPresent()) {
                return Optional.of(skin.get().texture());
            }
        }
        return Optional.ofNullable(preset.texture());
    }

    /** Builds the disguise a preset describes for a target player. */
    public ActiveDisguise toDisguise(DisguisePreset preset, UUID target) {
        SkinTexture texture = textureOf(preset).orElse(null);
        String label = preset.skinRef() != null ? "saved:" + preset.skinRef()
                : preset.metadata().getOrDefault("skin-source", texture == null ? null : "preset:" + preset.name());
        return new ActiveDisguise(target, preset.username(), texture, texture == null ? null : label,
                preset.displayName(), preset.nametag(), preset.tabName(), preset.mob(), preset.id(),
                System.currentTimeMillis());
    }
}
