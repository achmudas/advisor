package co.kurapka.ai.advisor.testsupport;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * Minimal in-process HTTP server for client tests, built on the JDK's {@code com.sun.net.httpserver}.
 * Responses are registered per path; any unregistered path answers 404 with an empty body.
 * Every request is recorded so tests can assert on what the client actually sent.
 */
public final class StubHttpServer implements AutoCloseable {

    public record RecordedRequest(String method, URI uri, Headers headers, String body) {
        public String path() {
            return uri.getPath();
        }

        /** Query string as received on the wire (still percent-encoded). */
        public String rawQuery() {
            return uri.getRawQuery();
        }

        /** Query string with percent-encoding decoded. */
        public String query() {
            return uri.getQuery();
        }

        public String header(String name) {
            return headers.getFirst(name);
        }
    }

    private record StubResponse(int status, String body) {
    }

    private final HttpServer server;
    private final Map<String, StubResponse> responses = new ConcurrentHashMap<>();
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();

    private StubHttpServer(HttpServer server) {
        this.server = server;
    }

    public static StubHttpServer start() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            var stub = new StubHttpServer(server);
            server.createContext("/", stub::handle);
            // Daemon threads only: a stub that is never closed (e.g. a test class loaded by Spring's AOT processor)
            // must not keep the JVM alive. The server's dispatcher thread inherits daemon status from the thread
            // that calls start(), so start it from a daemon thread.
            server.setExecutor(Executors.newCachedThreadPool(Thread.ofPlatform().daemon().factory()));
            Thread.ofPlatform().daemon().start(server::start).join();
            return stub;
        } catch (IOException e) {
            throw new IllegalStateException("Could not start stub HTTP server", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while starting stub HTTP server", e);
        }
    }

    /** Base URL without a trailing slash, e.g. {@code http://127.0.0.1:54321}. */
    public String baseUrl() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    public StubHttpServer respond(String path, int status, String body) {
        responses.put(path, new StubResponse(status, body));
        return this;
    }

    public List<RecordedRequest> requests() {
        return List.copyOf(requests);
    }

    public RecordedRequest lastRequest() {
        if (requests.isEmpty()) {
            throw new AssertionError("Stub server received no requests");
        }
        return requests.getLast();
    }

    /** A base URL nothing listens on, for connection-failure tests. */
    public static String unreachableBaseUrl() {
        var stub = start();
        var url = stub.baseUrl();
        stub.close();
        return url;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new RecordedRequest(exchange.getRequestMethod(), exchange.getRequestURI(),
                    exchange.getRequestHeaders(), body));

            var response = responses.getOrDefault(exchange.getRequestURI().getPath(), new StubResponse(404, ""));
            var bytes = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
