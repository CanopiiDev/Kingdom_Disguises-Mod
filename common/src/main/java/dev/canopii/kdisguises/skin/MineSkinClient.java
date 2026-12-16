package dev.canopii.kdisguises.skin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.model.SkinTexture;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns raw skin images into Mojang-signed textures using the MineSkin API (v2).
 *
 * <p>Minecraft clients only render player skins hosted on textures.minecraft.net and signed by
 * Mojang, so images from URLs or uploads must be uploaded to a real account first. MineSkin
 * provides exactly that service.</p>
 */
public final class MineSkinClient {

    private final HttpService http;
    private final URI endpoint;
    private final String apiKey;
    private final String visibility;

    public MineSkinClient(HttpService http, String endpoint, String apiKey, String visibility) {
        this.http = http;
        this.endpoint = URI.create(endpoint);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.visibility = visibility == null || visibility.isBlank() ? "unlisted" : visibility;
    }

    /** Uploads a validated PNG and returns the signed texture. */
    public SkinTexture generate(byte[] png, SkinModel model, String name) throws SkinException {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("variant", model.id());
        fields.put("visibility", visibility);
        if (name != null && !name.isBlank()) {
            fields.put("name", sanitizeName(name));
        }
        HttpService.JsonResponse response = http.postMultipart(endpoint, fields, "file", "skin.png", "image/png",
                png, headers());
        return parse(response);
    }

    /** Asks MineSkin to sign an image that is already hosted (used for textures.minecraft.net URLs). */
    public SkinTexture generateFromUrl(String url, SkinModel model) throws SkinException {
        JsonObject body = new JsonObject();
        body.addProperty("url", url);
        body.addProperty("variant", model.id());
        body.addProperty("visibility", visibility);
        return parse(http.postJson(endpoint, body.toString(), headers()));
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>();
        if (!apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        return headers;
    }

    static SkinTexture parse(HttpService.JsonResponse response) throws SkinException {
        if (response.status() == 429) {
            throw new SkinException(SkinException.Reason.RATE_LIMITED, "MineSkin");
        }
        JsonElement body = response.body();
        if (body == null || !body.isJsonObject()) {
            throw new SkinException(SkinException.Reason.SIGNING_FAILED, "MineSkin returned HTTP " + response.status());
        }
        JsonObject root = body.getAsJsonObject();
        boolean success = root.has("success") && root.get("success").getAsBoolean();
        if (!success || response.status() >= 300) {
            throw new SkinException(SkinException.Reason.SIGNING_FAILED, errorMessage(root, response.status()));
        }
        try {
            JsonObject data = root.getAsJsonObject("skin").getAsJsonObject("texture").getAsJsonObject("data");
            String value = data.get("value").getAsString();
            String signature = data.get("signature").getAsString();
            return SkinTexture.fromProperty(value, signature);
        } catch (RuntimeException e) {
            throw new SkinException(SkinException.Reason.SIGNING_FAILED, "unexpected MineSkin response", e);
        }
    }

    private static String errorMessage(JsonObject root, int status) {
        JsonElement errors = root.get("errors");
        if (errors != null && errors.isJsonArray() && !((JsonArray) errors).isEmpty()) {
            JsonElement first = ((JsonArray) errors).get(0);
            if (first.isJsonObject() && first.getAsJsonObject().has("message")) {
                return first.getAsJsonObject().get("message").getAsString();
            }
        }
        JsonElement error = root.get("error");
        if (error != null && error.isJsonPrimitive()) {
            return error.getAsString();
        }
        return "HTTP " + status;
    }

    private static String sanitizeName(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9_\\- ]", "");
        return cleaned.length() > 20 ? cleaned.substring(0, 20) : cleaned;
    }
}
