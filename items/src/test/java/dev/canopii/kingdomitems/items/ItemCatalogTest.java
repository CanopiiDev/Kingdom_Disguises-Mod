package dev.canopii.kingdomitems.items;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemCatalogTest {

    @TempDir
    Path tmp;

    @Test
    void savesAndLoads() throws IOException {
        CustomItem a = new CustomItem("excalibur", "Excalibur", "weapon", "custom/weapon/excalibur",
                List.of(Variant.ofFloat("diamond_sword", 1), Variant.ofFloat("iron_sword", 1)), false);
        CustomItem b = new CustomItem("crown", "<gold>Kroon", "misc", "custom/misc/crown",
                List.of(Variant.ofString("paper", "crown")), true);
        File file = tmp.resolve("items.yml").toFile();
        ItemCatalog.of(List.of(a, b)).save(file);

        ItemCatalog loaded = ItemCatalog.load(file, Logger.getAnonymousLogger());
        assertEquals(a, loaded.get("EXCALIBUR"));
        assertEquals(b, loaded.get("crown"));
        assertEquals(List.of(a), loaded.visible(), "hidden items are not listed");
        assertEquals(List.of(a), loaded.search("excal"));
        assertTrue(loaded.search("kroon").isEmpty(), "hidden items are not found either");
        assertNull(loaded.get("nope"));
    }
}
