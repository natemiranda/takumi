package com.takumi.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.takumi.service.ServiceException;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * The web server, on the JDK's built-in HttpServer. Requests are handled one at a time on a single thread,
 * which keeps the in-memory repositories safe and is plenty for a demo. Calls under /api return JSON. If a
 * static folder is given, other GET paths serve files from it, so the HTML and the API share one origin
 * (and the session cookie works without any CORS setup).
 */
public final class WebApp {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String COOKIE = "takumi_session";

    private final HttpServer server;
    private final Router router = new Router();
    private final Sessions sessions;
    private final Path staticDir;

    public WebApp(Services services, Path staticDir, int port) throws IOException {
        this.sessions = new Sessions(services.users());
        this.staticDir = staticDir == null ? null : staticDir.toAbsolutePath().normalize();
        Routes.register(router, services, new Dto(services.catalog()), sessions);
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.setExecutor(Executors.newSingleThreadExecutor());
        this.server.createContext("/", this::handle);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
        ((java.util.concurrent.ExecutorService) server.getExecutor()).shutdownNow();
    }

    /**
     * Runs a task on the thread that serves requests, so it never overlaps a request. The price sync
     * scheduler saves its results this way, which keeps the in-memory repositories safe.
     */
    public void runOnRequestThread(Runnable task) {
        server.getExecutor().execute(task);
    }

    /** The port the server is listening on. Useful when it was started on port 0. */
    public int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if (!path.startsWith("/api/") && !path.equals("/api")) {
                serveStatic(exchange, method, path);
                return;
            }

            String token = cookie(exchange, COOKIE);
            boolean known = sessions.isKnown(token);
            Session session = sessions.resolve(token);
            if (!known || !session.token().equals(token)) {
                exchange.getResponseHeaders().add("Set-Cookie",
                        COOKIE + "=" + session.token() + "; Path=/; HttpOnly; SameSite=Lax");
            }

            boolean[] methodNotAllowed = new boolean[1];
            Router.Match match = router.match(method, path, methodNotAllowed);
            if (match == null) {
                throw methodNotAllowed[0]
                        ? new ServiceException(405, "METHOD_NOT_ALLOWED", "That method is not allowed here.")
                        : new ServiceException(404, "NOT_FOUND", "There is nothing at that address.");
            }
            Map<String, String> params = new java.util.HashMap<>(queryParams(exchange.getRequestURI().getRawQuery()));
            params.putAll(match.params());
            Response response = match.handler().handle(new Request(params, readBody(exchange), session));
            send(exchange, response.status(), response.body());
        } catch (ServiceException e) {
            send(exchange, e.status(), Dto.obj("error", Dto.obj("code", e.code(), "message", e.getMessage())));
        } catch (Exception e) {
            e.printStackTrace();
            send(exchange, 500, Dto.obj("error", Dto.obj("code", "INTERNAL", "message", "Something went wrong on our side.")));
        } finally {
            exchange.close();
        }
    }

    /** The query string as a map ("?q=amd&useCase=GAMING"). A repeated name keeps its last value. */
    private static Map<String, String> queryParams(String raw) {
        Map<String, String> out = new java.util.HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            String[] kv = pair.split("=", 2);
            String name = java.net.URLDecoder.decode(kv[0], java.nio.charset.StandardCharsets.UTF_8);
            out.put(name, kv.length == 2 ? java.net.URLDecoder.decode(kv[1], java.nio.charset.StandardCharsets.UTF_8) : "");
        }
        return out;
    }

    private static JsonNode readBody(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        if (bytes.length == 0) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode node = MAPPER.readTree(bytes);
            if (node == null || !node.isObject()) {
                throw Request.bad("The request body must be a JSON object.");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw Request.bad("The request body is not valid JSON.");
        }
    }

    private static String cookie(HttpExchange exchange, String name) {
        List<String> headers = exchange.getRequestHeaders().get("Cookie");
        if (headers == null) {
            return null;
        }
        for (String header : headers) {
            for (String pair : header.split(";")) {
                String[] kv = pair.trim().split("=", 2);
                if (kv.length == 2 && kv[0].equals(name)) {
                    return kv[1];
                }
            }
        }
        return null;
    }

    private static void send(HttpExchange exchange, int status, Object body) throws IOException {
        if (body == null) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        byte[] bytes = MAPPER.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void serveStatic(HttpExchange exchange, String method, String path) throws IOException {
        if (staticDir == null || !method.equals("GET")) {
            send(exchange, 404, Dto.obj("error", Dto.obj("code", "NOT_FOUND", "message", "There is nothing at that address.")));
            return;
        }
        String relative = path.equals("/") ? "index.html" : path.substring(1);
        Path file = staticDir.resolve(relative).normalize();
        if (!file.startsWith(staticDir) || !Files.isRegularFile(file)) {
            send(exchange, 404, Dto.obj("error", Dto.obj("code", "NOT_FOUND", "message", "There is nothing at that address.")));
            return;
        }
        byte[] bytes = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", contentType(file.getFileName().toString()));
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String contentType(String name) {
        String lower = name.toLowerCase();
        Map<String, String> types = Map.of(".html", "text/html; charset=utf-8", ".js", "text/javascript; charset=utf-8",
                ".css", "text/css; charset=utf-8", ".json", "application/json; charset=utf-8",
                ".svg", "image/svg+xml", ".png", "image/png", ".jpg", "image/jpeg", ".ico", "image/x-icon");
        return types.entrySet().stream().filter(e -> lower.endsWith(e.getKey())).map(Map.Entry::getValue)
                .findFirst().orElse("application/octet-stream");
    }
}
