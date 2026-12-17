package dev.canopii.kingdomitems.gui;

import dev.canopii.kingdomitems.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** A chest menu whose slots run code when clicked. Players cannot take items out of it. */
public abstract class Menu implements InventoryHolder {

    protected static final int SIZE = 54;
    protected static final int PAGE_SIZE = 45;

    private final Inventory inventory;
    private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();

    protected Menu(String title) {
        this.inventory = Bukkit.createInventory(this, SIZE, Text.parse(title));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open(Player player) {
        player.openInventory(inventory);
    }

    protected void set(int slot, ItemStack item, Consumer<InventoryClickEvent> action) {
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    protected void clear() {
        inventory.clear();
        actions.clear();
    }

    void click(InventoryClickEvent event) {
        Consumer<InventoryClickEvent> action = actions.get(event.getRawSlot());
        if (action != null) {
            action.accept(event);
        }
    }

    protected static ItemStack button(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.itemName(Text.parse(name));
        if (lore.length > 0) {
            meta.lore(java.util.Arrays.stream(lore).map(Text::lore).toList());
        }
        stack.setItemMeta(meta);
        return stack;
    }

    protected static ItemStack filler() {
        ItemStack stack = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = stack.getItemMeta();
        meta.itemName(Component.empty());
        meta.setHideTooltip(true);
        stack.setItemMeta(meta);
        return stack;
    }

    /**
     * Fills the bottom row with navigation for a paged list.
     *
     * @param back   action for the back button, or {@code null} for none
     * @param reopen opens the given page
     */
    protected void navigation(int page, int pages, Runnable back, java.util.function.IntConsumer reopen) {
        for (int slot = PAGE_SIZE; slot < SIZE; slot++) {
            set(slot, filler(), null);
        }
        if (back != null) {
            set(45, button(Material.ARROW, "<yellow>Terug"), e -> back.run());
        }
        if (page > 0) {
            set(48, button(Material.SPECTRAL_ARROW, "<yellow>Vorige pagina"), e -> reopen.accept(page - 1));
        }
        set(49, button(Material.PAPER, "<gray>Pagina <white>" + (page + 1) + "<gray>/<white>" + Math.max(1, pages)), null);
        if (page + 1 < pages) {
            set(50, button(Material.SPECTRAL_ARROW, "<yellow>Volgende pagina"), e -> reopen.accept(page + 1));
        }
        set(53, button(Material.BARRIER, "<red>Sluiten"), e -> e.getWhoClicked().closeInventory());
    }

    protected static int pages(List<?> list) {
        return Math.max(1, (list.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    }
}
