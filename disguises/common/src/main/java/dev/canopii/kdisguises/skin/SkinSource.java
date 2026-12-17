package dev.canopii.kdisguises.skin;

import dev.canopii.kdisguises.util.Names;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Where a skin should be loaded from.
 */
public sealed interface SkinSource {

    /** Human readable description, stored alongside saved skins. */
    String describe();

    /** Whether this source needs the {@code kdisguise.skin.upload} permission. */
    default boolean requiresUploadPermission() {
        return false;
    }

    /** The skin of a Minecraft account. */
    record PlayerName(String name) implements SkinSource {
        @Override
        public String describe() {
            return "player:" + name;
        }
    }

    /** A PNG image downloaded from a URL. */
    record Url(URI uri) implements SkinSource {
        @Override
        public String describe() {
            return "url:" + uri;
        }

        @Override
        public boolean requiresUploadPermission() {
            return true;
        }
    }

    /** A PNG file uploaded to the plugin's uploads directory. */
    record File(String fileName) implements SkinSource {
        @Override
        public String describe() {
            return "file:" + fileName;
        }

        @Override
        public boolean requiresUploadPermission() {
            return true;
        }
    }

    /** A skin from the skin library. */
    record Saved(String skinId) implements SkinSource {
        @Override
        public String describe() {
            return "saved:" + skinId;
        }
    }

    /**
     * Parses a source string.
     *
     * <ul>
     *     <li>{@code player:<name>} or a bare Minecraft name</li>
     *     <li>{@code url:<http(s) url>} or a bare http(s) URL</li>
     *     <li>{@code file:<name.png>} / {@code upload:<name.png>} or a bare {@code *.png} name</li>
     *     <li>{@code saved:<skin>} / {@code skin:<skin>}</li>
     * </ul>
     */
    static SkinSource parse(String input) throws SkinException {
        if (input == null || input.isBlank()) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE, "empty source");
        }
        String raw = input.trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        int colon = raw.indexOf(':');
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return parseUrl(raw);
        }
        if (colon > 0) {
            String prefix = lower.substring(0, colon);
            String value = raw.substring(colon + 1).trim();
            return switch (prefix) {
                case "player", "name", "mojang" -> parsePlayer(value);
                case "url" -> parseUrl(value);
                case "file", "upload", "png" -> parseFile(value);
                case "saved", "skin", "preset", "library" -> parseSaved(value);
                default -> throw new SkinException(SkinException.Reason.INVALID_SOURCE, "unknown prefix '" + prefix + "'");
            };
        }
        if (lower.endsWith(".png")) {
            return parseFile(raw);
        }
        return parsePlayer(raw);
    }

    private static SkinSource parsePlayer(String value) throws SkinException {
        if (!Names.isValidProfileName(value)) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE, "'" + value + "' is not a valid Minecraft name");
        }
        return new PlayerName(value);
    }

    private static SkinSource parseUrl(String value) throws SkinException {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new SkinException(SkinException.Reason.INVALID_SOURCE, "only http and https URLs are supported");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new SkinException(SkinException.Reason.INVALID_SOURCE, "URL has no host");
            }
            if (uri.getUserInfo() != null) {
                throw new SkinException(SkinException.Reason.INVALID_SOURCE, "URLs with credentials are not allowed");
            }
            return new Url(uri);
        } catch (URISyntaxException e) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE, "malformed URL", e);
        }
    }

    private static SkinSource parseFile(String value) throws SkinException {
        if (value.isEmpty() || value.contains("/") || value.contains("\\") || value.contains("..")
                || value.startsWith(".") || !value.toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE,
                    "file names must be a plain '<name>.png' inside the uploads folder");
        }
        return new File(value);
    }

    private static SkinSource parseSaved(String value) throws SkinException {
        if (!Names.isValidIdentifier(value)) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE, "invalid skin name '" + value + "'");
        }
        return new Saved(Names.normalize(value));
    }
}
