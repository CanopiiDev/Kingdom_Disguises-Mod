package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.Perms;
import dev.canopii.kdisguises.command.DisguiseActions;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinGroup;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Optional;

/**
 * Actions for one library skin: apply it, apply or create a preset that uses it, organise it in
 * groups, or delete it.
 */
public final class SkinOptionsMenu extends Menu {

    private static final int[] PRESET_SLOTS = {37, 38, 39, 40, 41, 42, 43};

    private final String skinId;
    private final String contextGroupId;

    public SkinOptionsMenu(KDisguisesPlugin plugin, Player viewer, String skinId, String contextGroupId) {
        super(plugin, viewer);
        this.skinId = skinId;
        this.contextGroupId = contextGroupId;
    }

    @Override
    protected Component title() {
        return plugin.messages().component("gui.options.title", Messages.text("skin",
                plugin.store().skin(skinId).map(SavedSkin::name).orElse(skinId)));
    }

    @Override
    protected void draw() {
        Optional<SavedSkin> found = plugin.store().skin(skinId);
        if (found.isEmpty()) {
            set(22, Items.named(Material.BARRIER, plugin.messages().component("gui.options.missing"), List.of()));
            set(45, Items.named(Material.OAK_DOOR, plugin.messages().component("gui.back"), List.of()), click -> back());
            return;
        }
        SavedSkin skin = found.get();
        boolean admin = DisguiseActions.isAdmin(viewer);
        Optional<SkinGroup> context = contextGroupId == null ? Optional.empty() : plugin.store().group(contextGroupId);
        boolean canGroup = viewer.hasPermission(Perms.GROUPS);
        boolean canModifyContext = canGroup && context.isPresent()
                && plugin.library().canModify(context.get(), viewer.getUniqueId(), admin);

        set(4, Items.head(skin.texture(), plugin.messages().component("gui.skins.skin-name",
                Messages.text("skin", skin.name())), SkinListMenu.describe(plugin, skin)));

        if (viewer.hasPermission(Perms.SKIN)) {
            set(19, Items.named(Material.ARMOR_STAND, plugin.messages().component("gui.options.apply"),
                    plugin.messages().lines("gui.options.apply-lore")), click -> {
                viewer.closeInventory();
                plugin.actions().applySavedSkin(viewer, viewer, skin);
            });
        }
        if (viewer.hasPermission(Perms.PRESET_CREATE)) {
            set(21, Items.named(Material.WRITABLE_BOOK, plugin.messages().component("gui.options.create-preset"),
                    plugin.messages().lines("gui.options.create-preset-lore")),
                    click -> plugin.prompts().prompt(viewer, "prompt.preset-name", input -> {
                        DisguisePreset preset = plugin.presets().create(input, viewer.getUniqueId(),
                                viewer.hasPermission(Perms.BYPASS_LIMITS), null);
                        plugin.presets().save(preset.toBuilder().skinRef(skin.id()).build());
                        plugin.messages().send(viewer, "preset.created", Messages.text("preset", preset.name()));
                        new SkinOptionsMenu(plugin, viewer, skinId, contextGroupId).open();
                    }));
        }
        if (canGroup) {
            set(23, Items.named(Material.ENDER_CHEST, plugin.messages().component("gui.options.add-to-group"),
                    plugin.messages().lines("gui.options.add-to-group-lore")),
                    click -> new GroupPickerMenu(plugin, viewer, skin.id(), null, contextGroupId).open());
        }
        if (canModifyContext) {
            set(24, Items.named(Material.MINECART, plugin.messages().component("gui.options.move"),
                    plugin.messages().lines("gui.options.move-lore", Messages.text("group", context.get().name()))),
                    click -> new GroupPickerMenu(plugin, viewer, skin.id(), contextGroupId, contextGroupId).open());
            set(25, Items.named(Material.HOPPER, plugin.messages().component("gui.options.remove-from-group"),
                    plugin.messages().lines("gui.options.remove-from-group-lore", Messages.text("group", context.get().name()))),
                    click -> {
                        plugin.library().removeFromGroup(skin.id(), contextGroupId, viewer.getUniqueId(), admin);
                        plugin.messages().send(viewer, "group.skin-removed", Messages.text("skin", skin.name()),
                                Messages.text("group", context.get().name()));
                        back();
                    });
        }
        if (viewer.hasPermission(Perms.SKIN) && (admin || skin.ownedBy(viewer.getUniqueId()))) {
            set(31, Items.named(Material.LAVA_BUCKET, plugin.messages().component("gui.options.delete"),
                    plugin.messages().lines("gui.options.delete-lore")),
                    click -> new ConfirmMenu(plugin, viewer, plugin.messages().component("gui.options.confirm-delete",
                            Messages.text("skin", skin.name())), () -> {
                        plugin.library().removeSkin(skin.id(), viewer.getUniqueId(), admin);
                        plugin.messages().send(viewer, "library.skin-removed", Messages.text("skin", skin.name()));
                        back();
                    }, () -> new SkinOptionsMenu(plugin, viewer, skinId, contextGroupId).open()).open());
        }

        List<DisguisePreset> presets = plugin.presets().usingSkin(skin.id()).stream()
                .filter(p -> plugin.presets().canUse(p, viewer.getUniqueId(), admin)).toList();
        if (!presets.isEmpty()) {
            set(28, Items.named(Material.NAME_TAG, plugin.messages().component("gui.options.presets"),
                    plugin.messages().lines("gui.options.presets-lore")));
        }
        boolean canDisguise = viewer.hasPermission(Perms.DISGUISE_SELF);
        for (int i = 0; i < Math.min(presets.size(), PRESET_SLOTS.length); i++) {
            DisguisePreset preset = presets.get(i);
            set(PRESET_SLOTS[i], Items.head(skin.texture(), plugin.messages().component("gui.options.preset-name",
                    Messages.text("preset", preset.name())), plugin.messages().lines(
                    canDisguise ? "gui.options.preset-lore" : "gui.options.preset-lore-no-apply",
                    Messages.text("username", preset.username() == null ? "-" : preset.username()))),
                    click -> {
                        if (!canDisguise) {
                            return;
                        }
                        viewer.closeInventory();
                        plugin.actions().applyPreset(viewer, viewer, preset);
                    });
        }

        set(45, Items.named(Material.OAK_DOOR, plugin.messages().component("gui.back"), List.of()), click -> back());
        set(53, Items.named(Material.BARRIER, plugin.messages().component("gui.close"), List.of()),
                click -> viewer.closeInventory());
    }

    private void back() {
        SkinListMenu.Filter filter = contextGroupId != null && plugin.store().group(contextGroupId).isPresent()
                ? SkinListMenu.Filter.group(contextGroupId) : SkinListMenu.Filter.all();
        new SkinListMenu(plugin, viewer, filter, 0).open();
    }
}
