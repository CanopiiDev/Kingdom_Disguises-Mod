package dev.canopii.kingdomitems.warhorn;

import java.util.List;

/**
 * A war horn from {@code warhorns.yml}.
 *
 * @param id              id used in commands
 * @param name            item name (MiniMessage)
 * @param lore            item lore lines (MiniMessage)
 * @param sound           sound event from the resource pack, for example {@code magicwands:horn.eo}
 * @param volume          volume (1.0 = normal)
 * @param pitch           pitch (1.0 = normal)
 * @param cooldownSeconds seconds before the same player can blow this horn again
 * @param broadcast       message sent to everyone who hears it ({@code <player>} = who blew it), or empty
 * @param itemModel       optional item model key for a custom look, or {@code null}
 * @param customModelData optional custom model data float for a custom look, or {@code null}
 */
public record Warhorn(String id, String name, List<String> lore, String sound, float volume, float pitch,
                      int cooldownSeconds, String broadcast, String itemModel, Float customModelData) {

    public Warhorn {
        lore = List.copyOf(lore);
    }
}
