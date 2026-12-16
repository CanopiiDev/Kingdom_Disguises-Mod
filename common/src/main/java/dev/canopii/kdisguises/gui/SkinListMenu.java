package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.Perms;
import dev.canopii.kdisguises.command.DisguiseActions;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinGroup;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Paginated list of skins: all skins, ungrouped skins, or the skins of one group. In "pick"
 * mode, clicking a skin toggles its membership in a group instead of opening its options.
 */
public final class SkinListMenu extends Menu {

    /**
     * Which skins to show.
     *
     * @param kind    ALL, UNGROUPED or GROUP
     * @param groupId group for GROUP, or the group being filled in pick mode
     * @param picking whether this is pick mode (adding skins to {@code groupId})
     */
    public record Filter(Kind kind, String groupId, boolean picking) {
        public enum Kind { ALL, UNGROUPED, GROUP }

        public static Filter all() {
            return new Filter(Kind.ALL, null, false);
        }

        public static Filter ungrouped() {
            return new Filter(Kind.UNGROUPED, null, false);
        }

        public static Filter group(String groupId) {
            return new Filter(Kind.GROUP, groupId, false);
        }

        public static Filter pickFor(String groupId) {
            return new Filter(Kind.ALL, groupId, true);
        }
    }

    private final Filter filter;
    private final int page;

    public SkinListMenu(KDisguisesPlugin plugin, Player viewer, Filter filter, int page) {
        super(plugin, viewer);
        this.filter = filter;
        this.page = page;
    }

    @Override
    protected Component title() {
        if (filter.picking()) {
            return plugin.messages().component("gui.skins.title-pick", Messages.text("group", groupName()));
        }
        return switch (filter.kind()) {
            case ALL -> plugin.messages().component("gui.skins.title-all");
            case UNGROUPED -> plugin.messages().component("gui.skins.title-ungrouped");
            case GROUP -> plugin.messages().component("gui.skins.title-group", Messages.text("group", groupName()));
        };
    }

    private String groupName() {
        return group().map(SkinGroup::name).orElse(String.valueOf(filter.groupId()));
    }

    private Optional<SkinGroup> group() {
        return filter.groupId() == null ? Optional.empty() : plugin.store().group(filter.groupId());
    }

    private List<SavedSkin> skins() {
        return switch (filter.kind()) {
            case ALL -> plugin.library().skins();
            case UNGROUPED -> plugin.library().ungroupedSkins();
            case GROUP -> group().map(plugin.library()::skinsIn).orElse(List.of());
        };
    }

    @Override
    protected void draw() {
        List<SavedSkin> skins = skins();
        int pages = pages(skins.size());
        int start = page * CONTENT_SLOTS;
        Optional<SkinGroup> group = group();
        boolean canApply = viewer.hasPermission(Perms.SKIN);

        if (skins.isEmpty()) {
            set(22, Items.named(Material.STRUCTURE_VOID, plugin.messages().component("gui.skins.empty"),
                    plugin.messages().lines("gui.skins.empty-lore")));
        }
        for (int index = start; index < Math.min(skins.size(), start + CONTENT_SLOTS); index++) {
            SavedSkin skin = skins.get(index);
            List<Component> lore = new ArrayList<>(describe(plugin, skin));
            if (filter.picking()) {
                boolean member = group.map(g -> g.contains(skin.id())).orElse(false);
                lore.addAll(plugin.messages().lines(member ? "gui.skins.pick-remove-lore" : "gui.skins.pick-add-lore"));
                set(index - start, Items.glow(Items.head(skin.texture(), name(skin), lore), member),
                        click -> togglePick(skin, member));
            } else {
                lore.addAll(plugin.messages().lines(canApply ? "gui.skins.actions-lore" : "gui.skins.actions-lore-no-apply"));
                set(index - start, Items.head(skin.texture(), name(skin), lore), click -> onSkinClick(skin, click, canApply));
            }
        }

        pagination(page, pages, p -> new SkinListMenu(plugin, viewer, filter, p).open());
        if (filter.picking()) {
            set(45, Items.named(Material.OAK_DOOR, plugin.messages().component("gui.back"), List.of()),
                    click -> new SkinListMenu(plugin, viewer, Filter.group(filter.groupId()), 0).open());
        } else {
            set(45, Items.named(Material.OAK_DOOR, plugin.messages().component("gui.back"), List.of()),
                    click -> new SkinLibraryMenu(plugin, viewer, 0).open());
            boolean canModifyGroup = group.isPresent() && viewer.hasPermission(Perms.GROUPS)
                    && plugin.library().canModify(group.get(), viewer.getUniqueId(), DisguiseActions.isAdmin(viewer));
            if (filter.kind() == Filter.Kind.GROUP && canModifyGroup) {
                set(47, Items.named(Material.HOPPER, plugin.messages().component("gui.skins.add-skins"),
                        plugin.messages().lines("gui.skins.add-skins-lore")),
                        click -> new SkinListMenu(plugin, viewer, Filter.pickFor(filter.groupId()), 0).open());
            }
        }
        if (viewer.hasPermission(Perms.DISGUISE_SELF) || viewer.hasPermission(Perms.UNDISGUISE)) {
            if (plugin.disguises().isDisguised(viewer.getUniqueId()) && viewer.hasPermission(Perms.UNDISGUISE)) {
                set(51, Items.named(Material.MILK_BUCKET, plugin.messages().component("gui.skins.undisguise"), List.of()),
                        click -> {
                            plugin.actions().undisguise(viewer, viewer);
                            render();
                        });
            }
        }
        set(53, Items.named(Material.BARRIER, plugin.messages().component("gui.close"), List.of()),
                click -> viewer.closeInventory());
    }

    private void onSkinClick(SavedSkin skin, ClickType click, boolean canApply) {
        if (click.isShiftClick() && click.isLeftClick() && canApply) {
            viewer.closeInventory();
            plugin.actions().applySavedSkin(viewer, viewer, skin);
            return;
        }
        new SkinOptionsMenu(plugin, viewer, skin.id(), filter.kind() == Filter.Kind.GROUP ? filter.groupId() : null).open();
    }

    private void togglePick(SavedSkin skin, boolean member) {
        boolean admin = DisguiseActions.isAdmin(viewer);
        if (member) {
            plugin.library().removeFromGroup(skin.id(), filter.groupId(), viewer.getUniqueId(), admin);
        } else {
            plugin.library().addToGroup(skin.id(), filter.groupId(), viewer.getUniqueId(), admin);
        }
        render();
    }

    private Component name(SavedSkin skin) {
        return plugin.messages().component("gui.skins.skin-name", Messages.text("skin", skin.name()));
    }

    static List<Component> describe(KDisguisesPlugin plugin, SavedSkin skin) {
        String groups = plugin.library().groupsContaining(skin.id()).stream().map(SkinGroup::name)
                .collect(Collectors.joining(", "));
        TagResolver resolver = TagResolver.resolver(
                Messages.text("model", skin.texture().model().displayName()),
                Messages.text("source", skin.source()),
                Messages.text("owner", SkinLibraryMenu.ownerName(skin.owner())),
                Messages.text("groups", groups.isEmpty() ? "-" : groups));
        return plugin.messages().lines("gui.skins.skin-lore", resolver);
    }
}
