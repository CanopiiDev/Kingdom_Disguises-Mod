package dev.canopii.kingdomitems.items;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackScannerTest {

    @TempDir
    Path tmp;

    private static String rangeDispatch(String... entries) {
        StringBuilder sb = new StringBuilder("""
                {"model":{"type":"minecraft:range_dispatch","property":"minecraft:custom_model_data",
                "fallback":{"type":"minecraft:model","model":"minecraft:item/x"},"entries":[""");
        for (int i = 0; i < entries.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"threshold\":").append(entries[i]).append(",\"model\":{\"type\":\"model\",\"model\":\"")
                    .append(entries[i + 1]).append("\"}}");
        }
        return sb.append("]}}").toString();
    }

    private Path zip(String name, String prefix, Map<String, String> files) throws IOException {
        Path zip = tmp.resolve(name);
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(prefix + "pack.mcmeta"));
            z.write("{\"pack\":{\"pack_format\":46,\"description\":\"t\"}}".getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, String> f : files.entrySet()) {
                z.putNextEntry(new ZipEntry(prefix + f.getKey()));
                z.write(f.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return zip;
    }

    @Test
    void readsRangeDispatchAndGroupsByModel() throws IOException {
        Path pack = zip("a.zip", "", Map.of(
                "assets/minecraft/items/diamond_sword.json", rangeDispatch("1", "custom/weapon/excalibur", "2", "custom/weapon/rapier"),
                "assets/minecraft/items/iron_sword.json", rangeDispatch("1", "custom/weapon/excalibur"),
                "assets/minecraft/items/leather_horse_armor.json", rangeDispatch("1", "modelengine:dragon/head"),
                "assets/minecraft/models/custom/weapon/excalibur.json", "{}"));
        PackScanner.Result result = PackScanner.scan(List.of(pack));
        assertTrue(result.warnings().isEmpty());
        assertEquals(3, result.entries().size(), "the modelengine body part is skipped");

        List<CustomItem> items = PackScanner.toItems(result.entries(), Map.of());
        assertEquals(2, items.size());
        CustomItem excalibur = items.stream().filter(i -> i.id().equals("excalibur")).findFirst().orElseThrow();
        assertEquals("Excalibur", excalibur.name());
        assertEquals("weapon", excalibur.category());
        assertEquals(List.of(Variant.ofFloat("diamond_sword", 1), Variant.ofFloat("iron_sword", 1)),
                excalibur.variants(), "diamond first: left-click gives the strongest version");
    }

    @Test
    void findsThePackInsideAFolderOfTheZip() throws IOException {
        Path pack = zip("b.zip", "My Pack/", Map.of(
                "assets/minecraft/items/stick.json", rangeDispatch("3", "custom/stick/fire_stave")));
        List<PackScanner.Entry> entries = PackScanner.scan(List.of(pack)).entries();
        assertEquals(1, entries.size());
        assertEquals("custom/stick/fire_stave", entries.getFirst().model());
        assertEquals(Variant.ofFloat("stick", 3), entries.getFirst().variant());
    }

    @Test
    void higherPackReplacesTheSameItemFile() throws IOException {
        Path low = zip("1.zip", "", Map.of("assets/minecraft/items/bow.json", rangeDispatch("1", "custom/bows/old")));
        Path high = zip("2.zip", "", Map.of("assets/minecraft/items/bow.json", rangeDispatch("1", "custom/bows/new")));
        List<PackScanner.Entry> entries = PackScanner.scan(List.of(low, high)).entries();
        assertEquals(1, entries.size());
        assertEquals("custom/bows/new", entries.getFirst().model());
    }

    @Test
    void readsExtractedFolders() throws IOException {
        Path dir = tmp.resolve("folder/inner");
        Files.createDirectories(dir.resolve("assets/minecraft/items"));
        Files.writeString(dir.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":46}}");
        Files.writeString(dir.resolve("assets/minecraft/items/shield.json"), rangeDispatch("4", "custom/shield/paladin_shield"));
        List<PackScanner.Entry> entries = PackScanner.scan(List.of(tmp.resolve("folder"))).entries();
        assertEquals(1, entries.size());
        assertEquals(Variant.ofFloat("shield", 4), entries.getFirst().variant());
    }

    @Test
    void bowsUseTheRestingModelAndLoseTheStandbySuffix() throws IOException {
        String bow = """
                {"model":{"type":"range_dispatch","property":"custom_model_data","entries":[{"threshold":2,
                "model":{"type":"condition","property":"using_item",
                  "on_false":{"type":"model","model":"custom/bows/elven_bow_standby"},
                  "on_true":{"type":"range_dispatch","property":"use_duration","entries":[
                     {"threshold":0.5,"model":{"type":"model","model":"custom/bows/elven_bow_pulling_1"}}]}}}]}}
                """;
        Path pack = zip("c.zip", "", Map.of("assets/minecraft/items/bow.json", bow));
        List<PackScanner.Entry> entries = PackScanner.scan(List.of(pack)).entries();
        assertEquals(1, entries.size(), "use_duration is not custom model data");
        assertEquals("custom/bows/elven_bow_standby", entries.getFirst().model());
        CustomItem item = PackScanner.toItems(entries, Map.of()).getFirst();
        assertEquals("Elven Bow", item.name());
        assertEquals("bows", item.category());
    }

    @Test
    void readsSelectOnStringsAndScale() throws IOException {
        String select = """
                {"model":{"type":"select","property":"custom_model_data","cases":[
                  {"when":["crown","kroon"],"model":{"type":"model","model":"custom/misc/crown"}}]}}
                """;
        String scaled = """
                {"model":{"type":"range_dispatch","property":"custom_model_data","scale":0.5,"entries":[
                  {"threshold":2,"model":{"type":"model","model":"custom/misc/hat"}}]}}
                """;
        Path pack = zip("d.zip", "", Map.of("assets/minecraft/items/paper.json", select,
                "assets/minecraft/items/carved_pumpkin.json", scaled));
        List<PackScanner.Entry> entries = PackScanner.scan(List.of(pack)).entries();
        assertTrue(entries.contains(new PackScanner.Entry("paper", Variant.ofString("paper", "crown"), "custom/misc/crown")));
        assertTrue(entries.contains(new PackScanner.Entry("paper", Variant.ofString("paper", "kroon"), "custom/misc/crown")));
        assertTrue(entries.contains(new PackScanner.Entry("carved_pumpkin", Variant.ofFloat("carved_pumpkin", 4), "custom/misc/hat")),
                "threshold 2 at scale 0.5 needs value 4");
    }

    @Test
    void sameFileNameInTwoFoldersGetsPathIds() {
        List<PackScanner.Entry> entries = List.of(
                new PackScanner.Entry("paper", Variant.ofFloat("paper", 1), "custom/food/apple"),
                new PackScanner.Entry("paper", Variant.ofFloat("paper", 2), "custom/misc/apple"));
        List<CustomItem> items = PackScanner.toItems(entries, Map.of());
        assertEquals(List.of("food_apple", "misc_apple"), items.stream().map(CustomItem::id).toList());
    }

    @Test
    void importKeepsEditedNames() {
        CustomItem edited = new CustomItem("excal", "<gold>Het Zwaard", "legendary", "custom/weapon/excalibur",
                List.of(Variant.ofFloat("diamond_sword", 1)), true);
        List<CustomItem> items = PackScanner.toItems(List.of(
                new PackScanner.Entry("diamond_sword", Variant.ofFloat("diamond_sword", 1), "custom/weapon/excalibur")),
                Map.of("custom/weapon/excalibur", edited));
        CustomItem item = items.getFirst();
        assertEquals("excal", item.id());
        assertEquals("<gold>Het Zwaard", item.name());
        assertEquals("legendary", item.category());
        assertTrue(item.hidden());
    }

    @Test
    void brokenJsonIsAWarningNotAFailure() throws IOException {
        Path pack = zip("e.zip", "", Map.of("assets/minecraft/items/bad.json", "{ nope",
                "assets/minecraft/items/stick.json", rangeDispatch("1", "custom/stick/paddo")));
        PackScanner.Result result = PackScanner.scan(List.of(pack));
        assertEquals(1, result.entries().size());
        assertEquals(1, result.warnings().size());
        assertNotNull(result.warnings().getFirst());
        assertFalse(result.warnings().getFirst().isBlank());
    }
}
