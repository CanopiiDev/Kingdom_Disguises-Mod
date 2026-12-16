package dev.canopii.kdisguises.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * A Mojang-signed "textures" profile property.
 *
 * <p>The client only renders skins whose textures property is hosted on textures.minecraft.net,
 * so every skin KDisguises applies is stored in this signed form, never as a raw image.</p>
 *
 * @param value     base64 encoded textures JSON
 * @param signature Mojang's signature of {@code value} (may be null for unsigned data)
 * @param model     arm model encoded in the textures JSON
 */
public record SkinTexture(String value, String signature, SkinModel model) {

    public SkinTexture {
        Objects.requireNonNull(value, "value");
        if (model == null) {
            model = detectModel(value).orElse(SkinModel.CLASSIC);
        }
    }

    /** Creates a texture from a raw profile property, reading the model from the encoded JSON. */
    public static SkinTexture fromProperty(String value, String signature) {
        return new SkinTexture(value, signature, detectModel(value).orElse(SkinModel.CLASSIC));
    }

    public boolean signed() {
        return signature != null && !signature.isEmpty();
    }

    /** The textures.minecraft.net URL of the skin image, if present. */
    public Optional<String> skinUrl() {
        return skinObject(value).map(skin -> skin.get("url")).map(JsonElement::getAsString);
    }

    /** The hash part of the skin URL; stable identifier of the image itself. */
    public Optional<String> skinHash() {
        return skinUrl().map(url -> url.substring(url.lastIndexOf('/') + 1));
    }

    static Optional<SkinModel> detectModel(String value) {
        return skinObject(value).map(skin -> {
            JsonElement metadata = skin.get("metadata");
            if (metadata != null && metadata.isJsonObject()) {
                JsonElement model = metadata.getAsJsonObject().get("model");
                if (model != null && "slim".equalsIgnoreCase(model.getAsString())) {
                    return SkinModel.SLIM;
                }
            }
            return SkinModel.CLASSIC;
        });
    }

    private static Optional<JsonObject> skinObject(String value) {
        try {
            String json = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonElement textures = root.get("textures");
            if (textures == null || !textures.isJsonObject()) {
                return Optional.empty();
            }
            JsonElement skin = textures.getAsJsonObject().get("SKIN");
            if (skin == null || !skin.isJsonObject()) {
                return Optional.empty();
            }
            return Optional.of(skin.getAsJsonObject());
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
