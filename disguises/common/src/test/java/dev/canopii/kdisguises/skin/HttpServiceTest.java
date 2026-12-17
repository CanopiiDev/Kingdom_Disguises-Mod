package dev.canopii.kdisguises.skin;

import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HttpServiceTest {

    @Test
    void downloadsAndFollowsRedirects() throws Exception {
        try (LocalServer server = new LocalServer()) {
            byte[] data = {1, 2, 3, 4};
            server.route("/skin.png", ex -> LocalServer.respond(ex, 200, data));
            server.route("/redirect", ex -> {
                ex.getResponseHeaders().add("Location", "/skin.png");
                LocalServer.respond(ex, 302, (byte[]) null);
            });
            HttpService http = LocalServer.http(false);
            assertArrayEquals(data, http.downloadUntrusted(URI.create(server.base() + "/redirect"), 100));
        }
    }

    @Test
    void enforcesSizeLimitWithoutContentLength() throws Exception {
        try (LocalServer server = new LocalServer()) {
            server.route("/big", ex -> {
                try {
                    ex.sendResponseHeaders(200, 0); // chunked, no Content-Length
                    try (OutputStream out = ex.getResponseBody()) {
                        out.write(new byte[4096]);
                    }
                } catch (Exception e) {
                    // client closed the connection early
                } finally {
                    ex.close();
                }
            });
            HttpService http = LocalServer.http(false);
            SkinException e = assertThrows(SkinException.class,
                    () -> http.downloadUntrusted(URI.create(server.base() + "/big"), 1000));
            assertEquals(SkinException.Reason.TOO_LARGE, e.reason());
        }
    }

    @Test
    void stopsRedirectLoops() throws Exception {
        try (LocalServer server = new LocalServer()) {
            server.route("/loop", ex -> {
                ex.getResponseHeaders().add("Location", "/loop");
                LocalServer.respond(ex, 302, (byte[]) null);
            });
            SkinException e = assertThrows(SkinException.class,
                    () -> LocalServer.http(false).downloadUntrusted(URI.create(server.base() + "/loop"), 100));
            assertEquals(SkinException.Reason.HTTP_ERROR, e.reason());
        }
    }

    @Test
    void blocksPrivateAddresses() throws Exception {
        try (LocalServer server = new LocalServer()) {
            server.route("/skin.png", ex -> LocalServer.respond(ex, 200, new byte[]{1}));
            SkinException e = assertThrows(SkinException.class,
                    () -> LocalServer.http(true).downloadUntrusted(URI.create(server.base() + "/skin.png"), 100));
            assertEquals(SkinException.Reason.BLOCKED_ADDRESS, e.reason());
        }
    }

    @Test
    void reportsHttpErrors() throws Exception {
        try (LocalServer server = new LocalServer()) {
            server.route("/missing", ex -> LocalServer.respond(ex, 404, "nope"));
            server.route("/limited", ex -> LocalServer.respond(ex, 429, "slow down"));
            HttpService http = LocalServer.http(false);
            assertEquals(SkinException.Reason.HTTP_ERROR, assertThrows(SkinException.class,
                    () -> http.downloadUntrusted(URI.create(server.base() + "/missing"), 100)).reason());
            assertEquals(SkinException.Reason.RATE_LIMITED, assertThrows(SkinException.class,
                    () -> http.downloadUntrusted(URI.create(server.base() + "/limited"), 100)).reason());
        }
    }
}
