package dev.canopii.kdisguises.gui;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.util.UserException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Base class for inventory menus. Every click inside a menu is cancelled; slots can register a
 * handler that receives the click type.
 */
public abstract class Menu implements InventoryHolder {

    /** Click callback. */
    @FunctionalInterface
    public interface ClickHandler {
        void onClick(ClickType click);
    }

    protected static final int ROWS = 6;
    protected static final int CONTENT_SLOTS = 45;

    protected final KDisguisesPlugin plugin;
    protected final Player viewer;
    private final Map<Integer, ClickHandler> handlers = new HashMap<>();
    private Inventory inventory;

    protected Menu(KDisguisesPlugin plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    protected abstract Component title();

    /** Fills the inventory using {@link #set}. */
    protected abstract void draw();

    public final void open() {
        inventory = Bukkit.createInventory(this, ROWS * 9, title());
        render();
        viewer.openInventory(inventory);
    }

    /** Redraws the menu in place. */
    public final void render() {
        handlers.clear();
        inventory.clear();
        draw();
        ItemStack filler = Items.filler();
        for (int slot = CONTENT_SLOTS; slot < ROWS * 9; slot++) {
            if (inventory.getItem(slot) == null) {
                inventory.setItem(slot, filler);
            }
        }
    }

    protected final void set(int slot, ItemStack item, ClickHandler handler) {
        inventory.setItem(slot, item);
        if (handler != null) {
            handlers.put(slot, handler);
        } else {
            handlers.remove(slot);
        }
    }

    protected final void set(int slot, ItemStack item) {
        set(slot, item, null);
    }

    final void click(int slot, ClickType click) {
        ClickHandler handler = handlers.get(slot);
        if (handler == null) {
            return;
        }
        try {
            handler.onClick(click);
        } catch (UserException e) {
            plugin.messages().send(viewer, e.messageKey(), placeholders(e));
            viewer.closeInventory();
        }
    }

    static TagResolver placeholders(UserException e) {
        TagResolver.Builder builder = TagResolver.builder();
        e.placeholders().forEach((k, v) -> builder.resolver(Placeholder.unparsed(k, v)));
        return builder.build();
    }

    /** Standard pagination controls in the bottom row. */
    protected final void pagination(int page, int pages, IntConsumer openPage) {
        if (page > 0) {
            set(48, Items.named(Material.ARROW, plugin.messages().component("gui.previous-page"),
                    List.of()), c -> openPage.accept(page - 1));
        }
        set(49, Items.named(Material.PAPER, plugin.messages().component("gui.page",
                Messages.text("page", page + 1),
                Messages.text("pages", Math.max(1, pages))), List.of()));
        if (page + 1 < pages) {
            set(50, Items.named(Material.ARROW, plugin.messages().component("gui.next-page"),
                    List.of()), c -> openPage.accept(page + 1));
        }
    }

    protected static int pages(int items) {
        return Math.max(1, (items + CONTENT_SLOTS - 1) / CONTENT_SLOTS);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
