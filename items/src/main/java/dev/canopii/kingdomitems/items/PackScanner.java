package dev.canopii.kingdomitems.items;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads the item definitions ({@code assets/minecraft/items/*.json}, Minecraft 1.21.4+) of one or
 * more resource packs and lists every custom look that is selected with custom model data.
 *
 * <p>Both {@code range_dispatch} (floats) and {@code select} (strings) on
 * {@code custom_model_data} are understood. Models from the {@code modelengine} namespace are
 * skipped: those are mob body parts, not items for players.
 */
public final class PackScanner {

    /** A base item, the value that selects the look, and the model it shows. */
    public record Entry(String base, Variant variant, String model) {
    }

    /** The result: entries, plus problems that did not stop the scan. */
    public record Result(List<Entry> entries, List<String> warnings) {
    }

    private static final String PREFIX = "assets/minecraft/items/";
    private static final List<String> SKIPPED_NAMESPACES = List.of("modelengine");

    private PackScanner() {
    }

    /**
     * Scans packs given from lowest to highest priority. When two packs define the same item
     * file, the higher pack wins, as in the game.
     */
    public static Result scan(List<Path> packs) throws IOException {
        Map<String, String> files = new TreeMap<>();
        List<String> warnings = new ArrayList<>();
        for (Path pack : packs) {
            files.putAll(readItemFiles(pack));
        }
        List<Entry> entries = new ArrayList<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            String base = file.getKey();
            try {
                JsonElement root = JsonParser.parseString(file.getValue());
                if (root.isJsonObject() && root.getAsJsonObject().has("model")) {
                    collect(root.getAsJsonObject().get("model"), base, entries);
                }
            } catch (JsonParseException | IllegalStateException e) {
                warnings.add("items/" + base + ".json: " + e.getMessage());
            }
        }
        return new Result(entries, warnings);
    }

    /** Reads {@code assets/minecraft/items/*.json} of a zip or folder, keyed by item name. */
    static Map<String, String> readItemFiles(Path pack) throws IOException {
        Map<String, String> out = new HashMap<>();
        if (Files.isDirectory(pack)) {
            Path root = findRoot(pack);
            Path items = root.resolve(PREFIX);
            if (Files.isDirectory(items)) {
                try (Stream<Path> stream = Files.list(items)) {
                    for (Path p : stream.filter(p -> p.toString().endsWith(".json")).toList()) {
                        String name = p.getFileName().toString();
                        out.put(name.substring(0, name.length() - 5), Files.readString(p, StandardCharsets.UTF_8));
                    }
                }
            }
            return out;
        }
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            String prefix = zipRoot(zip);
            String itemsPrefix = prefix + PREFIX;
            var it = zip.entries();
            while (it.hasMoreElements()) {
                ZipEntry e = it.nextElement();
                String name = e.getName();
                if (e.isDirectory() || !name.startsWith(itemsPrefix) || !name.endsWith(".json")) {
                    continue;
                }
                String rest = name.substring(itemsPrefix.length());
                if (rest.contains("/")) {
                    continue;
                }
                try (InputStream in = zip.getInputStream(e)) {
                    out.put(rest.substring(0, rest.length() - 5), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return out;
    }

    private static Path findRoot(Path dir) throws IOException {
        if (Files.isRegularFile(dir.resolve("pack.mcmeta"))) {
            return dir;
        }
        try (Stream<Path> walk = Files.walk(dir, 3)) {
            return walk.filter(p -> p.getFileName().toString().equals("pack.mcmeta"))
                    .map(Path::getParent)
                    .min(Comparator.comparingInt(Path::getNameCount))
                    .orElse(dir);
        }
    }

    private static String zipRoot(ZipFile zip) {
        String best = null;
        var it = zip.entries();
        while (it.hasMoreElements()) {
            String n = it.nextElement().getName();
            if (n.equals("pack.mcmeta") || n.endsWith("/pack.mcmeta")) {
                String p = n.substring(0, n.length() - "pack.mcmeta".length());
                if (best == null || p.length() < best.length()) {
                    best = p;
                }
            }
        }
        return best == null ? "" : best;
    }

    // ------------------------------------------------------------------ JSON walking

    private static void collect(JsonElement node, String base, List<Entry> out) {
        if (node == null) {
            return;
        }
        if (node.isJsonArray()) {
            for (JsonElement e : node.getAsJsonArray()) {
                collect(e, base, out);
            }
            return;
        }
        if (!node.isJsonObject()) {
            return;
        }
        JsonObject obj = node.getAsJsonObject();
        String type = stripNs(str(obj, "type"));
        String property = stripNs(str(obj, "property"));
        if ("custom_model_data".equals(property) && "range_dispatch".equals(type)) {
            float scale = obj.has("scale") ? obj.get("scale").getAsFloat() : 1f;
            for (JsonElement e : array(obj, "entries")) {
                JsonObject entry = e.getAsJsonObject();
                float threshold = entry.get("threshold").getAsFloat();
                add(out, base, Variant.ofFloat(base, scale == 0 ? threshold : threshold / scale), entry.get("model"));
            }
            collect(obj.get("fallback"), base, out);
            return;
        }
        if ("custom_model_data".equals(property) && "select".equals(type)) {
            for (JsonElement e : array(obj, "cases")) {
                JsonObject c = e.getAsJsonObject();
                JsonElement when = c.get("when");
                List<String> values = new ArrayList<>();
                if (when != null && when.isJsonArray()) {
                    when.getAsJsonArray().forEach(v -> values.add(v.getAsString()));
                } else if (when != null) {
                    values.add(when.getAsString());
                }
                for (String v : values) {
                    add(out, base, Variant.ofString(base, v), c.get("model"));
                }
            }
            collect(obj.get("fallback"), base, out);
            return;
        }
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            if (e.getValue().isJsonObject() || e.getValue().isJsonArray()) {
                collect(e.getValue(), base, out);
            }
        }
    }

    private static void add(List<Entry> out, String base, Variant variant, JsonElement model) {
        String path = firstModel(model);
        if (path == null) {
            return;
        }
        String ns = path.contains(":") ? path.substring(0, path.indexOf(':')) : "minecraft";
        if (SKIPPED_NAMESPACES.contains(ns)) {
            return;
        }
        out.add(new Entry(base, variant, path.startsWith("minecraft:") ? path.substring(10) : path));
    }

    /** The first plain model reference in a subtree (for bows: the model at rest). */
    static String firstModel(JsonElement node) {
        if (node == null) {
            return null;
        }
        if (node.isJsonArray()) {
            for (JsonElement e : node.getAsJsonArray()) {
                String m = firstModel(e);
                if (m != null) {
                    return m;
                }
            }
            return null;
        }
        if (!node.isJsonObject()) {
            return null;
        }
        JsonObject obj = node.getAsJsonObject();
        if ("model".equals(stripNs(str(obj, "type"))) && obj.has("model") && obj.get("model").isJsonPrimitive()) {
            return obj.get("model").getAsString();
        }
        // Prefer the resting state: fallback / on_false before the alternatives.
        for (String key : List.of("fallback", "on_false", "model", "entries", "cases", "on_true", "models")) {
            String m = firstModel(obj.get(key));
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static JsonArray array(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static String stripNs(String s) {
        return s.startsWith("minecraft:") ? s.substring(10) : s;
    }

    // ------------------------------------------------------------------ building a catalog

    /** Preferred base items: the first variant of an item is the strongest material. */
    private static final List<String> MATERIAL_ORDER = List.of("netherite_", "diamond_", "iron_", "golden_",
            "stone_", "wooden_", "leather_", "chainmail_");

    /**
     * Groups entries by model into items. Ids are the model's file name; when two models share a
     * file name the folder path is used instead. Existing items keep their name, category and
     * hidden flag, so edits in {@code items.yml} survive a new import.
     */
    public static List<CustomItem> toItems(List<Entry> entries, Map<String, CustomItem> existingByModel) {
        Map<String, List<Variant>> byModel = new LinkedHashMap<>();
        for (Entry e : entries) {
            List<Variant> list = byModel.computeIfAbsent(e.model(), k -> new ArrayList<>());
            if (!list.contains(e.variant())) {
                list.add(e.variant());
            }
        }
        Map<String, Integer> nameCount = new HashMap<>();
        for (String model : byModel.keySet()) {
            nameCount.merge(fileName(model), 1, Integer::sum);
        }
        List<CustomItem> items = new ArrayList<>();
        for (Map.Entry<String, List<Variant>> e : byModel.entrySet()) {
            String model = e.getKey();
            List<Variant> variants = new ArrayList<>(e.getValue());
            variants.sort(Comparator.comparingInt((Variant v) -> materialRank(v.base())).thenComparing(Variant::base));
            CustomItem old = existingByModel.get(model);
            String id = old != null ? old.id()
                    : nameCount.get(fileName(model)) > 1 ? idFromPath(model) : fileName(model);
            items.add(new CustomItem(id,
                    old != null ? old.name() : prettyName(fileName(model)),
                    old != null ? old.category() : category(model),
                    model, variants, old != null && old.hidden()));
        }
        items.sort(Comparator.comparing(CustomItem::category).thenComparing(CustomItem::model));
        return items;
    }

    private static int materialRank(String base) {
        for (int i = 0; i < MATERIAL_ORDER.size(); i++) {
            if (base.startsWith(MATERIAL_ORDER.get(i))) {
                return i;
            }
        }
        return MATERIAL_ORDER.size();
    }

    static String fileName(String model) {
        String path = model.contains(":") ? model.substring(model.indexOf(':') + 1) : model;
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static String idFromPath(String model) {
        String path = model.contains(":") ? model.replace(':', '_') : model;
        if (path.startsWith("custom/")) {
            path = path.substring("custom/".length());
        }
        return path.replace('/', '_');
    }

    /** {@code custom/weapon/excalibur} → {@code weapon}; anything else → its first folder. */
    static String category(String model) {
        String path = model.contains(":") ? model.substring(model.indexOf(':') + 1) : model;
        String[] parts = path.split("/");
        if (parts.length >= 3 && parts[0].equals("custom")) {
            return parts[1];
        }
        return parts.length >= 2 ? parts[0] : "other";
    }

    /** {@code winterheart_axe} → {@code Winterheart Axe}. */
    static String prettyName(String file) {
        // Bows are stored per pull state; the resting one is called "..._standby".
        String name = file.endsWith("_standby") ? file.substring(0, file.length() - "_standby".length()) : file;
        StringBuilder sb = new StringBuilder();
        for (String word : name.split("[_\\-]+")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
        }
        return sb.toString();
    }
}
