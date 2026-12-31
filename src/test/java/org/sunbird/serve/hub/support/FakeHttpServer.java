package org.sunbird.serve.hub.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;

/** Minimal in-process HTTP server used to mock upstream services (Serve RC, Keycloak JWKS). */
public class FakeHttpServer implements AutoCloseable {

    public record Request(String method, String path, Map<String, String> headers, String body) {
    }

    public record Response(int status, String body, long delayMillis) {
        public static Response json(int status, String body) {
            return new Response(status, body, 0);
        }

        public static Response delayed(int status, String body, long delayMillis) {
            return new Response(status, body, delayMillis);
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private volatile Function<Request, Response> handler = r -> Response.json(404, "{}");

    public FakeHttpServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "fake-http");
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, String> headers = new java.util.HashMap<>();
            exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), String.join(",", v)));
            Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    headers, body);
            requests.add(request);
            Response response = handler.apply(request);
            try {
                if (response.delayMillis() > 0) {
                    Thread.sleep(response.delayMillis());
                }
                byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length > 0) {
                    exchange.getResponseBody().write(bytes);
                }
            } catch (IOException | InterruptedException ignored) {
                // client gave up (timeout test)
            } finally {
                exchange.close();
            }
        });
        server.start();
    }

    public FakeHttpServer respondWith(Function<Request, Response> handler) {
        this.handler = handler;
        return this;
    }

    public FakeHttpServer respondWith(Response response) {
        return respondWith(r -> response);
    }

    public List<Request> requests() {
        return requests;
    }

    public void reset() {
        requests.clear();
        handler = r -> Response.json(404, "{}");
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String url() {
        return "http://127.0.0.1:" + port();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
