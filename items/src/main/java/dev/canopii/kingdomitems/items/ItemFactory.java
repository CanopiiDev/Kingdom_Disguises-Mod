package dev.canopii.kingdomitems.items;

import dev.canopii.kingdomitems.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;

import java.util.List;

/** Turns catalog entries into real item stacks. */
public final class ItemFactory {

    private ItemFactory() {
    }

    public static Material material(Variant variant) {
        Material m = Material.matchMaterial(variant.base());
        return m != null && m.isItem() && !m.isAir() ? m : null;
    }

    /**
     * Builds the item. Returns {@code null} when the base item does not exist on this server.
     *
     * @param setName put the catalog name on the item (otherwise the vanilla name stays)
     */
    public static ItemStack create(CustomItem item, Variant variant, int amount, boolean setName) {
        Material material = material(variant);
        if (material == null) {
            return null;
        }
        ItemStack stack = new ItemStack(material, Math.max(1, Math.min(amount, material.getMaxStackSize())));
        ItemMeta meta = stack.getItemMeta();
        CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
        if (variant.floatValue() != null) {
            cmd.setFloats(List.of(variant.floatValue()));
        } else {
            cmd.setStrings(List.of(variant.stringValue()));
        }
        meta.setCustomModelDataComponent(cmd);
        if (setName) {
            meta.itemName(Text.parse(item.name()));
        }
        stack.setItemMeta(meta);
        return stack;
    }

    /** Menu icon: the item itself with lore explaining the clicks. */
    public static ItemStack icon(CustomItem item) {
        ItemStack stack = create(item, item.primary(), 1, true);
        if (stack == null) {
            stack = new ItemStack(Material.BARRIER);
            ItemMeta meta = stack.getItemMeta();
            meta.itemName(Text.parse(item.name()));
            meta.lore(List.of(Text.lore("<red>Basis-item '" + item.primary().base() + "' bestaat niet")));
            stack.setItemMeta(meta);
            return stack;
        }
        ItemMeta meta = stack.getItemMeta();
        List<Component> lore = new java.util.ArrayList<>();
        lore.add(Text.lore("<dark_gray>" + item.id()));
        lore.add(Text.lore("<gray>Links: <white>" + item.variants().get(0)));
        if (item.variants().size() > 1) {
            lore.add(Text.lore("<gray>Rechts: <white>" + item.variants().get(1)));
        }
        lore.add(Text.lore("<gray>Shift: <white>een hele stack"));
        meta.lore(lore);
        stack.setItemMeta(meta);
        return stack;
    }
}
