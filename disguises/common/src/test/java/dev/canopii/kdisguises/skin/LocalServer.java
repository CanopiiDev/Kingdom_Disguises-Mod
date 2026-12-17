package dev.canopii.kdisguises.skin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Tiny HTTP server for network tests. */
final class LocalServer implements AutoCloseable {

    final HttpServer server;
    final Map<String, byte[]> lastBodies = new ConcurrentHashMap<>();

    LocalServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void route(String path, Consumer<HttpExchange> handler) {
        server.createContext(path, exchange -> {
            lastBodies.put(path, exchange.getRequestBody().readAllBytes());
            handler.accept(exchange);
        });
    }

    static void respond(HttpExchange exchange, int status, String body) {
        respond(exchange, status, body == null ? null : body.getBytes(StandardCharsets.UTF_8));
    }

    static void respond(HttpExchange exchange, int status, byte[] body) {
        try {
            if (body == null) {
                exchange.sendResponseHeaders(status, -1);
            } else {
                exchange.sendResponseHeaders(status, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        } finally {
            exchange.close();
        }
    }

    static HttpService http(boolean blockPrivate) {
        return new HttpService(new HttpService.Settings(Duration.ofSeconds(2), Duration.ofSeconds(5), "KDisguises-Test",
                blockPrivate, 2), Executors.newCachedThreadPool());
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
