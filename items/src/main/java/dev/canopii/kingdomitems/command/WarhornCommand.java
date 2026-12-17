package dev.canopii.kingdomitems.command;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.Text;
import dev.canopii.kingdomitems.gui.WarhornMenu;
import dev.canopii.kingdomitems.warhorn.Warhorn;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** {@code /warhorn}: hand out war horns, or blow one from a command (events, command blocks). */
public final class WarhornCommand extends BaseCommand {

    public WarhornCommand(KingdomItemsPlugin plugin) {
        super(plugin);
    }

    @Override
    public boolean canUse(CommandSender sender) {
        return sender.hasPermission("kingdomitems.warhorn.give") || sender.hasPermission("kingdomitems.warhorn.blow");
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> {
                need(sender, "kingdomitems.warhorn.give");
                Player p = self(sender);
                new WarhornMenu(plugin, p, null).open(p);
            }
            case "give" -> {
                need(sender, "kingdomitems.warhorn.give");
                Warhorn horn = horn(args);
                Player to = target(sender, args, 2);
                plugin.warhorns().give(to, horn);
                Text.send(sender, "<green>" + Text.escape(to.getName()) + " kreeg de hoorn <white>" + horn.id() + "</white>.");
            }
            case "blow", "blaas" -> {
                need(sender, "kingdomitems.warhorn.blow");
                Warhorn horn = horn(args);
                World world = null;
                if (args.length > 2) {
                    world = Bukkit.getWorld(args[2]);
                    if (world == null) {
                        throw new Stop("Onbekende wereld: " + Text.escape(args[2]));
                    }
                } else if (sender instanceof Player p) {
                    world = p.getWorld();
                }
                int heard = plugin.warhorns().blow(horn, world, sender.getName());
                Text.send(sender, "<green>" + heard + " speler(s) hoorden <white>" + horn.id() + "</white>.");
            }
            case "list" -> {
                Text.send(sender, "<gold>Oorlogshoorns:");
                for (Warhorn h : plugin.warhorns().horns()) {
                    sender.sendMessage(Text.parse("<gray>- <white>" + h.id() + "</white> ").append(Text.parse(h.name()))
                            .append(Text.parse(" <dark_gray>" + Text.escape(h.sound()))));
                }
            }
            default -> {
                Text.send(sender, "<gold>Commando's:");
                for (String line : List.of("/warhorn <gray>- menu met alle hoorns",
                        "/warhorn give <hoorn> [speler] <gray>- geef een hoorn",
                        "/warhorn blow <hoorn> [wereld] <gray>- laat een hoorn klinken zonder item",
                        "/warhorn list <gray>- lijst in de chat")) {
                    sender.sendMessage(Text.parse("<yellow>" + line));
                }
            }
        }
    }

    private Warhorn horn(String[] args) {
        if (args.length < 2) {
            throw new Stop("Welke hoorn? Zie /warhorn list.");
        }
        Warhorn horn = plugin.warhorns().get(args[1]);
        if (horn == null) {
            throw new Stop("Onbekende hoorn: " + Text.escape(args[1]) + ". Zie /warhorn list.");
        }
        return horn;
    }

    @Override
    protected List<String> suggestions(CommandSender sender, String[] a) {
        if (a.length == 1) {
            return List.of("give", "blow", "list", "help");
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 2 && (sub.equals("give") || sub.equals("blow"))) {
            return plugin.warhorns().horns().stream().map(Warhorn::id).toList();
        }
        if (a.length == 3 && sub.equals("give")) {
            return players();
        }
        if (a.length == 3 && sub.equals("blow")) {
            return Bukkit.getWorlds().stream().map(World::getName).toList();
        }
        return List.of();
    }
}
