package dev.canopii.kingdomitems.tools;

import dev.canopii.kingdomitems.items.CustomItem;
import dev.canopii.kingdomitems.items.ItemCatalog;
import dev.canopii.kingdomitems.items.ItemHistory;
import dev.canopii.kingdomitems.items.PackScanner;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Rebuilds the default items.yml from one or more resource packs (lowest first), the same way
 * {@code /kitems import} does on a server. Names, categories and hidden flags already in the
 * output file are kept. It also records the previous output in {@code items-history.yml} next to
 * it, so servers that still have an older copy get the changes on their next start.
 *
 * <pre>./gradlew generateItems -Ppacks="/path/low.zip,/path/high.zip"</pre>
 */
public final class GenerateItems {

    private GenerateItems() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: GenerateItems <output items.yml> <pack> [pack...]");
            System.exit(2);
        }
        File out = new File(args[0]);
        List<Path> packs = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            packs.add(Path.of(args[i]));
        }
        Map<String, CustomItem> existing = new HashMap<>();
        ItemCatalog before = ItemCatalog.of(List.of());
        if (out.isFile()) {
            before = ItemCatalog.load(out, Logger.getLogger("GenerateItems"));
            existing.putAll(before.byModel());
        }
        PackScanner.Result result = PackScanner.scan(packs);
        result.warnings().forEach(w -> System.err.println("warning: " + w));
        List<CustomItem> items = PackScanner.toItems(result.entries(), existing);
        ItemCatalog after = ItemCatalog.of(items);
        after.save(out);
        System.out.println(items.size() + " items from " + result.entries().size() + " entries -> " + out);

        File historyFile = new File(out.getParentFile(), "items-history.yml");
        ItemHistory history = historyFile.isFile()
                ? ItemHistory.load(YamlConfiguration.loadConfiguration(historyFile)) : ItemHistory.EMPTY;
        history.then(before, after).save(historyFile);
        System.out.println("history -> " + historyFile);
    }
}
