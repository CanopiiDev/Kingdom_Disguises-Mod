package dev.canopii.kdisguises.skin;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.canopii.kdisguises.util.AddressGuard;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Thin blocking HTTP helper. All methods are called from KDisguises' network worker threads,
 * never from the server thread.
 */
public final class HttpService {

    /** Settings for outgoing requests. */
    public record Settings(Duration connectTimeout, Duration requestTimeout, String userAgent,
                           boolean blockPrivateAddresses, int maxRedirects) {
    }

    /** A JSON response; {@code body} is null for empty bodies. */
    public record JsonResponse(int status, JsonElement body) {
    }

    private final HttpClient client;
    private final Settings settings;

    public HttpService(Settings settings, Executor executor) {
        this.settings = settings;
        this.client = HttpClient.newBuilder()
                .connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.getDefault())
                .executor(executor)
                .build();
    }

    public Settings settings() {
        return settings;
    }

    /** GET request against a trusted API endpoint, parsed as JSON. */
    public JsonResponse getJson(URI uri) throws SkinException {
        HttpRequest request = baseRequest(uri).GET().header("Accept", "application/json").build();
        return sendJson(request);
    }

    /** POST a JSON body to a trusted API endpoint. */
    public JsonResponse postJson(URI uri, String json, Map<String, String> headers) throws SkinException {
        HttpRequest.Builder builder = baseRequest(uri)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        headers.forEach(builder::header);
        return sendJson(builder.build());
    }

    /** POST a multipart/form-data body with text fields and one file to a trusted API endpoint. */
    public JsonResponse postMultipart(URI uri, Map<String, String> fields, String fileField, String fileName,
                                      String contentType, byte[] file, Map<String, String> headers)
            throws SkinException {
        String boundary = "----KDisguises" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try {
            for (Map.Entry<String, String> field : fields.entrySet()) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey()
                        + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + fileField
                    + "\"; filename=\"" + fileName.replace("\"", "") + "\"\r\nContent-Type: " + contentType
                    + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(file);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new SkinException(SkinException.Reason.NETWORK, "could not build request", e);
        }
        HttpRequest.Builder builder = baseRequest(uri)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        headers.forEach(builder::header);
        return sendJson(builder.build());
    }

    /**
     * Downloads an untrusted URL supplied by a player, enforcing the size limit, the redirect
     * limit and (if enabled) the private address block on every hop.
     */
    public byte[] downloadUntrusted(URI uri, long maxBytes) throws SkinException {
        URI current = uri;
        for (int hop = 0; hop <= settings.maxRedirects(); hop++) {
            checkScheme(current);
            if (settings.blockPrivateAddresses()) {
                checkPublicHost(current);
            }
            HttpRequest request = baseRequest(current).GET().header("Accept", "image/png,*/*;q=0.5").build();
            HttpResponse<InputStream> response = send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                closeQuietly(response.body());
                String location = response.headers().firstValue("Location")
                        .orElseThrow(() -> new SkinException(SkinException.Reason.HTTP_ERROR, "redirect without location"));
                current = current.resolve(location);
                continue;
            }
            if (status == 429) {
                closeQuietly(response.body());
                throw new SkinException(SkinException.Reason.RATE_LIMITED, current.getHost());
            }
            if (status != 200) {
                closeQuietly(response.body());
                throw new SkinException(SkinException.Reason.HTTP_ERROR, "HTTP " + status);
            }
            long declared = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            if (declared > maxBytes) {
                closeQuietly(response.body());
                throw new SkinException(SkinException.Reason.TOO_LARGE, (declared / 1024) + " KB");
            }
            return readLimited(response.body(), maxBytes);
        }
        throw new SkinException(SkinException.Reason.HTTP_ERROR, "too many redirects");
    }

    private HttpRequest.Builder baseRequest(URI uri) {
        return HttpRequest.newBuilder(uri)
                .timeout(settings.requestTimeout())
                .header("User-Agent", settings.userAgent());
    }

    private JsonResponse sendJson(HttpRequest request) throws SkinException {
        HttpResponse<String> response = send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        String body = response.body();
        JsonElement json = null;
        if (body != null && !body.isBlank()) {
            try {
                json = JsonParser.parseString(body);
            } catch (RuntimeException e) {
                if (response.statusCode() == 200) {
                    throw new SkinException(SkinException.Reason.HTTP_ERROR, "invalid JSON from " + request.uri().getHost(), e);
                }
            }
        }
        return new JsonResponse(response.statusCode(), json);
    }

    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) throws SkinException {
        try {
            return client.send(request, handler);
        } catch (java.net.http.HttpTimeoutException e) {
            throw new SkinException(SkinException.Reason.NETWORK, "request to " + request.uri().getHost() + " timed out", e);
        } catch (IOException e) {
            throw new SkinException(SkinException.Reason.NETWORK, request.uri().getHost() + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SkinException(SkinException.Reason.NETWORK, "interrupted", e);
        }
    }

    private static void checkScheme(URI uri) throws SkinException {
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE, "only http and https URLs are supported");
        }
    }

    private static void checkPublicHost(URI uri) throws SkinException {
        String host = uri.getHost();
        if (host == null) {
            throw new SkinException(SkinException.Reason.INVALID_SOURCE, "URL has no host");
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (!AddressGuard.isPublic(address)) {
                    throw new SkinException(SkinException.Reason.BLOCKED_ADDRESS, host);
                }
            }
        } catch (UnknownHostException e) {
            throw new SkinException(SkinException.Reason.NETWORK, "unknown host " + host, e);
        }
    }

    static byte[] readLimited(InputStream in, long maxBytes) throws SkinException {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new SkinException(SkinException.Reason.TOO_LARGE, "more than " + (maxBytes / 1024) + " KB");
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new SkinException(SkinException.Reason.NETWORK, "download failed: " + e.getMessage(), e);
        }
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }
}
