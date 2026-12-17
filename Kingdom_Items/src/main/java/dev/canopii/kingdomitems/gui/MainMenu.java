package dev.canopii.kingdomitems.gui;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.items.CustomItem;
import dev.canopii.kingdomitems.items.ItemFactory;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The start screen of {@code /kitems}: one button per category, warhorns and bosses. */
public final class MainMenu extends Menu {

    private final KingdomItemsPlugin plugin;
    private final Player viewer;

    public MainMenu(KingdomItemsPlugin plugin, Player viewer, int page) {
        super("<dark_gray>Kingdom Items");
        this.plugin = plugin;
        this.viewer = viewer;
        build(page);
    }

    private record Button(ItemStack icon, Runnable action) {
    }

    private void build(int page) {
        List<Button> buttons = new ArrayList<>();
        if (viewer.hasPermission("kingdomitems.items")) {
            List<Map.Entry<String, List<CustomItem>>> categories = new ArrayList<>(plugin.catalog().byCategory().entrySet());
            List<String> order = new ArrayList<>(plugin.settings().categoryNames().keySet());
            // Categories in config.yml order first, the rest after them alphabetically.
            categories.sort(java.util.Comparator.<Map.Entry<String, List<CustomItem>>>comparingInt(e -> {
                int i = order.indexOf(e.getKey());
                return i < 0 ? Integer.MAX_VALUE : i;
            }).thenComparing(Map.Entry::getKey));
            for (Map.Entry<String, List<CustomItem>> e : categories) {
                String category = e.getKey();
                List<CustomItem> items = e.getValue();
                ItemStack icon = ItemFactory.create(items.getFirst(), items.getFirst().primary(), 1, false);
                if (icon == null) {
                    icon = new ItemStack(Material.CHEST);
                }
                ItemMeta meta = icon.getItemMeta();
                meta.itemName(dev.canopii.kingdomitems.Text.parse(plugin.settings().categoryName(category)));
                meta.lore(List.of(dev.canopii.kingdomitems.Text.lore("<gray>" + items.size() + " items")));
                icon.setItemMeta(meta);
                buttons.add(new Button(icon, () -> new ItemListMenu(plugin, viewer,
                        plugin.settings().categoryName(category), items, 0,
                        () -> new MainMenu(plugin, viewer, page).open(viewer)).open(viewer)));
            }
        }
        if (viewer.hasPermission("kingdomitems.warhorn.give") && !plugin.warhorns().horns().isEmpty()) {
            buttons.add(new Button(button(Material.GOAT_HORN, "<gold>Oorlogshoorns",
                    "<gray>" + plugin.warhorns().horns().size() + " hoorns"),
                    () -> new WarhornMenu(plugin, viewer, () -> new MainMenu(plugin, viewer, page).open(viewer)).open(viewer)));
        }
        if (viewer.hasPermission("kingdomitems.bosses")) {
            boolean available = plugin.bosses().available();
            buttons.add(new Button(button(available ? Material.WITHER_SKELETON_SKULL : Material.SKELETON_SKULL,
                    available ? "<dark_red>Bosses en mobs" : "<gray>Bosses en mobs",
                    available ? "<gray>MythicMobs-mobs oproepen" : "<red>MythicMobs is niet geïnstalleerd"),
                    () -> {
                        if (plugin.bosses().available()) {
                            new BossMenu(plugin, viewer, "", 0, () -> new MainMenu(plugin, viewer, page).open(viewer)).open(viewer);
                        }
                    }));
        }
        int pages = pages(buttons);
        int start = page * PAGE_SIZE;
        for (int i = start; i < Math.min(buttons.size(), start + PAGE_SIZE); i++) {
            Button b = buttons.get(i);
            set(i - start, b.icon(), e -> b.action().run());
        }
        navigation(page, pages, null, p -> new MainMenu(plugin, viewer, p).open(viewer));
    }
}
