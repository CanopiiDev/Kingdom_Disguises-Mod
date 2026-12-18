package dev.canopii.kdisguises.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.Perms;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.gui.SkinLibraryMenu;
import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.model.SkinGroup;
import dev.canopii.kdisguises.skin.SkinSource;
import dev.canopii.kdisguises.text.TextFormatter;
import dev.canopii.kdisguises.util.Names;
import dev.canopii.kdisguises.util.UserException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The {@code /kdis} command tree (Brigadier, registered through Paper's lifecycle API).
 */
public final class KdisCommand {

    private static final List<String> PRESET_FIELDS = List.of("skin", "username", "displayname", "nametag",
            "tabname", "mob", "shared", "meta", "rename", "clearskin");

    private final KDisguisesPlugin plugin;

    public KdisCommand(KDisguisesPlugin plugin) {
        this.plugin = plugin;
    }

    private DisguiseActions actions() {
        return plugin.actions();
    }

    private Messages messages() {
        return plugin.messages();
    }

    public LiteralCommandNode<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("kdis")
                .requires(src -> has(src, Perms.USE) || has(src, Perms.ADMIN))
                .executes(ctx -> run(ctx, this::help));

        root.then(Commands.literal("help").executes(ctx -> run(ctx, this::help)));
        root.then(Commands.literal("version").executes(ctx -> run(ctx, this::version)));
        root.then(Commands.literal("reload")
                .requires(src -> has(src, Perms.RELOAD))
                .executes(ctx -> run(ctx, sender -> {
                    plugin.reload();
                    messages().send(sender, "reloaded");
                })));
        root.then(Commands.literal("list")
                .requires(src -> has(src, Perms.SEE_REAL) || has(src, Perms.ADMIN))
                .executes(ctx -> run(ctx, this::list)));

        // /kdis disguise <player> <preset>
        root.then(Commands.literal("disguise")
                .requires(src -> has(src, Perms.DISGUISE_SELF) || has(src, Perms.DISGUISE_OTHERS))
                .then(player("player").then(Commands.argument("preset", StringArgumentType.word())
                        .suggests(usablePresets())
                        .executes(ctx -> run(ctx, sender -> {
                            Player target = actions().resolveTarget(arg(ctx, "player"));
                            DisguisePreset preset = plugin.presets().requireUsable(arg(ctx, "preset"),
                                    DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                            actions().applyPreset(sender, target, preset);
                        })))));

        // /kdis undisguise [player]
        root.then(Commands.literal("undisguise")
                .requires(src -> has(src, Perms.UNDISGUISE) || has(src, Perms.DISGUISE_OTHERS))
                .executes(ctx -> run(ctx, sender -> actions().undisguise(sender, self(sender))))
                .then(player("player").executes(ctx -> run(ctx, sender ->
                        actions().undisguise(sender, actions().resolveTarget(arg(ctx, "player")))))));

        // /kdis name|nametag|tabname|displayname <player> <value>
        root.then(Commands.literal("name")
                .requires(src -> has(src, Perms.DISGUISE_SELF) || has(src, Perms.DISGUISE_OTHERS))
                .then(player("player").then(Commands.argument("name", StringArgumentType.greedyString())
                        .suggests(fixed(List.of(DisguiseActions.RESET)))
                        .executes(ctx -> run(ctx, sender -> actions().setName(sender,
                                actions().resolveTarget(arg(ctx, "player")), arg(ctx, "name").trim()))))));
        root.then(textCommand("nametag", DisguiseActions.TextField.NAMETAG));
        root.then(textCommand("tabname", DisguiseActions.TextField.TAB_NAME));
        root.then(textCommand("displayname", DisguiseActions.TextField.DISPLAY_NAME));

        // /kdis mob <player> <mob|--reset>
        root.then(Commands.literal("mob")
                .requires(src -> has(src, Perms.MOB))
                .then(player("player").then(Commands.argument("mob", StringArgumentType.greedyString())
                        .suggests(mobSuggestions())
                        .executes(ctx -> run(ctx, sender -> actions().setMob(sender,
                                actions().resolveTarget(arg(ctx, "player")), arg(ctx, "mob")))))));

        root.then(skinCommand());
        root.then(Commands.literal("skins")
                .executes(ctx -> run(ctx, sender -> {
                    Player player = requirePlayer(sender);
                    new SkinLibraryMenu(plugin, player, 0).open();
                })));
        root.then(presetCommand());

        return root.build();
    }

    // ------------------------------------------------------------------ sub trees

    private LiteralArgumentBuilder<CommandSourceStack> textCommand(String literal, DisguiseActions.TextField field) {
        return Commands.literal(literal)
                .requires(src -> has(src, Perms.DISGUISE_SELF) || has(src, Perms.DISGUISE_OTHERS))
                .then(player("player").then(Commands.argument("text", StringArgumentType.greedyString())
                        .suggests(fixed(List.of(DisguiseActions.RESET, TextFormatter.NAME_PLACEHOLDER, "<gold>[VIP] <name>")))
                        .executes(ctx -> run(ctx, sender -> actions().setText(sender,
                                actions().resolveTarget(arg(ctx, "player")), field, arg(ctx, "text"))))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> skinCommand() {
        LiteralArgumentBuilder<CommandSourceStack> skin = Commands.literal("skin")
                .requires(src -> has(src, Perms.SKIN) || has(src, Perms.GROUPS));

        // /kdis skin add <name> <source>
        skin.then(Commands.literal("add")
                .requires(src -> has(src, Perms.SKIN))
                .then(Commands.argument("name", StringArgumentType.word())
                        .then(Commands.argument("source", StringArgumentType.greedyString())
                                .suggests(sources())
                                .executes(ctx -> run(ctx, sender -> addSkin(sender, arg(ctx, "name"), arg(ctx, "source")))))));
        // /kdis skin remove <name>
        skin.then(Commands.literal("remove")
                .requires(src -> has(src, Perms.SKIN))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(librarySkins())
                        .executes(ctx -> run(ctx, sender -> {
                            SavedSkin removed = plugin.library().removeSkin(arg(ctx, "name"),
                                    DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                            messages().send(sender, "library.skin-removed", Messages.text("skin", removed.name()));
                        }))));
        // /kdis skin info <name>
        skin.then(Commands.literal("info")
                .requires(src -> has(src, Perms.SKIN))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(librarySkins())
                        .executes(ctx -> run(ctx, sender -> skinInfo(sender, arg(ctx, "name"))))));
        // /kdis skin list
        skin.then(Commands.literal("list")
                .requires(src -> has(src, Perms.SKIN))
                .executes(ctx -> run(ctx, this::skinList)));
        // /kdis skin group ...
        skin.then(groupCommand());
        // /kdis skin <player> <source>
        skin.then(player("player")
                .requires(src -> has(src, Perms.SKIN))
                .then(Commands.argument("source", StringArgumentType.greedyString())
                        .suggests(sources())
                        .executes(ctx -> run(ctx, sender -> actions().setSkin(sender,
                                actions().resolveTarget(arg(ctx, "player")), arg(ctx, "source"))))));
        return skin;
    }

    private LiteralArgumentBuilder<CommandSourceStack> groupCommand() {
        LiteralArgumentBuilder<CommandSourceStack> group = Commands.literal("group")
                .requires(src -> has(src, Perms.GROUPS))
                .executes(ctx -> run(ctx, this::groupList));
        group.then(Commands.literal("list").executes(ctx -> run(ctx, this::groupList)));
        group.then(Commands.literal("create")
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(ctx -> run(ctx, sender -> {
                            SkinGroup created = plugin.library().createGroup(arg(ctx, "name"), DisguiseActions.actorId(sender));
                            messages().send(sender, "group.created", Messages.text("group", created.name()));
                        }))));
        group.then(Commands.literal("delete")
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(groups())
                        .executes(ctx -> run(ctx, sender -> {
                            SkinGroup deleted = plugin.library().deleteGroup(arg(ctx, "name"),
                                    DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                            messages().send(sender, "group.deleted", Messages.text("group", deleted.name()));
                        }))));
        group.then(Commands.literal("rename")
                .then(Commands.argument("old", StringArgumentType.word())
                        .suggests(groups())
                        .then(Commands.argument("new", StringArgumentType.word())
                                .executes(ctx -> run(ctx, sender -> {
                                    SkinGroup renamed = plugin.library().renameGroup(arg(ctx, "old"), arg(ctx, "new"),
                                            DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                                    messages().send(sender, "group.renamed", Messages.text("old", arg(ctx, "old")),
                                            Messages.text("group", renamed.name()));
                                })))));
        group.then(Commands.literal("add")
                .then(Commands.argument("skin", StringArgumentType.word())
                        .suggests(librarySkins())
                        .then(Commands.argument("group", StringArgumentType.word())
                                .suggests(groups())
                                .executes(ctx -> run(ctx, sender -> {
                                    SkinGroup updated = plugin.library().addToGroup(arg(ctx, "skin"), arg(ctx, "group"),
                                            DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                                    messages().send(sender, "group.skin-added", Messages.text("skin", arg(ctx, "skin")),
                                            Messages.text("group", updated.name()));
                                })))));
        group.then(Commands.literal("remove")
                .then(Commands.argument("skin", StringArgumentType.word())
                        .suggests(librarySkins())
                        .then(Commands.argument("group", StringArgumentType.word())
                                .suggests(groups())
                                .executes(ctx -> run(ctx, sender -> {
                                    SkinGroup updated = plugin.library().removeFromGroup(arg(ctx, "skin"), arg(ctx, "group"),
                                            DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                                    messages().send(sender, "group.skin-removed", Messages.text("skin", arg(ctx, "skin")),
                                            Messages.text("group", updated.name()));
                                })))));
        group.then(Commands.literal("move")
                .then(Commands.argument("skin", StringArgumentType.word())
                        .suggests(librarySkins())
                        .then(Commands.argument("from", StringArgumentType.word())
                                .suggests(groups())
                                .then(Commands.argument("to", StringArgumentType.word())
                                        .suggests(groups())
                                        .executes(ctx -> run(ctx, sender -> {
                                            plugin.library().moveSkin(arg(ctx, "skin"), arg(ctx, "from"), arg(ctx, "to"),
                                                    DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                                            messages().send(sender, "group.skin-moved", Messages.text("skin", arg(ctx, "skin")),
                                                    Messages.text("group", arg(ctx, "to")));
                                        }))))));
        return group;
    }

    private LiteralArgumentBuilder<CommandSourceStack> presetCommand() {
        LiteralArgumentBuilder<CommandSourceStack> preset = Commands.literal("preset")
                .executes(ctx -> run(ctx, this::presetList));
        preset.then(Commands.literal("list").executes(ctx -> run(ctx, this::presetList)));
        preset.then(Commands.literal("create")
                .requires(src -> has(src, Perms.PRESET_CREATE))
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(ctx -> run(ctx, sender -> {
                            DisguiseActions.require(sender, Perms.PRESET_CREATE);
                            ActiveDisguise from = sender instanceof Player p
                                    ? plugin.disguises().active(p.getUniqueId()).orElse(null) : null;
                            DisguisePreset created = plugin.presets().create(arg(ctx, "name"), DisguiseActions.actorId(sender),
                                    sender.hasPermission(Perms.BYPASS_LIMITS), from);
                            messages().send(sender, from == null ? "preset.created-empty" : "preset.created",
                                    Messages.text("preset", created.name()));
                        }))));
        preset.then(Commands.literal("apply")
                .requires(src -> has(src, Perms.DISGUISE_SELF))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(usablePresets())
                        .executes(ctx -> run(ctx, sender -> {
                            Player player = requirePlayer(sender);
                            DisguisePreset found = plugin.presets().requireUsable(arg(ctx, "name"),
                                    player.getUniqueId(), DisguiseActions.isAdmin(sender));
                            actions().applyPreset(sender, player, found);
                        }))));
        preset.then(Commands.literal("info")
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(usablePresets())
                        .executes(ctx -> run(ctx, sender -> presetInfo(sender, arg(ctx, "name"))))));
        preset.then(Commands.literal("delete")
                .requires(src -> has(src, Perms.PRESET_DELETE))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(editablePresets())
                        .executes(ctx -> run(ctx, sender -> {
                            DisguiseActions.require(sender, Perms.PRESET_DELETE);
                            DisguisePreset deleted = plugin.presets().delete(arg(ctx, "name"),
                                    DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
                            messages().send(sender, "preset.deleted", Messages.text("preset", deleted.name()));
                        }))));
        preset.then(Commands.literal("edit")
                .requires(src -> has(src, Perms.PRESET_EDIT))
                .then(Commands.argument("name", StringArgumentType.word())
                        .suggests(editablePresets())
                        .executes(ctx -> run(ctx, sender -> presetInfo(sender, arg(ctx, "name"))))
                        .then(Commands.argument("field", StringArgumentType.word())
                                .suggests(fixed(PRESET_FIELDS))
                                .executes(ctx -> run(ctx, sender -> editPreset(sender, arg(ctx, "name"), arg(ctx, "field"), "")))
                                .then(Commands.argument("value", StringArgumentType.greedyString())
                                        .suggests(presetValueSuggestions())
                                        .executes(ctx -> run(ctx, sender -> editPreset(sender, arg(ctx, "name"),
                                                arg(ctx, "field"), arg(ctx, "value"))))))));
        return preset;
    }

    // ------------------------------------------------------------------ handlers

    private void help(CommandSender sender) {
        for (Component line : messages().lines("help")) {
            sender.sendMessage(line);
        }
    }

    private void version(CommandSender sender) {
        messages().send(sender, "version",
                Messages.text("version", plugin.getPluginMeta().getVersion()),
                Messages.text("minecraft", Bukkit.getMinecraftVersion()),
                Messages.text("adapter", plugin.adapter().id()),
                Messages.text("profiles", plugin.adapter().supportsProfileRewriting() ? "yes" : "no"),
                Messages.text("cached", plugin.skins().cachedProfiles() + plugin.skins().cachedGenerated()));
    }

    private void list(CommandSender sender) {
        Collection<ActiveDisguise> all = plugin.disguises().allActive();
        if (all.isEmpty()) {
            messages().send(sender, "list.empty");
            return;
        }
        messages().send(sender, "list.header", Messages.text("count", all.size()));
        for (ActiveDisguise disguise : all) {
            Player player = Bukkit.getPlayer(disguise.target());
            sender.sendMessage(messages().component("list.entry",
                    Messages.text("player", player == null ? disguise.target().toString() : player.getName()),
                    Messages.text("name", disguise.username() == null ? "-" : disguise.username()),
                    Messages.text("skin", disguise.skinLabel() == null ? "-" : disguise.skinLabel()),
                    Messages.text("preset", disguise.presetId() == null ? "-" : disguise.presetId()),
                    Messages.text("mob", disguise.mob() == null ? "-" : disguise.mob())));
        }
    }

    private void addSkin(CommandSender sender, String name, String sourceInput) {
        DisguiseActions.require(sender, Perms.SKIN);
        if (plugin.library().skin(name).isPresent()) {
            throw new UserException("library.skin-exists", "name", name);
        }
        DisguiseActions.ParsedSource parsed = DisguiseActions.parseSource(sourceInput);
        if (parsed.source() instanceof SkinSource.Saved) {
            throw new UserException("library.already-saved");
        }
        UUID actor = DisguiseActions.actorId(sender);
        boolean bypass = sender.hasPermission(Perms.BYPASS_LIMITS);
        actions().resolve(sender, parsed, resolved -> {
            SavedSkin skin = plugin.library().addSkin(name, actor, bypass || actor == null, resolved.texture(), resolved.label());
            messages().send(sender, "library.skin-added", Messages.text("skin", skin.name()),
                    Messages.text("model", skin.texture().model().displayName()));
        });
    }

    private void skinInfo(CommandSender sender, String name) {
        SavedSkin skin = plugin.library().requireSkin(name);
        String groups = String.join(", ", plugin.library().groupsContaining(skin.id()).stream().map(SkinGroup::name).toList());
        String presets = String.join(", ", plugin.presets().usingSkin(skin.id()).stream().map(DisguisePreset::name).toList());
        for (Component line : messages().lines("library.info",
                Messages.text("skin", skin.name()),
                Messages.text("model", skin.texture().model().displayName()),
                Messages.text("source", skin.source()),
                Messages.text("owner", ownerName(skin.owner())),
                Messages.text("groups", groups.isEmpty() ? "-" : groups),
                Messages.text("presets", presets.isEmpty() ? "-" : presets))) {
            sender.sendMessage(line);
        }
    }

    private void skinList(CommandSender sender) {
        List<SavedSkin> skins = plugin.library().skins();
        if (skins.isEmpty()) {
            messages().send(sender, "library.empty");
            return;
        }
        messages().send(sender, "library.list-header", Messages.text("count", skins.size()));
        for (SavedSkin skin : skins) {
            sender.sendMessage(messages().component("library.list-entry", Messages.text("skin", skin.name()),
                    Messages.text("model", skin.texture().model().id()), Messages.text("owner", ownerName(skin.owner()))));
        }
    }

    private void groupList(CommandSender sender) {
        List<SkinGroup> groups = plugin.library().groups();
        if (groups.isEmpty()) {
            messages().send(sender, "group.empty");
            return;
        }
        messages().send(sender, "group.list-header", Messages.text("count", groups.size()));
        for (SkinGroup group : groups) {
            sender.sendMessage(messages().component("group.list-entry", Messages.text("group", group.name()),
                    Messages.text("count", group.skinIds().size()), Messages.text("owner", ownerName(group.owner()))));
        }
    }

    private void presetList(CommandSender sender) {
        List<DisguisePreset> presets = plugin.presets().usableBy(DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
        if (presets.isEmpty()) {
            messages().send(sender, "preset.list-empty");
            return;
        }
        messages().send(sender, "preset.list-header", Messages.text("count", presets.size()));
        for (DisguisePreset preset : presets) {
            Component entry = messages().component("preset.list-entry",
                    Messages.text("preset", preset.name()),
                    Messages.text("owner", ownerName(preset.owner())),
                    Messages.text("shared", preset.shared() ? "shared" : "private"),
                    Messages.text("username", preset.username() == null ? "-" : preset.username()))
                    .clickEvent(ClickEvent.suggestCommand("/kdis preset apply " + preset.name()))
                    .hoverEvent(HoverEvent.showText(messages().component("preset.list-hover")));
            sender.sendMessage(entry);
        }
    }

    private void presetInfo(CommandSender sender, String name) {
        DisguisePreset preset = plugin.presets().requireUsable(name, DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
        String skin = preset.skinRef() != null ? "saved:" + preset.skinRef()
                : preset.texture() != null ? preset.metadata().getOrDefault("skin-source", "embedded") : "-";
        String model = plugin.presets().textureOf(preset).map(t -> t.model().displayName()).orElse("-");
        StringBuilder meta = new StringBuilder();
        for (Map.Entry<String, String> entry : preset.metadata().entrySet()) {
            if (!meta.isEmpty()) {
                meta.append(", ");
            }
            meta.append(entry.getKey()).append('=').append(entry.getValue());
        }
        TagResolver resolver = TagResolver.resolver(
                Messages.text("preset", preset.name()),
                Messages.text("owner", ownerName(preset.owner())),
                Messages.text("shared", preset.shared() ? "yes" : "no"),
                Messages.text("skin", skin),
                Messages.text("model", model),
                Messages.text("username", orDash(preset.username())),
                Messages.text("displayname", orDash(preset.displayName())),
                Messages.text("nametag", orDash(preset.nametag())),
                Messages.text("tabname", orDash(preset.tabName())),
                Messages.text("mob", orDash(preset.mob())),
                Messages.text("metadata", meta.isEmpty() ? "-" : meta.toString()));
        for (Component line : messages().lines("preset.info", resolver)) {
            sender.sendMessage(line);
        }
    }

    private void editPreset(CommandSender sender, String name, String fieldInput, String rawValue) {
        DisguiseActions.require(sender, Perms.PRESET_EDIT);
        DisguisePreset preset = plugin.presets().requireEditable(name, DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender));
        String field = fieldInput.toLowerCase(Locale.ROOT);
        String value = rawValue.trim();
        boolean reset = value.equalsIgnoreCase(DisguiseActions.RESET);
        if (value.isEmpty() && !field.equals("clearskin")) {
            throw new UserException("preset.edit-missing-value", "field", field);
        }
        DisguisePreset.Builder builder = preset.toBuilder();
        switch (field) {
            case "skin" -> {
                if (reset) {
                    builder.clearSkin();
                    break;
                }
                DisguiseActions.require(sender, Perms.SKIN);
                DisguiseActions.ParsedSource parsed = DisguiseActions.parseSource(value);
                if (parsed.source() instanceof SkinSource.Saved saved && parsed.model() == null) {
                    // Reference the library skin instead of copying its data.
                    SavedSkin skin = plugin.library().requireSkin(saved.skinId());
                    builder.skinRef(skin.id());
                    break;
                }
                String presetId = preset.id();
                actions().resolve(sender, parsed, resolved -> {
                    DisguisePreset latest = plugin.presets().find(presetId)
                            .orElseThrow(() -> new UserException("preset.not-found", "name", name));
                    plugin.presets().save(latest.toBuilder().texture(resolved.texture())
                            .metadata("skin-source", resolved.label()).build());
                    messages().send(sender, "preset.edited", Messages.text("preset", latest.name()),
                            Messages.text("field", "skin"), Messages.text("value", resolved.label()));
                });
                return;
            }
            case "clearskin" -> builder.clearSkin();
            case "username", "name" -> {
                if (!reset && !Names.isValidProfileName(value)) {
                    throw new UserException("name.invalid", "name", value);
                }
                builder.username(reset ? null : value);
            }
            case "displayname" -> builder.displayName(reset ? null : actions().validateFormat(value));
            case "nametag" -> builder.nametag(reset ? null : actions().validateFormat(value));
            case "tabname" -> builder.tabName(reset ? null : actions().validateFormat(value));
            case "mob" -> {
                if (reset) {
                    builder.mob(null);
                    break;
                }
                DisguiseActions.require(sender, Perms.MOB);
                builder.mob(actions().resolveMob(value).modelId());
            }
            case "shared" -> {
                if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                    throw new UserException("preset.edit-boolean");
                }
                builder.shared(Boolean.parseBoolean(value.toLowerCase(Locale.ROOT)));
            }
            case "meta", "metadata" -> {
                String[] parts = value.split("\\s+", 2);
                if (!Names.isValidIdentifier(parts[0])) {
                    throw new UserException("preset.edit-meta-key", "key", parts[0]);
                }
                boolean remove = parts.length < 2 || parts[1].equalsIgnoreCase(DisguiseActions.RESET);
                if (!remove && parts[1].length() > 256) {
                    throw new UserException("text.too-long", "max", 256);
                }
                builder.metadata(parts[0], remove ? null : parts[1]);
            }
            case "rename" -> {
                DisguisePreset renamed = plugin.presets().rename(preset, value);
                messages().send(sender, "preset.renamed", Messages.text("old", preset.name()),
                        Messages.text("preset", renamed.name()));
                return;
            }
            default -> throw new UserException("preset.edit-unknown-field", "field", field);
        }
        plugin.presets().save(builder.build());
        messages().send(sender, "preset.edited", Messages.text("preset", preset.name()),
                Messages.text("field", field), Messages.text("value", reset || value.isEmpty() ? "-" : value));
    }

    // ------------------------------------------------------------------ helpers

    private int run(CommandContext<CommandSourceStack> ctx, Consumer<CommandSender> handler) {
        CommandSender sender = ctx.getSource().getSender();
        try {
            handler.accept(sender);
        } catch (UserException e) {
            messages().send(sender, e.messageKey(), DisguiseActions.placeholders(e));
        }
        return Command.SINGLE_SUCCESS;
    }

    private static String arg(CommandContext<CommandSourceStack> ctx, String name) {
        return StringArgumentType.getString(ctx, name);
    }

    private static boolean has(CommandSourceStack source, String permission) {
        return source.getSender().hasPermission(permission);
    }

    private static Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        throw new UserException("player-only");
    }

    private static Player self(CommandSender sender) {
        return requirePlayer(sender);
    }

    private static String orDash(String value) {
        return value == null ? "-" : value;
    }

    private static String ownerName(UUID owner) {
        if (owner == null) {
            return "Console";
        }
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }

    /** A player name argument with server side suggestions (real names, never leaked to non-staff). */
    private RequiredArgumentBuilder<CommandSourceStack, String> player(String name) {
        return Commands.argument(name, StringArgumentType.word()).suggests((ctx, builder) -> {
            CommandSender sender = ctx.getSource().getSender();
            List<String> names = new ArrayList<>();
            if (sender.hasPermission(Perms.DISGUISE_OTHERS) || !(sender instanceof Player)) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!(sender instanceof Player p) || p.canSee(online)) {
                        names.add(online.getName());
                    }
                }
            } else if (sender instanceof Player p) {
                names.add(p.getName());
            }
            return suggest(builder, names);
        });
    }

    private SuggestionProvider<CommandSourceStack> fixed(List<String> values) {
        return (ctx, builder) -> suggest(builder, values);
    }

    private SuggestionProvider<CommandSourceStack> usablePresets() {
        return dynamic(sender -> plugin.presets().usableBy(DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender))
                .stream().map(DisguisePreset::name).toList());
    }

    private SuggestionProvider<CommandSourceStack> editablePresets() {
        return dynamic(sender -> plugin.presets().editableBy(DisguiseActions.actorId(sender), DisguiseActions.isAdmin(sender))
                .stream().map(DisguisePreset::name).toList());
    }

    private SuggestionProvider<CommandSourceStack> librarySkins() {
        return dynamic(sender -> plugin.library().skins().stream().map(SavedSkin::name).toList());
    }

    private SuggestionProvider<CommandSourceStack> groups() {
        return dynamic(sender -> plugin.library().groups().stream().map(SkinGroup::name).toList());
    }

    private SuggestionProvider<CommandSourceStack> sources() {
        return dynamic(sender -> {
            List<String> values = new ArrayList<>(List.of(DisguiseActions.RESET, "player:", "url:https://", "file:", "saved:"));
            for (SavedSkin skin : plugin.library().skins()) {
                values.add("saved:" + skin.name());
            }
            if (sender.hasPermission(Perms.SKIN_UPLOAD)) {
                for (String upload : plugin.skins().listUploads()) {
                    values.add("file:" + upload);
                }
            }
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!(sender instanceof Player p) || p.canSee(online)) {
                    values.add("player:" + plugin.disguises().visibleName(online));
                }
            }
            return values;
        });
    }

    private SuggestionProvider<CommandSourceStack> mobSuggestions() {
        return dynamic(sender -> {
            List<String> values = new ArrayList<>();
            values.add(DisguiseActions.RESET);
            if (plugin.mobs().models().available()) {
                values.addAll(plugin.mobs().suggestions());
            }
            return values;
        });
    }

    private SuggestionProvider<CommandSourceStack> presetValueSuggestions() {
        return (ctx, builder) -> {
            String field;
            try {
                field = arg(ctx, "field").toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException e) {
                return builder.buildFuture();
            }
            return switch (field) {
                case "shared" -> suggest(builder, List.of("true", "false"));
                case "skin" -> sources().getSuggestions(ctx, builder);
                case "mob" -> mobSuggestions().getSuggestions(ctx, builder);
                default -> suggest(builder, List.of(DisguiseActions.RESET));
            };
        };
    }

    private SuggestionProvider<CommandSourceStack> dynamic(Function<CommandSender, List<String>> values) {
        return (ctx, builder) -> suggest(builder, values.apply(ctx.getSource().getSender()));
    }

    private static CompletableFuture<Suggestions> suggest(SuggestionsBuilder builder, Collection<String> values) {
        String remaining = builder.getRemainingLowerCase();
        for (String value : values) {
            if (value.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(value);
            }
        }
        return builder.buildFuture();
    }
}
