package dev.canopii.kdisguises.skin;

import dev.canopii.kdisguises.TestTextures;
import dev.canopii.kdisguises.model.SkinModel;
import dev.canopii.kdisguises.model.SkinTexture;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiClientsTest {

    private static final String UUID_UNDASHED = "069a79f444e94726a5befca90e38aaf5";

    @Test
    void mojangLookupAndTextures() throws Exception {
        try (LocalServer server = new LocalServer()) {
            String value = TestTextures.value("abc", true);
            server.route("/users/Notch", ex -> LocalServer.respond(ex, 200,
                    "{\"id\":\"" + UUID_UNDASHED + "\",\"name\":\"Notch\"}"));
            server.route("/users/Nobody", ex -> LocalServer.respond(ex, 204, (byte[]) null));
            server.route("/users/Busy", ex -> LocalServer.respond(ex, 429, "{}"));
            server.route("/session/" + UUID_UNDASHED, ex -> LocalServer.respond(ex, 200,
                    "{\"id\":\"" + UUID_UNDASHED + "\",\"name\":\"Notch\",\"properties\":[{\"name\":\"textures\",\"value\":\""
                            + value + "\",\"signature\":\"sig\"}]}"));
            MojangClient client = new MojangClient(LocalServer.http(false), server.base() + "/users/{name}",
                    server.base() + "/session/{uuid}");

            UUID uuid = client.lookupUuid("Notch").orElseThrow();
            assertEquals(UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), uuid);
            assertTrue(client.lookupUuid("Nobody").isEmpty());
            assertEquals(SkinException.Reason.RATE_LIMITED,
                    assertThrows(SkinException.class, () -> client.lookupUuid("Busy")).reason());

            SkinTexture texture = client.fetchTextures(uuid).orElseThrow();
            assertEquals(value, texture.value());
            assertEquals("sig", texture.signature());
            assertEquals(SkinModel.SLIM, texture.model());
        }
    }

    @Test
    void mineSkinUploadsMultipartAndParsesResult() throws Exception {
        try (LocalServer server = new LocalServer()) {
            String value = TestTextures.value("def", false);
            server.route("/generate", ex -> {
                String auth = ex.getRequestHeaders().getFirst("Authorization");
                LocalServer.respond(ex, "Bearer key".equals(auth) ? 200 : 401,
                        "{\"success\":true,\"skin\":{\"texture\":{\"data\":{\"value\":\"" + value
                                + "\",\"signature\":\"signed\"}}}}");
            });
            MineSkinClient client = new MineSkinClient(LocalServer.http(false), server.base() + "/generate", "key", "unlisted");
            SkinTexture texture = client.generate(new byte[]{9, 9, 9}, SkinModel.CLASSIC, "My Skin!");
            assertEquals("signed", texture.signature());
            String body = new String(server.lastBodies.get("/generate"), StandardCharsets.ISO_8859_1);
            assertTrue(body.contains("name=\"variant\"\r\n\r\nclassic"), body);
            assertTrue(body.contains("name=\"file\"; filename=\"skin.png\""), body);
            assertTrue(body.contains("name=\"name\"\r\n\r\nMy Skin"), body);
        }
    }

    @Test
    void mineSkinErrorsAreReported() throws Exception {
        try (LocalServer server = new LocalServer()) {
            server.route("/generate", ex -> LocalServer.respond(ex, 400,
                    "{\"success\":false,\"errors\":[{\"code\":\"invalid_image\",\"message\":\"Invalid image dimensions\"}]}"));
            server.route("/limited", ex -> LocalServer.respond(ex, 429, "{\"success\":false}"));
            MineSkinClient client = new MineSkinClient(LocalServer.http(false), server.base() + "/generate", "", null);
            SkinException e = assertThrows(SkinException.class, () -> client.generateFromUrl("http://x/y", SkinModel.SLIM));
            assertEquals(SkinException.Reason.SIGNING_FAILED, e.reason());
            assertEquals("Invalid image dimensions", e.detail());

            MineSkinClient limited = new MineSkinClient(LocalServer.http(false), server.base() + "/limited", "", null);
            assertEquals(SkinException.Reason.RATE_LIMITED, assertThrows(SkinException.class,
                    () -> limited.generate(new byte[]{1}, SkinModel.SLIM, null)).reason());
        }
    }
}
