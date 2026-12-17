package dev.canopii.kingdomitems.gui;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.warhorn.Warhorn;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Lists the war horns; clicking one gives it to the viewer. */
public final class WarhornMenu extends Menu {

    public WarhornMenu(KingdomItemsPlugin plugin, Player viewer, Runnable back) {
        super("<dark_gray>Oorlogshoorns");
        List<Warhorn> horns = List.copyOf(plugin.warhorns().horns());
        for (int i = 0; i < Math.min(horns.size(), PAGE_SIZE); i++) {
            Warhorn horn = horns.get(i);
            ItemStack icon = plugin.warhorns().createItem(horn);
            set(i, icon, e -> {
                plugin.warhorns().give(viewer, horn);
            });
        }
        navigation(0, 1, back, p -> new WarhornMenu(plugin, viewer, back).open(viewer));
    }
}
