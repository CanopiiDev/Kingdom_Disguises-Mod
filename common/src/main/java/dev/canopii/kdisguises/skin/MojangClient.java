package dev.canopii.kdisguises.skin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.canopii.kdisguises.model.SkinTexture;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/**
 * Looks up account UUIDs and signed skin textures from Mojang (or a compatible mirror).
 */
public final class MojangClient {

    private final HttpService http;
    private final String uuidEndpoint;
    private final String profileEndpoint;

    /**
     * @param uuidEndpoint    URL template containing {@code {name}}
     * @param profileEndpoint URL template containing {@code {uuid}} (undashed)
     */
    public MojangClient(HttpService http, String uuidEndpoint, String profileEndpoint) {
        this.http = http;
        this.uuidEndpoint = uuidEndpoint;
        this.profileEndpoint = profileEndpoint;
    }

    /** Resolves a name to the account UUID, or empty if no such account exists. */
    public Optional<UUID> lookupUuid(String name) throws SkinException {
        URI uri = URI.create(uuidEndpoint.replace("{name}", URLEncoder.encode(name, StandardCharsets.UTF_8)));
        HttpService.JsonResponse response = http.getJson(uri);
        return switch (response.status()) {
            case 200 -> {
                if (response.body() == null || !response.body().isJsonObject()) {
                    yield Optional.empty();
                }
                JsonElement id = response.body().getAsJsonObject().get("id");
                yield id == null ? Optional.empty() : Optional.of(parseUndashed(id.getAsString()));
            }
            case 204, 404 -> Optional.empty();
            case 429 -> throw new SkinException(SkinException.Reason.RATE_LIMITED, "Mojang API");
            default -> throw new SkinException(SkinException.Reason.HTTP_ERROR, "Mojang API returned HTTP " + response.status());
        };
    }

    /** Fetches the signed textures property of an account. */
    public Optional<SkinTexture> fetchTextures(UUID uuid) throws SkinException {
        URI uri = URI.create(profileEndpoint.replace("{uuid}", uuid.toString().replace("-", "")));
        HttpService.JsonResponse response = http.getJson(uri);
        switch (response.status()) {
            case 200 -> {
            }
            case 204, 404 -> {
                return Optional.empty();
            }
            case 429 -> throw new SkinException(SkinException.Reason.RATE_LIMITED, "Mojang session server");
            default -> throw new SkinException(SkinException.Reason.HTTP_ERROR,
                    "Mojang session server returned HTTP " + response.status());
        }
        if (response.body() == null || !response.body().isJsonObject()) {
            return Optional.empty();
        }
        JsonObject body = response.body().getAsJsonObject();
        JsonElement properties = body.get("properties");
        if (properties == null || !properties.isJsonArray()) {
            return Optional.empty();
        }
        for (JsonElement element : (JsonArray) properties) {
            JsonObject property = element.getAsJsonObject();
            if ("textures".equals(property.get("name").getAsString())) {
                String value = property.get("value").getAsString();
                JsonElement signature = property.get("signature");
                SkinTexture texture = SkinTexture.fromProperty(value, signature == null ? null : signature.getAsString());
                return texture.skinUrl().isPresent() ? Optional.of(texture) : Optional.empty();
            }
        }
        return Optional.empty();
    }

    static UUID parseUndashed(String id) {
        if (id.length() == 32) {
            id = id.substring(0, 8) + "-" + id.substring(8, 12) + "-" + id.substring(12, 16) + "-"
                    + id.substring(16, 20) + "-" + id.substring(20);
        }
        return UUID.fromString(id);
    }
}
