package dev.canopii.kingdomitems.command;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.Text;
import dev.canopii.kingdomitems.bosses.BossService;
import dev.canopii.kingdomitems.gui.BossMenu;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** {@code /kboss}: spawn MythicMobs bosses and mobs. */
public final class BossCommand extends BaseCommand {

    public BossCommand(KingdomItemsPlugin plugin) {
        super(plugin);
    }

    @Override
    public boolean canUse(CommandSender sender) {
        return sender.hasPermission("kingdomitems.bosses");
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        need(sender, "kingdomitems.bosses");
        BossService bosses = plugin.bosses();
        if (!bosses.available()) {
            throw new Stop("MythicMobs is niet geïnstalleerd, dus er zijn geen bosses om op te roepen.");
        }
        if (args.length == 0) {
            Player p = self(sender);
            new BossMenu(plugin, p, "", 0, null).open(p);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "spawn" -> spawn(sender, args);
            case "search", "zoek" -> {
                Player p = self(sender);
                String q = args.length > 1 ? joinFrom(args, 1) : "";
                new BossMenu(plugin, p, q, 0, null).open(p);
            }
            case "list" -> {
                List<BossService.MobInfo> mobs = bosses.mobs(args.length > 1 ? joinFrom(args, 1) : "");
                Text.send(sender, "<gold>" + mobs.size() + " mobs:");
                for (BossService.MobInfo m : mobs) {
                    sender.sendMessage(Text.parse("<gray>- <white>" + Text.escape(m.id()) + "</white> <dark_gray>("
                            + Text.escape(m.entityType()) + ")"));
                }
            }
            default -> {
                Text.send(sender, "<gold>Commando's:");
                for (String line : List.of("/kboss <gray>- menu met alle mobs",
                        "/kboss spawn <mob> [aantal] <gray>- oproepen waar je kijkt",
                        "/kboss spawn <mob> <aantal> <wereld> <x> <y> <z> <gray>- op een plek (ook vanuit de console)",
                        "/kboss search <tekst> <gray>- menu met zoekresultaten",
                        "/kboss list [tekst] <gray>- lijst in de chat")) {
                    sender.sendMessage(Text.parse("<yellow>" + line));
                }
            }
        }
    }

    private void spawn(CommandSender sender, String[] args) {
        if (args.length < 2) {
            throw new Stop("Gebruik: /kboss spawn <mob> [aantal]");
        }
        String id = args[1];
        int amount = args.length > 2 ? number(args[2], 1, 50, "Het aantal") : 1;
        if (args.length >= 7) {
            World world = Bukkit.getWorld(args[3]);
            if (world == null) {
                throw new Stop("Onbekende wereld: " + Text.escape(args[3]));
            }
            Location at;
            try {
                at = new Location(world, Double.parseDouble(args[4]), Double.parseDouble(args[5]), Double.parseDouble(args[6]));
            } catch (NumberFormatException e) {
                throw new Stop("Ongeldige coördinaten.");
            }
            if (!plugin.bosses().exists(id)) {
                throw new Stop("Onbekende mob: " + Text.escape(id));
            }
            int n = plugin.bosses().spawn(id, at, amount);
            Text.send(sender, n > 0 ? "<green>" + n + "x <white>" + Text.escape(id) + "</white> opgeroepen."
                    : "<red>MythicMobs kon <white>" + Text.escape(id) + "</white> niet oproepen.");
            return;
        }
        plugin.spawnBoss(self(sender), id, amount);
    }

    @Override
    protected List<String> suggestions(CommandSender sender, String[] a) {
        if (a.length == 1) {
            return List.of("spawn", "search", "list", "help");
        }
        if (a[0].equalsIgnoreCase("spawn")) {
            return switch (a.length) {
                case 2 -> plugin.bosses().mobs("").stream().map(BossService.MobInfo::id).toList();
                case 3 -> List.of("1", "5");
                case 4 -> Bukkit.getWorlds().stream().map(World::getName).toList();
                default -> List.of();
            };
        }
        return List.of();
    }
}
