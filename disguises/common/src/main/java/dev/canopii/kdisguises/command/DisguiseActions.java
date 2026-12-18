package dev.canopii.kdisguises.command;

import dev.canopii.kdisguises.KDisguisesPlugin;
import dev.canopii.kdisguises.Perms;
import dev.canopii.kdisguises.config.Messages;
import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.DisguisePreset;
import dev.canopii.kdisguises.model.SavedSkin;
import dev.canopii.kdisguises.mob.MobResolver;
import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.skin.SkinException;
import dev.canopii.kdisguises.skin.SkinService;
import dev.canopii.kdisguises.skin.SkinSource;
import dev.canopii.kdisguises.text.TextFormatter;
import dev.canopii.kdisguises.util.UserException;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Disguise operations shared by commands and menus: permission checks, validation, async skin
 * resolution and feedback messages.
 */
public final class DisguiseActions {

    /** Token that clears a field instead of setting it. */
    public static final String RESET = "--reset";

    /** The text fields of a disguise. */
    public enum TextField {
        DISPLAY_NAME("displayname"),
        NAMETAG("nametag"),
        TAB_NAME("tabname");

        private final String id;

        TextField(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }
    }

    /** A source string split into the source and an optional trailing model. */
    public record ParsedSource(SkinSource source, SkinModel model) {
    }

    private final KDisguisesPlugin plugin;

    public DisguiseActions(KDisguisesPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- permission helpers

    public static boolean isAdmin(CommandSender sender) {
        return !(sender instanceof Player) || sender.hasPermission(Perms.ADMIN);
    }

    public static UUID actorId(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId() : null;
    }

    public static void require(CommandSender sender, String permission) {
        if (!sender.hasPermission(permission)) {
            throw new UserException("no-permission");
        }
    }

    /** Self actions need {@code selfPermission}; acting on someone else needs disguise.others. */
    public static void requireTarget(CommandSender sender, Player target, String selfPermission) {
        if (sender instanceof Player player && player.equals(target)) {
            require(sender, selfPermission);
        } else {
            require(sender, Perms.DISGUISE_OTHERS);
        }
    }

    public Player resolveTarget(String name) {
        return plugin.disguises().findOnline(name)
                .orElseThrow(() -> new UserException("player-not-found", "player", name));
    }

    private ActiveDisguise current(Player target) {
        return plugin.disguises().active(target.getUniqueId()).orElse(ActiveDisguise.empty(target.getUniqueId()));
    }

    // ---------------------------------------------------------------- operations

    public void applyPreset(CommandSender sender, Player target, DisguisePreset preset) {
        requireTarget(sender, target, Perms.DISGUISE_SELF);
        if (!preset.isApplicable()) {
            throw new UserException("preset.empty", "name", preset.name());
        }
        ActiveDisguise disguise = plugin.presets().toDisguise(preset, target.getUniqueId());
        if (preset.skinRef() != null && plugin.store().skin(preset.skinRef()).isEmpty() && preset.texture() == null) {
            plugin.messages().send(sender, "preset.skin-missing", Messages.text("skin", preset.skinRef()));
        }
        if (disguise.username() != null) {
            checkName(target, disguise.username());
        }
        plugin.disguises().apply(target, disguise);
        warnIfApiOnly(sender, disguise);
        feedback(sender, target, "disguise.preset-applied", Messages.text("preset", preset.name()));
    }

    public void undisguise(CommandSender sender, Player target) {
        requireTarget(sender, target, Perms.UNDISGUISE);
        if (!plugin.disguises().remove(target)) {
            throw new UserException(isSelf(sender, target) ? "disguise.not-disguised-self" : "disguise.not-disguised",
                    "player", target.getName());
        }
        feedback(sender, target, "disguise.removed");
    }

    public void setName(CommandSender sender, Player target, String name) {
        requireTarget(sender, target, Perms.DISGUISE_SELF);
        ActiveDisguise disguise = current(target);
        if (name.equalsIgnoreCase(RESET)) {
            plugin.disguises().apply(target, disguise.withUsername(null));
            feedback(sender, target, "disguise.name-reset");
            return;
        }
        checkName(target, name);
        ActiveDisguise updated = disguise.withUsername(name);
        plugin.disguises().apply(target, updated);
        warnIfApiOnly(sender, updated);
        feedback(sender, target, "disguise.name-set", Messages.text("name", name));
    }

    public void setText(CommandSender sender, Player target, TextField field, String format) {
        requireTarget(sender, target, Perms.DISGUISE_SELF);
        ActiveDisguise disguise = current(target);
        String value = format.equalsIgnoreCase(RESET) ? null : validateFormat(format);
        ActiveDisguise updated = switch (field) {
            case DISPLAY_NAME -> disguise.withDisplayName(value);
            case NAMETAG -> disguise.withNametag(value);
            case TAB_NAME -> disguise.withTabName(value);
        };
        plugin.disguises().apply(target, updated);
        if (value == null) {
            feedback(sender, target, "disguise.text-reset", Messages.text("field", field.id()));
        } else {
            feedback(sender, target, "disguise.text-set", Messages.text("field", field.id()),
                    Messages.comp("value", TextFormatter.render(value, plugin.disguises().visibleName(target))));
        }
    }

    /** Validates a MiniMessage format against the configured length limit. */
    public String validateFormat(String format) {
        int max = plugin.config().formatting().maxTextLength();
        if (format.length() > max * 8 || TextFormatter.visibleLength(format, "Abcdefghijklmnop") > max + 16) {
            throw new UserException("text.too-long", "max", max);
        }
        return format;
    }

    public void setSkin(CommandSender sender, Player target, String input) {
        requireTarget(sender, target, Perms.SKIN);
        if (input.trim().equalsIgnoreCase(RESET)) {
            plugin.disguises().apply(target, current(target).withTexture(null, null));
            feedback(sender, target, "disguise.skin-reset");
            return;
        }
        ParsedSource parsed = parseSource(input);
        UUID targetId = target.getUniqueId();
        resolve(sender, parsed, resolved -> {
            Player online = Bukkit.getPlayer(targetId);
            if (online == null) {
                plugin.messages().send(sender, "player-not-found", Messages.text("player", target.getName()));
                return;
            }
            ActiveDisguise updated = current(online).withTexture(resolved.texture(), resolved.label());
            plugin.disguises().apply(online, updated);
            warnIfApiOnly(sender, updated);
            feedback(sender, online, "disguise.skin-set", Messages.text("skin", resolved.label()),
                    Messages.text("model", resolved.texture().model().displayName()));
        });
    }

    /** Applies a library skin directly (GUI). */
    public void applySavedSkin(CommandSender sender, Player target, SavedSkin skin) {
        requireTarget(sender, target, Perms.SKIN);
        ActiveDisguise updated = current(target).withTexture(skin.texture(), "saved:" + skin.name());
        plugin.disguises().apply(target, updated);
        warnIfApiOnly(sender, updated);
        feedback(sender, target, "disguise.skin-set", Messages.text("skin", skin.name()),
                Messages.text("model", skin.texture().model().displayName()));
    }

    public void setMob(CommandSender sender, Player target, String input) {
        require(sender, Perms.MOB);
        requireTarget(sender, target, Perms.MOB);
        if (input.trim().equalsIgnoreCase(RESET)) {
            plugin.disguises().apply(target, current(target).withMob(null));
            feedback(sender, target, "disguise.mob-reset");
            return;
        }
        MobResolver.Resolved resolved = resolveMob(input);
        plugin.disguises().apply(target, current(target).withMob(resolved.modelId()));
        feedback(sender, target, "disguise.mob-set", Messages.text("mob", describe(resolved)));
    }

    /** Resolves a model id or MythicMobs mob name to a loaded ModelEngine model. */
    public MobResolver.Resolved resolveMob(String input) {
        MobResolver mobs = plugin.mobs();
        if (!mobs.models().available()) {
            throw new UserException("mob.no-modelengine");
        }
        MobResolver.Resolved resolved = mobs.resolve(input)
                .orElseThrow(() -> new UserException("mob.unknown", "mob", input.trim()));
        if (!mobs.models().exists(resolved.modelId())) {
            throw new UserException("mob.model-missing", Map.of("mob", input.trim(),
                    "model", resolved.modelId()));
        }
        return resolved;
    }

    public static String describe(MobResolver.Resolved resolved) {
        return resolved.mythicMob() == null ? resolved.modelId()
                : resolved.mythicMob() + " (" + resolved.modelId() + ")";
    }

    // ---------------------------------------------------------------- skin resolution

    public static ParsedSource parseSource(String input) {
        String[] tokens = input.trim().split("\\s+");
        SkinModel model = null;
        String sourceText = input.trim();
        if (tokens.length >= 2) {
            Optional<SkinModel> parsedModel = SkinModel.parse(tokens[tokens.length - 1]);
            if (parsedModel.isPresent()) {
                model = parsedModel.get();
                sourceText = String.join(" ", Arrays.copyOf(tokens, tokens.length - 1));
            }
        }
        try {
            return new ParsedSource(SkinSource.parse(sourceText), model);
        } catch (SkinException e) {
            throw new UserException(e.reason().messageKey(), "detail", e.detail());
        }
    }

    /**
     * Resolves a source asynchronously after permission and cooldown checks, then runs
     * {@code onSuccess} on the main thread. Failures are reported to the sender.
     */
    public void resolve(CommandSender sender, ParsedSource parsed, Consumer<SkinService.Resolved> onSuccess) {
        if (parsed.source().requiresUploadPermission()) {
            require(sender, Perms.SKIN_UPLOAD);
        }
        if (!(parsed.source() instanceof SkinSource.Saved) && sender instanceof Player player
                && !player.hasPermission(Perms.BYPASS_COOLDOWN)) {
            Duration remaining = plugin.cooldowns().tryUse(player.getUniqueId(), plugin.config().skins().changeCooldown());
            if (!remaining.isZero()) {
                throw new UserException("skin.cooldown", "seconds", Math.max(1, (remaining.toMillis() + 999) / 1000));
            }
        }
        if (!(parsed.source() instanceof SkinSource.Saved)) {
            plugin.messages().send(sender, "skin.resolving", Messages.text("source", parsed.source().describe()));
        }
        CompletableFuture<SkinService.Resolved> future = plugin.skins().resolve(parsed.source(), parsed.model(),
                id -> plugin.store().skin(id), name -> plugin.disguises().onlineTextures(name));
        future.whenCompleteAsync((resolved, error) -> {
            if (error != null) {
                SkinException failure = SkinService.unwrap(error);
                plugin.messages().send(sender, failure.reason().messageKey(), Messages.text("detail", failure.detail()));
                if (plugin.config().debug()) {
                    plugin.getLogger().info("[debug] Skin resolution failed: " + failure.getMessage());
                }
                return;
            }
            for (String warning : resolved.warnings()) {
                plugin.messages().send(sender, warning);
            }
            try {
                onSuccess.accept(resolved);
            } catch (UserException e) {
                plugin.messages().send(sender, e.messageKey(), placeholders(e));
            }
        }, plugin.mainThread());
    }

    // ---------------------------------------------------------------- feedback

    private void checkName(Player target, String name) {
        plugin.disguises().validateName(target, name).ifPresent(key -> {
            throw new UserException(key, "name", name);
        });
    }

    private void warnIfApiOnly(CommandSender sender, ActiveDisguise disguise) {
        if (disguise.changesProfile() && !plugin.adapter().supportsProfileRewriting()) {
            plugin.messages().send(sender, "disguise.api-only");
        }
    }

    private static boolean isSelf(CommandSender sender, Player target) {
        return sender instanceof Player player && player.equals(target);
    }

    private void feedback(CommandSender sender, Player target, String key, TagResolver... resolvers) {
        TagResolver all = TagResolver.resolver(TagResolver.resolver(resolvers),
                Placeholder.unparsed("player", target.getName()));
        if (isSelf(sender, target)) {
            plugin.messages().send(sender, key + "-self", all);
            return;
        }
        plugin.messages().send(sender, key + "-other", all);
        if (plugin.config().disguise().announceToTarget()) {
            plugin.messages().send(target, key + "-self", all);
        }
    }

    public static TagResolver placeholders(UserException e) {
        TagResolver.Builder builder = TagResolver.builder();
        e.placeholders().forEach((k, v) -> builder.resolver(Placeholder.unparsed(k, v)));
        return builder.build();
    }
}
