package dev.canopii.kdisguises.disguise;

import com.destroystokyo.paper.profile.ProfileProperty;
import dev.canopii.kdisguises.config.PluginConfig;
import dev.canopii.kdisguises.mob.MobModels;
import dev.canopii.kdisguises.model.ActiveDisguise;
import dev.canopii.kdisguises.model.SkinTexture;
import dev.canopii.kdisguises.nms.ProfileOverride;
import dev.canopii.kdisguises.nms.VersionAdapter;
import dev.canopii.kdisguises.skin.SkinService;
import dev.canopii.kdisguises.skin.SkinSource;
import dev.canopii.kdisguises.storage.DataStore;
import dev.canopii.kdisguises.text.TextFormatter;
import dev.canopii.kdisguises.util.Names;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Applies and removes disguises. All methods must be called on the server thread.
 *
 * <p>What a disguise changes, and how:</p>
 * <ul>
 *     <li>Profile name and skin: rewritten per viewer in outgoing player-info packets by the
 *     {@link VersionAdapter}; the server-side profile, UUID and {@code getName()} stay real.</li>
 *     <li>Display name (chat and plugins that use it): {@link Player#displayName(Component)}.</li>
 *     <li>Tab-list name: {@link Player#playerListName(Component)}.</li>
 *     <li>Nametag decoration: scoreboard teams ({@link NametagService}).</li>
 *     <li>Mob: a ModelEngine model shown instead of the player ({@link MobModels}).</li>
 * </ul>
 */
public final class DisguiseService {

    /** Real values replaced by a disguise, restored when it is removed. */
    private record Originals(Component displayName, Component listName) {
    }

    private final Plugin plugin;
    private final Supplier<PluginConfig> config;
    private final DataStore store;
    private final OverrideRegistry registry;
    private final NametagService nametags;
    private final VersionAdapter adapter;
    private final Supplier<SkinService> skins;
    private final Executor mainThread;
    private final MobModels mobs;

    private final Map<UUID, ActiveDisguise> active = new HashMap<>();
    /** Model currently shown for a player; can lag behind the disguise while a model is loading. */
    private final Map<UUID, String> shownMobs = new HashMap<>();
    private final Map<UUID, Originals> originals = new HashMap<>();

    public DisguiseService(Plugin plugin, Supplier<PluginConfig> config, DataStore store, OverrideRegistry registry,
                           NametagService nametags, VersionAdapter adapter, Supplier<SkinService> skins,
                           Executor mainThread, MobModels mobs) {
        this.plugin = plugin;
        this.config = config;
        this.store = store;
        this.registry = registry;
        this.nametags = nametags;
        this.adapter = adapter;
        this.skins = skins;
        this.mainThread = mainThread;
        this.mobs = mobs;
    }

    public VersionAdapter adapter() {
        return adapter;
    }

    /** The model shown for a player right now, if any. */
    public Optional<String> shownMob(UUID player) {
        return Optional.ofNullable(shownMobs.get(player));
    }

    // ---------------------------------------------------------------- queries

    public Optional<ActiveDisguise> active(UUID player) {
        return Optional.ofNullable(active.get(player));
    }

    public boolean isDisguised(UUID player) {
        return active.containsKey(player);
    }

    public Collection<ActiveDisguise> allActive() {
        return List.copyOf(active.values());
    }

    /** The profile name other players see for this player. */
    public String visibleName(Player player) {
        ActiveDisguise disguise = active.get(player.getUniqueId());
        return disguise != null && disguise.username() != null ? disguise.username() : player.getName();
    }

    /** Real name to disguise name for every online player with a disguised name. */
    public Map<String, String> nameReplacements() {
        Map<String, String> map = new LinkedHashMap<>();
        for (ActiveDisguise disguise : active.values()) {
            if (disguise.username() == null) {
                continue;
            }
            Player player = Bukkit.getPlayer(disguise.target());
            if (player != null && !player.getName().equals(disguise.username())) {
                map.put(player.getName(), disguise.username());
            }
        }
        return map;
    }

    /** Finds an online player by real name, falling back to a disguise name. */
    public Optional<Player> findOnline(String name) {
        Player exact = Bukkit.getPlayerExact(name);
        if (exact != null) {
            return Optional.of(exact);
        }
        for (ActiveDisguise disguise : active.values()) {
            if (disguise.username() != null && disguise.username().equalsIgnoreCase(name)) {
                return Optional.ofNullable(Bukkit.getPlayer(disguise.target()));
            }
        }
        return Optional.empty();
    }

    /**
     * Checks whether {@code target} may use {@code name} as a disguise name.
     *
     * @return a message key describing the problem, or empty if the name is fine
     */
    public Optional<String> validateName(Player target, String name) {
        if (!Names.isValidProfileName(name)) {
            return Optional.of("name.invalid");
        }
        PluginConfig.Disguise settings = config.get().disguise();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.equals(target)) {
                continue;
            }
            if (settings.blockOnlinePlayerNames() && online.getName().equalsIgnoreCase(name)) {
                return Optional.of("name.online-player");
            }
        }
        for (ActiveDisguise disguise : active.values()) {
            if (!disguise.target().equals(target.getUniqueId()) && disguise.username() != null
                    && disguise.username().equalsIgnoreCase(name)) {
                return Optional.of("name.in-use");
            }
        }
        return Optional.empty();
    }

    // ---------------------------------------------------------------- apply / remove

    /** Applies (or updates) a disguise and refreshes every client that can see the player. */
    public void apply(Player target, ActiveDisguise disguise) {
        if (disguise.isEmpty()) {
            remove(target);
            return;
        }
        applyInternal(target, disguise, true);
        if (config.get().disguise().persistAcrossRelog()) {
            store.putDisguise(disguise);
        }
    }

    /** Removes a player's disguise, restoring their real identity for everyone. */
    public boolean remove(Player target) {
        UUID uuid = target.getUniqueId();
        ActiveDisguise previous = active.remove(uuid);
        store.removeDisguise(uuid);
        if (previous == null) {
            return false;
        }
        ProfileOverride oldOverride = registry.get(uuid);
        registry.set(uuid, null);
        restoreTexts(target);
        nametags.remove(uuid);
        syncMob(target, null);
        if (oldOverride != null) {
            refresh(target);
        }
        return true;
    }

    private void applyInternal(Player target, ActiveDisguise disguise, boolean refresh) {
        applyInternal(target, disguise, refresh, true);
    }

    private void applyInternal(Player target, ActiveDisguise disguise, boolean refresh, boolean showMobNow) {
        UUID uuid = target.getUniqueId();
        PluginConfig cfg = config.get();
        originals.computeIfAbsent(uuid, k -> new Originals(target.displayName(), target.playerListName()));
        active.put(uuid, disguise);

        ProfileOverride oldOverride = registry.get(uuid);
        ProfileOverride newOverride = adapter.supportsProfileRewriting() ? buildOverride(target, disguise, cfg) : null;
        registry.set(uuid, newOverride);

        String name = disguise.username() != null && adapter.supportsProfileRewriting()
                ? disguise.username() : target.getName();
        Originals original = originals.get(uuid);
        if (disguise.displayName() != null || disguise.username() != null) {
            String format = disguise.displayName() != null ? disguise.displayName() : cfg.formatting().displayName();
            target.displayName(TextFormatter.render(format, name));
        } else {
            target.displayName(original.displayName());
        }
        if (disguise.tabName() != null || disguise.username() != null) {
            String format = disguise.tabName() != null ? disguise.tabName() : cfg.formatting().tabList();
            target.playerListName(TextFormatter.render(format, name));
        } else {
            target.playerListName(original.listName());
        }

        if (cfg.nametag().enabled()) {
            String format = disguise.nametag() != null ? disguise.nametag() : cfg.formatting().nametag();
            TextFormatter.NametagParts parts = TextFormatter.nametag(format);
            if (disguise.nametag() != null || (disguise.username() != null && !parts.isPlain())) {
                nametags.apply(target, name, parts);
            } else {
                nametags.remove(uuid);
            }
        }

        if (refresh && !Objects.equals(oldOverride, newOverride)) {
            refresh(target);
        }

        if (showMobNow) {
            syncMob(target, disguise.mob());
        } else if (disguise.mob() != null) {
            scheduleMob(uuid, disguise.mob(), MOB_JOIN_DELAY_TICKS, 0);
        }

        if (cfg.disguise().nameOnlySkin() == PluginConfig.NameOnlySkin.LOOKUP && disguise.username() != null
                && disguise.texture() == null && adapter.supportsProfileRewriting()) {
            lookupNameSkin(target.getUniqueId(), disguise.username());
        }
    }

    private ProfileOverride buildOverride(Player target, ActiveDisguise disguise, PluginConfig cfg) {
        if (!disguise.changesProfile()) {
            return null;
        }
        String name = disguise.username() != null ? disguise.username() : target.getName();
        if (disguise.texture() != null) {
            return new ProfileOverride(name, disguise.texture(), true);
        }
        return switch (cfg.disguise().nameOnlySkin()) {
            case KEEP -> new ProfileOverride(name, null, false);
            // LOOKUP shows the default skin until the looked up skin arrives, never the real one.
            case CLEAR, LOOKUP -> new ProfileOverride(name, null, true);
        };
    }

    private void lookupNameSkin(UUID uuid, String username) {
        skins.get().resolve(new SkinSource.PlayerName(username), null, id -> Optional.empty(), this::onlineTextures)
                .whenCompleteAsync((resolved, error) -> {
                    Player player = Bukkit.getPlayer(uuid);
                    ActiveDisguise current = active.get(uuid);
                    if (player == null || current == null || current.texture() != null
                            || !username.equals(current.username())) {
                        return;
                    }
                    if (error != null) {
                        if (config.get().debug()) {
                            plugin.getLogger().info("[debug] No skin found for disguise name " + username + ": "
                                    + SkinService.unwrap(error).getMessage());
                        }
                        return;
                    }
                    ActiveDisguise updated = new ActiveDisguise(uuid, current.username(), resolved.texture(),
                            resolved.label(), current.displayName(), current.nametag(), current.tabName(),
                            current.mob(), current.presetId(), current.appliedAt());
                    apply(player, updated);
                }, mainThread);
    }

    // ---------------------------------------------------------------- mob models

    /** Ticks to wait after a join before showing a model, so the player is fully in the world. */
    private static final long MOB_JOIN_DELAY_TICKS = 5L;
    /** Ticks between tries while ModelEngine is still loading its models (after a restart). */
    private static final long MOB_RETRY_TICKS = 100L;
    private static final int MOB_MAX_RETRIES = 12;

    /** Shows {@code wanted} for the player (null: no model), replacing whatever model was shown. */
    private void syncMob(Player target, String wanted) {
        UUID uuid = target.getUniqueId();
        String shown = shownMobs.get(uuid);
        if (Objects.equals(shown, wanted)) {
            return;
        }
        if (shown != null) {
            shownMobs.remove(uuid);
            hideMob(target, shown);
        }
        if (wanted == null) {
            return;
        }
        if (!mobs.available()) {
            plugin.getLogger().warning(target.getName() + " is disguised as mob '" + wanted
                    + "' but ModelEngine is not installed, so the model can't be shown.");
            return;
        }
        if (showMob(target, wanted)) {
            shownMobs.put(uuid, wanted);
        } else {
            scheduleMob(uuid, wanted, MOB_RETRY_TICKS, 1);
        }
    }

    private void scheduleMob(UUID uuid, String wanted, long delay, int attempt) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player player = Bukkit.getPlayer(uuid);
            ActiveDisguise current = active.get(uuid);
            if (player == null || current == null || !wanted.equals(current.mob())
                    || wanted.equals(shownMobs.get(uuid))) {
                return;
            }
            if (attempt == 0) {
                syncMob(player, wanted);
                return;
            }
            if (showMob(player, wanted)) {
                String previous = shownMobs.put(uuid, wanted);
                if (previous != null && !previous.equals(wanted)) {
                    hideMob(player, previous);
                }
            } else if (attempt < MOB_MAX_RETRIES) {
                scheduleMob(uuid, wanted, MOB_RETRY_TICKS, attempt + 1);
            } else {
                plugin.getLogger().warning("ModelEngine model '" + wanted + "' for " + player.getName()
                        + " was not found; is the model still loaded?");
            }
        }, delay);
    }

    private boolean showMob(Player target, String model) {
        try {
            return mobs.show(target, model);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Could not show model '" + model + "' for " + target.getName(), e);
            return false;
        }
    }

    private void hideMob(Player target, String model) {
        try {
            mobs.hide(target, model);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Could not remove model '" + model + "' from " + target.getName(), e);
        }
    }

    /** Real textures of an online player by exact real name (never their disguise). */
    public SkinTexture onlineTextures(String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player == null) {
            return null;
        }
        for (ProfileProperty property : player.getPlayerProfile().getProperties()) {
            if (property.getName().equals("textures")) {
                return SkinTexture.fromProperty(property.getValue(), property.getSignature());
            }
        }
        return null;
    }

    private void restoreTexts(Player target) {
        Originals original = originals.remove(target.getUniqueId());
        if (original != null) {
            target.displayName(original.displayName());
            target.playerListName(original.listName());
        }
    }

    /**
     * Makes every client re-receive the player's profile: other players get a remove + re-add
     * (hide/show), the player themself gets a same-world respawn so their own skin updates.
     */
    public void refresh(Player target) {
        boolean enabled = plugin.isEnabled();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(target) || !viewer.canSee(target)) {
                continue;
            }
            if (enabled) {
                viewer.hidePlayer(plugin, target);
                viewer.showPlayer(plugin, target);
            } else {
                hideShowWhileDisabled(viewer, target);
            }
        }
        if (registry.showToSelf() && !target.isDead()) {
            try {
                adapter.refreshSelf(target);
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Could not refresh " + target.getName() + "'s own view", e);
            }
        }
    }

    /**
     * Bukkit refuses plugin-keyed hide/show calls once a plugin is disabled (which is already the
     * case inside onDisable), so the plugin-less variant is used to revert disguises then.
     */
    @SuppressWarnings("deprecation")
    private static void hideShowWhileDisabled(Player viewer, Player target) {
        viewer.hidePlayer(target);
        viewer.showPlayer(target);
    }

    // ---------------------------------------------------------------- lifecycle

    /** Called at the very start of PlayerJoinEvent, before any client is told about the player. */
    public void handleJoin(Player player) {
        adapter.inject(player);
        Optional<ActiveDisguise> stored = store.storedDisguise(player.getUniqueId());
        if (stored.isEmpty()) {
            return;
        }
        ActiveDisguise disguise = stored.get();
        if (disguise.username() != null && validateName(player, disguise.username()).isPresent()) {
            disguise = disguise.withUsername(null);
        }
        if (disguise.isEmpty()) {
            store.removeDisguise(player.getUniqueId());
            return;
        }
        // No refresh: nobody has received this player's profile yet. The model waits a few ticks.
        applyInternal(player, disguise, false, false);
    }

    /** Called when a player leaves (after quit messages were rendered). */
    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        ActiveDisguise disguise = active.remove(uuid);
        registry.set(uuid, null);
        originals.remove(uuid);
        nametags.remove(uuid);
        String shown = shownMobs.remove(uuid);
        if (shown != null) {
            hideMob(player, shown);
        }
        if (disguise != null && !config.get().disguise().persistAcrossRelog()) {
            store.removeDisguise(uuid);
        }
        adapter.uninject(player);
    }

    /** Applies stored disguises to players who are already online (plugin enabled at runtime). */
    public void restoreOnline() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            adapter.inject(player);
            store.storedDisguise(player.getUniqueId()).ifPresent(disguise -> {
                if (disguise.username() != null && validateName(player, disguise.username()).isPresent()) {
                    disguise = disguise.withUsername(null);
                }
                if (!disguise.isEmpty()) {
                    applyInternal(player, disguise, true);
                }
            });
        }
    }

    /** Re-applies every active disguise, e.g. after a config reload changed formats. */
    public void reapplyAll(boolean forceRefresh) {
        for (ActiveDisguise disguise : List.copyOf(active.values())) {
            Player player = Bukkit.getPlayer(disguise.target());
            if (player != null) {
                applyInternal(player, disguise, true);
                if (forceRefresh && registry.get(player.getUniqueId()) != null) {
                    refresh(player);
                }
            }
        }
    }

    /**
     * Reverts every visible change without deleting stored disguises, so they come back on the
     * next enable. Used when the plugin is disabled while the server keeps running.
     */
    public void shutdown() {
        boolean serverStopping = Bukkit.isStopping();
        for (ActiveDisguise disguise : List.copyOf(active.values())) {
            Player player = Bukkit.getPlayer(disguise.target());
            ProfileOverride override = registry.get(disguise.target());
            registry.set(disguise.target(), null);
            String shown = shownMobs.remove(disguise.target());
            if (player != null) {
                if (shown != null) {
                    hideMob(player, shown);
                }
                restoreTexts(player);
                if (!serverStopping && override != null) {
                    refresh(player);
                }
            }
        }
        active.clear();
        shownMobs.clear();
        nametags.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            adapter.uninject(player);
        }
    }
}
