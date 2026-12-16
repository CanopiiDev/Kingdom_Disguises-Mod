package dev.canopii.kdisguises.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.Duration;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * Immutable snapshot of config.yml. A new snapshot is created on every reload.
 */
public record PluginConfig(
        boolean debug,
        String versionAdapter,
        Storage storage,
        Cache cache,
        Network network,
        Skins skins,
        Disguise disguise,
        Formatting formatting,
        Nametag nametag,
        Limits limits
) {

    public record Storage(String type, String directory, Duration saveDelay, boolean keepBackups) {
    }

    public record Cache(int profileMaxEntries, Duration profileExpiry, int generatedMaxEntries,
                        Duration generatedExpiry, boolean persistToDisk) {
    }

    public record Network(Duration connectTimeout, Duration requestTimeout, int maxConcurrentRequests,
                          String userAgent, boolean blockPrivateAddresses, int maxRedirects) {
    }

    /** Default model policy for images: AUTO detects the arm width from the pixels. */
    public enum DefaultModel { AUTO, CLASSIC, SLIM }

    public record Skins(DefaultModel defaultModel, long maxUploadBytes, String uploadsDirectory,
                        boolean allowLegacySkins, Duration changeCooldown, String mojangUuidEndpoint,
                        String mojangProfileEndpoint, String mineskinEndpoint, String mineskinApiKey,
                        String mineskinVisibility) {
    }

    /** What happens to the skin when only the name is disguised. */
    public enum NameOnlySkin { KEEP, CLEAR, LOOKUP }

    public record Disguise(boolean showToSelf, boolean persistAcrossRelog, boolean persistAcrossRestart,
                           NameOnlySkin nameOnlySkin, boolean blockOnlinePlayerNames,
                           boolean scrubRealNamesInMessages, boolean hideRealNamesInTabComplete,
                           boolean announceToTarget) {
    }

    public record Formatting(String displayName, String tabList, String nametag, int maxTextLength) {
    }

    public record Nametag(boolean enabled, boolean collision, Duration syncInterval) {
    }

    public record Limits(int maxPresetsPerPlayer, int maxSkinsPerPlayer, int maxGroups) {
    }

    public static PluginConfig load(FileConfiguration c, String pluginVersion, Logger logger) {
        Storage storage = new Storage(
                c.getString("storage.type", "json").toLowerCase(Locale.ROOT),
                c.getString("storage.directory", "data"),
                Duration.ofSeconds(Math.max(0, c.getLong("storage.save-delay-seconds", 2))),
                c.getBoolean("storage.keep-backups", true));
        if (!storage.type().equals("json")) {
            logger.warning("Unknown storage.type '" + storage.type() + "'; only 'json' is supported. Using json.");
            storage = new Storage("json", storage.directory(), storage.saveDelay(), storage.keepBackups());
        }

        Cache cache = new Cache(
                Math.max(0, c.getInt("cache.profile-lookups.max-entries", 500)),
                Duration.ofMinutes(Math.max(0, c.getLong("cache.profile-lookups.expire-minutes", 60))),
                Math.max(0, c.getInt("cache.generated-skins.max-entries", 1000)),
                Duration.ofMinutes(Math.max(0, c.getLong("cache.generated-skins.expire-minutes", 10080))),
                c.getBoolean("cache.persist-to-disk", true));

        String userAgent = c.getString("network.user-agent", "KDisguises/{version}").replace("{version}", pluginVersion);
        Network network = new Network(
                Duration.ofSeconds(clamp(c.getLong("network.connect-timeout-seconds", 5), 1, 60)),
                Duration.ofSeconds(clamp(c.getLong("network.request-timeout-seconds", 20), 1, 120)),
                (int) clamp(c.getInt("network.max-concurrent-requests", 4), 1, 32),
                userAgent,
                c.getBoolean("network.block-private-addresses", true),
                (int) clamp(c.getInt("network.max-redirects", 3), 0, 10));

        Skins skins = new Skins(
                parseEnum(DefaultModel.class, c.getString("skins.default-model", "auto"), DefaultModel.AUTO, "skins.default-model", logger),
                clamp(c.getLong("skins.max-upload-size-kb", 512), 1, 16384) * 1024L,
                c.getString("skins.uploads-directory", "uploads"),
                c.getBoolean("skins.allow-legacy-64x32", true),
                Duration.ofSeconds(Math.max(0, c.getLong("skins.change-cooldown-seconds", 5))),
                c.getString("skins.mojang.uuid-endpoint", "https://api.mojang.com/users/profiles/minecraft/{name}"),
                c.getString("skins.mojang.profile-endpoint", "https://sessionserver.mojang.com/session/minecraft/profile/{uuid}?unsigned=false"),
                c.getString("skins.mineskin.endpoint", "https://api.mineskin.org/v2/generate"),
                c.getString("skins.mineskin.api-key", ""),
                c.getString("skins.mineskin.visibility", "unlisted"));

        Disguise disguise = new Disguise(
                c.getBoolean("disguise.show-to-self", true),
                c.getBoolean("disguise.persist-across-relog", true),
                c.getBoolean("disguise.persist-across-restart", true),
                parseEnum(NameOnlySkin.class, c.getString("disguise.name-only-skin", "keep"), NameOnlySkin.KEEP, "disguise.name-only-skin", logger),
                c.getBoolean("disguise.block-online-player-names", true),
                c.getBoolean("disguise.scrub-real-names-in-messages", true),
                c.getBoolean("disguise.hide-real-names-in-tab-complete", true),
                c.getBoolean("disguise.notify-target", true));

        Formatting formatting = new Formatting(
                c.getString("formatting.display-name", "<name>"),
                c.getString("formatting.tab-list", "<name>"),
                c.getString("formatting.nametag", "<name>"),
                (int) clamp(c.getInt("formatting.max-text-length", 64), 8, 256));

        Nametag nametag = new Nametag(
                c.getBoolean("nametag.enabled", true),
                c.getBoolean("nametag.collision", true),
                Duration.ofSeconds(clamp(c.getLong("nametag.sync-interval-seconds", 5), 1, 300)));

        ConfigurationSection perms = c.getConfigurationSection("limits");
        Limits limits = new Limits(
                perms == null ? 20 : perms.getInt("max-presets-per-player", 20),
                perms == null ? 50 : perms.getInt("max-skins-per-player", 50),
                perms == null ? 200 : perms.getInt("max-groups", 200));

        return new PluginConfig(c.getBoolean("debug", false), c.getString("version-adapter", "auto"),
                storage, cache, network, skins, disguise, formatting, nametag, limits);
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E fallback, String path, Logger logger) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            logger.warning("Invalid value '" + value + "' for " + path + "; using " + fallback.name().toLowerCase(Locale.ROOT));
            return fallback;
        }
    }
}
