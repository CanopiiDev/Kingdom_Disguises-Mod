package dev.canopii.kingdomitems.command;

import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomitems.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** Shared helpers for the plugin's commands. */
abstract class BaseCommand implements BasicCommand {

    protected final KingdomItemsPlugin plugin;

    BaseCommand(KingdomItemsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Thrown to stop a command with a message for the sender. */
    static final class Stop extends RuntimeException {
        Stop(String message) {
            super(message, null, false, false);
        }
    }

    @Override
    public final void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        try {
            run(sender, args);
        } catch (Stop e) {
            Text.send(sender, "<red>" + e.getMessage());
        }
    }

    protected abstract void run(CommandSender sender, String[] args);

    protected abstract List<String> suggestions(CommandSender sender, String[] args);

    @Override
    public final Collection<String> suggest(CommandSourceStack source, String[] args) {
        try {
            String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
            String[] full = args.length == 0 ? new String[] {""} : args;
            return suggestions(source.getSender(), full).stream()
                    .filter(o -> o.toLowerCase(Locale.ROOT).startsWith(last)).distinct().toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    protected static void need(CommandSender sender, String permission) {
        if (!sender.hasPermission(permission)) {
            throw new Stop("Daar heb je geen rechten voor.");
        }
    }

    protected static Player self(CommandSender sender) {
        if (sender instanceof Player p) {
            return p;
        }
        throw new Stop("Dit kan alleen in het spel.");
    }

    /** The player named in args[index], or the sender when there is no such argument. */
    protected static Player target(CommandSender sender, String[] args, int index) {
        if (args.length > index) {
            Player p = Bukkit.getPlayerExact(args[index]);
            if (p == null) {
                throw new Stop("Speler " + Text.escape(args[index]) + " is niet online.");
            }
            return p;
        }
        return self(sender);
    }

    protected static int number(String text, int min, int max, String what) {
        try {
            int n = Integer.parseInt(text);
            if (n < min || n > max) {
                throw new Stop(what + " moet tussen " + min + " en " + max + " liggen.");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new Stop("'" + Text.escape(text) + "' is geen getal.");
        }
    }

    protected static List<String> players() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
    }

    protected static String joinFrom(String[] args, int from) {
        return String.join(" ", java.util.Arrays.copyOfRange(args, from, args.length));
    }
}
