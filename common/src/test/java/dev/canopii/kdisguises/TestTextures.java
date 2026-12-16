package dev.canopii.kdisguises;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Builds textures property values the way Mojang encodes them. */
public final class TestTextures {

    private TestTextures() {
    }

    public static String value(String hash, boolean slim) {
        String metadata = slim ? ",\"metadata\":{\"model\":\"slim\"}" : "";
        String json = "{\"timestamp\":1,\"profileId\":\"0\",\"profileName\":\"x\",\"textures\":{\"SKIN\":{\"url\":"
                + "\"http://textures.minecraft.net/texture/" + hash + "\"" + metadata + "}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
