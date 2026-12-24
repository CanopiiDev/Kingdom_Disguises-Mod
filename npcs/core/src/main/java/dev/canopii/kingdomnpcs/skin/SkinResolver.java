package dev.canopii.kingdomnpcs.skin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.canopii.kingdomnpcs.npc.NpcSkin;
import dev.canopii.kingdomnpcs.recording.Recording;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Turns a skin specification into an {@link NpcSkin}:
 * <ul>
 *   <li>{@code steve}, {@code alex} - the client's built-in default skins</li>
 *   <li>{@code random}, {@code default:<0-17>} - any of the 18 built-in default skins</li>
 *   <li>{@code kdis:<id>} - a skin saved in the KDisguises skin library</li>
 *   <li>{@code player:<name>} - an online player's current skin, otherwise Mojang's</li>
 *   <li>{@code mojang:<name>} - the skin of a Mojang account</li>
 *   <li>{@code recording:<name>} - the skin of the player who made a recording</li>
 * </ul>
 */
public final class SkinResolver {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

    private final Path kdisSkinsFile;
    private final Function<String, CompletableFuture<Recording>> recordings;
    private final HttpClient http;
    private Map<String, KdisSkin> kdisCache = Map.of();
    private long kdisCacheTime;
    private long kdisCacheModified = -1;

    public SkinResolver(Path kdisSkinsFile, Function<String, CompletableFuture<Recording>> recordings) {
        this.kdisSkinsFile = kdisSkinsFile;
        this.recordings = recordings;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** Resolves a skin. Must be called on the main thread; the future may complete on another thread. */
    public CompletableFuture<NpcSkin> resolve(String spec) {
        String trimmed = spec.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.equals("steve")) {
            return CompletableFuture.completedFuture(NpcSkin.STEVE);
        }
        if (lower.equals("alex")) {
            return CompletableFuture.completedFuture(NpcSkin.ALEX);
        }
        if (lower.equals("random")) {
            return CompletableFuture.completedFuture(NpcSkin.defaultSkin(
                    java.util.concurrent.ThreadLocalRandom.current().nextInt(dev.canopii.kingdomnpcs.npc.DefaultSkins.SKIN_COUNT)));
        }
        if (lower.startsWith("default:")) {
            try {
                return CompletableFuture.completedFuture(NpcSkin.defaultSkin(Integer.parseInt(lower.substring(8))));
            } catch (IllegalArgumentException e) {
                return CompletableFuture.failedFuture(new SkinException("Default skins are default:0 .. default:"
                        + (dev.canopii.kingdomnpcs.npc.DefaultSkins.SKIN_COUNT - 1)));
            }
        }
        int colon = trimmed.indexOf(':');
        if (colon < 0) {
            return CompletableFuture.failedFuture(new SkinException("Unknown skin '" + spec
                    + "'. Use steve, alex, random, default:<0-17>, kdis:<id>, player:<name>, mojang:<name> or recording:<name>."));
        }
        String kind = lower.substring(0, colon);
        String arg = trimmed.substring(colon + 1);
        return switch (kind) {
            case "kdis" -> CompletableFuture.supplyAsync(() -> fromKdis(arg));
            case "player" -> fromPlayer(arg);
            case "mojang" -> fromMojang(arg);
            case "recording", "rec" -> recordings.apply(arg).thenApply(rec -> {
                if (rec.skinValue() == null) {
                    throw new CompletionException(new SkinException("Recording " + arg + " has no skin data"));
                }
                return NpcSkin.texture("recording:" + rec.name(), rec.skinValue(), rec.skinSignature());
            });
            default -> CompletableFuture.failedFuture(new SkinException("Unknown skin source '" + kind + "'"));
        };
    }

    /** Signed texture of an online player, or null (offline-mode servers have none). */
    public static NpcSkin fromOnlinePlayer(Player player) {
        for (ProfileProperty property : player.getPlayerProfile().getProperties()) {
            if (property.getName().equals("textures") && property.isSigned()) {
                return NpcSkin.texture("player:" + player.getName(), property.getValue(), property.getSignature());
            }
        }
        return null;
    }

    private CompletableFuture<NpcSkin> fromPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            NpcSkin skin = fromOnlinePlayer(online);
            if (skin != null) {
                return CompletableFuture.completedFuture(skin);
            }
        }
        return fromMojang(name);
    }

    private CompletableFuture<NpcSkin> fromMojang(String name) {
        if (!NAME.matcher(name).matches()) {
            return CompletableFuture.failedFuture(new SkinException("'" + name + "' is not a valid player name"));
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                JsonObject profile = getJson("https://api.mojang.com/users/profiles/minecraft/" + name);
                if (profile == null || !profile.has("id")) {
                    throw new SkinException("No Mojang account named " + name);
                }
                String id = profile.get("id").getAsString();
                JsonObject session = getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + id
                        + "?unsigned=false");
                if (session == null) {
                    throw new SkinException("Mojang returned no profile for " + name);
                }
                for (JsonElement element : session.getAsJsonArray("properties")) {
                    JsonObject property = element.getAsJsonObject();
                    if (property.get("name").getAsString().equals("textures") && property.has("signature")) {
                        return NpcSkin.texture("mojang:" + name, property.get("value").getAsString(),
                                property.get("signature").getAsString());
                    }
                }
                throw new SkinException(name + " has no signed skin");
            } catch (IOException e) {
                throw new CompletionException(new SkinException("Could not reach Mojang: " + e.getMessage()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CompletionException(new SkinException("Interrupted"));
            } catch (SkinException e) {
                throw new CompletionException(e);
            }
        });
    }

    private JsonObject getJson(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("User-Agent", "KingdomNPCs").GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 204 || response.statusCode() == 404) {
            return null;
        }
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    // ------------------------------------------------------------------ KDisguises library

    private NpcSkin fromKdis(String id) {
        KdisSkin skin = kdisSkins().get(id.toLowerCase(Locale.ROOT));
        if (skin == null) {
            throw new CompletionException(new SkinException("No KDisguises skin with id '" + id + "' (looked in "
                    + kdisSkinsFile + ")"));
        }
        return NpcSkin.texture("kdis:" + skin.id(), skin.value(), skin.signature());
    }

    /** Skin ids in the KDisguises library (cached; file re-read when it changes). */
    public synchronized List<String> kdisSkinIds() {
        return new ArrayList<>(kdisSkins().keySet());
    }

    synchronized Map<String, KdisSkin> kdisSkins() {
        long now = System.currentTimeMillis();
        if (now - kdisCacheTime < 2000) {
            return kdisCache;
        }
        kdisCacheTime = now;
        try {
            if (!Files.exists(kdisSkinsFile)) {
                kdisCache = Map.of();
                return kdisCache;
            }
            long modified = Files.getLastModifiedTime(kdisSkinsFile).toMillis();
            if (modified == kdisCacheModified) {
                return kdisCache;
            }
            kdisCache = parseKdis(Files.readString(kdisSkinsFile, StandardCharsets.UTF_8));
            kdisCacheModified = modified;
        } catch (IOException | RuntimeException e) {
            kdisCache = Map.of();
        }
        return kdisCache;
    }

    /** Parses KDisguises' skins.json: a list of {id, name, texture: {value, signature, model}, ...}. */
    public static Map<String, KdisSkin> parseKdis(String json) {
        Map<String, KdisSkin> skins = new LinkedHashMap<>();
        JsonArray array = JsonParser.parseString(json).getAsJsonArray();
        for (JsonElement element : array) {
            JsonObject object = element.getAsJsonObject();
            JsonObject texture = object.getAsJsonObject("texture");
            if (texture == null || !texture.has("value") || !object.has("id")) {
                continue;
            }
            String signature = texture.has("signature") && !texture.get("signature").isJsonNull()
                    ? texture.get("signature").getAsString() : null;
            if (signature == null) {
                continue; // clients refuse unsigned textures for other players
            }
            String id = object.get("id").getAsString().toLowerCase(Locale.ROOT);
            skins.put(id, new KdisSkin(id, texture.get("value").getAsString(), signature));
        }
        return skins;
    }

    public record KdisSkin(String id, String value, String signature) {
    }

    public static final class SkinException extends RuntimeException {
        public SkinException(String message) {
            super(message);
        }
    }
}
