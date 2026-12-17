package dev.canopii.kingdomitems.items;

import java.util.List;

/**
 * A custom item from the resource pack.
 *
 * @param id       unique id used in commands
 * @param name     display name (MiniMessage allowed)
 * @param category category id, for example {@code weapon}
 * @param model    model path in the pack, for example {@code custom/weapon/excalibur}
 * @param variants ways to get it; the first is the default, the second is given on right-click
 * @param hidden   hidden from menus and tab completion
 */
public record CustomItem(String id, String name, String category, String model, List<Variant> variants,
                         boolean hidden) {

    public CustomItem {
        variants = List.copyOf(variants);
        if (variants.isEmpty()) {
            throw new IllegalArgumentException("item " + id + " has no variants");
        }
    }

    public Variant primary() {
        return variants.getFirst();
    }
}
