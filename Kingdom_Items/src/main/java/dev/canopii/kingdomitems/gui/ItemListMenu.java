package dev.canopii.kingdomitems.gui;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.items.CustomItem;
import dev.canopii.kingdomitems.items.ItemFactory;
import dev.canopii.kingdomitems.items.Variant;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** A paged list of custom items; clicking one gives it to the viewer. */
public final class ItemListMenu extends Menu {

    public ItemListMenu(KingdomItemsPlugin plugin, Player viewer, String title, List<CustomItem> items, int page,
                        Runnable back) {
        super("<dark_gray>" + title);
        int start = page * PAGE_SIZE;
        for (int i = start; i < Math.min(items.size(), start + PAGE_SIZE); i++) {
            CustomItem item = items.get(i);
            set(i - start, ItemFactory.icon(item), e -> {
                ClickType click = e.getClick();
                Variant variant = click.isRightClick() && item.variants().size() > 1
                        ? item.variants().get(1) : item.primary();
                int amount = click.isShiftClick() ? 64 : 1;
                plugin.give(viewer, viewer, item, variant, amount);
            });
        }
        navigation(page, pages(items), back,
                p -> new ItemListMenu(plugin, viewer, title, items, p, back).open(viewer));
    }
}
