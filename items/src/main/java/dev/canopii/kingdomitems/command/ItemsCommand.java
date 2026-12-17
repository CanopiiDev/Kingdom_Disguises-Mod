package dev.canopii.kingdomitems.command;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.Text;
import dev.canopii.kingdomitems.gui.ItemListMenu;
import dev.canopii.kingdomitems.gui.MainMenu;
import dev.canopii.kingdomitems.items.CustomItem;
import dev.canopii.kingdomitems.items.Variant;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** {@code /kitems}: the item menu, giving items and importing them from resource packs. */
public final class ItemsCommand extends BaseCommand {

    public ItemsCommand(KingdomItemsPlugin plugin) {
        super(plugin);
    }

    @Override
    public boolean canUse(CommandSender sender) {
        return sender.hasPermission("kingdomitems.items") || sender.hasPermission("kingdomitems.admin")
                || sender.hasPermission("kingdomitems.bosses") || sender.hasPermission("kingdomitems.warhorn.give");
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        if (args.length == 0) {
            Player p = self(sender);
            new MainMenu(plugin, p, 0).open(p);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> give(sender, args);
            case "search", "zoek" -> search(sender, args);
            case "list" -> list(sender, args);
            case "import" -> {
                need(sender, "kingdomitems.admin");
                Text.send(sender, "<gray>Packs worden gelezen...");
                plugin.importPacks(sender, msg -> Text.send(sender, msg));
            }
            case "reload" -> {
                need(sender, "kingdomitems.admin");
                plugin.loadAll();
                Text.send(sender, "<green>Herladen: " + plugin.catalog().size() + " items, "
                        + plugin.warhorns().horns().size() + " oorlogshoorns.");
            }
            default -> help(sender);
        }
    }

    private void give(CommandSender sender, String[] args) {
        need(sender, "kingdomitems.items");
        if (args.length < 2) {
            throw new Stop("Gebruik: /kitems give <item> [speler] [aantal] [variant]");
        }
        CustomItem item = plugin.catalog().get(args[1]);
        if (item == null) {
            throw new Stop("Onbekend item: " + Text.escape(args[1]) + ". Zoek met /kitems search <naam>.");
        }
        Player to = target(sender, args, 2);
        int amount = args.length > 3 ? number(args[3], 1, 64, "Het aantal") : 1;
        int variantNr = args.length > 4 ? number(args[4], 1, item.variants().size(), "De variant") : 1;
        Variant variant = item.variants().get(variantNr - 1);
        if (plugin.give(sender, to, item, variant, amount) && sender == to) {
            Text.send(sender, "<green>Je kreeg <white>" + Text.escape(item.id()) + "</white> (" + variant + ").");
        }
    }

    private void search(CommandSender sender, String[] args) {
        need(sender, "kingdomitems.items");
        if (args.length < 2) {
            throw new Stop("Gebruik: /kitems search <tekst>");
        }
        String q = joinFrom(args, 1);
        List<CustomItem> found = plugin.catalog().search(q);
        if (!(sender instanceof Player p)) {
            found.stream().limit(50).forEach(i -> sender.sendMessage(i.id() + "  " + i.variants()));
            Text.send(sender, found.size() + " gevonden.");
            return;
        }
        if (found.isEmpty()) {
            throw new Stop("Niets gevonden voor '" + Text.escape(q) + "'.");
        }
        new ItemListMenu(plugin, p, "Zoeken: " + Text.escape(q), found, 0, null).open(p);
    }

    private void list(CommandSender sender, String[] args) {
        need(sender, "kingdomitems.items");
        Map<String, List<CustomItem>> cats = plugin.catalog().byCategory();
        if (args.length < 2) {
            Text.send(sender, "<gold>Categorieën:");
            cats.forEach((cat, items) -> sender.sendMessage(Text.parse("<gray>- <white>" + cat + "</white> ("
                    + items.size() + ")")));
            return;
        }
        List<CustomItem> items = cats.get(args[1].toLowerCase(Locale.ROOT));
        if (items == null) {
            throw new Stop("Onbekende categorie: " + Text.escape(args[1]));
        }
        Text.send(sender, "<gold>" + Text.escape(args[1]) + ":");
        for (CustomItem i : items) {
            sender.sendMessage(Text.parse("<gray>- <white>" + Text.escape(i.id()) + "</white> <dark_gray>"
                    + Text.escape(i.variants().toString())));
        }
    }

    private void help(CommandSender sender) {
        Text.send(sender, "<gold>Commando's:");
        for (String line : List.of(
                "/kitems <gray>- open het menu",
                "/kitems give <item> [speler] [aantal] [variant] <gray>- geef een item",
                "/kitems search <tekst> <gray>- zoek items",
                "/kitems list [categorie] <gray>- lijst in de chat",
                "/kitems import <gray>- lees de packs in plugins/KingdomOpnameUtilities/items/packs/",
                "/kitems reload <gray>- herlaad de configuratie",
                "/kboss <gray>- bosses oproepen (MythicMobs)",
                "/warhorn <gray>- oorlogshoorns")) {
            sender.sendMessage(Text.parse("<yellow>" + line));
        }
    }

    @Override
    protected List<String> suggestions(CommandSender sender, String[] a) {
        if (a.length == 1) {
            List<String> subs = new ArrayList<>(List.of("give", "search", "list", "help"));
            if (sender.hasPermission("kingdomitems.admin")) {
                subs.addAll(List.of("import", "reload"));
            }
            return subs;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("give")) {
            return switch (a.length) {
                case 2 -> plugin.catalog().visible().stream().map(CustomItem::id).toList();
                case 3 -> players();
                case 4 -> List.of("1", "16", "64");
                case 5 -> {
                    CustomItem item = plugin.catalog().get(a[1]);
                    List<String> out = new ArrayList<>();
                    for (int i = 1; item != null && i <= item.variants().size(); i++) {
                        out.add(Integer.toString(i));
                    }
                    yield out;
                }
                default -> List.of();
            };
        }
        if (sub.equals("list") && a.length == 2) {
            return new ArrayList<>(plugin.catalog().byCategory().keySet());
        }
        return List.of();
    }
}
