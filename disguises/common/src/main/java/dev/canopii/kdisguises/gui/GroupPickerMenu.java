package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.command.DisguiseActions;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.model.SkinGroup;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Picks a group for a skin. Without {@code moveFrom} clicking toggles membership; with it the
 * skin is moved from that group to the clicked one.
 */
public final class GroupPickerMenu extends Menu {

    private final String skinId;
    private final String moveFrom;
    private final String returnGroup;

    public GroupPickerMenu(KDisguisesPlugin plugin, Player viewer, String skinId, String moveFrom, String returnGroup) {
        super(plugin, viewer);
        this.skinId = skinId;
        this.moveFrom = moveFrom;
        this.returnGroup = returnGroup;
    }

    @Override
    protected Component title() {
        return plugin.messages().component(moveFrom == null ? "gui.picker.title-add" : "gui.picker.title-move");
    }

    @Override
    protected void draw() {
        boolean admin = DisguiseActions.isAdmin(viewer);
        List<SkinGroup> groups = plugin.library().groups().stream()
                .filter(g -> plugin.library().canModify(g, viewer.getUniqueId(), admin))
                .filter(g -> moveFrom == null || !g.id().equals(moveFrom))
                .toList();
        if (groups.isEmpty()) {
            set(22, Items.named(Material.STRUCTURE_VOID, plugin.messages().component("gui.picker.empty"),
                    plugin.messages().lines("gui.picker.empty-lore")));
        }
        for (int i = 0; i < Math.min(groups.size(), CONTENT_SLOTS); i++) {
            SkinGroup group = groups.get(i);
            boolean member = group.contains(skinId);
            String loreKey = moveFrom != null ? "gui.picker.move-lore"
                    : member ? "gui.picker.remove-lore" : "gui.picker.add-lore";
            set(i, Items.glow(Items.named(Material.ENDER_CHEST, plugin.messages().component("gui.library.group-name",
                    Messages.text("group", group.name())), plugin.messages().lines(loreKey,
                    Messages.text("count", group.skinIds().size()))), member), click -> {
                if (moveFrom != null) {
                    plugin.library().moveSkin(skinId, moveFrom, group.id(), viewer.getUniqueId(), admin);
                    plugin.messages().send(viewer, "group.skin-moved", Messages.text("skin", skinId),
                            Messages.text("group", group.name()));
                    new SkinListMenu(plugin, viewer, SkinListMenu.Filter.group(group.id()), 0).open();
                } else if (member) {
                    plugin.library().removeFromGroup(skinId, group.id(), viewer.getUniqueId(), admin);
                    render();
                } else {
                    plugin.library().addToGroup(skinId, group.id(), viewer.getUniqueId(), admin);
                    render();
                }
            });
        }
        set(45, Items.named(Material.OAK_DOOR, plugin.messages().component("gui.back"), List.of()),
                click -> new SkinOptionsMenu(plugin, viewer, skinId, returnGroup).open());
        set(53, Items.named(Material.BARRIER, plugin.messages().component("gui.close"), List.of()),
                click -> viewer.closeInventory());
    }
}
