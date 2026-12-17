package dev.canopii.kingdomitems.gui;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.bosses.BossService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** A paged list of MythicMobs mobs; clicking one spawns it where the viewer is looking. */
public final class BossMenu extends Menu {

    public BossMenu(KingdomItemsPlugin plugin, Player viewer, String filter, int page, Runnable back) {
        super("<dark_gray>Bosses" + (filter.isEmpty() ? "" : ": " + dev.canopii.kingdomitems.Text.escape(filter)));
        BossService bosses = plugin.bosses();
        List<BossService.MobInfo> mobs = bosses.mobs(filter);
        int start = page * PAGE_SIZE;
        for (int i = start; i < Math.min(mobs.size(), start + PAGE_SIZE); i++) {
            BossService.MobInfo mob = mobs.get(i);
            ItemStack icon = new ItemStack(plugin.settings().bossIcon(mob));
            ItemMeta meta = icon.getItemMeta();
            meta.itemName(dev.canopii.kingdomitems.Text.parse(mob.displayName().isBlank() ? mob.id() : mob.displayName()));
            List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
            lore.add(dev.canopii.kingdomitems.Text.lore("<dark_gray>" + mob.id()));
            lore.add(dev.canopii.kingdomitems.Text.lore("<gray>Type: <white>" + mob.entityType()));
            if (mob.health() > 0) {
                lore.add(dev.canopii.kingdomitems.Text.lore("<gray>Levens: <white>" + Math.round(mob.health())));
            }
            lore.add(dev.canopii.kingdomitems.Text.lore("<gray>Klik: <white>oproepen waar je kijkt"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            set(i - start, icon, e -> {
                viewer.closeInventory();
                plugin.spawnBoss(viewer, mob.id(), 1);
            });
        }
        if (mobs.isEmpty()) {
            set(22, button(Material.BARRIER, "<red>Geen mobs gevonden"), null);
        }
        navigation(page, pages(mobs), back, p -> new BossMenu(plugin, viewer, filter, p, back).open(viewer));
    }
}
