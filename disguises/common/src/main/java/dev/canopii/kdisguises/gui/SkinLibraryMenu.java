package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.Perms;
import dev.canopii.kdisguises.command.DisguiseActions;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.model.SkinGroup;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Entry menu of {@code /kdis skins}: "all skins", "ungrouped" and every group.
 */
public final class SkinLibraryMenu extends Menu {

    private static final int FIXED_ENTRIES = 2;
    private final int page;

    public SkinLibraryMenu(KDisguisesPlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected Component title() {
        return plugin.messages().component("gui.library.title");
    }

    @Override
    protected void draw() {
        List<SkinGroup> groups = plugin.library().groups();
        int total = groups.size() + FIXED_ENTRIES;
        int pages = pages(total);
        int start = page * CONTENT_SLOTS;
        boolean admin = DisguiseActions.isAdmin(viewer);
        boolean groupsPermission = viewer.hasPermission(Perms.GROUPS);

        for (int index = start; index < Math.min(total, start + CONTENT_SLOTS); index++) {
            int slot = index - start;
            if (index == 0) {
                int count = plugin.library().skins().size();
                set(slot, Items.named(Material.BOOKSHELF, msg("gui.library.all-skins"),
                        lines("gui.library.all-skins-lore", Messages.text("count", count))),
                        click -> new SkinListMenu(plugin, viewer, SkinListMenu.Filter.all(), 0).open());
            } else if (index == 1) {
                int count = plugin.library().ungroupedSkins().size();
                set(slot, Items.named(Material.CHEST, msg("gui.library.ungrouped"),
                        lines("gui.library.ungrouped-lore", Messages.text("count", count))),
                        click -> new SkinListMenu(plugin, viewer, SkinListMenu.Filter.ungrouped(), 0).open());
            } else {
                SkinGroup group = groups.get(index - FIXED_ENTRIES);
                boolean canModify = groupsPermission && plugin.library().canModify(group, viewer.getUniqueId(), admin);
                List<Component> lore = new ArrayList<>(lines("gui.library.group-lore",
                        Messages.text("count", group.skinIds().size()), Messages.text("owner", ownerName(group.owner()))));
                if (canModify) {
                    lore.addAll(lines("gui.library.group-manage-lore"));
                }
                set(slot, Items.named(Material.ENDER_CHEST, plugin.messages().component("gui.library.group-name",
                        Messages.text("group", group.name())), lore), click -> onGroupClick(group, click, canModify));
            }
        }

        pagination(page, pages, p -> new SkinLibraryMenu(plugin, viewer, p).open());
        if (groupsPermission) {
            set(45, Items.named(Material.ANVIL, msg("gui.library.create-group"), lines("gui.library.create-group-lore")),
                    click -> plugin.prompts().prompt(viewer, "prompt.group-name", input -> {
                        plugin.library().createGroup(input, viewer.getUniqueId());
                        plugin.messages().send(viewer, "group.created", Messages.text("group", input));
                        new SkinLibraryMenu(plugin, viewer, 0).open();
                    }));
        }
        set(53, Items.named(Material.BARRIER, msg("gui.close"), List.of()), click -> viewer.closeInventory());
    }

    private void onGroupClick(SkinGroup group, ClickType click, boolean canModify) {
        if (canModify && click == ClickType.SHIFT_RIGHT) {
            new ConfirmMenu(plugin, viewer, plugin.messages().component("gui.library.confirm-delete",
                    Messages.text("group", group.name())), () -> {
                plugin.library().deleteGroup(group.id(), viewer.getUniqueId(), DisguiseActions.isAdmin(viewer));
                plugin.messages().send(viewer, "group.deleted", Messages.text("group", group.name()));
                new SkinLibraryMenu(plugin, viewer, page).open();
            }, () -> new SkinLibraryMenu(plugin, viewer, page).open()).open();
        } else if (canModify && click == ClickType.RIGHT) {
            plugin.prompts().prompt(viewer, "prompt.group-rename", input -> {
                SkinGroup renamed = plugin.library().renameGroup(group.id(), input, viewer.getUniqueId(),
                        DisguiseActions.isAdmin(viewer));
                plugin.messages().send(viewer, "group.renamed", Messages.text("old", group.name()),
                        Messages.text("group", renamed.name()));
                new SkinLibraryMenu(plugin, viewer, page).open();
            });
        } else {
            new SkinListMenu(plugin, viewer, SkinListMenu.Filter.group(group.id()), 0).open();
        }
    }

    static String ownerName(UUID owner) {
        if (owner == null) {
            return "Console";
        }
        OfflinePlayer player = Bukkit.getOfflinePlayer(owner);
        return player.getName() == null ? owner.toString().substring(0, 8) : player.getName();
    }

    private Component msg(String key) {
        return plugin.messages().component(key);
    }

    private List<Component> lines(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        return plugin.messages().lines(key, resolvers);
    }
}
