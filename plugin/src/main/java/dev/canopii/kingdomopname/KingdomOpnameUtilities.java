package dev.canopii.kingdomopname;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kingdomitems.KingdomItemsPlugin;
import dev.canopii.kingdomnpcs.KingdomNPCsPlugin;
import dev.canopii.kingdomopname.api.KingdomModule;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.stream.Stream;

/**
 * Kingdom Opname Utilities: disguises, cinematic NPCs, custom items, bosses and war horns in one
 * plugin. Made by Damerion. Credits: NOG.
 *
 * <p>Each part is a {@link KingdomModule} with its own folder ({@code disguises/}, {@code npcs/},
 * {@code items/}). A module that fails to start is switched off; the others keep working.
 */
public final class KingdomOpnameUtilities extends JavaPlugin {

    public static final String MADE_BY = "Damerion";
    public static final String CREDITS = "NOG";

    /** A part of the plugin, with the name of the standalone plugin it used to be. */
    private record Part(String id, String name, String formerPlugin, String commands, Supplier<KingdomModule> factory) {
    }

    private static final List<Part> PARTS = List.of(
            new Part("disguises", "Disguises", "KDisguises", "/kdis", KDisguisesPlugin::new),
            new Part("npcs", "NPCs", "KingdomNPCs", "/knpc", KingdomNPCsPlugin::new),
            new Part("items", "Items", "KingdomItems", "/kitems, /kboss, /warhorn", KingdomItemsPlugin::new));

    private record Loaded(Part part, KingdomModule module, String status) {
    }

    private final List<Loaded> modules = new ArrayList<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getLogger().info("Kingdom Opname Utilities v" + getPluginMeta().getVersion() + " - made by " + MADE_BY
                + " - credits: " + CREDITS);
        for (Part part : PARTS) {
            modules.add(start(part));
        }
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("kou", "Kingdom Opname Utilities: version, credits and modules",
                        List.of("kingdomopname", "opname"), new InfoCommand()));
    }

    private Loaded start(Part part) {
        if (!getConfig().getBoolean("modules." + part.id(), true)) {
            getLogger().info(part.name() + ": off in config.yml");
            return new Loaded(part, null, "uit (config.yml)");
        }
        if (getServer().getPluginManager().getPlugin(part.formerPlugin()) != null) {
            getLogger().severe(part.name() + " is NOT started because the old " + part.formerPlugin()
                    + " plugin is also installed. Remove " + part.formerPlugin() + ".jar from plugins/ and restart;"
                    + " its data is copied over automatically.");
            return new Loaded(part, null, "uit: verwijder " + part.formerPlugin() + ".jar");
        }
        migrate(part);
        KingdomModule module = part.factory().get();
        try {
            module.init(this, part.id(), part.name());
            module.markEnabled(true);
            module.onEnable();
            return new Loaded(part, module, "aan");
        } catch (Throwable t) {
            module.markEnabled(false);
            getLogger().log(Level.SEVERE, part.name() + " could not start and is switched off", t);
            return new Loaded(part, null, "uit: fout bij starten (zie console)");
        }
    }

    /**
     * Copies the folder of the old standalone plugin (for example plugins/KDisguises) into the
     * module folder the first time, so skins, NPCs, recordings and items are kept. The old folder
     * stays where it is.
     */
    private void migrate(Part part) {
        Path oldDir = getDataFolder().toPath().getParent().resolve(part.formerPlugin());
        Path newDir = getDataFolder().toPath().resolve(part.id());
        if (!Files.isDirectory(oldDir) || Files.exists(newDir)) {
            return;
        }
        try (Stream<Path> files = Files.walk(oldDir)) {
            for (Path source : (Iterable<Path>) files::iterator) {
                Path target = newDir.resolve(oldDir.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                }
            }
            if (part.id().equals("npcs")) {
                // The NPCs used to find the disguise skins in ../KDisguises; they now live next door.
                Path config = newDir.resolve("config.yml");
                if (Files.exists(config)) {
                    String text = Files.readString(config);
                    Files.writeString(config, text.replace("\"../KDisguises/data/skins.json\"", "\"../disguises/data/skins.json\""));
                }
            }
            getLogger().info("Copied plugins/" + part.formerPlugin() + " to plugins/" + getName() + "/" + part.id()
                    + " (the old folder is kept; you may delete it).");
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Could not copy plugins/" + part.formerPlugin() + " to " + newDir, e);
        }
    }

    @Override
    public void onDisable() {
        for (int i = modules.size() - 1; i >= 0; i--) {
            KingdomModule module = modules.get(i).module();
            if (module == null) {
                continue;
            }
            try {
                module.onDisable();
            } catch (Throwable t) {
                getLogger().log(Level.SEVERE, modules.get(i).part().name() + " did not stop cleanly", t);
            } finally {
                module.markEnabled(false);
            }
        }
        modules.clear();
    }

    /** {@code /kou}: version, credits and which modules run. */
    private final class InfoCommand implements BasicCommand {

        @Override
        public void execute(CommandSourceStack source, String[] args) {
            CommandSender sender = source.getSender();
            MiniMessage mm = MiniMessage.miniMessage();
            sender.sendMessage(mm.deserialize("<gold><bold>Kingdom Opname Utilities</bold></gold> <gray>v"
                    + getPluginMeta().getVersion()));
            sender.sendMessage(mm.deserialize("<gray>Made by <yellow>" + MADE_BY + "</yellow>. Credits: <yellow>"
                    + CREDITS + "</yellow>."));
            for (Loaded loaded : modules) {
                boolean on = loaded.module() != null && loaded.module().isEnabled();
                String color = on ? "green" : "red";
                sender.sendMessage(mm.deserialize("<" + color + ">" + (on ? "✔ " : "✘ ") + loaded.part().name()
                        + "</" + color + "> <gray>" + (on ? loaded.part().commands() : loaded.status())));
            }
        }

        @Override
        public Collection<String> suggest(CommandSourceStack source, String[] args) {
            return List.of();
        }
    }
}
