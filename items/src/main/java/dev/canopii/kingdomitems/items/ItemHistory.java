package dev.canopii.kingdomitems.items;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * What earlier versions of the bundled {@code items.yml} contained, so a server's own copy can be
 * brought up to date without touching what the server changed.
 *
 * @param known  ids of every item an earlier bundled items.yml had
 * @param former earlier bundled versions of items that changed or were removed since
 */
public record ItemHistory(Set<String> known, Map<String, List<CustomItem>> former) {

    public static final ItemHistory EMPTY = new ItemHistory(Set.of(), Map.of());

    public ItemHistory {
        known = Set.copyOf(known);
        Map<String, List<CustomItem>> copy = new LinkedHashMap<>();
        former.forEach((id, items) -> copy.put(id, List.copyOf(items)));
        former = Map.copyOf(copy);
    }

    /** The result of {@link #upgrade}: the new catalog and the ids that were added, updated or removed. */
    public record Upgrade(ItemCatalog catalog, List<String> added, List<String> updated, List<String> removed) {
        public boolean changed() {
            return !added.isEmpty() || !updated.isEmpty() || !removed.isEmpty();
        }
    }

    /**
     * Brings a server's items.yml up to date with the bundled one.
     * <ul>
     *   <li>Items that are new in the bundled file (no earlier version had them) are added.</li>
     *   <li>Items that still equal an earlier bundled version (nobody edited them) get the new version,
     *       or are removed when the bundled file no longer has them.</li>
     *   <li>Everything else, including items the server added, edited, hid or deleted, stays as it is.</li>
     * </ul>
     */
    public Upgrade upgrade(ItemCatalog server, ItemCatalog bundled) {
        Map<String, CustomItem> result = new LinkedHashMap<>();
        List<String> added = new ArrayList<>();
        List<String> updated = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        for (CustomItem item : server.all()) {
            CustomItem fresh = bundled.get(item.id());
            if (!isFormer(item)) {
                result.put(item.id(), item);
            } else if (fresh == null) {
                removed.add(item.id());
            } else {
                result.put(item.id(), fresh);
                updated.add(item.id());
            }
        }
        for (CustomItem item : bundled.all()) {
            if (!known.contains(item.id()) && server.get(item.id()) == null) {
                result.put(item.id(), item);
                added.add(item.id());
            }
        }
        return new Upgrade(ItemCatalog.of(result.values()), added, updated, removed);
    }

    private boolean isFormer(CustomItem item) {
        return former.getOrDefault(item.id(), List.of()).contains(item);
    }

    /** This history after the bundled items.yml went from {@code before} to {@code after}. */
    public ItemHistory then(ItemCatalog before, ItemCatalog after) {
        Set<String> ids = new TreeSet<>(known);
        Map<String, List<CustomItem>> old = new LinkedHashMap<>(former);
        for (CustomItem item : before.all()) {
            ids.add(item.id());
            if (!item.equals(after.get(item.id()))) {
                List<CustomItem> list = new ArrayList<>(old.getOrDefault(item.id(), List.of()));
                if (!list.contains(item)) {
                    list.add(item);
                }
                old.put(item.id(), list);
            }
        }
        return new ItemHistory(ids, old);
    }

    public static ItemHistory load(YamlConfiguration yaml) {
        Set<String> known = new LinkedHashSet<>(yaml.getStringList("known"));
        Map<String, List<CustomItem>> former = new LinkedHashMap<>();
        ConfigurationSection section = yaml.getConfigurationSection("former");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                List<CustomItem> items = new ArrayList<>();
                for (Map<?, ?> map : section.getMapList(id)) {
                    List<Variant> variants = new ArrayList<>();
                    Object list = map.get("variants");
                    if (list instanceof Collection<?> c) {
                        c.forEach(v -> variants.add(Variant.parse(String.valueOf(v))));
                    }
                    items.add(new CustomItem(id, String.valueOf(map.get("name")), String.valueOf(map.get("category")),
                            Objects.toString(map.get("model"), ""), variants, Boolean.TRUE.equals(map.get("hidden"))));
                }
                former.put(id, items);
            }
        }
        return new ItemHistory(known, former);
    }

    public void save(File file) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "Earlier versions of the bundled items.yml, written by the generateItems task. Do not edit.",
                "On startup, items that still equal a former version get the new version, and items that are",
                "not in 'known' are new and get added. Items a server edited, hid or deleted are left alone."));
        yaml.set("known", new ArrayList<>(new TreeSet<>(known)));
        new TreeSet<>(former.keySet()).forEach(id -> yaml.set("former." + id, former.get(id).stream().map(item -> {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("name", item.name());
            map.put("category", item.category());
            map.put("model", item.model());
            map.put("variants", item.variants().stream().map(Variant::toString).toList());
            if (item.hidden()) {
                map.put("hidden", true);
            }
            return map;
        }).toList()));
        yaml.save(file);
    }
}
