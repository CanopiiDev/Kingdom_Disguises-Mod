package dev.canopii.kingdomitems.items;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemHistoryTest {

    @TempDir
    Path tmp;

    private static CustomItem item(String id, String name, String... variants) {
        return new CustomItem(id, name, "weapon", "custom/weapon/" + id,
                java.util.Arrays.stream(variants).map(Variant::parse).toList(), false);
    }

    private static YamlConfiguration bundled(String name) throws Exception {
        try (InputStream in = ItemHistoryTest.class.getResourceAsStream("/items/" + name)) {
            assertNotNull(in, name + " is bundled");
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @Test
    void addsNewItemsAndUpdatesOnlyUneditedOnes() {
        ItemCatalog v1 = ItemCatalog.of(List.of(
                item("sword", "Sword", "diamond_sword:1"),
                item("axe", "Axe", "diamond_axe:1"),
                item("old", "Old", "paper:1"),
                item("edited", "Edited", "diamond_sword:2"),
                item("deleted", "Deleted", "diamond_sword:3")));
        ItemCatalog v2 = ItemCatalog.of(List.of(
                item("sword", "Sword", "diamond_sword:5"),          // changed
                item("axe", "Axe", "diamond_axe:1"),                // same
                item("edited", "Edited", "diamond_sword:6"),        // changed, but the server edited it
                item("deleted", "Deleted", "diamond_sword:3"),      // the server deleted it
                item("bow", "Bow", "bow:1")));                      // new
        ItemHistory history = ItemHistory.EMPTY.then(v1, v2);

        ItemCatalog server = ItemCatalog.of(List.of(
                item("sword", "Sword", "diamond_sword:1"),
                item("axe", "Axe", "diamond_axe:1"),
                item("old", "Old", "paper:1"),
                item("edited", "<gold>Mijn zwaard", "diamond_sword:2"),
                item("mine", "Mine", "stick:9")));
        ItemHistory.Upgrade upgrade = history.upgrade(server, v2);

        assertEquals(List.of("bow"), upgrade.added());
        assertEquals(List.of("sword"), upgrade.updated());
        assertEquals(List.of("old"), upgrade.removed());
        ItemCatalog result = upgrade.catalog();
        assertEquals(v2.get("sword"), result.get("sword"));
        assertEquals("<gold>Mijn zwaard", result.get("edited").name(), "edited items stay");
        assertEquals(Variant.parse("diamond_sword:2"), result.get("edited").primary());
        assertNull(result.get("deleted"), "items the server deleted do not come back");
        assertNull(result.get("old"));
        assertNotNull(result.get("mine"), "the server's own items stay");
        assertNotNull(result.get("bow"));

        assertFalse(history.upgrade(result, v2).changed(), "a second start changes nothing");
    }

    @Test
    void historySurvivesSaveAndLoad() throws Exception {
        ItemCatalog v1 = ItemCatalog.of(List.of(item("sword", "Sword", "diamond_sword:1", "iron_sword:1")));
        ItemCatalog v2 = ItemCatalog.of(List.of(item("sword", "Sword", "diamond_sword:2", "iron_sword:2")));
        ItemHistory history = ItemHistory.EMPTY.then(v1, v2);
        File file = tmp.resolve("items-history.yml").toFile();
        history.save(file);
        assertEquals(history, ItemHistory.load(YamlConfiguration.loadConfiguration(file)));
    }

    @Test
    void bundledHistoryUpgradesTheFirstItemsYml() throws Exception {
        ItemCatalog current = ItemCatalog.load(bundled("items.yml"), Logger.getAnonymousLogger());
        ItemHistory history = ItemHistory.load(bundled("items-history.yml"));
        for (String id : history.former().keySet()) {
            assertTrue(history.known().contains(id), id + " is known");
            for (CustomItem former : history.former().get(id)) {
                assertFalse(former.equals(current.get(id)), id + ": a former version equals the current one");
            }
        }
        // Rebuild the server copy an older jar wrote: every known item at its former (or current) version.
        List<CustomItem> old = history.known().stream()
                .map(id -> history.former().containsKey(id) ? history.former().get(id).getLast() : current.get(id))
                .toList();
        assertTrue(old.stream().allMatch(java.util.Objects::nonNull), "every known item is in the history or current");
        ItemHistory.Upgrade upgrade = history.upgrade(ItemCatalog.of(old), current);
        assertEquals(current.size(), upgrade.catalog().size());
        for (CustomItem item : current.all()) {
            assertEquals(item, upgrade.catalog().get(item.id()), item.id() + " is up to date");
        }
    }
}
