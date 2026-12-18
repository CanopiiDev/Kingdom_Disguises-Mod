package dev.canopii.kingdomitems;

import dev.canopii.kingdomitems.bosses.BossService;
import dev.canopii.kingdomitems.command.BossCommand;
import dev.canopii.kingdomitems.command.ItemsCommand;
import dev.canopii.kingdomitems.command.WarhornCommand;
import dev.canopii.kingdomitems.gui.MenuListener;
import dev.canopii.kingdomitems.items.CustomItem;
import dev.canopii.kingdomitems.items.ItemCatalog;
import dev.canopii.kingdomitems.items.ItemFactory;
import dev.canopii.kingdomitems.items.ItemHistory;
import dev.canopii.kingdomitems.items.PackScanner;
import dev.canopii.kingdomitems.items.Variant;
import dev.canopii.kingdomitems.warhorn.WarhornManager;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import dev.canopii.kingdomopname.api.KingdomModule;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Stream;

/**
 * The items module (formerly KingdomItems): hand out the custom items of the server resource pack,
 * spawn MythicMobs bosses from a menu, and war horns that everyone on the server hears.
 */
public final class KingdomItemsPlugin extends KingdomModule {

    private Settings settings;
    private ItemCatalog catalog = ItemCatalog.of(List.of());
    private WarhornManager warhorns;
    private BossService bosses = BossService.NONE;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (new File(getDataFolder(), "items.yml").isFile()) {
            upgradeItems();
        } else {
            saveResource("items.yml", false);
        }
        saveResource("warhorns.yml", false);
        packsFolder().toFile().mkdirs();
        warhorns = new WarhornManager(host());
        loadAll();
        registerEvents(new MenuListener());
        registerEvents(warhorns);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            var r = event.registrar();
            r.register("kitems", "Custom items uit het resourcepack", List.of("kingdomitems", "citems"),
                    new ItemsCommand(this));
            r.register("kboss", "Bosses en mobs oproepen", List.of("kbosses"), new BossCommand(this));
            r.register("warhorn", "Oorlogshoorns", List.of("warhorns", "oorlogshoorn"), new WarhornCommand(this));
        });
        getLogger().info(catalog.size() + " custom items, " + warhorns.horns().size() + " war horns, bosses: "
                + (bosses().available() ? "MythicMobs" : "not available (MythicMobs is not installed)"));
    }

    /**
     * Brings an existing items.yml up to date with the one in the jar: new items are added and items
     * nobody edited get the new version (see {@link ItemHistory#upgrade}).
     */
    private void upgradeItems() {
        File file = new File(getDataFolder(), "items.yml");
        try (InputStream items = getResource("items.yml"); InputStream past = getResource("items-history.yml")) {
            if (items == null || past == null) {
                return;
            }
            ItemCatalog bundled = ItemCatalog.load(
                    YamlConfiguration.loadConfiguration(new InputStreamReader(items, StandardCharsets.UTF_8)), getLogger());
            ItemHistory history = ItemHistory.load(
                    YamlConfiguration.loadConfiguration(new InputStreamReader(past, StandardCharsets.UTF_8)));
            ItemHistory.Upgrade upgrade = history.upgrade(ItemCatalog.load(file, getLogger()), bundled);
            if (upgrade.changed()) {
                upgrade.catalog().save(file);
                getLogger().info("items.yml updated: " + upgrade.added().size() + " new, "
                        + upgrade.updated().size() + " updated, " + upgrade.removed().size() + " removed"
                        + (upgrade.removed().isEmpty() ? "" : " (" + String.join(", ", upgrade.removed()) + ")"));
            }
        } catch (IOException | RuntimeException e) {
            getLogger().log(Level.WARNING, "Could not update items.yml; keeping it as it is", e);
        }
    }

    /** Reads config.yml, items.yml and warhorns.yml again. */
    public void loadAll() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
        catalog = ItemCatalog.load(new File(getDataFolder(), "items.yml"), getLogger());
        warhorns.load(new File(getDataFolder(), "warhorns.yml"));
        bosses = BossService.NONE;
    }

    public Settings settings() {
        return settings;
    }

    public ItemCatalog catalog() {
        return catalog;
    }

    public WarhornManager warhorns() {
        return warhorns;
    }

    /** The boss service; MythicMobs is looked up lazily, so it may be installed after start-up. */
    public BossService bosses() {
        if (!bosses.available()) {
            Plugin mythic = Bukkit.getPluginManager().getPlugin("MythicMobs");
            if (mythic != null && mythic.isEnabled()) {
                try {
                    bosses = new dev.canopii.kingdomitems.bosses.MythicBossService(settings::bossAllowed, getLogger());
                } catch (LinkageError e) {
                    getLogger().warning("This MythicMobs version is not supported: " + e);
                }
            }
        }
        return bosses;
    }

    public Path packsFolder() {
        return getDataFolder().toPath().resolve("packs");
    }

    // ------------------------------------------------------------------ actions

    /** Gives a custom item and tells both sides. */
    public boolean give(CommandSender by, Player to, CustomItem item, Variant variant, int amount) {
        ItemStack stack = ItemFactory.create(item, variant, amount, settings.setItemName());
        if (stack == null) {
            Text.send(by, "<red>Het basis-item <white>" + variant.base() + "</white> bestaat niet op deze server.");
            return false;
        }
        to.getInventory().addItem(stack).values()
                .forEach(left -> to.getWorld().dropItemNaturally(to.getLocation(), left));
        if (by != to) {
            Text.send(by, "<green>" + Text.escape(to.getName()) + " kreeg " + stack.getAmount() + "x <white>"
                    + Text.escape(item.id()) + "</white>.");
        }
        return true;
    }

    /** Spawns a boss where the player looks (or at the player when looking at nothing close). */
    public void spawnBoss(Player player, String id, int amount) {
        BossService service = bosses();
        if (!service.available()) {
            Text.send(player, "<red>MythicMobs is niet geïnstalleerd.");
            return;
        }
        if (!service.exists(id)) {
            Text.send(player, "<red>Onbekende mob: <white>" + Text.escape(id));
            return;
        }
        Location at = player.getLocation();
        Block target = player.getTargetBlockExact(settings.spawnRange());
        if (target != null) {
            at = target.getLocation().add(0.5, 1, 0.5);
            at.setYaw(player.getLocation().getYaw() + 180);
        }
        int n = service.spawn(id, at, amount);
        if (n > 0) {
            Text.send(player, "<green>" + n + "x <white>" + Text.escape(id) + "</white> opgeroepen.");
        } else {
            Text.send(player, "<red>MythicMobs kon <white>" + Text.escape(id) + "</white> niet oproepen.");
        }
    }

    /**
     * Rebuilds items.yml from the packs in {@code plugins/KingdomOpnameUtilities/items/packs/}. Packs are read
     * in alphabetical order (later = higher priority). Runs off the main thread.
     */
    public void importPacks(CommandSender sender, Consumer<String> done) {
        List<Path> packs = new ArrayList<>();
        try (Stream<Path> list = Files.list(packsFolder())) {
            list.filter(p -> Files.isDirectory(p) || p.toString().toLowerCase().endsWith(".zip"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()))
                    .forEach(packs::add);
        } catch (IOException e) {
            done.accept("<red>Kan de map packs/ niet lezen: " + Text.escape(e.getMessage()));
            return;
        }
        if (packs.isEmpty()) {
            done.accept("<red>Zet eerst een of meer resourcepacks (.zip of map) in <white>plugins/KingdomOpnameUtilities/items/packs/");
            return;
        }
        var existing = catalog.byModel();
        Bukkit.getScheduler().runTaskAsynchronously(host(), () -> {
            try {
                PackScanner.Result result = PackScanner.scan(packs);
                List<CustomItem> items = PackScanner.toItems(result.entries(), existing);
                ItemCatalog fresh = ItemCatalog.of(items);
                fresh.save(new File(getDataFolder(), "items.yml"));
                Bukkit.getScheduler().runTask(host(), () -> {
                    catalog = fresh;
                    result.warnings().forEach(w -> getLogger().warning("import: " + w));
                    done.accept("<green>" + items.size() + " items gevonden in " + packs.size() + " pack(s)."
                            + (result.warnings().isEmpty() ? "" : " <yellow>" + result.warnings().size()
                            + " waarschuwing(en), zie de console."));
                });
            } catch (IOException | RuntimeException e) {
                getLogger().log(Level.WARNING, "Import failed", e);
                Bukkit.getScheduler().runTask(host(), () ->
                        done.accept("<red>Importeren mislukt: " + Text.escape(String.valueOf(e.getMessage()))));
            }
        });
    }
}
